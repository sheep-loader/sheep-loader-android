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
        String json = "{schemaVersion:3, id:'" + id + "', version:'" + version + "'"
                + (extraJson == null || extraJson.isEmpty() ? "" : "," + extraJson) + "}";
        Files.write(dir.resolve("mod.json"), json.getBytes(StandardCharsets.UTF_8));
        return dir;
    }

    private Path codeJar(String fileName, String id, String version, String entryClass, String... classEntries) throws IOException {
        Path jar = tmp.resolve("sheep-mod").resolve(fileName);
        Files.createDirectories(jar.getParent());
        List<String> entries = entryClass == null || entryClass.isEmpty()
                ? new ArrayList<String>() : Arrays.asList(entryClass);
        String eps = entries.isEmpty() ? "" : ", entrypoints:{main:" + toArrayLiteral(entries) + "}";
        writeCodeJar(jar, id, version, eps, classEntries);
        return jar;
    }

    private static String toArrayLiteral(List<String> values) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append("'").append(values.get(i)).append("'");
        }
        return sb.append("]").toString();
    }

    private static void writeCodeJar(Path jar, String id, String version, String extraJson, String... classEntries) throws IOException {
        Files.createDirectories(jar.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("mod.json"));
            String manifest = "{schemaVersion:3, id:'" + id + "', version:'" + version + "'" + extraJson + "}";
            zip.write(manifest.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            for (String entry : classEntries) {
                zip.putNextEntry(new ZipEntry(entry));
                zip.write(new byte[]{(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE});
                zip.closeEntry();
            }
        }
    }

    private static List<String> ids(ModResolution r) {
        List<String> ids = new ArrayList<String>();
        for (int i = 0; i < r.ordered.size(); i++) {
            ids.add(r.ordered.get(i).id);
        }
        return ids;
    }

    @Test
    void rejectsLegacySchemaAndUnknownSchemaVersions() {
        IllegalArgumentException legacy = assertThrows(IllegalArgumentException.class,
                () -> ModManifest.parse(tmp, false, "{schema:2,id:'old.mod',version:'1.0.0'}"));
        assertTrue(legacy.getMessage().contains("legacy schema 2"), legacy.getMessage());
        IllegalArgumentException unsupported = assertThrows(IllegalArgumentException.class,
                () -> ModManifest.parse(tmp, false, "{schemaVersion:99,id:'new.mod',version:'1.0.0'}"));
        assertTrue(unsupported.getMessage().contains("unsupported schemaVersion"), unsupported.getMessage());
        assertThrows(IllegalArgumentException.class,
                () -> ModManifest.parse(tmp, false, "{id:'missing.schema',version:'1.0.0'}"));
        assertThrows(IllegalArgumentException.class,
                () -> ModManifest.parse(tmp, false, "{schemaVersion:3.5,id:'fractional.schema',version:'1.0.0'}"));
    }

    @Test
    void parsesFabricStyleMetadataAndWarnsUnknownFields() throws IOException {
        ModManifest m = ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'meta.demo',version:'1.2.3',name:'Demo',description:'desc',"
                        + "authors:['Alice',{name:'Bob',contact:{email:'b@example.com'}}],"
                        + "contributors:['Carol'],contact:{homepage:'https://example.com'},"
                        + "license:['MIT','Apache-2.0'],icon:'assets/icon.png',environment:'pc',"
                        + "entrypoints:{main:['a.Main'],pc:['a.PcMain']},"
                        + "provides:['alias.demo'],depends:{sheeploader:'>=0.9.0, <2.0.0'},"
                        + "custom:{sheep:{rainfall:true,priority:-2,loadAfter:['mod.other']}},futureField:true}");
        assertEquals(ModManifest.SCHEMA_VERSION, m.schemaVersion);
        assertEquals("meta.demo", m.id);
        assertEquals("desc", m.description);
        assertEquals(2, m.authors.size());
        assertEquals("Alice", m.authors.get(0).name);
        assertEquals("Bob", m.authors.get(1).name);
        assertEquals("Alice, Bob", m.author);
        assertEquals(Arrays.asList("MIT", "Apache-2.0"), m.licenses);
        assertEquals("pc", m.environment);
        assertEquals(Arrays.asList("a.Main", "a.PcMain"), m.entrypointClasses(false));
        assertEquals(Arrays.asList("a.Main"), m.entrypointClasses(true));
        ModManifest shorthand = ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'meta.shorthand',version:'1.0.0',entrypoints:{main:'x.Main'}}");
        assertEquals(Arrays.asList("x.Main"), shorthand.entrypointClasses(false));
        ModManifest adapterEntry = ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'meta.adapter',version:'1.0.0',entrypoints:{main:[{value:'x.Main',adapter:'default'}]}}");
        assertEquals("x.Main", adapterEntry.mainClass);
        assertEquals(Arrays.asList("alias.demo"), m.provides);
        assertTrue(m.rainfall);
        assertEquals(-2, m.priority);
        assertEquals(Arrays.asList("mod.other"), m.loadAfter);
        assertTrue(m.warnings.stream().anyMatch(w -> w.contains("futureField")), m.warnings.toString());
    }

    @Test
    void parsesRainfallEasterEggVariantsUnderCustomSheep() throws IOException {
        assertTrue(ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'easter.direct',name:'8218',version:'1.0.0',custom:{sheep:{rainfall:true}}}").rainfall);
        assertTrue(ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'easter.string',name:'8218',version:'1.0.0',custom:{sheep:{rainfall:'true'}}}").rainfall);
        assertTrue(ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'easter.number',name:'8218',version:'1.0.0',custom:{sheep:{rainfall:1}}}").rainfall);
        assertFalse(ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'easter.false',name:'8218',version:'1.0.0',custom:{sheep:{rainfall:false}}}").rainfall);
    }

    @Test
    void ordersByDependsLoadAfterPriorityAndConfig() throws IOException {
        SheepLog log = newLog();
        dataMod("a", "mod.a", "1.0.0", "");
        dataMod("b", "mod.b", "1.0.0", "custom:{sheep:{loadAfter:['mod.a'], priority:-10}}");
        dataMod("c", "mod.c", "1.0.0", "depends:{'mod.a':'>=1.0.0'}, custom:{sheep:{priority:-20}}");
        dataMod("d", "mod.d", "1.0.0", "custom:{sheep:{loadAfter:['mod.c']}}");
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
        dataMod("b", "mod.b", "1.0.0", "depends:{'mod.a':'*'}");
        dataMod("c", "mod.c", "1.0.0", "");
        dataMod("e", "mod.e", "1.0.0", "");
        Path cfg = tmp.resolve("config.json");
        Files.write(cfg, "{disabled:['mod.a'], order:['mod.e','mod.c']}".getBytes(StandardCharsets.UTF_8));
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
    void rejectsMissingWrongVersionCyclesAndLoaderMismatchButAllowsNoGameField() throws IOException {
        SheepLog log = newLog();
        dataMod("a", "mod.a", "1.0.0", "");
        dataMod("missing", "mod.missing", "1.0.0", "depends:{'mod.nope':'*'}");
        dataMod("wrongver", "mod.wrongver", "1.0.0", "depends:{'mod.a':'>=2.0.0'}");
        dataMod("c1", "mod.c1", "1.0.0", "custom:{sheep:{loadAfter:['mod.c2']}}");
        dataMod("c2", "mod.c2", "1.0.0", "custom:{sheep:{loadAfter:['mod.c1']}}");
        dataMod("cdep", "mod.cdep", "1.0.0", "depends:{'mod.c1':'*'}");
        dataMod("badapi", "mod.badapi", "1.0.0", "depends:{sheeploader:'>=2.0.0'}");
        dataMod("androidonly", "mod.android", "1.0.0", "environment:'android'");
        dataMod("ok", "mod.ok", "1.0.0", "");
        ModResolution r = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), ModConfig.defaults(), log);
        assertEquals(Arrays.asList("mod.a", "mod.ok"), ids(r));
        assertTrue(r.errors.get("mod.missing").contains("missing dependency"), r.errors.toString());
        assertTrue(r.errors.get("mod.wrongver").contains("does not satisfy"), r.errors.toString());
        assertTrue(r.errors.get("mod.c1").contains("cycle"), r.errors.toString());
        assertTrue(r.errors.get("mod.c2").contains("cycle"), r.errors.toString());
        assertTrue(r.errors.containsKey("mod.cdep"));
        assertTrue(r.errors.get("mod.badapi").contains("does not satisfy"), r.errors.toString());
        assertFalse(r.errors.containsKey("mod.android"), "platform-skipped mod must not be an error");
        log.close();
    }

    @Test
    void resolvesProvidesOrRangesRecursiveDependenciesAndOptionalKinds() throws IOException {
        SheepLog log = newLog();
        dataMod("provider", "mod.provider", "1.5.0", "provides:['alias.mod']");
        dataMod("consumer", "mod.consumer", "1.0.0",
                "depends:{'alias.mod':['>=2.0.0','>=1.0.0 <2.0.0']}, recommends:{'mod.none':'*'}, suggests:{'mod.other':'*'}");
        dataMod("rec", "mod.rec", "1.0.0", "recommends:{'mod.provider':'>=1.0.0'}, suggests:{'mod.provider':'>=2.0.0'}");
        ModResolution r = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), ModConfig.defaults(), log);
        assertEquals(Arrays.asList("mod.provider", "mod.consumer", "mod.rec"), ids(r));
        assertTrue(r.errors.isEmpty(), r.errors.toString());
        log.close();
    }

    @Test
    void rejectsBreaksAndConflictsAndReportsDisabledDependency() throws IOException {
        SheepLog log = newLog();
        dataMod("target", "mod.target", "1.2.0", "");
        dataMod("declarer", "mod.declarer", "1.0.0", "conflicts:{'mod.target':'>=1.0.0'}");
        dataMod("deeper", "mod.deeper", "1.0.0", "depends:{'mod.declarer':'>=1.0.0'}");
        dataMod("breaker", "mod.breaker", "1.0.0", "breaks:{'mod.target':'>=1.0.0 <2.0.0'}");
        dataMod("outsider", "mod.outsider", "1.0.0", "conflicts:{'mod.target':'>=2.0.0'}");
        ModResolution r = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), ModConfig.defaults(), log);
        assertEquals(Arrays.asList("mod.outsider", "mod.target"), ids(r));
        assertTrue(r.errors.get("mod.declarer").contains("conflicts with 'mod.target'"), r.errors.toString());
        assertTrue(r.errors.get("mod.breaker").contains("breaks with 'mod.target'"), r.errors.toString());
        assertTrue(r.errors.get("mod.deeper").contains("dependency 'mod.declarer' is disabled"), r.errors.toString());
        assertNull(r.errors.get("mod.outsider"));
        log.close();

        // Breaks/conflicts are snapshot-based so mutual declarations disable both sides.
        Path home2 = tmp.resolve("mutual/sheep-mod");
        Files.createDirectories(home2.resolve("a"));
        Files.createDirectories(home2.resolve("b"));
        Files.write(home2.resolve("a/mod.json"),
                "{schemaVersion:3,id:'mod.a',version:'1.0.0',conflicts:{'mod.b':'*'}}".getBytes(StandardCharsets.UTF_8));
        Files.write(home2.resolve("b/mod.json"),
                "{schemaVersion:3,id:'mod.b',version:'1.0.0',breaks:{'mod.a':'*'}}".getBytes(StandardCharsets.UTF_8));
        ModResolution mutual = ModResolver.resolve(home2, adapter(), ModConfig.defaults(), log);
        assertTrue(mutual.ordered.isEmpty());
        assertTrue(mutual.errors.get("mod.a").contains("conflicts with 'mod.b'"), mutual.errors.toString());
        assertTrue(mutual.errors.get("mod.b").contains("breaks with 'mod.a'"), mutual.errors.toString());
        log.close();
    }

    @Test
    void invalidVersionRangeDisablesOnlyThatModWithoutCrashingResolver() throws IOException {
        SheepLog log = newLog();
        dataMod("ok", "mod.ok", "1.0.0", "");
        dataMod("badrange", "mod.badrange", "1.0.0", "depends:{'mod.ok':'>=abc'}");
        ModResolution r = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), ModConfig.defaults(), log);
        assertEquals(Arrays.asList("mod.ok"), ids(r));
        assertTrue(r.errors.get("badrange").contains("invalid version range"), r.errors.toString());
        log.close();
    }

    @Test
    void validatesCodeJarsMultipleEntrypointsAndDuplicateClasses() throws IOException {
        SheepLog log = newLog();
        Path good = tmp.resolve("sheep-mod/good-code.jar");
        writeCodeJar(good, "code.good", "1.0.0",
                ",entrypoints:{main:['com.example.Good','com.example.Second']}",
                "com/example/Good.class", "com/example/Second.class");
        codeJar("dup-code.jar", "code.zzdup", "1.0.0", "com.example.Dup", "com/example/Dup.class", "com/example/Good.class");
        codeJar("api-bundler.jar", "code.apibad", "1.0.0", "com.example.Bad", "com/example/Bad.class", "sheep/api/SheepMod.class");
        codeJar("missing-entry.jar", "code.missing", "1.0.0", "com.example.NotThere", "com/example/Other.class");
        Path broken = tmp.resolve("sheep-mod/broken-dir");
        Files.createDirectories(broken);
        Files.write(broken.resolve("mod.json"), "{schemaVersion:3,id:'bad id!', version:'1.0.0'}".getBytes(StandardCharsets.UTF_8));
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
            zip.write("{schemaVersion:3,id:'mixin.only',version:'1.0.0',mixins:[{config:'mixin.only.mixins.json',environment:'pc'}]}".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("mixin.only.mixins.json"));
            zip.write("{}".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("com/example/mixin/MyMixin.class"));
            zip.write(new byte[]{(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE});
            zip.closeEntry();
        }
        Path bad = tmp.resolve("sheep-mod/mixin-missing.jar");
        writeCodeJar(bad, "mixin.missing", "1.0.0",
                ",mixins:[{config:'missing.mixins.json',environment:'pc'}]", "com/example/Nope.class");
        ModResolution r = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), ModConfig.defaults(), log);
        assertTrue(ids(r).contains("mixin.only"), r.errors.toString());
        assertTrue(r.errors.get("mixin.missing").contains("mixin config 'missing.mixins.json' was not found"), r.errors.toString());
        log.close();
    }

    @Test
    void supportsNestedJarsForDirectoryAndArchiveMods() throws IOException {
        SheepLog log = newLog();
        Path mod = tmp.resolve("sheep-mod/nested-mod");
        Files.createDirectories(mod.resolve("nested"));
        Files.write(mod.resolve("mod.json"),
                "{schemaVersion:3,id:'mod.nested',version:'1.0.0',entrypoints:{main:['com.example.Extra']},jars:[{file:'nested/extra.jar'}]}"
                        .getBytes(StandardCharsets.UTF_8));
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(mod.resolve("nested/extra.jar")))) {
            zip.putNextEntry(new ZipEntry("com/example/Extra.class"));
            zip.write(new byte[]{(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE});
            zip.closeEntry();
        }
        Path archive = tmp.resolve("sheep-mod/nested-archive.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive))) {
            zip.putNextEntry(new ZipEntry("mod.json"));
            zip.write("{schemaVersion:3,id:'mod.nested.archive',version:'1.0.0',entrypoints:{main:['com.example.Arch']},jars:[{file:'lib/inner.jar'}]}"
                    .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("lib/inner.jar"));
            zip.write(jarBytesWithClass("com/example/Arch.class"));
            zip.closeEntry();
        }
        ModResolution r = ModResolver.resolve(tmp.resolve("sheep-mod"), adapter(), ModConfig.defaults(), log);
        assertEquals(Arrays.asList("mod.nested", "mod.nested.archive"), ids(r));
        assertTrue(r.errors.isEmpty(), r.errors.toString());
        assertTrue(Files.isRegularFile(mod.resolve("nested/extra.jar")));
        Path cacheDir = tmp.resolve("sheep-mod/.sheep/cache/nested/mod.nested.archive");
        assertTrue(Files.isDirectory(cacheDir), cacheDir.toString());
        try (java.nio.file.DirectoryStream<Path> stream = Files.newDirectoryStream(cacheDir)) {
            assertTrue(stream.iterator().hasNext(), "nested archive jar should be extracted");
        }
        log.close();
    }

    private static byte[] jarBytesWithClass(String classEntry) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry(classEntry));
            zip.write(new byte[]{(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE});
            zip.closeEntry();
        }
        return out.toByteArray();
    }

    @Test
    void resolveAndroidRejectsNestedJarsWithPackModHint() throws IOException {
        SheepLog log = newLog();
        Path mod = tmp.resolve("sheep-mod/nested-mod");
        Files.createDirectories(mod.resolve("nested"));
        Files.write(mod.resolve("mod.json"),
                "{schemaVersion:3,id:'mod.nested',version:'1.0.0',jars:[{file:'nested/extra.jar'}]}"
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(mod.resolve("nested/extra.jar"), jarBytesWithClass("com/example/Extra.class"));
        ModResolution r = ModResolver.resolveAndroid(tmp.resolve("sheep-mod"), adapter(), ModConfig.defaults(), log);
        assertTrue(r.errors.get("mod.nested").contains("nested jars are not supported on Android"), r.errors.toString());
        assertTrue(r.errors.get("mod.nested").contains("pack-mod"), r.errors.toString());
        log.close();
    }

    @Test
    void resolveAndroidRejectsActiveMixinButIgnoresPcOnlyMixinForDexMod() throws IOException {
        SheepLog log = newLog();
        Path home = tmp.resolve("sheep-mod");
        Files.createDirectories(home);
        Path bad = home.resolve("mixin-android.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(bad))) {
            zip.putNextEntry(new ZipEntry("mod.json"));
            zip.write("{schemaVersion:3,id:'mixin.android',version:'1.0.0',environment:'*',mixins:[{config:'m.json',environment:'*'}],entrypoints:{main:['a.B']}}"
                    .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("m.json"));
            zip.write("{}".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("classes.dex"));
            zip.write("dex-ok".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        Path pcOnly = home.resolve("mixin-pc-only.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(pcOnly))) {
            zip.putNextEntry(new ZipEntry("mod.json"));
            zip.write("{schemaVersion:3,id:'mixin.pconly',version:'1.0.0',environment:'pc',mixins:[{config:'m.json',environment:'pc'}],entrypoints:{main:['a.B']}}"
                    .getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("m.json"));
            zip.write("{}".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("classes.dex"));
            zip.write("dex-ok".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        ModResolution r = ModResolver.resolveAndroid(home, adapter(), ModConfig.defaults(), log);
        assertTrue(r.errors.get("mixin.android").contains("Mixin configs are not supported on Android"), r.errors.toString());
        assertFalse(r.errors.containsKey("mixin.pconly"), r.errors.toString());
        log.close();
    }

    @Test
    void ignoresJarFilesWithExtraSuffixesAfterJar() throws IOException {
        Path sheepHome = tmp.resolve("sheep-mod");
        SheepLog log = newLog();
        dataMod("folder-mod", "mod.folder", "1.0.0", "");
        Path goodJar = codeJar("good.jar", "mod.good", "1.0.0", "com.example.Good", "com/example/Good.class");
        for (String name : new String[]{"disabled.jar.xxx", "backup.jar.bak", "old.jar.disabled", "renamed.JAR.xxx"}) {
            Path fake = sheepHome.resolve(name);
            try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(fake))) {
                zip.putNextEntry(new ZipEntry("mod.json"));
                zip.write(("{schemaVersion:3,id:'fake." + name.replace('.', '_') + "', version:'1.0.0'}").getBytes(StandardCharsets.UTF_8));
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
                "custom:{sheep:{embeddedCode:{jar:'lib/tool.jar', entry:'com.example.Tool', method:'run'}}}");
        Files.createDirectories(good.resolve("lib"));
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(good.resolve("lib/tool.jar")))) {
            zip.putNextEntry(new ZipEntry("META-INF/MANIFEST.MF"));
            zip.write("Manifest-Version: 1.0\n\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        dataMod("embedded-missing", "mod.embedded.missing", "1.0.0",
                "custom:{sheep:{embeddedCode:{jar:'lib/none.jar', entry:'com.example.Tool'}}}");
        Path dexOnly = dataMod("embedded-dex", "mod.embedded.dex", "1.0.0",
                "custom:{sheep:{embeddedCode:{dex:'lib/tool.dex', entry:'com.example.Tool'}}}");
        Files.createDirectories(dexOnly.resolve("lib"));
        Files.write(dexOnly.resolve("lib/tool.dex"), "dex\n035\0".getBytes(StandardCharsets.ISO_8859_1));
        Path badJar = dataMod("embedded-bad", "mod.embedded.bad", "1.0.0",
                "custom:{sheep:{embeddedCode:{jar:'lib/tool.jar'}}}");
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
                "{schemaVersion:3,id:'embed.parse', version:'1.0.0', custom:{sheep:{embeddedCode:{jar:'lib/tool.jar', entry:'a.b.Tool', method:'run'}}}}");
        assertTrue(m.hasEmbeddedCode());
        assertEquals("lib/tool.jar", m.embeddedJar);
        assertEquals("a.b.Tool", m.embeddedEntry);
        assertEquals("run", m.embeddedMethod);
        assertFalse(ModManifest.parse(tmp, false, "{schemaVersion:3,id:'embed.none', version:'1.0.0'}").hasEmbeddedCode());
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'embed.badpath', version:'1.0.0', custom:{sheep:{embeddedCode:{jar:'../tool.jar'}}}}"));
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'embed.dexnoentry', version:'1.0.0', custom:{sheep:{embeddedCode:{dex:'lib/tool.dex'}}}}"));
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'embed.empty', version:'1.0.0', custom:{sheep:{embeddedCode:{}}}}"));
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'embed.badentry', version:'1.0.0', custom:{sheep:{embeddedCode:{jar:'lib/tool.jar', entry:'bad class'}}}}"));
    }

    @Test
    void parsesConflictsDeclarationAndRejectsInvalidForms() throws IOException {
        ModManifest map = ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'conflict.map', version:'1.0.0', conflicts:{'other.mod':'>=1.0.0'}}");
        assertEquals(Arrays.asList(">=1.0.0"), map.conflicts.get("other.mod"));
        ModManifest list = ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'conflict.list', version:'1.0.0', conflicts:{'other.mod':['>=1.0.0','<0.5.0']}}");
        assertEquals(Arrays.asList(">=1.0.0", "<0.5.0"), list.conflicts.get("other.mod"));
        assertTrue(ModManifest.parse(tmp, false, "{schemaVersion:3,id:'conflict.none', version:'1.0.0'}").conflicts.isEmpty());
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'conflict.self', version:'1.0.0', conflicts:{'conflict.self':'*'}}"));
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'conflict.badid', version:'1.0.0', conflicts:{'Bad ID':'*'}}"));
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'conflict.badrange', version:'1.0.0', conflicts:{'mod.x':' '}}"));
        assertThrows(IllegalArgumentException.class, () -> ModManifest.parse(tmp, false,
                "{schemaVersion:3,id:'conflict.badtype', version:'1.0.0', conflicts:123}"));
    }

    @Test
    void verifiesOptionalDetachedSignaturesAndRejectsTamperedSignedMods() throws Exception {
        Path signed = dataMod("signed", "mod.signed", "1.0.0", "authors:['Alice']");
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

        Files.write(signed.resolve("mod.json"),
                "{schemaVersion:3,id:'mod.signed',version:'1.0.0',authors:['Alice'],name:'tampered'}".getBytes(StandardCharsets.UTF_8));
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
