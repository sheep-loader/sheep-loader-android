package sheep.mobile.patcher;

import org.jf.smali.Smali;
import org.jf.smali.SmaliOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pxb.android.axml.AxmlWriter;
import pxb.android.axml.NodeVisitor;
import sheep.loader.json.Json;

import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ApkIndexerTest {
    @TempDir
    Path tmp;

    private static byte[] minimalManifest() throws Exception {
        AxmlWriter w = new AxmlWriter();
        NodeVisitor manifest = w.child(null, "manifest");
        manifest.attr(null, "package", -1, NodeVisitor.TYPE_STRING, "aoh3.test");
        manifest.attr(null, "versionName", -1, NodeVisitor.TYPE_STRING, "1.0");
        manifest.end();
        return w.toByteArray();
    }

    @Test
    void exportsCompleteMethodAndFieldIndex() throws Exception {
        Path smaliRoot = tmp.resolve("smali");
        Path smaliFile = smaliRoot.resolve("aoc/demo/Thing.smali");
        Files.createDirectories(smaliFile.getParent());
        Files.write(smaliFile, (".class public Laoc/demo/Thing;\n"
                + ".super Ljava/lang/Object;\n"
                + ".field public static count:I\n"
                + ".field private name:Ljava/lang/String;\n\n"
                + ".method public static add(II)I\n"
                + "    .locals 1\n"
                + "    add-int v0, p0, p1\n"
                + "    return v0\n"
                + ".end method\n\n"
                + ".method public static voidMethod()V\n"
                + "    .locals 0\n"
                + "    return-void\n"
                + ".end method\n\n"
                + ".method private native nope()V\n"
                + ".end method\n").getBytes(StandardCharsets.UTF_8));
        Path dex = tmp.resolve("classes.dex");
        SmaliOptions so = new SmaliOptions();
        so.apiLevel = 26;
        so.outputDexFile = dex.toString();
        assertTrue(Smali.assemble(so, smaliRoot.toString()));

        Path apk = tmp.resolve("index.apk");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(apk.toFile()))) {
            zip.putNextEntry(new ZipEntry("AndroidManifest.xml"));
            zip.write(minimalManifest());
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("classes.dex"));
            zip.write(Files.readAllBytes(dex));
            zip.closeEntry();
        }
        String json = ApkIndexer.toJson(apk.toFile());
        Map<String, Object> root = Json.parseObject(json);
        assertEquals("android-apk", root.get("kind"));
        assertEquals("aoh3.test", root.get("package"));
        List<Object> classes = Json.asArray(root.get("classes"));
        assertNotNull(classes);
        Map<String, Object> thing = null;
        for (Object c : classes) {
            Map<String, Object> co = Json.asObject(c);
            if ("aoc/demo/Thing".equals(co.get("name"))) thing = co;
        }
        assertNotNull(thing, json.substring(0, Math.min(500, json.length())));
        List<Object> methods = Json.asArray(thing.get("methods"));
        boolean add = false, voidMethod = false, nativeMethod = false;
        for (Object item : methods) {
            Map<String, Object> m = Json.asObject(item);
            String name = Json.asString(m.get("name"), "");
            if ("add".equals(name)) {
                add = true;
                assertEquals("(II)I", m.get("desc"));
                assertEquals(Boolean.TRUE, m.get("hookable"));
                assertTrue(Json.asArray(m.get("capabilities")).contains("SKIP_ORIGINAL"));
                assertTrue(Json.asArray(m.get("capabilities")).contains("MODIFY_RETURN"));
            } else if ("voidMethod".equals(name)) {
                voidMethod = true;
                assertEquals(Boolean.TRUE, m.get("hookable"));
                assertFalse(Json.asArray(m.get("capabilities")).contains("MODIFY_RETURN"));
            } else if ("nope".equals(name)) {
                nativeMethod = true;
                assertEquals(Boolean.TRUE, m.get("native"));
                assertEquals(Boolean.FALSE, m.get("hookable"));
            }
        }
        assertTrue(add && voidMethod && nativeMethod);
        List<Object> fields = Json.asArray(thing.get("fields"));
        assertEquals(2, fields.size());
        String diff = IndexDiff.diffJson(
                "{\"classes\":[{\"name\":\"aoc/demo/Thing\",\"methods\":["
                        + "{\"name\":\"add\",\"desc\":\"(II)I\",\"hookable\":true},"
                        + "{\"name\":\"old\",\"desc\":\"()V\",\"hookable\":true}]}]}",
                "{\"classes\":[{\"name\":\"aoc/demo/Thing\",\"methods\":["
                        + "{\"name\":\"add\",\"desc\":\"(II)I\",\"hookable\":false},"
                        + "{\"name\":\"new\",\"desc\":\"()V\",\"hookable\":true}]}]}");
        assertTrue(diff.contains("[ADDED METHOD] aoc/demo/Thing#new()V"), diff);
        assertTrue(diff.contains("[REMOVED METHOD] aoc/demo/Thing#old()V"), diff);
        assertTrue(diff.contains("[CHANGED METHOD] aoc/demo/Thing#add(II)I"), diff);
    }
}
