package sheep.mobile.patcher;

import org.jf.baksmali.Baksmali;
import org.jf.baksmali.BaksmaliOptions;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.ClassDef;
import org.jf.dexlib2.iface.Method;
import org.jf.smali.Smali;
import org.jf.smali.SmaliOptions;
import pxb.android.axml.AxmlReader;
import pxb.android.axml.AxmlVisitor;
import pxb.android.axml.NodeVisitor;
import sheep.loader.adapter.Adapter;
import sheep.loader.hook.SettlementHookCatalog;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Offline patcher for a user-supplied Age of History 3 APK. Never contains or
 * redistributes game files: it reads the input APK, adds the sheep runtime DEX
 * and hook wrappers, adjusts storage permissions, and signs with the tool key.
 */
public final class ApkPatcher {
    public static final String MARKER_ENTRY = "META-INF/sheep-mobile.json";
    public static final String MOD_DIR_ASSET = "sheep-mobile-dir.txt";
    public static final String DEFAULT_MOD_DIR = "/storage/emulated/0/sheep-mod";
    private static final Pattern DEX_NAME = Pattern.compile("classes(\\d*)\\.dex");
    private static final int FLAG_STATIC = 0x8;
    private static final int FLAG_NATIVE = 0x100;
    private static final int FLAG_ABSTRACT = 0x400;

    private ApkPatcher() {
    }

    private static void stage(String name, long since, long start) {
        if (System.getenv("SHEEP_PATCH_VERBOSE") != null) {
            System.err.println("[patch] " + name + ": +" + (System.currentTimeMillis() - since) + " ms (total " + (System.currentTimeMillis() - start) + " ms)");
        }
    }

    // ------------------------------------------------------------------
    // Inspect
    // ------------------------------------------------------------------

    public static PatchReport inspect(File apk) throws PatchException {
        PatchReport report = new PatchReport();
        report.inputPath = apk.getPath();
        if (!apk.isFile()) {
            throw new PatchException("input APK not found: " + apk);
        }
        try (ZipFile zip = new ZipFile(apk)) {
            report.alreadyPatched = zip.getEntry(MARKER_ENTRY) != null;
            ZipEntry manifest = zip.getEntry("AndroidManifest.xml");
            if (manifest == null) {
                throw new PatchException("not an APK: AndroidManifest.xml is missing");
            }
            Map<String, String> manifestInfo = readManifestInfo(readAll(zip.getInputStream(manifest)));
            report.packageName = manifestInfo.containsKey("package") ? manifestInfo.get("package") : "";
            report.versionName = manifestInfo.containsKey("versionName") ? manifestInfo.get("versionName") : "";
            report.versionCode = manifestInfo.containsKey("versionCode") ? manifestInfo.get("versionCode") : "";

            Map<String, byte[]> dexes = readDexEntries(zip);
            report.dexCount = dexes.size();
            if (dexes.isEmpty()) {
                throw new PatchException("APK has no classes.dex");
            }
            Map<String, Map<String, Integer>> methods = new HashMap<String, Map<String, Integer>>();
            int classCount = 0;
            for (Map.Entry<String, byte[]> d : dexes.entrySet()) {
                DexBackedDexFile dex = new DexBackedDexFile(Opcodes.forApi(26), d.getValue());
                for (ClassDef c : dex.getClasses()) {
                    classCount++;
                    String owner = internalName(c.getType());
                    Map<String, Integer> ms = methods.get(owner);
                    if (ms == null) {
                        ms = new HashMap<String, Integer>();
                        methods.put(owner, ms);
                    }
                    for (Method m : c.getMethods()) {
                        ms.put(m.getName() + descriptor(m), m.getAccessFlags());
                    }
                }
            }
            report.classCount = classCount;
            PairipPatcher.Inspection pi = PairipPatcher.inspect(dexes);
            report.pairip = pi.state;
            report.pairipRecognized = pi.recognized;
            report.pairipActiveGates.addAll(pi.activeGates);
            for (MobileHookSpec spec : MobileHookSpec.ALL) {
                Map<String, Integer> ms = methods.get(spec.owner);
                Integer flags = ms == null ? null : ms.get(spec.method + spec.desc);
                if (flags == null) {
                    String entry = spec.id + " (" + spec.key() + ")";
                    if (spec.required) {
                        report.missingRequired.add(entry);
                    } else {
                        report.missingOptional.add(entry);
                    }
                } else if ((flags & (FLAG_NATIVE | FLAG_ABSTRACT)) != 0) {
                    String entry = spec.id + " (" + spec.key() + "): abstract/native method";
                    if (spec.required) {
                        report.missingRequired.add(entry);
                    } else {
                        report.missingOptional.add(entry);
                    }
                } else {
                    report.hooksFound.add(spec.id);
                }
            }
            if (report.alreadyPatched) {
                report.notes.add("APK already contains " + MARKER_ENTRY + "; refusing to patch twice");
            }
            if (pi.active()) {
                if (pi.recognized) {
                    report.notes.add("PairIP protection detected (live gates: " + pi.activeGates + "); patch will neutralize it. "
                            + "Only patch a legitimate copy you own (--i-own-the-game).");
                } else {
                    report.notes.add("PairIP classes are present but this layout is not recognized; patch will refuse unless the known gates can be neutralized.");
                }
            }
            return report;
        } catch (IOException e) {
            throw new PatchException("unable to read APK " + apk + ": " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------
    // Patch
    // ------------------------------------------------------------------

    public static PatchReport patch(File input, PatchOptions opts) throws PatchException {
        return patch(input, opts, null);
    }

    /** Package-private test seam: use the supplied runtime DEX instead of the embedded resource. */
    static PatchReport patch(File input, PatchOptions opts, byte[] runtimeDexOverride) throws PatchException {
        long start = System.currentTimeMillis();
        if (opts == null) {
            opts = new PatchOptions();
        }
        PatchReport report = inspect(input);
        final boolean pairipOnly = opts.pairipOnly;
        final boolean pairipPresent = !"absent".equals(report.pairip);
        if (!pairipOnly && report.alreadyPatched) {
            throw new PatchException("APK already patched (found " + MARKER_ENTRY + ")");
        }
        if (pairipOnly && !pairipPresent) {
            throw new PatchException("PairIP was not found in this APK; nothing to disable.");
        }
        if (pairipPresent && !opts.ownLegitCopy) {
            throw new PatchException(PairipPatcher.DISCLAIMER + "\n"
                    + "PairIP protection is present in this APK. Refusing to patch/re-sign it without --i-own-the-game "
                    + "(you must own a legitimate copy of Age of History 3).");
        }
        if (!pairipOnly && !report.missingRequired.isEmpty()) {
            throw new PatchException("required hook targets are missing: " + report.missingRequired);
        }
        if (opts.dryRun) {
            if (pairipPresent) {
                report.notes.add("dry-run: PairIP would be neutralized (legitimate copy acknowledged via --i-own-the-game)");
            }
            report.notes.add("dry-run: no output written");
            report.elapsedMs = System.currentTimeMillis() - start;
            return report;
        }
        File output = opts.output != null ? opts.output
                : new File(input.getParentFile(), stripApk(input.getName()) + (pairipOnly ? "-pairip.apk" : "-sheep.apk"));
        try {
            if (input.getCanonicalFile().equals(output.getCanonicalFile())) {
                throw new PatchException("output must differ from the input APK; the original is never modified");
            }
        } catch (IOException e) {
            throw new PatchException("unable to resolve output path: " + e.getMessage(), e);
        }
        report.outputPath = output.getPath();

        Path tmp = null;
        File unsigned = null;
        try {
            tmp = Files.createTempDirectory("sheep-mobile-patch-");
            byte[] runtimeDex = null;
            if (!pairipOnly) {
                runtimeDex = runtimeDexOverride != null ? runtimeDexOverride : readResource("/sheep/mobile/runtime.dex");
                if (runtimeDex == null || runtimeDex.length < 100) {
                    throw new PatchException("embedded runtime dex is missing from the patcher build (run scripts/build-mobile-runtime.sh)");
                }
            }
            Map<String, byte[]> replacements = new LinkedHashMap<String, byte[]>();
            Map<String, byte[]> additions = new LinkedHashMap<String, byte[]>();

            LinkedHashMap<String, byte[]> dexes = new LinkedHashMap<String, byte[]>();
            byte[] manifestBytes;
            boolean marker = false;
            try (ZipFile zip = new ZipFile(input)) {
                marker = zip.getEntry(MARKER_ENTRY) != null;
                manifestBytes = readAll(zip.getInputStream(zip.getEntry("AndroidManifest.xml")));
                Enumeration<? extends ZipEntry> en = zip.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    if (e.isDirectory()) {
                        continue;
                    }
                    if (DEX_NAME.matcher(e.getName()).matches()) {
                        dexes.put(e.getName(), readAll(zip.getInputStream(e)));
                    }
                }
            }
            if (!pairipOnly && marker) {
                throw new PatchException("APK already patched");
            }
            if (dexes.isEmpty()) {
                throw new PatchException("APK has no classes.dex");
            }
            long tStage = System.currentTimeMillis();
            stage("read input", start, start);
            // 1. baksmali all dex files
            List<String> dexNames = new ArrayList<String>(dexes.keySet());
            dexNames.sort(new Comparator<String>() {
                @Override public int compare(String a, String b) {
                    return Integer.compare(dexIndex(a), dexIndex(b));
                }
            });
            List<Path> smaliRoots = new ArrayList<Path>();
            Map<Path, String> rootToDex = new HashMap<Path, String>();
            for (int i = 0; i < dexNames.size(); i++) {
                String name = dexNames.get(i);
                byte[] bytes = dexes.get(name);
                Path dexFile = tmp.resolve("dex-" + (i + 1) + ".dex");
                Files.write(dexFile, bytes);
                Path root = tmp.resolve("smali-" + (i + 1));
                Files.createDirectories(root);
                DexBackedDexFile df = new DexBackedDexFile(Opcodes.forApi(26), bytes);
                BaksmaliOptions bo = new BaksmaliOptions();
                bo.apiLevel = 26;
                bo.debugInfo = true;
                bo.localsDirective = true;
                bo.parameterRegisters = true;
                if (!Baksmali.disassembleDexFile(df, root.toFile(), 1, bo)) {
                    throw new PatchException("baksmali failed on " + name);
                }
                smaliRoots.add(root);
                rootToDex.put(root, name);
            }

            stage("baksmali", tStage, start); tStage = System.currentTimeMillis();
            // 2. neutralize PairIP (integrity/licence/native-VM gates only; string vault untouched)
            PairipPatcher.Result pr = PairipPatcher.patchSmali(smaliRoots);
            report.notes.addAll(pr.notes);
            if (!pr.missing.isEmpty()) {
                report.notes.add("PairIP targets not present (skipped): " + pr.missing);
            }
            if (pairipPresent) {
                verifyPairipNeutralized(report, pr);
            }
            // 3. inject sheep wrappers (skipped in pairip-only mode)
            SmaliPatcher.Result sr = new SmaliPatcher.Result();
            GenericSmaliPatcher.Result gr = new GenericSmaliPatcher.Result();
            if (!pairipOnly) {
                sr = new SmaliPatcher().patch(smaliRoots);
                report.notes.addAll(sr.notes);
                if (!sr.missingRequired.isEmpty()) {
                    throw new PatchException("required hook targets are missing: " + sr.missingRequired);
                }
                List<GenericHookSpec> genericSpecs = new ArrayList<GenericHookSpec>(GenericHookSpec.collect(opts));
                Set<String> genericKeys = new HashSet<String>();
                for (GenericHookSpec g : genericSpecs) genericKeys.add(g.key);
                for (String selector : SettlementHookCatalog.selectors()) {
                    try {
                        GenericHookSpec g = GenericHookSpec.parseOptionalSelector(selector);
                        if (genericKeys.add(g.key)) genericSpecs.add(g);
                    } catch (IllegalArgumentException ignored) {
                    }
                }
                gr = new GenericSmaliPatcher(genericSpecs).patch(smaliRoots);
                report.notes.addAll(gr.notes);
                if (!gr.missingRequired.isEmpty()) {
                    throw new PatchException("requested generic hook targets are missing: " + gr.missingRequired);
                }
                for (GenericHookSpec g : gr.applied) {
                    report.notes.add("generic hook wrapped: " + g.signature());
                }
                sr.changedRoots.addAll(gr.changedRoots);
            }
            sr.changedRoots.addAll(pr.changedRoots);

            stage("pairip+wrapper", tStage, start); tStage = System.currentTimeMillis();
            // 3. reassemble modified dex files
            for (Map.Entry<Path, String> e : rootToDex.entrySet()) {
                Path root = e.getKey();
                if (!sr.changedRoots.contains(root)) {
                    continue;
                }
                Path outDex = tmp.resolve("out-" + e.getValue());
                SmaliOptions so = new SmaliOptions();
                so.apiLevel = 26;
                so.outputDexFile = outDex.toString();
                so.jobs = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors()));
                if (!Smali.assemble(so, root.toString()) || !Files.isRegularFile(outDex)) {
                    throw new PatchException("smali failed while assembling " + e.getValue());
                }
                replacements.put(e.getValue(), Files.readAllBytes(outDex));
            }

            stage("smali", tStage, start); tStage = System.currentTimeMillis();
            // 4. manifest: PairIP cleanup always; mod permissions/legacy flag only in normal mode
            ManifestPatcher.Result mr = ManifestPatcher.patch(manifestBytes,
                    pairipOnly ? null : opts.extraPermissions,
                    pr.applicationClassReplacement,
                    !pairipOnly);
            replacements.put("AndroidManifest.xml", mr.bytes);
            report.addedPermissions.addAll(mr.addedPermissions);
            for (String removed : mr.removedPairip) {
                report.notes.add("PairIP manifest cleanup: removed " + removed);
            }

            // 5. runtime dex + marker (+ optional mod dir override asset), normal mode only
            if (!pairipOnly) {
                int maxDex = 0;
                for (String n : dexNames) {
                    maxDex = Math.max(maxDex, dexIndex(n));
                }
                String runtimeName = "classes" + (maxDex + 1) + ".dex";
                additions.put(runtimeName, runtimeDex);
                report.runtimeDexName = runtimeName;
                String modDir = opts.modDir == null || opts.modDir.trim().isEmpty() ? DEFAULT_MOD_DIR : opts.modDir.trim();
                if (!modDir.startsWith("/")) {
                    throw new PatchException("--mod-dir must be an absolute Android path (for example " + DEFAULT_MOD_DIR + ")");
                }
                if (!DEFAULT_MOD_DIR.equals(modDir)) {
                    additions.put("assets/" + MOD_DIR_ASSET, (modDir + "\n").getBytes(StandardCharsets.UTF_8));
                }
                String markerJson = "{\n"
                        + "  \"tool\": \"sheep-mobile-patcher\",\n"
                        + "  \"version\": \"" + Adapter.LOADER_VERSION + "\",\n"
                        + "  \"adapter\": \"" + SheepMobileConst.ADAPTER_ID + "\",\n"
                        + "  \"runtimeDex\": \"" + runtimeName + "\",\n"
                        + "  \"modDir\": \"" + modDir + "\",\n"
                        + "  \"pairipNeutralized\": " + pairipPresent + ",\n"
                        + "  \"hooks\": " + (sr.applied.size() + gr.applied.size()) + "\n"
                        + "}\n";
                additions.put(MARKER_ENTRY, markerJson.getBytes(StandardCharsets.UTF_8));
            }

            // 6. repack unsigned + sign
            stage("manifest+marker", tStage, start); tStage = System.currentTimeMillis();
            unsigned = new File(tmp.toFile(), "unsigned.apk");
            ApkRepacker.repack(input, unsigned, replacements, additions);
            stage("repack", tStage, start); tStage = System.currentTimeMillis();

            KeystoreManager.SigningKey key;
            if (opts.keystore != null) {
                if (opts.storePass == null) {
                    throw new PatchException("--ks requires --ks-pass");
                }
                key = KeystoreManager.load(opts.keystore, opts.storePass, opts.keyAlias);
            } else {
                key = KeystoreManager.loadOrCreateDefault();
            }
            report.keystorePath = key.keystoreFile.getPath();
            File parent = output.getAbsoluteFile().getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new PatchException("unable to create output directory " + parent);
            }
            if (output.exists() && !output.delete()) {
                throw new PatchException("unable to overwrite existing output " + output);
            }
            ApkSignerHelper.sign(unsigned, output, key);
            stage("sign", tStage, start);
            report.certificateSha256 = ApkSignerHelper.certificateSha256(key);
            report.outputSize = output.length();
            report.patched = true;
            if (pairipPresent) {
                report.pairip = "neutralized";
                report.pairipActiveGates.clear();
                report.notes.add("PairIP neutralized: native VM/signature/licence gates disabled and manifest gates removed "
                        + "before re-signing (legitimate copy acknowledged via --i-own-the-game).");
            }
            if (!pairipOnly) {
                report.hooksFound.clear();
                for (MobileHookSpec spec : sr.applied) {
                    report.hooksFound.add(spec.id);
                }
                report.missingOptional.clear();
                for (String m : sr.missingOptional) {
                    report.missingOptional.add(m);
                }
            }
            report.elapsedMs = System.currentTimeMillis() - start;
            return report;
        } catch (PatchException e) {
            deleteQuietly(output);
            throw e;
        } catch (Throwable t) {
            deleteQuietly(output);
            throw new PatchException("patch failed: " + t.getClass().getSimpleName() + ": " + t.getMessage(), t);
        } finally {
            if (tmp != null) {
                deleteTree(tmp);
            }
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    static int dexIndex(String name) {
        if ("classes.dex".equals(name)) {
            return 1;
        }
        try {
            String mid = name.substring("classes".length(), name.length() - ".dex".length());
            return mid.isEmpty() ? 1 : Integer.parseInt(mid);
        } catch (RuntimeException e) {
            return 0;
        }
    }

    private static String stripApk(String name) {
        return name.toLowerCase().endsWith(".apk") ? name.substring(0, name.length() - 4) : name;
    }

    private static LinkedHashMap<String, byte[]> readDexEntries(ZipFile zip) throws IOException {
        LinkedHashMap<String, byte[]> out = new LinkedHashMap<String, byte[]>();
        Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            if (!e.isDirectory() && DEX_NAME.matcher(e.getName()).matches()) {
                out.put(e.getName(), readAll(zip.getInputStream(e)));
            }
        }
        return out;
    }

    private static Map<String, String> readManifestInfo(byte[] axml) throws IOException {
        final Map<String, String> out = new HashMap<String, String>();
        new AxmlReader(axml).accept(new AxmlVisitor() {
            @Override public NodeVisitor child(String ns, String name) {
                if (!"manifest".equals(name)) {
                    return new NodeVisitor() {};
                }
                return new NodeVisitor() {
                    @Override public void attr(String ns2, String n2, int res, int type, Object value) {
                        if ("package".equals(n2) || "versionName".equals(n2) || "versionCode".equals(n2)) {
                            out.put(n2, value == null ? "" : String.valueOf(value));
                        }
                    }
                    @Override public NodeVisitor child(String ns2, String name2) {
                        return new NodeVisitor() {};
                    }
                };
            }
        });
        return out;
    }

    /**
     * Ensures the PairIP layout was recognized and that every live gate found by
     * {@link #inspect} was actually neutralized in smali before we re-sign.
     */
    private static void verifyPairipNeutralized(PatchReport report, PairipPatcher.Result pr) throws PatchException {
        if (!report.pairipRecognized) {
            throw new PatchException("PairIP classes were found but this PairIP layout is not recognized "
                    + "(expected SignatureCheck/VMRunner gates); refusing to produce an APK that may still fail verification.");
        }
        List<String> unpatched = new ArrayList<String>();
        for (String gate : report.pairipActiveGates) {
            if (!pr.applied.contains(gate)) {
                unpatched.add(gate);
            }
        }
        if (!unpatched.isEmpty()) {
            throw new PatchException("unable to neutralize this PairIP layout; unpatched gate(s): " + unpatched
                    + " (missing targets: " + pr.missing + ")");
        }
    }

    private static String internalName(String type) {
        if (type.length() >= 2 && type.charAt(0) == 'L' && type.endsWith(";")) {
            return type.substring(1, type.length() - 1);
        }
        return type;
    }

    private static String descriptor(Method m) {
        StringBuilder sb = new StringBuilder("(");
        for (CharSequence p : m.getParameterTypes()) {
            sb.append(p);
        }
        sb.append(')').append(m.getReturnType());
        return sb.toString();
    }

    private static byte[] readResource(String name) throws IOException {
        try (InputStream in = ApkPatcher.class.getResourceAsStream(name)) {
            if (in == null) {
                return null;
            }
            return readAll(in);
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream src = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[65536];
            int n;
            while ((n = src.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static void deleteQuietly(File f) {
        if (f != null && f.exists()) {
            f.delete();
        }
    }

    private static void deleteTree(Path root) {
        try {
            Files.walk(root).sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}
