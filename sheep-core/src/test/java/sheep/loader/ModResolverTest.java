package sheep.loader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.loader.adapter.Adapter;
import sheep.loader.log.SheepLog;
import sheep.loader.mod.ModConfig;
import sheep.loader.mod.ModManifest;
import sheep.loader.mod.ModResolution;
import sheep.loader.mod.ModResolver;
import sheep.loader.mod.ModSignature;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class ModResolverTest {
    @TempDir
    Path tmp;

    private static Adapter adapter() {
        return Adapter.fromJson("{adapterId:'test-adapter', gameVersion:'test-game', exeSha256:'deadbeef', loaderApi:'0.1.0', "
                + "classHashes:{'a/b/C':'abc'}, hooks:[]}");
    }

    private SheepLog newLog() {
        return new SheepLog(tmp.resolve("logs-" + System.nanoTime()), "test", false);
    }

    private Path dataMod(String dirName, String id, String version, String extraJson) throws IOException {
        Path dir = tmp.resolve("sheep-mod").resolve(dirName);
        Files.createDirectories(dir);
        String json = "{id:'" + id + "', version:'" + version + "'" + (extraJson == null || extraJson.isEmpty() ? "" : "," + extraJson) + "}";
        Files.write(dir.resolve("mod.json"), json.getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    private Path codeJar(String fileName, String id, String version, String entryClass, String... classEntries) throws IOException {
        Path jar = tmp.resolve("sheep-mod").resolve(fileName);
        Files.createDirectories(jar.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("mod.json"));
            String manifest = "{id:'" + id + "', version:'" + version + "', entrypoints:{main:'" + entryClass + "'}}";
            zip.write(manifest.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            for (String entry : classEntries) {
                zip.putNextEntry(new ZipEntry(entry));
                zip.write(new byte[]{(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE});
                zip.closeEntry();
            }
        }
        return jar;
    }

    private static List<String> ids(ModResolution r) {
        List<String> ids = new ArrayList<String>();
        for (int i = 0; i < r.ordered.size(); i++) {
            ids.add(r.ordered.get(i).id);
        }
        return ids;
    }

    @Test
    void parsesRainfallEasterEggMetadataVariants() throws IOException {
        ModManifest direct = ModManifest.parse(tmp, false,
                "{id:'easter.direct', name:'8218', version:'1.0.0', rainfall:true}");
        assertEquals("8218", direct.name);
        assertTrue(direct.rainfall);

        ModManifest stringFlag = ModManifest.parse(tmp, false,
                "{id:'easter.string', name:'8218', version:'1.0.0', rainfall:'true'}");
        assertTrue(stringFlag.rainfall);

        ModManifest nested = ModManifest.parse(tmp, false,
                "{id:'easter.nested', name:'8218', version:'1.0.0', metadata:{rainfall:true}}");
        assertTrue(nested.rainfall);

        ModManifest literal = ModManifest.parse(tmp, false,
                "{id:'easter.literal', name:'8218', version:'1.0.0', easterEgg:'rainfall=true'}");
        assertTrue(literal.rainfall);

        ModManifest falseFlag = ModManifest.parse(tmp, false,
                "{id:'easter.false', name:'8218', version:'1.0.0', rainfall:false}");
        assertFalse(falseFlag.rainfall);
    }

    @Test
    void ordersByDependenciesLoadAfterPriorityAndConfig() throws IOException {
        SheepLog log = newLog();
        dataMod("a", "mod.a", "1.0.0", "");
        dataMod("b", "mod.b", "1.0.0", "loadAfter:['mod.a'], priority:-10");
        dataMod("c", "mod.c", "1.0.0", "dependencies:{'mod.a':'>=1.0.0'}, priority:-20");
        dataMod("d", "mod.d", "1.0.0", "loadAfter:['mod.c']");
        ModConfig config = ModConfig.defaults();
        ModResolution r = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), config, log);
        assertEquals(Arrays.asList("mod.a", "mod.c", "mod.b", "mod.d"), ids(r));
        assertTrue(r.errors.isEmpty(), r.errors.toString());
        log.close();
    }

    @Test
    void configDisablesModsAndAddsOrderingEdges() throws IOException {
        SheepLog log = newLog();
        dataMod("a", "mod.a", "1.0.0", "");
        dataMod("b", "mod.b", "1.0.0", "dependencies:{'mod.a':'*'}");
        dataMod("c", "mod.c", "1.0.0", "");
        dataMod("e", "mod.e", "1.0.0", "");
        Path cfg = tmp.resolve("config.json");
        Files.write(cfg, "{disabled:['mod.a'], order:['mod.e','mod.c']}".getBytes(StandardCharsets.UTF_8));
        // config.json lives directly under sheep-mod, not tmp root
        Files.move(cfg, tmp.resolve("sheep-mod").resolve("config.json"));
        ModConfig config = ModConfig.load(tmp.resolve("sheep-mod"), log);
        ModResolution r = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), config, log);
        assertEquals(Arrays.asList("mod.e", "mod.c"), ids(r));
        assertTrue(r.disabledByConfig.contains("mod.a"));
        assertTrue(r.errors.containsKey("mod.b"));
        assertTrue(r.errors.get("mod.b").contains("disabled"), r.errors.get("mod.b"));
        log.close();
    }

    @Test
    void rejectsMissingWrongVersionCyclesAndIncompatibleMods() throws IOException {
        SheepLog log = newLog();
        dataMod("a", "mod.a", "1.0.0", "");
        dataMod("missing", "mod.missing", "1.0.0", "dependencies:{'mod.nope':'*'}");
        dataMod("wrongver", "mod.wrongver", "1.0.0", "dependencies:{'mod.a':'>=2.0.0'}");
        dataMod("c1", "mod.c1", "1.0.0", "loadAfter:['mod.c2']");
        dataMod("c2", "mod.c2", "1.0.0", "loadAfter:['mod.c1']");
        dataMod("cdep", "mod.cdep", "1.0.0", "dependencies:{'mod.c1':'*'}");
        dataMod("badapi", "mod.badapi", "1.0.0", "loaderApi:'^1.0.0'");
        dataMod("badgame", "mod.badgame", "1.0.0", "game:['other-game']");
        dataMod("ok", "mod.ok", "1.0.0", "game:['test-game']");
        dataMod("wild", "mod.wild", "1.0.0", "game:['test-*']");
        dataMod("wildbad", "mod.wildbad", "1.0.0", "game:['other-*']");
        ModResolution r = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), ModConfig.defaults(), log);
        assertEquals(Arrays.asList("mod.a", "mod.ok", "mod.wild"), ids(r));
        assertTrue(r.errors.get("mod.wildbad").contains("not compatible"), r.errors.toString());
        assertTrue(r.errors.get("mod.missing").contains("missing dependency"));
        assertTrue(r.errors.get("mod.wrongver").contains("does not satisfy"));
        assertTrue(r.errors.get("mod.c1").contains("cycle"));
        assertTrue(r.errors.get("mod.c2").contains("cycle"));
        assertTrue(r.errors.containsKey("mod.cdep"));
        assertTrue(r.errors.get("mod.badapi").contains("loader API"));
        assertTrue(r.errors.get("mod.badgame").contains("not compatible"));
        log.close();
    }

    @Test
    void validatesCodeJarsAndDuplicateClasses() throws IOException {
        SheepLog log = newLog();
        codeJar("good-code.jar", "code.good", "1.0.0", "com.example.Good", "com/example/Good.class");
        codeJar("dup-code.jar", "code.zzdup", "1.0.0", "com.example.Dup", "com/example/Dup.class", "com/example/Good.class");
        codeJar("api-bundler.jar", "code.apibad", "1.0.0", "com.example.Bad", "com/example/Bad.class", "sheep/api/SheepMod.class");
        codeJar("missing-entry.jar", "code.missing", "1.0.0", "com.example.NotThere", "com/example/Other.class");
        Path broken = tmp.resolve("sheep-mod/broken-dir");
        Files.createDirectories(broken);
        Files.write(broken.resolve("mod.json"), "{id:'bad id!', version:'1.0.0'}".getBytes(StandardCharsets.UTF_8));
        ModResolution r = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), ModConfig.defaults(), log);
        assertEquals(Arrays.asList("code.good"), ids(r));
        assertTrue(r.errors.get("code.zzdup").contains("duplicate class com.example.Good"), r.errors.toString());
        assertTrue(r.errors.get("code.apibad").contains("must not bundle sheep-api"), r.errors.toString());
        assertTrue(r.errors.get("code.missing").contains("was not found"), r.errors.toString());
        assertTrue(r.errors.containsKey("broken-dir"));
        log.close();
    }

    @Test
    void acceptsMixinOnlyModsAndRejectsMissingMixinConfigs() throws IOException {
        SheepLog log = newLog();
        Path good = tmp.resolve("sheep-mod/mixin-only.jar");
        Files.createDirectories(good.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(good))) {
            zip.putNextEntry(new ZipEntry("mod.json"));
            zip.write("{id:'mixin.only', version:'1.0.0', loaderApi:'^0.9.0', mixins:['mixin.only.mixins.json']}".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("mixin.only.mixins.json"));
            zip.write("{}".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("com/example/mixin/MyMixin.class"));
            zip.write(new byte[]{(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE});
            zip.closeEntry();
        }
        Path bad = codeJar("mixin-missing.jar", "mixin.missing", "1.0.0", "com.example.Nope", "com/example/Nope.class");
        // Rewrite manifest with mixins but without the referenced resource.
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(bad))) {
            zip.putNextEntry(new ZipEntry("mod.json"));
            zip.write("{id:'mixin.missing', version:'1.0.0', loaderApi:'^0.9.0', mixins:['missing.mixins.json']}".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        ModConfig config = ModConfig.defaults();
        // Use a helper adapter compatible with the current loader API version.
        Adapter adapter = Adapter.fromJson("{adapterId:'test-adapter', gameVersion:'test-game', exeSha256:'deadbeef', loaderApi:'0.9.0', "
                + "classHashes:{'a/b/C':'abc'}, hooks:[]}");
        ModResolution r = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter, config, log);
        assertTrue(ids(r).contains("mixin.only"), r.errors.toString());
        assertTrue(r.errors.get("mixin.missing").contains("mixin config 'missing.mixins.json' was not found"), r.errors.toString());
        log.close();
    }

    @Test
    void ignoresJarFilesWithExtraSuffixesAfterJar() throws IOException {
        Path sheepHome = tmp.resolve("sheep-mod");
        SheepLog log = newLog();
        // Valid folder mod
        dataMod("folder-mod", "mod.folder", "1.0.0", "");
        // Valid jar mod
        Path goodJar = codeJar("good.jar", "mod.good", "1.0.0", "com.example.Good", "com/example/Good.class");
        // Files that look like jars but have an extra suffix must not be recognized, even with mod.json inside.
        for (String name : new String[]{"disabled.jar.xxx", "backup.jar.bak", "old.jar.disabled", "renamed.JAR.xxx"}) {
            Path fake = sheepHome.resolve(name);
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(fake))) {
                zip.putNextEntry(new ZipEntry("mod.json"));
                zip.write(("{id:'fake." + name.replace('.', '_') + "', version:'1.0.0'}").getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        ModResolution r = ModResolver.resolve(sheepHome, adapter(), ModConfig.defaults(), log);
        assertEquals(Arrays.asList("mod.folder", "mod.good"), ids(r));
        assertTrue(r.errors.isEmpty(), r.errors.toString());
        assertFalse(ModResolver.isJarModFileName("xxx.jar.xxx"));
        assertFalse(ModResolver.isJarModFileName("xxx.jar.bak"));
        assertTrue(ModResolver.isJarModFileName("xxx.jar"));
        assertTrue(ModResolver.isJarModFileName("XXX.JAR"));
        assertNotNull(goodJar);
        log.close();
    }

    @Test
    void validatesDeclaredEmbeddedCodeForDesktop() throws IOException {
        SheepLog log = newLog();
        Path sheepHome = tmp.resolve("sheep-mod");
        Path good = dataMod("embedded-good", "mod.embedded.good", "1.0.0",
                "embeddedCode:{jar:'lib/tool.jar', entry:'com.example.Tool', method:'run'}");
        Files.createDirectories(good.resolve("lib"));
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(good.resolve("lib/tool.jar")))) {
            zip.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            zip.write("Manifest-Version: 1.0\n\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        dataMod("embedded-missing", "mod.embedded.missing", "1.0.0",
                "embeddedCode:{jar:'lib/none.jar', entry:'com.example.Tool'}");
        Path dexOnly = dataMod("embedded-dex", "mod.embedded.dex", "1.0.0",
                "embeddedCode:{dex:'lib/tool.dex', entry:'com.example.Tool'}");
        Files.createDirectories(dexOnly.resolve("lib"));
        Files.write(dexOnly.resolve("lib/tool.dex"), "dex\n035\0".getBytes(StandardCharsets.ISO_8859_1));
        Path badJar = dataMod("embedded-bad", "mod.embedded.bad", "1.0.0",
                "embeddedCode:{jar:'lib/tool.jar'}");
        Files.createDirectories(badJar.resolve("lib"));
        Files.write(badJar.resolve("lib/tool.jar"), "not-a-zip".getBytes(StandardCharsets.UTF_8));

        ModResolution r = ModResolver.resolve(sheepHome, adapter(), ModConfig.defaults(), log);
        assertEquals(Arrays.asList("mod.embedded.good"), ids(r));
        assertTrue(r.errors.get("mod.embedded.missing").contains("not found"), r.errors.toString());
        assertTrue(r.errors.get("mod.embedded.dex").contains("Android"), r.errors.toString());
        assertTrue(r.errors.get("mod.embedded.bad").contains("not a valid JAR"), r.errors.toString());
        log.close();
    }

    @Test
    void parsesEmbeddedCodeDeclarationAndRejectsInvalidForms() throws IOException {
        ModManifest m = ModManifest.parse(tmp, false,
                "{id:'embed.parse', version:'1.0.0', embeddedCode:{jar:'lib/tool.jar', entry:'a.b.Tool', method:'run'}}");
        assertTrue(m.hasEmbeddedCode());
        assertEquals("lib/tool.jar", m.embeddedJar);
        assertEquals("a.b.Tool", m.embeddedEntry);
        assertEquals("run", m.embeddedMethod);
        assertFalse(ModManifest.parse(tmp, false, "{id:'embed.none', version:'1.0.0'}").hasEmbeddedCode());
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{id:'embed.badpath', version:'1.0.0', embeddedCode:{jar:'../tool.jar'}}"));
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{id:'embed.dexnoentry', version:'1.0.0', embeddedCode:{dex:'lib/tool.dex'}}"));
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{id:'embed.empty', version:'1.0.0', embeddedCode:{}}"));
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{id:'embed.badentry', version:'1.0.0', embeddedCode:{jar:'lib/tool.jar', entry:'bad class'}}"));
    }

    @Test
    void parsesConflictsDeclarationAndRejectsInvalidForms() throws IOException {
        ModManifest map = ModManifest.parse(tmp, false,
                "{id:'conflict.map', version:'1.0.0', conflicts:{'other.mod':'>=1.0.0'}}");
        assertEquals(">=1.0.0", map.conflicts.get("other.mod"));
        ModManifest list = ModManifest.parse(tmp, false,
                "{id:'conflict.list', version:'1.0.0', conflicts:['other.mod','other.two']}");
        assertEquals("*", list.conflicts.get("other.mod"));
        assertEquals("*", list.conflicts.get("other.two"));
        assertTrue(ModManifest.parse(tmp, false, "{id:'conflict.none', version:'1.0.0'}").conflicts.isEmpty());
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{id:'conflict.self', version:'1.0.0', conflicts:['conflict.self']}"));
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{id:'conflict.badid', version:'1.0.0', conflicts:{'Bad ID':'*'}}"));
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{id:'conflict.badrange', version:'1.0.0', conflicts:{'mod.x':' '}}"));
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{id:'conflict.badtype', version:'1.0.0', conflicts:123}"));
    }

    @Test
    void resolvesDeclarativeConflictsAndPropagatesDependencyFailures() throws IOException {
        SheepLog log = newLog();
        dataMod("target", "mod.target", "1.2.0", "");
        dataMod("declarer", "mod.declarer", "1.0.0", "conflicts:{'mod.target':'>=1.0.0'}");
        dataMod("deeper", "mod.deeper", "1.0.0", "dependencies:{'mod.declarer':'>=1.0.0'}");
        dataMod("outsider", "mod.outsider", "1.0.0", "conflicts:{'mod.target':'>=2.0.0'}");
        ModResolution r = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), ModConfig.defaults(), log);
        assertEquals(Arrays.asList("mod.outsider", "mod.target"), ids(r));
        assertTrue(r.errors.get("mod.declarer").contains("conflicts with 'mod.target'"), r.errors.toString());
        assertTrue(r.errors.get("mod.declarer").contains("1.2.0"), r.errors.toString());
        assertTrue(r.errors.get("mod.deeper").contains("dependency 'mod.declarer' is disabled"), r.errors.toString());
        assertNull(r.errors.get("mod.outsider"));
        log.close();
    }

    @Test
    void resolvesMutualConflictsAndConfigCanDisableConflictingTarget() throws IOException {
        SheepLog log = newLog();
        dataMod("a", "mod.a", "1.0.0", "conflicts:['mod.b']");
        dataMod("b", "mod.b", "1.0.0", "conflicts:{'mod.a':'*'}");
        ModResolution mutual = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), ModConfig.defaults(), log);
        assertTrue(mutual.ordered.isEmpty());
        assertTrue(mutual.errors.get("mod.a").contains("conflicts with 'mod.b'"), mutual.errors.toString());
        assertTrue(mutual.errors.get("mod.b").contains("conflicts with 'mod.a'"), mutual.errors.toString());
        log.close();

        SheepLog log2 = newLog();
        ModConfig disableTarget = ModConfig.withDisabled(ModConfig.defaults(),
                java.util.Collections.singleton("mod.b"));
        ModResolution resolved = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), disableTarget, log2);
        assertEquals(Arrays.asList("mod.a"), ids(resolved));
        assertTrue(resolved.errors.isEmpty(), resolved.errors.toString());
        log2.close();
    }

    @Test
    void verifiesOptionalDetachedSignaturesAndRejectsTamperedSignedMods() throws Exception {
        Path signed = dataMod("signed", "mod.signed", "1.0.0", "author:'Alice'");
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keys = generator.generateKeyPair();
        byte[] manifest = ModSignature.manifestBytes(signed);
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(keys.getPrivate());
        signer.update(manifest);
        byte[] signature = signer.sign();
        char[] digits = "0123456789abcdef".toCharArray();
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(manifest);
        StringBuilder sha = new StringBuilder();
        for (byte b : digest) {
            sha.append(digits[(b & 0xFF) >>> 4]).append(digits[b & 0x0F]);
        }
        String sidecar = "sheep-mod-signature v1\n"
                + "algorithm=SHA256withRSA\n"
                + "sha256=" + sha + "\n"
                + "signature=" + Base64.getEncoder().encodeToString(signature) + "\n"
                + "publicKey=" + Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()) + "\n";
        Files.write(Paths.get(signed.toString() + ".sheep.sig"), sidecar.getBytes(StandardCharsets.UTF_8));
        dataMod("unsigned", "mod.unsigned", "1.0.0", "");

        SheepLog log = newLog();
        ModResolution ok = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), ModConfig.defaults(), log);
        assertTrue(ok.errors.isEmpty(), ok.errors.toString());
        ModSignature.Result verified = ok.signatureFor("mod.signed");
        assertNotNull(verified);
        assertTrue(verified.signed);
        assertTrue(verified.valid);
        assertNotNull(verified.fingerprint);
        ModSignature.Result unsig = ok.signatureFor("mod.unsigned");
        assertNotNull(unsig);
        assertFalse(unsig.signed);
        boolean authorSeen = false;
        for (ModManifest m : ok.ordered) {
            if ("mod.signed".equals(m.id)) {
                assertEquals("Alice", m.author);
                authorSeen = true;
            }
        }
        assertTrue(authorSeen);
        log.close();

        // Modify a signed mod file: manifest hash no longer matches and the mod is rejected.
        Files.write(signed.resolve("mod.json"),
                "{id:'mod.signed', version:'1.0.0', author:'Alice', name:'tampered'}".getBytes(StandardCharsets.UTF_8));
        SheepLog log2 = newLog();
        ModResolution bad = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), ModConfig.defaults(), log2);
        assertTrue(bad.errors.get("mod.signed").contains("signature invalid"), bad.errors.toString());
        assertTrue(bad.errors.get("mod.signed").contains("manifest hash mismatch"), bad.errors.toString());
        assertNotNull(bad.signatureFor("mod.unsigned"));
        log2.close();
    }

    @Test
    void duplicateModIdsAreReportedAndFirstWins() throws IOException {
        SheepLog log = newLog();
        dataMod("first", "mod.same", "1.0.0", "");
        dataMod("second", "mod.same", "1.0.0", "");
        ModResolution r = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), ModConfig.defaults(), log);
        assertEquals(Arrays.asList("mod.same"), ids(r));
        assertTrue(r.errors.get("second").contains("duplicate mod id"), r.errors.toString());
        log.close();
    }

}
