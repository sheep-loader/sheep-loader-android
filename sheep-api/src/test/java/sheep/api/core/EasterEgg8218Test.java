package sheep.api.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.api.ui.impl.UiRuntime;
import sheep.loader.api.LoaderContext;
import sheep.loader.api.LoaderInfo;
import sheep.loader.api.ModInfo;
import sheep.loader.api.SheepLogger;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EasterEgg8218Test {
    @TempDir
    Path tmp;

    private static final class QuietLogger implements SheepLogger {
        @Override public void info(String message) {}
        @Override public void warn(String message) {}
        @Override public void error(String message) {}
        @Override public void error(String message, Throwable cause) {}
    }

    private LoaderContext context(final ModInfo... extraMods) {
        final ModInfo api = new ModInfo("sheep.api", "Sheep API", "test", tmp, false);
        final List<ModInfo> loaded = new ArrayList<ModInfo>();
        loaded.add(api);
        if (extraMods != null) {
            loaded.addAll(Arrays.asList(extraMods));
        }
        final LoaderInfo info = new LoaderInfo() {
            @Override public String loaderVersion() { return "test"; }
            @Override public String adapterId() { return "test-adapter"; }
            @Override public String gameVersion() { return "test-game"; }
            @Override public Path gameRoot() { return tmp; }
            @Override public Path sheepHome() { return tmp; }
        };
        return new LoaderContext() {
            @Override public ModInfo mod() { return api; }
            @Override public SheepLogger logger() { return new QuietLogger(); }
            @Override public Path configDir() { return tmp.resolve("config/sheep.api"); }
            @Override public LoaderInfo loader() { return info; }
            @Override public void runOnMainThread(Runnable task) { task.run(); }
            @Override public boolean isModLoaded(String id) {
                for (ModInfo m : loaded) {
                    if (id.equals(m.id())) return true;
                }
                return false;
            }
            @Override public ModInfo modInfo(String id) {
                for (ModInfo m : loaded) {
                    if (id.equals(m.id())) return m;
                }
                return null;
            }
            @Override public List<ModInfo> loadedMods() { return loaded; }
        };
    }

    @BeforeEach
    void resetRuntimeForTest() {
        sheep.loader.api.GameHooks.clear();
        SheepApiRuntime.resetForTests();
    }

    @AfterEach
    void cleanup() {
        UiRuntime.ui().removeOverlay(UiRuntime.EASTER_EGG_8218_OVERLAY_ID);
    }

    @Test
    void matchesOnlyWhenNameIs8218AndRainfallFlagIsSet() {
        assertTrue(SheepApiRuntime.matches8218RainfallEasterEgg(
                new ModInfo("easter.mod", "8218", "1.0.0", tmp, false, true)));
        assertTrue(SheepApiRuntime.matches8218RainfallEasterEgg(
                new ModInfo("easter.mod", " 8218 ", "1.0.0", tmp, false, true)));
        assertFalse(SheepApiRuntime.matches8218RainfallEasterEgg(
                new ModInfo("easter.mod", "8218", "1.0.0", tmp, false, false)));
        assertFalse(SheepApiRuntime.matches8218RainfallEasterEgg(
                new ModInfo("easter.mod", "8219", "1.0.0", tmp, false, true)));
        assertFalse(SheepApiRuntime.matches8218RainfallEasterEgg(
                new ModInfo("easter.mod", "8218", "1.0.0", tmp, false)));
        assertFalse(SheepApiRuntime.matches8218RainfallEasterEgg(null));
    }

    @Test
    void gameReadyOpensWindowOnlyForMatchingLoadedMod() throws Exception {
        Field instanceField = SheepApiRuntime.class.getDeclaredField("INSTANCE");
        instanceField.setAccessible(true);
        Object previous = instanceField.get(null);
        Constructor<SheepApiRuntime> ctor = SheepApiRuntime.class.getDeclaredConstructor(LoaderContext.class);
        ctor.setAccessible(true);
        try {
            SheepApiRuntime rt = ctor.newInstance(context(
                    new ModInfo("easter.mod", "8218", "1.0.0", tmp, false, true)));
            instanceField.set(null, rt);
            SheepApiRuntime.onGameReady();
            assertTrue(UiRuntime.ui().hasOverlay(UiRuntime.EASTER_EGG_8218_OVERLAY_ID));

            UiRuntime.ui().removeOverlay(UiRuntime.EASTER_EGG_8218_OVERLAY_ID);
            SheepApiRuntime rt2 = ctor.newInstance(context(
                    new ModInfo("easter.mod", "8218", "1.0.0", tmp, false, false)));
            instanceField.set(null, rt2);
            SheepApiRuntime.onGameReady();
            assertFalse(UiRuntime.ui().hasOverlay(UiRuntime.EASTER_EGG_8218_OVERLAY_ID));
        } finally {
            UiRuntime.ui().removeOverlay(UiRuntime.EASTER_EGG_8218_OVERLAY_ID);
            instanceField.set(null, previous);
        }
    }

    @Test
    void easterEggWindowOverlayCanBeOpenedAndClosed() {
        assertEquals("团协会-rainfall-8218不出品", UiRuntime.EASTER_EGG_8218_TEXT);
        UiRuntime.show8218Window();
        assertTrue(UiRuntime.ui().hasOverlay(UiRuntime.EASTER_EGG_8218_OVERLAY_ID));
        UiRuntime.ui().removeOverlay(UiRuntime.EASTER_EGG_8218_OVERLAY_ID);
        assertFalse(UiRuntime.ui().hasOverlay(UiRuntime.EASTER_EGG_8218_OVERLAY_ID));
    }
}
