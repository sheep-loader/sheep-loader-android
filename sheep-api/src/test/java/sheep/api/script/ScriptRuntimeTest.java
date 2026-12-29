package sheep.api.script;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.api.core.SheepApiRuntime;
import sheep.api.event.FrameEvent;
import sheep.api.ui.ScreenIds;
import sheep.loader.api.GameHooks;
import sheep.loader.api.LoaderContext;
import sheep.loader.api.LoaderInfo;
import sheep.loader.api.ModInfo;
import sheep.loader.api.SheepLogger;

import javax.script.ScriptEngine;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScriptRuntimeTest {
    @TempDir
    Path tmp;

    private static final class CaptureLogger implements SheepLogger {
        final List<String> lines = new ArrayList<String>();
        final List<String> errors = new ArrayList<String>();
        @Override public void info(String message) { lines.add(message); }
        @Override public void warn(String message) { lines.add("WARN " + message); }
        @Override public void error(String message) { errors.add(message); }
        @Override public void error(String message, Throwable cause) { errors.add(message + " :: " + cause); }
    }

    @BeforeEach
    void resetRuntimeForTest() {
        GameHooks.clear();
        SheepApiRuntime.resetForTests();
    }

    private void ensureRuntime(final Path root, final CaptureLogger logger) {
        if (SheepApiRuntime.get() != null) return;
        final ModInfo apiMod = new ModInfo("sheep.api", "Sheep API", "test", root, false);
        final LoaderInfo info = new LoaderInfo() {
            @Override public String loaderVersion() { return "test"; }
            @Override public String adapterId() { return "test"; }
            @Override public String gameVersion() { return "test"; }
            @Override public Path gameRoot() { return root; }
            @Override public Path sheepHome() { return root.resolve("sheep-mod"); }
        };
        LoaderContext ctx = new LoaderContext() {
            @Override public ModInfo mod() { return apiMod; }
            @Override public SheepLogger logger() { return logger; }
            @Override public Path configDir() { return root.resolve(".sheep/config/sheep.api"); }
            @Override public LoaderInfo loader() { return info; }
            @Override public void runOnMainThread(Runnable task) { task.run(); }
            @Override public boolean isModLoaded(String id) { return "sheep.api".equals(id); }
            @Override public ModInfo modInfo(String id) { return "sheep.api".equals(id) ? apiMod : null; }
            @Override public List<ModInfo> loadedMods() { return Arrays.asList(apiMod); }
        };
        SheepApiRuntime.init(ctx);
        logger.lines.clear();
        logger.errors.clear();
    }

    @Test
    void manifestScriptsReadsDirectoryAndJar() throws Exception {
        Path dir = tmp.resolve("script-mod");
        Files.createDirectories(dir);
        Files.write(dir.resolve("mod.json"),
                "{\"schemaVersion\":3,\"id\":\"test.script\",\"custom\":{\"sheep\":{\"scripts\":[\"main.js\",\"extra.js\"]}}}"
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(dir.resolve("main.js"), "Sheep.log('hi');".getBytes(StandardCharsets.UTF_8));
        ModInfo dirInfo = new ModInfo("test.script", "Script Mod", "1.0.0", dir, false);
        assertEquals(Arrays.asList("main.js", "extra.js"), ScriptRuntime.manifestScripts(dirInfo));
        assertEquals("Sheep.log('hi');", ScriptRuntime.readResourceText(dirInfo, "main.js"));
        assertThrows(java.io.IOException.class, () -> ScriptRuntime.readResourceBytes(dirInfo, "../escape.js"));

        Path nested = tmp.resolve("nested-script-mod");
        Files.createDirectories(nested.resolve("scripts"));
        Files.write(nested.resolve("mod.json"),
                "{\"schemaVersion\":3,\"id\":\"test.nested\",\"custom\":{\"sheep\":{\"scripts\":[\"scripts/main.js\"]}}}"
                        .getBytes(StandardCharsets.UTF_8));
        Files.write(nested.resolve("scripts/main.js"), "Sheep.log('nested');".getBytes(StandardCharsets.UTF_8));
        ModInfo nestedInfo = new ModInfo("test.nested", "Nested Script Mod", "1.0.0", nested, false);
        assertEquals(Arrays.asList("scripts/main.js"), ScriptRuntime.manifestScripts(nestedInfo));
        assertEquals("Sheep.log('nested');", ScriptRuntime.readResourceText(nestedInfo, "scripts/main.js"));

        Path jar = tmp.resolve("script-mod.jar");
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(Files.newOutputStream(jar))) {
            z.putNextEntry(new java.util.zip.ZipEntry("mod.json"));
            z.write("{\"schemaVersion\":3,\"id\":\"test.script.jar\",\"custom\":{\"sheep\":{\"scripts\":\"main.js\"}}}".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new java.util.zip.ZipEntry("main.js"));
            z.write("Sheep.log('from jar');".getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
        ModInfo jarInfo = new ModInfo("test.script.jar", "Script Mod Jar", "1.0.0", jar, true);
        assertEquals(Arrays.asList("main.js"), ScriptRuntime.manifestScripts(jarInfo));
        assertEquals("Sheep.log('from jar');", ScriptRuntime.readResourceText(jarInfo, "main.js"));
    }

    @Test
    void javascriptScriptRegistersEventsAndCancels() throws Exception {
        CaptureLogger logger = new CaptureLogger();
        ensureRuntime(tmp, logger);
        ScriptEngine engine = ScriptRuntime.createEngine();
        assertNotNull(engine, "Nashorn test engine should be available on the test classpath");
        ScriptFacade facade = new ScriptFacade("test.script", "main.js", logger);
        engine.put("Sheep", facade);
        engine.eval(""
                + "Sheep.on('frame', function (e) { Sheep.log('frame:' + e.frame()); });\n"
                + "Sheep.on('warDeclare', function (e) { e.cancel(); Sheep.log('war:' + e.attackerCivId() + '>' + e.defenderCivId()); });\n"
                + "Sheep.log('loaded:' + Sheep.modId());\n");
        assertTrue(logger.lines.stream().anyMatch(s -> s.contains("loaded:test.script")), logger.lines.toString());
        sheep.api.SheepApi.events().post(new FrameEvent(42));
        assertTrue(logger.lines.stream().anyMatch(s -> s.contains("frame:42")), logger.lines.toString());
        assertTrue(GameHooks.fireCancellable(GameHooks.WAR_DECLARE_BEFORE, 7, 8));
        assertTrue(logger.lines.stream().anyMatch(s -> s.contains("war:7>8")), logger.lines.toString());
        facade.dispose();
        assertFalse(GameHooks.fireCancellable(GameHooks.WAR_DECLARE_BEFORE, 7, 8));
        assertTrue(logger.errors.isEmpty(), logger.errors.toString());
    }

    @Test
    void scriptFacadeQuotasAndDiagnosticsAreEnforced() throws Exception {
        CaptureLogger logger = new CaptureLogger();
        ensureRuntime(tmp, logger);
        ScriptFacade facade = new ScriptFacade("test.quota", "main.js", logger, 1, 1, 2);
        facade.log("one");
        facade.log("two");
        facade.log("three");
        assertTrue(logger.lines.contains("[script:test.quota:main.js] one"), logger.lines.toString());
        assertTrue(logger.lines.contains("[script:test.quota:main.js] two"), logger.lines.toString());
        assertFalse(logger.lines.contains("[script:test.quota:main.js] three"), logger.lines.toString());
        assertTrue(logger.lines.stream().anyMatch(s -> s.contains("log quota exceeded")), logger.lines.toString());

        sheep.api.event.Subscription sub = facade.on("frame", new java.util.function.Consumer<Object>() {
            @Override public void accept(Object event) { }
        });
        assertEquals(1, facade.listenerCount());
        assertThrows(IllegalStateException.class, () -> facade.on("frame", new java.util.function.Consumer<Object>() {
            @Override public void accept(Object event) { }
        }));
        sub.close();
        assertEquals(0, facade.listenerCount());
        sheep.api.event.Subscription sub2 = facade.on("frame", new java.util.function.Consumer<Object>() {
            @Override public void accept(Object event) { }
        });
        assertEquals(1, facade.listenerCount());

        sheep.api.core.Scheduler.Cancellable task = facade.scheduleFrames(2, new Runnable() {
            @Override public void run() { }
        });
        assertEquals(1, facade.scheduleCount());
        assertThrows(IllegalStateException.class, () -> facade.scheduleFrames(2, new Runnable() {
            @Override public void run() { }
        }));
        task.cancel();

        facade.error("boom");
        assertEquals(1, facade.errorCount());
        assertEquals("boom", facade.lastError());
        assertTrue(ScriptRuntime.diagnosticsSummary().contains("active=0"), ScriptRuntime.diagnosticsSummary());
        facade.dispose();
        assertEquals(0, facade.listenerCount());
        sub2.close();
    }

    @Test
    void sandboxEngineBlocksDangerousJavaTypes() throws Exception {
        CaptureLogger logger = new CaptureLogger();
        ensureRuntime(tmp, logger);
        ScriptEngine engine = ScriptRuntime.createSandboxEngine();
        assertNotNull(engine, "sandboxed Nashorn engine should be available in tests");
        ScriptFacade facade = new ScriptFacade("test.sandbox", "sandbox.js", logger);
        engine.put("Sheep", facade);
        engine.eval("var ok = Java.type('java.lang.Math').max(2, 5);\n"
                + "Sheep.log('math:' + ok);\n"
                + "try { Java.type('java.io.File'); Sheep.log('BYPASS'); } catch (e) { Sheep.log('blocked'); }\n");
        assertTrue(logger.lines.stream().anyMatch(s -> s.contains("math:5")), logger.lines.toString());
        assertTrue(logger.lines.stream().anyMatch(s -> s.contains("blocked")), logger.lines.toString());
        assertFalse(logger.lines.stream().anyMatch(s -> s.contains("BYPASS")), logger.lines.toString());
        facade.dispose();
    }
}
