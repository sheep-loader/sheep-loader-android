package sheep.mobile;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.api.SheepApi;
import sheep.loader.adapter.Adapter;
import sheep.loader.api.GameHooks;
import sheep.loader.log.SheepLog;
import sheep.loader.mod.ModConfig;
import sheep.loader.mod.ModResolution;
import sheep.loader.mod.ModResolver;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class MobileRuntimeTest {
    @TempDir
    Path tmp;

    static final class FakePlatform implements MobilePlatform {
        final File modDir;
        boolean permission;
        final List<String> logcat = new ArrayList<String>();
        final List<String> toasts = new ArrayList<String>();
        final List<String> manifestPermissions = new ArrayList<String>();
        final List<String> grantedPermissions = new ArrayList<String>();
        final List<String> requestedPermissions = new ArrayList<String>();
        boolean permissionRequested;

        FakePlatform(File modDir, boolean permission) {
            this.modDir = modDir;
            this.permission = permission;
        }

        @Override public File modDir() { return modDir; }
        @Override public boolean hasStoragePermission(Object activity) { return permission; }
        @Override public void requestStoragePermission(Object activity) { permissionRequested = true; }
        @Override public void toast(Object activity, String message) { toasts.add(message); }
        @Override public void logcat(String level, String message) { logcat.add(level + ": " + message); }
        @Override public boolean hasPermission(Object activity, String permission) {
            return grantedPermissions.contains(permission);
        }
        @Override public boolean isPermissionDeclared(Object activity, String permission) {
            return manifestPermissions.contains(permission);
        }
        @Override public void requestPermissions(Object activity, String[] permissions) {
            if (permissions != null) {
                for (String permission : permissions) {
                    requestedPermissions.add(permission);
                }
            }
        }
        @Override public ClassLoader loadDex(String modId, List<byte[]> dexFiles, ClassLoader parent) {
            return TestCodeMod.class.getClassLoader();
        }
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    @AfterEach
    void tearDown() {
        SheepMobileRuntime.resetForTests();
        MobileHooks.setPlatform(null);
        TestCodeMod.EVENTS.clear();
        TestCodeMod.resetEmbedded();
        sheep.crypto.runtime.CryptoProvider.lastRequest = null;
        Gdx.files = null;
    }

    @Test
    void permissionDeniedBootIsSafeAndPromptsRestartAfterGrant() throws Exception {
        Path root = tmp.resolve("assets");
        write(root.resolve("game/Test.json"), "{A: 1}");
        Path modDir = tmp.resolve("sheep-mod");
        Path mod = modDir.resolve("demo.data");
        write(mod.resolve("mod.json"), "{\"schemaVersion\":3,\"id\":\"demo.data\",\"name\":\"Demo\",\"version\":\"1.0.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\"}}");
        write(mod.resolve("game/Test.json"), "{A: 2}");
        FakeFiles files = new FakeFiles(root.toFile());
        Gdx.files = files;
        FakePlatform platform = new FakePlatform(modDir.toFile(), false);
        MobileHooks.setPlatform(platform);

        MobileHooks.onLauncherCreated(new Object());
        assertTrue(platform.permissionRequested);
        MobileHooks.onGameCreate();
        SheepMobileRuntime rt = SheepMobileRuntime.get();
        assertNotNull(rt);
        assertTrue(rt.isDisabled());
        assertNull(rt.overlay());
        assertEquals("{A: 1}", files.internal("game/Test.json").readString("UTF-8"));

        platform.permission = true;
        MobileHooks.onFrame();
        assertFalse(platform.toasts.isEmpty(), "expected restart prompt after permission is granted");
        assertTrue(platform.toasts.get(0).contains("重新启动"));
    }

    @Test
    void fullBootLoadsOverlayJsonPatchAndCodeMod() throws Exception {
        Path root = tmp.resolve("assets");
        write(root.resolve("game/Base.txt"), "base");
        write(root.resolve("game/GV_Peace.json"), "{PEACE_TAKE_PROVINCES_FROM_ALLIES: false}");
        Path modDir = tmp.resolve("sheep-mod");
        Path data = modDir.resolve("demo.data");
        write(data.resolve("mod.json"), "{\"schemaVersion\":3,\"id\":\"demo.data\",\"name\":\"Demo Data\",\"version\":\"1.0.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\",\"sheep.api\":\">=0.9.0, <2.0.0\"},\"entrypoints\":{},\"custom\":{\"sheep\":{\"rules\":[\"rules/main.json\"]}}}");
        write(data.resolve("game/Base.txt"), "overlay");
        write(data.resolve("rules/main.json"),
                "{\"rules\":[{\"id\":\"log-turn\",\"on\":\"turnStart\",\"when\":{\"days\":5},\"do\":[{\"action\":\"log\",\"message\":\"rule-hit-{event.days}\"}]}]}");
        write(data.resolve("patches/game/GV_Peace.json.patch.json"),
                "{\"ops\":[{\"op\":\"set\",\"path\":\"$.PEACE_TAKE_PROVINCES_FROM_ALLIES\",\"value\":true}]}");
        Path codeJar = modDir.resolve("demo-code.jar");
        Files.createDirectories(modDir);
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(codeJar.toFile()))) {
            put(z, "mod.json", "{\"schemaVersion\":3,\"id\":\"demo.code\",\"name\":\"Demo Code\",\"version\":\"1.2.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\",\"demo.data\":\"^1.0.0\"},\"entrypoints\":{\"main\":[\"sheep.mobile.TestCodeMod\"]}}");
            put(z, "classes.dex", "dex-placeholder");
        }
        // A JVM-only jar must be rejected with a pack-mod hint.
        Path jvmJar = modDir.resolve("jvm-only.jar");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(jvmJar.toFile()))) {
            put(z, "mod.json", "{\"schemaVersion\":3,\"id\":\"bad.jvm\",\"version\":\"1.0.0\",\"environment\":\"*\",\"depends\":{\"sheeploader\":\">=0.9.0, <2.0.0\"},\"entrypoints\":{\"main\":[\"x.Y\"]}}");
            put(z, "x/Y.class", "junk");
        }
        FakeFiles files = new FakeFiles(root.toFile());
        Gdx.files = files;
        FakePlatform platform = new FakePlatform(modDir.toFile(), true);
        MobileHooks.setPlatform(platform);

        MobileHooks.onGameCreate();
        SheepMobileRuntime rt = SheepMobileRuntime.get();
        assertNotNull(rt);
        assertFalse(rt.isDisabled());
        assertTrue(rt.filesInstalled());
        assertNotSame(files, Gdx.files);
        assertTrue(Gdx.files instanceof sheep.loader.fs.SheepFiles);

        // overlay & patch
        assertEquals("overlay", Gdx.files.internal("game/Base.txt").readString("UTF-8"));
        String peace = Gdx.files.internal("game/GV_Peace.json").readString("UTF-8");
        assertTrue(peace.contains("true"), peace);
        assertEquals("base", files.internal("game/Base.txt").readString("UTF-8"), "original asset must stay untouched");

        // FileManager.loadFile hook
        FileHandle resolved = MobileHooks.resolveFile("game/Base.txt");
        assertNotNull(resolved);
        assertEquals("overlay", resolved.readString("UTF-8"));
        assertNull(MobileHooks.resolveFile("game/Missing.txt"));

        // code mod + API
        assertEquals("demo.code", TestCodeMod.modId);
        assertEquals(Adapter.LOADER_VERSION, TestCodeMod.loaderVersion);
        assertEquals(3, TestCodeMod.modCount);
        assertTrue(TestCodeMod.apiPresent);
        assertTrue(TestCodeMod.resourceRead);
        assertTrue(TestCodeMod.mainThread);
        assertNotNull(rt.modInfo("demo.data"));
        assertNotNull(rt.modInfo("sheep.api"));
        assertNull(rt.modInfo("bad.jvm"));
        assertNotNull(SheepMobileRuntime.class.getClassLoader());

        MobileHooks.onGameReady();
        MobileHooks.onTurnAfter(5);
        MobileHooks.onTurnBefore(5);
        assertTrue(TestCodeMod.EVENTS.contains("turn:5"), TestCodeMod.EVENTS.toString());
        MobileHooks.onFrame();
        MobileHooks.onFrame();

        Path logFile = modDir.resolve(".sheep/logs/latest.log");
        assertTrue(Files.isRegularFile(logFile));
        String log = new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8);
        assertTrue(log.contains("Sheep Mobile loader"), log);
        assertTrue(log.contains("Loaded code mod demo.code"), log);
        assertTrue(log.contains("bad.jvm"), log);
        assertTrue(log.contains("pack-mod"), log);
        assertTrue(log.contains("rule-hit-5"), log);

        // 0.9.0 baseline: data hot reload and built-in API self-test are available on mobile too.
        write(data.resolve("game/Base.txt"), "overlay2");
        assertTrue(SheepApi.reloadData());
        assertEquals("overlay2", Gdx.files.internal("game/Base.txt").readString("UTF-8"));
        sheep.api.core.SelfTest.Result selfTest = SheepApi.runSelfTest();
        assertTrue(selfTest.ok(), selfTest.summary());
        assertTrue(Files.isRegularFile(modDir.resolve(".sheep/reports/selftest-report.json")));
        MobileHooks.onDispose();
    }

    @Test
    void runsDeclaredEmbeddedDexOnDemandAndRejectsJarOnlyOnAndroid() throws Exception {
        Path root = tmp.resolve("assets");
        write(root.resolve("game/Base.txt"), "base");
        Path modDir = tmp.resolve("sheep-mod");
        Files.createDirectories(modDir);
        Path jar = modDir.resolve("embedded-code.jar");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(jar.toFile()))) {
            put(z, "mod.json", "{\"schemaVersion\":3,\"id\":\"demo.embedded\",\"name\":\"Embedded\",\"version\":\"1.0.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\"},\"entrypoints\":{\"main\":[\"sheep.mobile.TestCodeMod\"]},\"custom\":{\"sheep\":{\"embeddedCode\":{\"dex\":\"lib/helper.dex\",\"entry\":\"sheep.mobile.EmbeddedTestEntry\",\"method\":\"main\"}}}}");
            put(z, "classes.dex", "dex-placeholder");
            z.putNextEntry(new ZipEntry("lib/helper.dex"));
            z.write("dex\n035\0fake".getBytes(StandardCharsets.ISO_8859_1));
            z.closeEntry();
        }
        Path jarOnly = modDir.resolve("jar-only.jar");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(jarOnly.toFile()))) {
            put(z, "mod.json", "{\"schemaVersion\":3,\"id\":\"bad.embedded.jar\",\"name\":\"JarOnly\",\"version\":\"1.0.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\"},\"custom\":{\"sheep\":{\"embeddedCode\":{\"jar\":\"lib/tool.jar\",\"entry\":\"x.Y\"}}}}");
            put(z, "classes.dex", "dex-placeholder");
            put(z, "lib/tool.jar", "PK-placeholder");
        }
        FakeFiles files = new FakeFiles(root.toFile());
        Gdx.files = files;
        FakePlatform platform = new FakePlatform(modDir.toFile(), true);
        MobileHooks.setPlatform(platform);

        MobileHooks.onGameCreate();
        SheepMobileRuntime rt = SheepMobileRuntime.get();
        assertNotNull(rt);
        assertFalse(rt.isDisabled());
        assertTrue(TestCodeMod.embeddedDeclared);
        assertTrue(TestCodeMod.embeddedRan, String.valueOf(TestCodeMod.embeddedError));
        assertNull(TestCodeMod.embeddedError);
        assertEquals("embedded:from-mod", TestCodeMod.embeddedResult);
        assertNull(rt.modInfo("bad.embedded.jar"));
        Path logFile = modDir.resolve(".sheep/logs/latest.log");
        String log = new String(Files.readAllBytes(logFile), StandardCharsets.UTF_8);
        assertTrue(log.contains("embeddedCode.dex"), log);
        MobileHooks.onDispose();
    }

    @Test
    void requestsDeclaredAndroidPermissionsForEmbeddedDexMods() throws Exception {
        Path root = tmp.resolve("assets");
        write(root.resolve("game/Base.txt"), "base");
        Path modDir = tmp.resolve("sheep-perms");
        Files.createDirectories(modDir);
        Path jar = modDir.resolve("perms-code.jar");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(jar.toFile()))) {
            put(z, "mod.json", "{\"schemaVersion\":3,\"id\":\"demo.perms\",\"name\":\"Perms\",\"version\":\"1.0.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\"},\"entrypoints\":{\"main\":[\"sheep.mobile.TestCodeMod\"]},\"custom\":{\"sheep\":{\"embeddedCode\":{\"dex\":\"lib/helper.dex\",\"entry\":\"sheep.mobile.EmbeddedTestEntry\",\"method\":\"main\"}}}}");
            put(z, "android-permissions.json", "{\"permissions\":[\"android.permission.INTERNET\",\"android.permission.ACCESS_NETWORK_STATE\",\"android.permission.CAMERA\",\"android.permission.RECORD_AUDIO\"]}");
            put(z, "classes.dex", "dex-placeholder");
            z.putNextEntry(new ZipEntry("lib/helper.dex"));
            z.write("dex\n035\0fake".getBytes(StandardCharsets.ISO_8859_1));
            z.closeEntry();
        }
        FakeFiles files = new FakeFiles(root.toFile());
        Gdx.files = files;
        FakePlatform platform = new FakePlatform(modDir.toFile(), true);
        platform.manifestPermissions.addAll(Arrays.asList(
                "android.permission.INTERNET",
                "android.permission.ACCESS_NETWORK_STATE",
                "android.permission.CAMERA"));
        platform.grantedPermissions.addAll(Arrays.asList(
                "android.permission.INTERNET",
                "android.permission.ACCESS_NETWORK_STATE"));
        MobileHooks.setPlatform(platform);

        MobileHooks.onGameCreate();
        SheepMobileRuntime rt = SheepMobileRuntime.get();
        assertNotNull(rt);
        assertFalse(rt.isDisabled());
        assertEquals(Arrays.asList("android.permission.CAMERA"), platform.requestedPermissions);
        assertTrue(TestCodeMod.embeddedRan, String.valueOf(TestCodeMod.embeddedError));
        assertEquals("embedded:from-mod", TestCodeMod.embeddedResult);
        String log = new String(Files.readAllBytes(modDir.resolve(".sheep/logs/latest.log")), StandardCharsets.UTF_8);
        assertTrue(log.contains("already granted: android.permission.INTERNET"), log);
        assertTrue(log.contains("android.permission.CAMERA"), log);
        assertTrue(log.contains("not declared in patched APK manifest"), log);
        assertTrue(log.contains("android.permission.RECORD_AUDIO"), log);
        assertNull(rt.overlay().resolve("android-permissions.json"));
        MobileHooks.onDispose();
    }

    @Test
    void resolverValidatesAndroidPermissionsDeclarations() throws Exception {
        Path modDir = tmp.resolve("resolve-perms");
        Path noEmbedded = modDir.resolve("no-embed");
        write(noEmbedded.resolve("mod.json"), "{\"schemaVersion\":3,\"id\":\"perm.noembed\",\"version\":\"1.0.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\"},\"entrypoints\":{}}");
        write(noEmbedded.resolve("android-permissions.json"), "{\"permissions\":[\"android.permission.INTERNET\"]}");
        Path badPerm = modDir.resolve("bad-perm");
        write(badPerm.resolve("mod.json"), "{\"schemaVersion\":3,\"id\":\"perm.bad\",\"version\":\"1.0.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\"},\"custom\":{\"sheep\":{\"embeddedCode\":{\"dex\":\"lib/helper.dex\",\"entry\":\"x.Y\"}}}}");
        write(badPerm.resolve("android-permissions.json"), "{\"permissions\":[\"internet\"]}");
        Files.createDirectories(badPerm.resolve("lib"));
        Files.write(badPerm.resolve("lib/helper.dex"), "dex\n035\0fake".getBytes(StandardCharsets.ISO_8859_1));
        Path absentDex = modDir.resolve("absent-dex");
        write(absentDex.resolve("mod.json"), "{\"schemaVersion\":3,\"id\":\"perm.absent\",\"version\":\"1.0.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\"},\"custom\":{\"sheep\":{\"embeddedCode\":{\"dex\":\"lib/helper.dex\",\"entry\":\"x.Y\"}}}}");
        write(absentDex.resolve("android-permissions.json"), "{\"permissions\":[\"android.permission.INTERNET\"]}");
        Path good = modDir.resolve("good");
        write(good.resolve("mod.json"), "{\"schemaVersion\":3,\"id\":\"perm.good\",\"version\":\"1.0.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\"},\"custom\":{\"sheep\":{\"embeddedCode\":{\"dex\":\"lib/helper.dex\",\"entry\":\"x.Y\"}}}}");
        write(good.resolve("android-permissions.json"), "{\"permissions\":[\"android.permission.INTERNET\"]}");
        Files.createDirectories(good.resolve("lib"));
        Files.write(good.resolve("lib/helper.dex"), "dex\n035\0fake".getBytes(StandardCharsets.ISO_8859_1));

        Adapter adapter = Adapter.fromJson("{\"adapterId\":\"aoh3-android-1.035\",\"gameVersion\":\"aoh3\",\"exeSha256\":\"android\",\"classHashes\":{\"x\":\"1\"},\"hooks\":[]}");
        SheepLog log = new SheepLog(tmp.resolve("logs-perms"), "test", false);
        ModResolution r = ModResolver.resolveAndroid(modDir, adapter, ModConfig.defaults(), log);
        assertEquals(1, r.ordered.size(), r.ordered.toString());
        assertEquals("perm.good", r.ordered.get(0).id);
        assertTrue(r.errors.get("perm.noembed").contains("requires embeddedCode.dex"), r.errors.toString());
        assertTrue(r.errors.get("perm.bad").contains("invalid Android permission"), r.errors.toString());
        assertTrue(r.errors.get("perm.absent").contains("not found in mod package"), r.errors.toString());
        log.close();
    }

    @Test
    void bootsEncryptedModThroughDecryptorProviderAndVirtualOverlay() throws Exception {
        Path root = tmp.resolve("assets");
        write(root.resolve("game/Base.txt"), "base");
        Path modDir = tmp.resolve("sheep-encrypted");
        Files.createDirectories(modDir);
        Path decryptor = modDir.resolve("sheep-crypto-android.jar");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(decryptor.toFile()))) {
            put(z, "mod.json", "{\"schemaVersion\":3,\"id\":\"sheep.crypto\",\"name\":\"Crypto\",\"version\":\"0.1.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\"},\"entrypoints\":{}}");
            put(z, "classes.dex", "dex-placeholder");
        }
        Path encrypted = modDir.resolve("encrypted-demo.jar");
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(encrypted.toFile()))) {
            put(z, "mod.json", "{\"schemaVersion\":3,\"id\":\"demo.encrypted\",\"name\":\"Encrypted\",\"version\":\"1.0.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\",\"sheep.crypto\":\">=0.1.0\"},\"entrypoints\":{\"main\":[\"sheep.mobile.TestCodeMod\"]},\"custom\":{\"sheep\":{\"encryptedArchive\":{\"archive\":\"sheep.cipher/payload.zip\",\"format\":\"sheep-crypt-v1\",\"keyId\":\"key-1\",\"serverUrl\":\"http://127.0.0.1:8099\",\"clientToken\":\"client-token\",\"expectedServerToken\":\"server-token\"}}}}");
            put(z, "sheep.cipher/payload.zip", "encrypted-archive-bytes");
        }
        FakeFiles files = new FakeFiles(root.toFile());
        Gdx.files = files;
        FakePlatform platform = new FakePlatform(modDir.toFile(), true);
        MobileHooks.setPlatform(platform);

        MobileHooks.onGameCreate();
        SheepMobileRuntime rt = SheepMobileRuntime.get();
        assertNotNull(rt);
        assertFalse(rt.isDisabled());
        assertEquals("demo.encrypted", TestCodeMod.modId);
        assertNotNull(sheep.crypto.runtime.CryptoProvider.lastRequest);
        assertEquals("demo.encrypted", sheep.crypto.runtime.CryptoProvider.lastRequest.modId);
        assertEquals("sheep-crypt-v1", sheep.crypto.runtime.CryptoProvider.lastRequest.format);
        assertArrayEquals("encrypted-archive-bytes".getBytes(StandardCharsets.UTF_8),
                sheep.crypto.runtime.CryptoProvider.lastRequest.archiveBytes);
        assertEquals("encrypted-overlay-resource", Gdx.files.internal("game/Encrypted.txt").readString("UTF-8"));
        assertEquals("decrypted-extra-resource", TestCodeMod.extraResource);
        String log = new String(Files.readAllBytes(modDir.resolve(".sheep/logs/latest.log")), StandardCharsets.UTF_8);
        assertTrue(log.contains("Decrypted encrypted archive for mod demo.encrypted"), log);
        assertTrue(log.contains("Loaded content decryptor"), log);
        MobileHooks.onDispose();
    }

    @Test
    void resolverEnforcesConflictsIncludingBuiltinSheepApiOnAndroid() throws Exception {
        Path modDir = tmp.resolve("resolve-conflicts");
        write(modDir.resolve("api-conflict/mod.json"),
                "{\"schemaVersion\":3,\"id\":\"conflict.api\",\"version\":\"1.0.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\"},\"conflicts\":{\"sheep.api\":\"*\"},\"entrypoints\":{}}");
        write(modDir.resolve("other/mod.json"),
                "{\"schemaVersion\":3,\"id\":\"mod.other\",\"version\":\"1.0.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\"},\"entrypoints\":{}}");
        write(modDir.resolve("peer-conflict/mod.json"),
                "{\"schemaVersion\":3,\"id\":\"conflict.peer\",\"version\":\"1.0.0\",\"environment\":\"android\",\"depends\":{\"sheeploader\":\"*\"},\"conflicts\":{\"mod.other\":\">=1.0.0\"},\"entrypoints\":{}}");
        Adapter adapter = Adapter.fromJson("{\"adapterId\":\"aoh3-android-1.035\",\"gameVersion\":\"aoh3\",\"exeSha256\":\"android\",\"classHashes\":{\"x\":\"1\"},\"hooks\":[]}");
        SheepLog log = new SheepLog(tmp.resolve("logs-conflicts"), "test", false);
        ModResolution r = ModResolver.resolveAndroid(modDir, adapter, ModConfig.defaults(), log);
        assertEquals(1, r.ordered.size(), r.ordered.toString());
        assertEquals("mod.other", r.ordered.get(0).id);
        assertTrue(r.errors.get("conflict.api").contains("conflicts with 'sheep.api'"), r.errors.toString());
        assertTrue(r.errors.get("conflict.peer").contains("conflicts with 'mod.other'"), r.errors.toString());
        log.close();
    }

    @Test
    void resolverRejectsMixinModsOnAndroid() throws Exception {
        Path modDir = tmp.resolve("resolve-mod");
        Path jar = modDir.resolve("mixin.jar");
        Files.createDirectories(modDir);
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(jar.toFile()))) {
            put(z, "mod.json", "{\"schemaVersion\":3,\"id\":\"mix.mod\",\"version\":\"1.0.0\",\"environment\":\"*\",\"depends\":{\"sheeploader\":\"*\"},\"entrypoints\":{\"main\":[\"a.B\"]},\"mixins\":[{\"config\":\"mix.json\",\"environment\":\"*\"}]}");
            put(z, "classes.dex", "dex");
            put(z, "mix.json", "{}");
        }
        Adapter adapter = Adapter.fromJson("{\"adapterId\":\"aoh3-android-1.035\",\"gameVersion\":\"aoh3\",\"exeSha256\":\"android\",\"classHashes\":{\"x\":\"1\"},\"hooks\":[]}");
        SheepLog log = new SheepLog(tmp.resolve("logs-resolve"), "test", false);
        ModResolution r = ModResolver.resolveAndroid(modDir, adapter, ModConfig.defaults(), log);
        assertTrue(r.ordered.isEmpty());
        assertTrue(r.errors.get("mix.mod").contains("Mixin"), r.errors.toString());
        log.close();
    }

    private static void put(ZipOutputStream z, String name, String text) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(text.getBytes(StandardCharsets.UTF_8));
        z.closeEntry();
    }
}
