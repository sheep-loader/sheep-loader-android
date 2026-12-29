package sheep.loader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.loader.cli.SheepCli;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class SheepCliTest {
    @TempDir
    Path tmp;

    private static String runCheck(Path mod, Path gameDir) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        int code = SheepCli.checkMod(mod, gameDir, new PrintStream(bytes));
        return code + "\n" + new String(bytes.toByteArray(), StandardCharsets.UTF_8);
    }

    @Test
    void checkModValidatesDirectoryAndJarMods() throws IOException {
        Path dir = tmp.resolve("mods/ok-dir");
        Files.createDirectories(dir.resolve("game/sheep_example"));
        Files.write(dir.resolve("mod.json"), "{schemaVersion:3,id:'ok.dir', name:'OK Dir', version:'1.2.3'}"
                .getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("game/sheep_example/README.txt"), "hi".getBytes(StandardCharsets.UTF_8));
        String out = runCheck(dir, null);
        assertTrue(out.startsWith("0\n"), out);
        assertTrue(out.contains("Result: OK"), out);
        assertTrue(out.contains("resources   : 1"), out);

        Path jar = tmp.resolve("mods/ok.jar");
        Files.createDirectories(jar.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            put(zip, "mod.json", "{schemaVersion:3,id:'ok.jar', version:'1.0.0', entrypoints:{main:['com.example.Missing']}}");
            put(zip, "com/example/Other.class", "not-a-class");
        }
        String bad = runCheck(jar, null);
        assertTrue(bad.startsWith("1\n"), bad);
        assertTrue(bad.contains("entrypoint class com.example.Missing was not found"), bad);

        Path fakeJar = tmp.resolve("mods/renamed.jar.xxx");
        Files.createDirectories(fakeJar.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(fakeJar))) {
            put(zip, "mod.json", "{schemaVersion:3,id:'fake.jar', version:'1.0.0'}");
        }
        String fakeOut = runCheck(fakeJar, null);
        assertTrue(fakeOut.startsWith("1\n"), fakeOut);
        assertTrue(fakeOut.contains("Unsupported mod package extension"), fakeOut);

        Path brokenDir = tmp.resolve("mods/broken");
        Files.createDirectories(brokenDir);
        Files.write(brokenDir.resolve("mod.json"), "{schemaVersion:3,id:'bad id!', version:'1.0.0'}".getBytes(StandardCharsets.UTF_8));
        String broken = runCheck(brokenDir, null);
        assertTrue(broken.startsWith("1\n"), broken);
    }

    @Test
    void checkModValidatesDeclaredScriptAndRuleFiles() throws IOException {
        Path scriptOk = tmp.resolve("mods/script-ok");
        Files.createDirectories(scriptOk.resolve("scripts"));
        Files.write(scriptOk.resolve("mod.json"),
                "{schemaVersion:3,id:'script.ok', version:'1.0.0', custom:{sheep:{scripts:['scripts/main.js']}}}".getBytes(StandardCharsets.UTF_8));
        Files.write(scriptOk.resolve("scripts/main.js"), "Sheep.log('ok');".getBytes(StandardCharsets.UTF_8));
        String okOut = runCheck(scriptOk, null);
        assertTrue(okOut.startsWith("0\n"), okOut);
        assertTrue(okOut.contains("Result: OK"), okOut);

        // Script paths are relative to the mod root; the old docs example ("main.js")
        // while placing the file under scripts/ must be reported instead of silently skipped.
        Path scriptBad = tmp.resolve("mods/script-bad");
        Files.createDirectories(scriptBad.resolve("scripts"));
        Files.write(scriptBad.resolve("mod.json"),
                "{schemaVersion:3,id:'script.bad', version:'1.0.0', custom:{sheep:{scripts:['main.js']}}}".getBytes(StandardCharsets.UTF_8));
        Files.write(scriptBad.resolve("scripts/main.js"), "Sheep.log('bad');".getBytes(StandardCharsets.UTF_8));
        String badOut = runCheck(scriptBad, null);
        assertTrue(badOut.startsWith("1\n"), badOut);
        assertTrue(badOut.contains("script file not found in mod: main.js"), badOut);
        assertTrue(badOut.contains("scripts/main.js"), badOut);

        Path rulesBad = tmp.resolve("mods/rules-bad");
        Files.createDirectories(rulesBad.resolve("rules"));
        Files.write(rulesBad.resolve("mod.json"),
                "{schemaVersion:3,id:'rules.bad', version:'1.0.0', custom:{sheep:{rules:['rules/main.json']}}}".getBytes(StandardCharsets.UTF_8));
        Files.write(rulesBad.resolve("rules/main.json"), "{not json".getBytes(StandardCharsets.UTF_8));
        String rulesOut = runCheck(rulesBad, null);
        assertTrue(rulesOut.startsWith("1\n"), rulesOut);
        assertTrue(rulesOut.contains("rule file rules/main.json is not valid JSON"), rulesOut);
    }

    @Test
    void checkModValidatesNestedJars() throws IOException {
        Path dir = tmp.resolve("mods/nested-dir");
        Files.createDirectories(dir.resolve("nested"));
        Files.write(dir.resolve("mod.json"),
                "{schemaVersion:3,id:'nested.dir', version:'1.0.0', entrypoints:{main:['com.example.Extra']}, jars:[{file:'nested/extra.jar'}]}"
                        .getBytes(StandardCharsets.UTF_8));
        Path inner = dir.resolve("nested/extra.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(inner))) {
            put(zip, "com/example/Extra.class", "not-a-class");
        }
        String dirOut = runCheck(dir, null);
        assertTrue(dirOut.startsWith("0\n"), dirOut);
        assertTrue(dirOut.contains("Result: OK"), dirOut);

        Path jar = tmp.resolve("mods/nested-archive.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            put(zip, "mod.json", "{schemaVersion:3,id:'nested.jar', version:'1.0.0', entrypoints:{main:['com.example.Arch']}, jars:[{file:'lib/inner.jar'}]}");
            java.io.ByteArrayOutputStream innerBytes = new java.io.ByteArrayOutputStream();
            try (ZipOutputStream iz = new ZipOutputStream(innerBytes)) {
                put(iz, "com/example/Arch.class", "not-a-class");
            }
            putBytes(zip, "lib/inner.jar", innerBytes.toByteArray());
        }
        String jarOut = runCheck(jar, null);
        assertTrue(jarOut.startsWith("0\n"), jarOut);
        assertTrue(jarOut.contains("Result: OK"), jarOut);
    }

    @Test
    void checkModMissingPathReturnsProblem() {
        String out = runCheck(tmp.resolve("does-not-exist"), null);
        assertTrue(out.startsWith("1\n"), out);
        assertTrue(out.contains("does not exist"), out);
    }

    private static void put(ZipOutputStream zip, String name, String text) throws IOException {
        putBytes(zip, name, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void putBytes(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }
}
