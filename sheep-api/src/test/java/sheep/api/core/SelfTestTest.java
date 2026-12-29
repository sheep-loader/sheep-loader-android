package sheep.api.core;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.api.SheepApi;
import sheep.api.event.FrameEvent;
import sheep.loader.api.LoaderContext;
import sheep.loader.api.LoaderInfo;
import sheep.loader.api.ModInfo;
import sheep.loader.api.SheepLogger;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SelfTestTest {
    @TempDir
    Path tmp;

    private static final class QuietLogger implements SheepLogger {
        @Override public void info(String message) {}
        @Override public void warn(String message) {}
        @Override public void error(String message) {}
        @Override public void error(String message, Throwable cause) {}
    }

    @BeforeEach
    void resetRuntimeForTest() {
        sheep.loader.api.GameHooks.clear();
        SheepApiRuntime.resetForTests();
    }

    @Test
    void selfTestWritesJsonReportAndPassesCoreChecks() throws Exception {
        if (SheepApiRuntime.get() == null) {
            final ModInfo mod = new ModInfo("sheep.api", "Sheep API", "test", tmp, false);
            final LoaderInfo info = new LoaderInfo() {
                @Override public String loaderVersion() { return "test"; }
                @Override public String adapterId() { return "test"; }
                @Override public String gameVersion() { return "test"; }
                @Override public Path gameRoot() { return tmp; }
                @Override public Path sheepHome() { return tmp.resolve("sheep-mod"); }
            };
            SheepApiRuntime.init(new LoaderContext() {
                @Override public ModInfo mod() { return mod; }
                @Override public SheepLogger logger() { return new QuietLogger(); }
                @Override public Path configDir() { return tmp.resolve("config/sheep.api"); }
                @Override public LoaderInfo loader() { return info; }
                @Override public void runOnMainThread(Runnable task) { task.run(); }
                @Override public boolean isModLoaded(String id) { return "sheep.api".equals(id); }
                @Override public ModInfo modInfo(String id) { return "sheep.api".equals(id) ? mod : null; }
                @Override public List<ModInfo> loadedMods() { return Arrays.asList(mod); }
            });
        }
        // Ensure the report path exists even if an earlier test's temp dir was cleaned.
        Path home = java.nio.file.Paths.get(SheepApi.sheepHome().toString());
        java.nio.file.Files.createDirectories(home);
        SelfTest.Result r = SheepApi.runSelfTest();
        assertTrue(r.checks.size() >= 8, r.summary());
        assertTrue(r.ok(), r.summary());
        assertNotNull(r.reportPath);
        assertTrue(Files.isRegularFile(r.reportPath));
        String json = new String(Files.readAllBytes(r.reportPath), java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(json.contains("sheep-selftest"));
        assertTrue(json.contains("\"ok\": true"), json);
    }
}
