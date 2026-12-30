package sheep.mobile.patcher;

import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.ClassDef;
import org.jf.smali.Smali;
import org.jf.smali.SmaliOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class PairipPatcherTest {
    @TempDir
    Path tmp;

    static void write(Path root, String relative, String content) throws Exception {
        Path file = root.resolve(relative);
        Files.createDirectories(file.getParent());
        Files.write(file, content.getBytes(StandardCharsets.UTF_8));
    }

    static String vmrunnerSmali() {
        return ".class public Lcom/pairip/VMRunner;\n"
                + ".super Ljava/lang/Object;\n\n"
                + ".method static constructor <clinit>()V\n"
                + "    .locals 1\n"
                + "    const-string v0, \"pairipcore\"\n"
                + "    invoke-static {v0}, Ljava/lang/System;->loadLibrary(Ljava/lang/String;)V\n"
                + "    return-void\n"
                + ".end method\n\n"
                + ".method public static native executeVM([B[Ljava/lang/Object;)Ljava/lang/Object;\n"
                + ".end method\n\n"
                + ".method public static invoke(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/Object;\n"
                + "    .locals 1\n"
                + "    new-instance v0, Ljava/lang/Object;\n"
                + "    invoke-direct {v0}, Ljava/lang/Object;-><init>()V\n"
                + "    return-object v0\n"
                + ".end method\n\n"
                + ".method public static setContext(Landroid/content/Context;)V\n"
                + "    .locals 0\n"
                + "    return-void\n"
                + ".end method\n";
    }

    static String signatureCheckSmali() {
        return ".class public Lcom/pairip/SignatureCheck;\n"
                + ".super Ljava/lang/Object;\n\n"
                + ".method public static verifyIntegrity(Landroid/content/Context;)V\n"
                + "    .locals 1\n"
                + "    invoke-virtual {p0}, Landroid/content/Context;->getPackageName()Ljava/lang/String;\n"
                + "    move-result-object v0\n"
                + "    return-void\n"
                + ".end method\n\n"
                + ".method public static verifySignatureMatches(Ljava/lang/String;)Z\n"
                + "    .locals 1\n"
                + "    const/4 v0, 0x0\n"
                + "    return v0\n"
                + ".end method\n";
    }

    static String startupLauncherSmali() {
        return ".class public final Lcom/pairip/StartupLauncher;\n"
                + ".super Ljava/lang/Object;\n\n"
                + ".method public static declared-synchronized launch()V\n"
                + "    .locals 1\n"
                + "    const/4 v0, 0x0\n"
                + "    invoke-static {v0, v0}, Lcom/pairip/VMRunner;->invoke(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/Object;\n"
                + "    return-void\n"
                + ".end method\n";
    }

    static String applicationSmali() {
        return ".class public Lcom/pairip/application/Application;\n"
                + ".super Landroid/app/Application;\n\n"
                + ".method static constructor <clinit>()V\n"
                + "    .locals 0\n"
                + "    invoke-static {}, Lcom/pairip/StartupLauncher;->launch()V\n"
                + "    return-void\n"
                + ".end method\n\n"
                + ".method public constructor <init>()V\n"
                + "    .locals 1\n"
                + "    invoke-direct {p0}, Landroid/app/Application;-><init>()V\n"
                + "    const-string v0, \"vault-value\"\n"
                + "    sput-object v0, Lsample/Holder;->VALUE:Ljava/lang/String;\n"
                + "    return-void\n"
                + ".end method\n\n"
                + ".method protected attachBaseContext(Landroid/content/Context;)V\n"
                + "    .locals 0\n"
                + "    invoke-static {p1}, Lcom/pairip/VMRunner;->setContext(Landroid/content/Context;)V\n"
                + "    invoke-static {p1}, Lcom/pairip/SignatureCheck;->verifyIntegrity(Landroid/content/Context;)V\n"
                + "    invoke-super {p0, p1}, Landroid/app/Application;->attachBaseContext(Landroid/content/Context;)V\n"
                + "    return-void\n"
                + ".end method\n";
    }

    static String holderSmali() {
        return ".class public Lsample/Holder;\n"
                + ".super Ljava/lang/Object;\n\n"
                + ".field public static VALUE:Ljava/lang/String;\n";
    }

    static Path fixture(Path root) throws Exception {
        write(root, "com/pairip/VMRunner.smali", vmrunnerSmali());
        write(root, "com/pairip/SignatureCheck.smali", signatureCheckSmali());
        write(root, "com/pairip/StartupLauncher.smali", startupLauncherSmali());
        write(root, "com/pairip/application/Application.smali", applicationSmali());
        write(root, "sample/Holder.smali", holderSmali());
        return root;
    }

    static byte[] assemble(Path smaliRoot, Path outDex) throws Exception {
        SmaliOptions so = new SmaliOptions();
        so.apiLevel = 26;
        so.outputDexFile = outDex.toString();
        assertTrue(Smali.assemble(so, smaliRoot.toString()));
        return Files.readAllBytes(outDex);
    }

    @Test
    void neutralizesActiveFixtureAndKeepsStringVaultApplication() throws Exception {
        Path root = fixture(tmp.resolve("smali"));
        Map<String, byte[]> before = new LinkedHashMap<String, byte[]>();
        before.put("classes.dex", assemble(root, tmp.resolve("before.dex")));
        PairipPatcher.Inspection active = PairipPatcher.inspect(before);
        assertTrue(active.present);
        assertTrue(active.recognized);
        assertEquals("active", active.state);
        assertEquals(new java.util.HashSet<String>(java.util.Arrays.asList(
                        PairipPatcher.GATE_VERIFY, PairipPatcher.GATE_INVOKE,
                        PairipPatcher.GATE_LAUNCH, PairipPatcher.GATE_VMRUNNER_CLINIT)),
                new java.util.HashSet<String>(active.activeGates), active.activeGates.toString());
        assertTrue(active.hasApplicationShell);
        assertTrue(active.applicationHasStringVault);

        PairipPatcher.Result r = PairipPatcher.patchSmali(Collections.singletonList(root));
        assertTrue(r.foundPairip);
        assertTrue(r.changed);
        assertFalse(r.changedRoots.isEmpty());
        assertTrue(r.missing.isEmpty(), r.missing.toString());
        assertTrue(r.applied.containsAll(java.util.Arrays.asList(
                PairipPatcher.GATE_VERIFY, PairipPatcher.GATE_SIGNATURE_MATCHES, PairipPatcher.GATE_INVOKE,
                PairipPatcher.GATE_LAUNCH, PairipPatcher.GATE_VMRUNNER_CLINIT)), r.applied.toString());
        assertTrue(r.applicationShellKept);
        assertNull(r.applicationClassReplacement);

        String vm = read(root, "com/pairip/VMRunner.smali");
        assertFalse(vm.contains("loadLibrary"), vm);
        assertFalse(vm.contains("new-instance"), vm);
        assertTrue(vm.contains(".method public static native executeVM([B[Ljava/lang/Object;)Ljava/lang/Object;"), vm);
        assertTrue(vm.contains(".method public static invoke(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/Object;"), vm);
        String sig = read(root, "com/pairip/SignatureCheck.smali");
        assertTrue(sig.contains(".method public static verifySignatureMatches(Ljava/lang/String;)Z\n    .locals 1\n\n    const/4 v0, 0x1\n\n    return v0\n.end method"), sig);
        String launcher = read(root, "com/pairip/StartupLauncher.smali");
        assertFalse(launcher.contains("VMRunner;->invoke"), launcher);
        assertTrue(launcher.contains("declared-synchronized launch()V"), launcher);
        // The Application string vault must remain untouched.
        String app = read(root, "com/pairip/application/Application.smali");
        assertTrue(app.contains("sput-object v0, Lsample/Holder;->VALUE:Ljava/lang/String;"), app);

        Map<String, byte[]> after = new LinkedHashMap<String, byte[]>();
        after.put("classes.dex", assemble(root, tmp.resolve("after.dex")));
        PairipPatcher.Inspection neutralized = PairipPatcher.inspect(after);
        assertEquals("neutralized", neutralized.state, neutralized.activeGates.toString());
        assertTrue(neutralized.activeGates.isEmpty());
        assertTrue(neutralized.recognized);
        assertTrue(neutralized.hasApplicationShell);
        assertTrue(neutralized.applicationHasStringVault);
        assertFalse(neutralized.loadsNativeLibrary);

        // A second pass is idempotent (no file changes, all gates still reported applied).
        PairipPatcher.Result again = PairipPatcher.patchSmali(Collections.singletonList(root));
        assertFalse(again.changed);
        assertTrue(again.applied.containsAll(r.applied), again.applied.toString());
    }

    @Test
    void thinApplicationShellIsReplacedByItsSuperclass() throws Exception {
        Path root = tmp.resolve("smali-thin");
        write(root, "com/pairip/application/Application.smali",
                ".class public Lcom/pairip/application/Application;\n"
                        + ".super Lsample/MyApp;\n\n"
                        + ".method public constructor <init>()V\n"
                        + "    .locals 0\n"
                        + "    invoke-direct {p0}, Lsample/MyApp;-><init>()V\n"
                        + "    return-void\n"
                        + ".end method\n");
        PairipPatcher.Result r = PairipPatcher.patchSmali(Collections.singletonList(root));
        assertTrue(r.foundPairip);
        assertTrue(r.applicationShellKept == false);
        assertEquals("sample.MyApp", r.applicationClassReplacement);
        assertFalse(r.changed);
    }

    @Test
    void unknownPairipLayoutIsActiveButNotRecognized() throws Exception {
        Path root = tmp.resolve("smali-unknown");
        write(root, "com/pairip/Other.smali",
                ".class public Lcom/pairip/Other;\n"
                        + ".super Ljava/lang/Object;\n\n"
                        + ".method public static hello()V\n"
                        + "    .locals 0\n"
                        + "    return-void\n"
                        + ".end method\n");
        Map<String, byte[]> dexes = new LinkedHashMap<String, byte[]>();
        dexes.put("classes.dex", assemble(root, tmp.resolve("unknown.dex")));
        PairipPatcher.Inspection i = PairipPatcher.inspect(dexes);
        assertTrue(i.present);
        assertFalse(i.recognized);
        assertEquals("active", i.state);
        PairipPatcher.Result r = PairipPatcher.patchSmali(Collections.singletonList(root));
        assertFalse(r.foundPairip);
    }

    @Test
    void absentWhenNoPairipClasses() throws Exception {
        Map<String, byte[]> dexes = new LinkedHashMap<String, byte[]>();
        Path root = tmp.resolve("smali-plain");
        write(root, "sample/Plain.smali",
                ".class public Lsample/Plain;\n.super Ljava/lang/Object;\n");
        dexes.put("classes.dex", assemble(root, tmp.resolve("plain.dex")));
        PairipPatcher.Inspection i = PairipPatcher.inspect(dexes);
        assertFalse(i.present);
        assertEquals("absent", i.state);
    }

    private static String read(Path root, String relative) throws Exception {
        return new String(Files.readAllBytes(root.resolve(relative)), StandardCharsets.UTF_8);
    }

    @SuppressWarnings("unused")
    private static int classCount(byte[] dex) {
        int n = 0;
        for (ClassDef c : new DexBackedDexFile(Opcodes.forApi(26), dex).getClasses()) {
            n++;
        }
        return n;
    }
}
