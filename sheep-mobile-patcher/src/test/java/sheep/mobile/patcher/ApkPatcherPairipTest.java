package sheep.mobile.patcher;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pxb.android.axml.AxmlReader;
import pxb.android.axml.AxmlVisitor;
import pxb.android.axml.AxmlWriter;
import pxb.android.axml.NodeVisitor;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end tests on a synthetic PairIP-protected APK (no game files involved):
 * active PairIP -> neutralized -> signed, both through the normal sheep patch
 * pipeline and through the standalone {@code pairip} command.
 */
class ApkPatcherPairipTest {
    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    private static final String PASS = "test-pass-123";
    private static final String ALIAS = "sheep-test";

    @TempDir
    Path tmp;

    private static byte[] manifest() throws Exception {
        AxmlWriter w = new AxmlWriter();
        NodeVisitor manifest = w.child(null, "manifest");
        manifest.attr(null, "package", -1, NodeVisitor.TYPE_STRING, "age.of.history3.lukasz.jakowski");
        manifest.attr(null, "versionName", -1, NodeVisitor.TYPE_STRING, "1.035");
        manifest.attr(null, "versionCode", -1, NodeVisitor.TYPE_FIRST_INT, Integer.valueOf(9));
        NodeVisitor check = manifest.child(null, "uses-permission");
        check.attr(ANDROID_NS, "name", 0x01010003, NodeVisitor.TYPE_STRING, "com.android.vending.CHECK_LICENSE");
        check.end();
        NodeVisitor app = manifest.child(null, "application");
        app.attr(ANDROID_NS, "name", 0x01010003, NodeVisitor.TYPE_STRING, "com.pairip.application.Application");
        NodeVisitor lic = app.child(null, "activity");
        lic.attr(ANDROID_NS, "name", 0x01010003, NodeVisitor.TYPE_STRING, "com.pairip.licensecheck.LicenseActivity");
        lic.end();
        NodeVisitor prov = app.child(null, "provider");
        prov.attr(ANDROID_NS, "name", 0x01010003, NodeVisitor.TYPE_STRING, "com.pairip.licensecheck.LicenseContentProvider");
        prov.attr(ANDROID_NS, "authorities", 0x01010018, NodeVisitor.TYPE_STRING, "age.of.history3.lukasz.jakowski.pairip");
        prov.end();
        NodeVisitor launcher = app.child(null, "activity");
        launcher.attr(ANDROID_NS, "name", 0x01010003, NodeVisitor.TYPE_STRING, "aoc.kingdoms.lukasz.jakowski.AndroidLauncher");
        launcher.attr(ANDROID_NS, "exported", 0x01010010, NodeVisitor.TYPE_INT_BOOLEAN, Boolean.TRUE);
        launcher.end();
        app.end();
        manifest.end();
        return w.toByteArray();
    }

    private static void put(ZipOutputStream zip, String name, byte[] data) throws Exception {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(data);
        zip.closeEntry();
    }

    private File buildApk(String name) throws Exception {
        Path smali = tmp.resolve("smali-" + name);
        PairipPatcherTest.fixture(smali);
        PairipPatcherTest.write(smali, "aoc/kingdoms/lukasz/jakowski/AA_Game.smali",
                ".class public Laoc/kingdoms/lukasz/jakowski/AA_Game;\n"
                        + ".super Ljava/lang/Object;\n\n"
                        + ".method public constructor <init>()V\n"
                        + "    .locals 0\n"
                        + "    invoke-direct {p0}, Ljava/lang/Object;-><init>()V\n"
                        + "    return-void\n"
                        + ".end method\n\n"
                        + ".method public create()V\n"
                        + "    .locals 0\n"
                        + "    return-void\n"
                        + ".end method\n");
        PairipPatcherTest.write(smali, "aoc/kingdoms/lukasz/jakowski/FileManager.smali",
                ".class public Laoc/kingdoms/lukasz/jakowski/FileManager;\n"
                        + ".super Ljava/lang/Object;\n\n"
                        + ".method public static loadFile(Ljava/lang/String;)Lcom/badlogic/gdx/files/FileHandle;\n"
                        + "    .locals 1\n"
                        + "    const/4 v0, 0x0\n"
                        + "    return-object v0\n"
                        + ".end method\n");
        Path dex = tmp.resolve(name + ".dex");
        byte[] dexBytes = PairipPatcherTest.assemble(smali, dex);
        Path apk = tmp.resolve(name + ".apk");
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(apk.toFile()))) {
            put(zip, "AndroidManifest.xml", manifest());
            put(zip, "classes.dex", dexBytes);
            put(zip, "lib/arm64-v8a/libpairipcore.so", new byte[]{0x7f, 'E', 'L', 'F'});
            put(zip, "assets/N0EcYmtq01KnfxRt", new byte[]{0, 'I', 'A', 'P', 2});
        }
        return apk.toFile();
    }

    private File generateKeystore() throws Exception {
        File ks = tmp.resolve("test-keystore.p12").toFile();
        KeystoreManager.generate(ks, PASS, ALIAS);
        return ks;
    }

    private static byte[] syntheticRuntimeDex(Path workDir) throws Exception {
        Files.createDirectories(workDir);
        Path smali = workDir.resolve("smali-runtime");
        PairipPatcherTest.write(smali, "sheep/mobile/SyntheticRuntime.smali",
                ".class public Lsheep/mobile/SyntheticRuntime;\n"
                        + ".super Ljava/lang/Object;\n");
        return PairipPatcherTest.assemble(smali, workDir.resolve("runtime-synthetic.dex"));
    }

    private static boolean hasEntry(File apk, String name) throws Exception {
        try (ZipFile zip = new ZipFile(apk)) {
            return zip.getEntry(name) != null;
        }
    }

    private static byte[] readEntry(File apk, String name) throws Exception {
        try (ZipFile zip = new ZipFile(apk)) {
            ZipEntry e = zip.getEntry(name);
            assertNotNull(e, "missing zip entry " + name);
            try (InputStream in = zip.getInputStream(e)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
                return out.toByteArray();
            }
        }
    }

    private static final class ManifestSummary {
        final List<String> permissions = new ArrayList<String>();
        final List<String> components = new ArrayList<String>();
        String applicationName;
        boolean legacy;
    }

    private static ManifestSummary summarizeManifest(byte[] axml) throws Exception {
        final ManifestSummary out = new ManifestSummary();
        new AxmlReader(axml).accept(new AxmlVisitor() {
            @Override public NodeVisitor child(String ns, String name) {
                return new NodeVisitor() {
                    @Override public NodeVisitor child(String ns2, String name2) {
                        if ("uses-permission".equals(name2)) {
                            return new NodeVisitor() {
                                @Override public void attr(String ns3, String n3, int res, int type, Object value) {
                                    if ("name".equals(n3)) {
                                        out.permissions.add(String.valueOf(value));
                                    }
                                }
                                @Override public NodeVisitor child(String a, String b) { return this; }
                            };
                        }
                        if ("application".equals(name2)) {
                            return new NodeVisitor() {
                                @Override public void attr(String ns3, String n3, int res, int type, Object value) {
                                    if ("name".equals(n3)) {
                                        out.applicationName = String.valueOf(value);
                                    } else if ("requestLegacyExternalStorage".equals(n3)) {
                                        out.legacy = Boolean.TRUE.equals(value);
                                    }
                                }
                                @Override public NodeVisitor child(String a, String b) {
                                    return new NodeVisitor() {
                                        @Override public void attr(String ns4, String n4, int res, int type, Object value) {
                                            if ("name".equals(n4)) {
                                                out.components.add(b + ":" + value);
                                            }
                                        }
                                        @Override public NodeVisitor child(String c, String d) { return new NodeVisitor() {}; }
                                    };
                                }
                            };
                        }
                        return new NodeVisitor() {};
                    }
                };
            }
        });
        return out;
    }

    @Test
    void patchNeutralizesActivePairipAndRequiresLegitimateCopyAcknowledgement() throws Exception {
        File apk = buildApk("official");
        PatchReport info = ApkPatcher.inspect(apk);
        assertTrue(info.compatible(), info.toText());
        assertEquals("active", info.pairip);
        assertTrue(info.pairipRecognized);
        assertEquals(4, info.pairipActiveGates.size(), info.pairipActiveGates.toString());
        assertTrue(info.missingRequired.isEmpty(), info.missingRequired.toString());
        assertTrue(info.hooksFound.contains("core.create"), info.hooksFound.toString());
        assertTrue(info.hooksFound.contains("core.files"), info.hooksFound.toString());
        assertTrue(info.notes.toString().contains("--i-own-the-game"), info.notes.toString());

        File ks = generateKeystore();

        // Without the acknowledgement patch() must refuse and print the disclaimer.
        File refusedOut = tmp.resolve("refused.apk").toFile();
        PatchOptions refused = new PatchOptions();
        refused.output = refusedOut;
        refused.keystore = ks;
        refused.storePass = PASS;
        refused.keyAlias = ALIAS;
        PatchException ex = assertThrows(PatchException.class, () -> ApkPatcher.patch(apk, refused));
        assertTrue(ex.getMessage().contains("DISCLAIMER"), ex.getMessage());
        assertTrue(ex.getMessage().contains("--i-own-the-game"), ex.getMessage());
        assertFalse(refusedOut.exists());
        assertFalse(ApkPatcher.inspect(apk).alreadyPatched, "the input APK must never be modified");

        // With the acknowledgement, PairIP is neutralized and the runtime is injected.
        File out = tmp.resolve("official-sheep.apk").toFile();
        PatchOptions opts = new PatchOptions();
        opts.output = out;
        opts.keystore = ks;
        opts.storePass = PASS;
        opts.keyAlias = ALIAS;
        opts.ownLegitCopy = true;
        PatchReport r = ApkPatcher.patch(apk, opts, syntheticRuntimeDex(tmp.resolve("runtime-main")));
        assertTrue(r.patched, r.toText());
        assertEquals("neutralized", r.pairip, r.toText());
        assertTrue(r.pairipActiveGates.isEmpty());
        assertTrue(r.notes.toString().contains("PairIP neutralized"), r.toText());
        assertTrue(r.hooksFound.contains("core.create"), r.hooksFound.toString());
        assertTrue(r.hooksFound.contains("core.files"), r.hooksFound.toString());
        assertFalse(r.runtimeDexName.isEmpty());
        assertFalse(r.certificateSha256.isEmpty());
        assertTrue(out.isFile());

        assertTrue(hasEntry(out, ApkPatcher.MARKER_ENTRY));
        assertTrue(hasEntry(out, r.runtimeDexName));
        ManifestSummary ms = summarizeManifest(readEntry(out, "AndroidManifest.xml"));
        assertFalse(ms.permissions.contains("com.android.vending.CHECK_LICENSE"), ms.permissions.toString());
        assertFalse(ms.components.toString().contains("com.pairip."), ms.components.toString());
        assertTrue(ms.components.contains("activity:aoc.kingdoms.lukasz.jakowski.AndroidLauncher"), ms.components.toString());
        // AoH3's Application shell carries the string vault and therefore must stay in the manifest.
        assertEquals("com.pairip.application.Application", ms.applicationName);
        assertTrue(ms.permissions.contains("android.permission.MANAGE_EXTERNAL_STORAGE"), ms.permissions.toString());
        assertTrue(ms.legacy);

        PatchReport after = ApkPatcher.inspect(out);
        assertTrue(after.alreadyPatched, after.toText());
        assertEquals("neutralized", after.pairip, after.toText());
        assertTrue(after.pairipActiveGates.isEmpty());
        assertFalse(after.compatible(), "an already patched APK must not be patchable again");
    }

    @Test
    void pairipCommandNeutralizesOnlyAndRefusesWithoutAcknowledgement() throws Exception {
        File apk = buildApk("official2");
        File ks = generateKeystore();
        File out = tmp.resolve("pairip-output.apk").toFile();

        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        int refused = MobilePatcherMain.run(new String[]{"pairip", apk.getPath(), "-o", out.getPath(),
                        "--ks", ks.getPath(), "--ks-pass", PASS, "--key-alias", ALIAS},
                new PrintStream(outBuf, true, "UTF-8"), new PrintStream(errBuf, true, "UTF-8"));
        assertEquals(2, refused);
        String errText = new String(errBuf.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(errText.contains("--i-own-the-game"), errText);
        assertTrue(new String(outBuf.toByteArray(), StandardCharsets.UTF_8).contains("DISCLAIMER"));
        assertFalse(out.exists());

        outBuf.reset();
        errBuf.reset();
        int code = MobilePatcherMain.run(new String[]{"pairip", apk.getPath(), "-o", out.getPath(),
                        "--ks", ks.getPath(), "--ks-pass", PASS, "--key-alias", ALIAS, "--i-own-the-game"},
                new PrintStream(outBuf, true, "UTF-8"), new PrintStream(errBuf, true, "UTF-8"));
        assertEquals(0, code, new String(errBuf.toByteArray(), StandardCharsets.UTF_8));
        assertTrue(out.isFile());
        assertTrue(new String(outBuf.toByteArray(), StandardCharsets.UTF_8).contains("PairIP neutralized"));

        // No sheep runtime / marker in pairip-only output; PairIP gates are gone.
        assertFalse(hasEntry(out, ApkPatcher.MARKER_ENTRY));
        assertFalse(hasEntry(out, "classes2.dex"));
        ManifestSummary ms = summarizeManifest(readEntry(out, "AndroidManifest.xml"));
        assertFalse(ms.permissions.contains("com.android.vending.CHECK_LICENSE"), ms.permissions.toString());
        assertFalse(ms.permissions.contains("android.permission.MANAGE_EXTERNAL_STORAGE"), ms.permissions.toString());
        assertFalse(ms.components.toString().contains("com.pairip."), ms.components.toString());
        assertEquals("com.pairip.application.Application", ms.applicationName);
        assertFalse(ms.legacy);

        PatchReport pairipInfo = ApkPatcher.inspect(out);
        assertEquals("neutralized", pairipInfo.pairip, pairipInfo.toText());
        assertTrue(pairipInfo.pairipActiveGates.isEmpty());
        assertFalse(pairipInfo.alreadyPatched);
        assertTrue(pairipInfo.compatible(), pairipInfo.toText());

        // The pairip-only output can still go through the normal sheep patch pipeline.
        File sheepOut = tmp.resolve("sheep-from-pairip.apk").toFile();
        PatchOptions opts = new PatchOptions();
        opts.output = sheepOut;
        opts.keystore = ks;
        opts.storePass = PASS;
        opts.keyAlias = ALIAS;
        opts.ownLegitCopy = true;
        PatchReport r = ApkPatcher.patch(out, opts, syntheticRuntimeDex(tmp.resolve("runtime-pairip")));
        assertTrue(r.patched, r.toText());
        assertEquals("neutralized", r.pairip, r.toText());
        assertTrue(r.hooksFound.contains("core.create"), r.hooksFound.toString());
        assertTrue(r.hooksFound.contains("core.files"), r.hooksFound.toString());
        assertTrue(hasEntry(sheepOut, ApkPatcher.MARKER_ENTRY));
    }

    @Test
    void pairipCommandRefusesApkWithoutPairip() throws Exception {
        // Minimal APK with no com.pairip classes at all.
        Path smali = tmp.resolve("smali-nopairip");
        PairipPatcherTest.write(smali, "sample/Plain.smali",
                ".class public Lsample/Plain;\n.super Ljava/lang/Object;\n");
        Path dex = tmp.resolve("plain.dex");
        PairipPatcherTest.assemble(smali, dex);
        File apk = tmp.resolve("plain.apk").toFile();
        try (ZipOutputStream zip = new ZipOutputStream(new FileOutputStream(apk))) {
            put(zip, "AndroidManifest.xml", manifest());
            put(zip, "classes.dex", Files.readAllBytes(dex));
        }
        PatchReport info = ApkPatcher.inspect(apk);
        assertEquals("absent", info.pairip, info.toText());
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        int code = MobilePatcherMain.run(new String[]{"pairip", apk.getPath(), "--i-own-the-game", "-o",
                        tmp.resolve("never.apk").toString()},
                new PrintStream(outBuf, true, "UTF-8"), new PrintStream(errBuf, true, "UTF-8"));
        assertEquals(1, code);
        assertTrue(new String(errBuf.toByteArray(), StandardCharsets.UTF_8).contains("PairIP was not found"),
                new String(errBuf.toByteArray(), StandardCharsets.UTF_8));
    }
}
