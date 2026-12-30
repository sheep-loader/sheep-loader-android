package sheep.api.save;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.api.SheepApi;
import sheep.api.core.SheepApiRuntime;
import sheep.api.event.SaveDataEvent;
import sheep.api.event.Subscription;
import sheep.loader.api.GameHooks;
import sheep.loader.api.LoaderContext;
import sheep.loader.api.LoaderInfo;
import sheep.loader.api.ModInfo;
import sheep.loader.api.SheepLogger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SaveFailureEventTest {
    @TempDir
    Path tmp;

    @BeforeEach
    void setUp() {
        SheepApiRuntime.resetForTests();
        SaveData.clearInstancesForTests();
    }

    @AfterEach
    void tearDown() {
        SheepApiRuntime.resetForTests();
        SaveData.clearInstancesForTests();
    }

    @Test
    void gameHookSaveFailedReachesSidecarEventWithCauseAndSlot() {
        final ModInfo mod = new ModInfo("sheep.api", "Sheep API", "test", tmp, false);
        final LoaderInfo info = new LoaderInfo() {
            @Override public String loaderVersion() { return "test"; }
            @Override public String adapterId() { return "test"; }
            @Override public String gameVersion() { return "test"; }
            @Override public Path gameRoot() { return tmp; }
            @Override public Path sheepHome() { return tmp.resolve("sheep-mod"); }
        };
        SheepLogger log = new SheepLogger() {
            @Override public void info(String message) { }
            @Override public void warn(String message) { }
            @Override public void error(String message) { }
            @Override public void error(String message, Throwable cause) { }
        };
        SheepApiRuntime.init(new LoaderContext() {
            @Override public ModInfo mod() { return mod; }
            @Override public SheepLogger logger() { return log; }
            @Override public Path configDir() { return tmp.resolve("config/sheep.api"); }
            @Override public LoaderInfo loader() { return info; }
            @Override public void runOnMainThread(Runnable task) { task.run(); }
            @Override public boolean isModLoaded(String id) { return "sheep.api".equals(id); }
            @Override public ModInfo modInfo(String id) { return "sheep.api".equals(id) ? mod : null; }
            @Override public List<ModInfo> loadedMods() { return Collections.singletonList(mod); }
        });

        SaveData.forMod("mod.alpha").set("k", "v");
        final List<SaveDataEvent> events = new ArrayList<SaveDataEvent>();
        Subscription sub = SheepApi.events().on(SaveDataEvent.class, events::add);
        IOException failure = new IOException("disk full");
        GameHooks.fire(GameHooks.SAVE_FAILED, failure, "slot-7");
        sub.close();

        assertEquals(1, events.size());
        SaveDataEvent e = events.get(0);
        assertTrue(e.isSaveFailure());
        assertEquals("mod.alpha", e.modId());
        assertEquals("slot-7", e.slotKey());
        assertSame(failure, e.error());
        assertTrue(e.errorMessage().contains("disk full"));
        assertEquals("slot-7", SaveDataStore.currentSlot());
        assertTrue(Arrays.asList(GameHooks.SAVE_FAILED).contains("save.failed"));
    }
}
