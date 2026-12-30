package sheep.mobile.patcher;

import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.ClassDef;
import org.jf.dexlib2.iface.Field;
import org.jf.dexlib2.iface.Method;
import sheep.loader.json.Json;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Exports a complete class/method/field signature and hook-capability index from an APK. */
final class ApkIndexer {
    private static final Pattern DEX_NAME = Pattern.compile("classes(\\d*)\\.dex");
    private static final int ACC_STATIC = 0x8;
    private static final int ACC_NATIVE = 0x100;
    private static final int ACC_ABSTRACT = 0x400;

    private ApkIndexer() {
    }

    static Map<String, Object> build(File apk) throws PatchException {
        if (apk == null || !apk.isFile()) {
            throw new PatchException("input APK not found: " + apk);
        }
        PatchReport report = ApkPatcher.inspect(apk);
        List<Map<String, Object>> classes = new ArrayList<Map<String, Object>>();
        try (ZipFile zip = new ZipFile(apk)) {
            List<String> dexNames = new ArrayList<String>();
            Enumeration<? extends ZipEntry> en = zip.entries();
            while (en.hasMoreElements()) {
                ZipEntry e = en.nextElement();
                if (!e.isDirectory() && DEX_NAME.matcher(e.getName()).matches()) {
                    dexNames.add(e.getName());
                }
            }
            Collections.sort(dexNames, new Comparator<String>() {
                @Override public int compare(String a, String b) {
                    return Integer.compare(ApkPatcher.dexIndex(a), ApkPatcher.dexIndex(b));
                }
            });
            for (String dexName : dexNames) {
                byte[] bytes;
                try (InputStream in = zip.getInputStream(zip.getEntry(dexName))) {
                    bytes = readAll(in);
                }
                DexBackedDexFile dex = new DexBackedDexFile(Opcodes.forApi(26), bytes);
                for (ClassDef c : dex.getClasses()) {
                    String owner = internalName(c.getType());
                    Map<String, Object> cls = new LinkedHashMap<String, Object>();
                    cls.put("name", owner);
                    cls.put("access", Long.valueOf(c.getAccessFlags()));
                    cls.put("super", c.getSuperclass() == null ? null : internalName(c.getSuperclass()));
                    List<Map<String, Object>> methods = new ArrayList<Map<String, Object>>();
                    for (Method m : c.getMethods()) {
                        String name = m.getName();
                        String desc = descriptor(m);
                        int flags = m.getAccessFlags();
                        boolean isStatic = (flags & ACC_STATIC) != 0;
                        boolean isAbstract = (flags & ACC_ABSTRACT) != 0;
                        boolean isNative = (flags & ACC_NATIVE) != 0;
                        boolean isCtor = "<init>".equals(name) || "<clinit>".equals(name);
                        boolean hookable = !isStatic ? !(isAbstract || isNative || isCtor) : !(isAbstract || isNative || isCtor);
                        Map<String, Object> mm = new LinkedHashMap<String, Object>();
                        mm.put("name", name);
                        mm.put("desc", desc);
                        mm.put("key", owner + "#" + name + desc);
                        mm.put("access", Long.valueOf(flags));
                        mm.put("static", Boolean.valueOf(isStatic));
                        mm.put("abstract", Boolean.valueOf(isAbstract));
                        mm.put("native", Boolean.valueOf(isNative));
                        mm.put("constructor", Boolean.valueOf(isCtor));
                        mm.put("hookable", Boolean.valueOf(hookable));
                        if (hookable) {
                            List<String> caps = new ArrayList<String>();
                            caps.add("BEFORE");
                            caps.add("AFTER");
                            caps.add("MODIFY_ARGS");
                            caps.add("SKIP_ORIGINAL");
                            if (!"V".equals(returnType(desc))) caps.add("MODIFY_RETURN");
                            if (!isStatic) caps.add("SELF_REFERENCE");
                            caps.add("ERROR_CALLBACK");
                            mm.put("capabilities", caps);
                        }
                        methods.add(mm);
                    }
                    Collections.sort(methods, new Comparator<Map<String, Object>>() {
                        @Override public int compare(Map<String, Object> a, Map<String, Object> b) {
                            return (String.valueOf(a.get("name")) + a.get("desc"))
                                    .compareTo(String.valueOf(b.get("name")) + b.get("desc"));
                        }
                    });
                    cls.put("methods", methods);
                    List<Map<String, Object>> fields = new ArrayList<Map<String, Object>>();
                    for (Field f : c.getFields()) {
                        Map<String, Object> ff = new LinkedHashMap<String, Object>();
                        ff.put("name", f.getName());
                        ff.put("desc", f.getType());
                        ff.put("access", Long.valueOf(f.getAccessFlags()));
                        ff.put("static", Boolean.valueOf((f.getAccessFlags() & ACC_STATIC) != 0));
                        fields.add(ff);
                    }
                    Collections.sort(fields, new Comparator<Map<String, Object>>() {
                        @Override public int compare(Map<String, Object> a, Map<String, Object> b) {
                            return String.valueOf(a.get("name")).compareTo(String.valueOf(b.get("name")));
                        }
                    });
                    cls.put("fields", fields);
                    classes.add(cls);
                }
            }
        } catch (IOException e) {
            throw new PatchException("unable to read APK index: " + e.getMessage(), e);
        }
        Collections.sort(classes, new Comparator<Map<String, Object>>() {
            @Override public int compare(Map<String, Object> a, Map<String, Object> b) {
                return String.valueOf(a.get("name")).compareTo(String.valueOf(b.get("name")));
            }
        });
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("schema", Long.valueOf(1));
        root.put("kind", "android-apk");
        root.put("package", report.packageName);
        root.put("versionName", report.versionName);
        root.put("versionCode", report.versionCode);
        root.put("classes", classes);
        return root;
    }

    static String toJson(File apk) throws PatchException {
        return Json.stringify(build(apk), true);
    }

    static void write(File apk, File output) throws PatchException {
        String json = toJson(apk);
        try {
            if (output.getAbsoluteFile().getParentFile() != null) {
                output.getAbsoluteFile().getParentFile().mkdirs();
            }
            java.nio.file.Files.write(output.toPath(), json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new PatchException("unable to write index " + output + ": " + e.getMessage(), e);
        }
    }

    private static String internalName(String type) {
        if (type != null && type.length() >= 2 && type.charAt(0) == 'L' && type.endsWith(";")) {
            return type.substring(1, type.length() - 1);
        }
        return type;
    }

    private static String descriptor(Method m) {
        StringBuilder sb = new StringBuilder("(");
        for (CharSequence p : m.getParameterTypes()) sb.append(p);
        sb.append(')').append(m.getReturnType());
        return sb.toString();
    }

    private static String returnType(String desc) {
        int close = desc.indexOf(')');
        return desc.substring(close + 1);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream src = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = src.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }
}
