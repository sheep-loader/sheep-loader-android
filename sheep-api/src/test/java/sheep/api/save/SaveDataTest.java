package sheep.api.save;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SaveDataTest {
    @TempDir
    Path tmp;

    @BeforeEach
    void setup() {
        SaveData.clearInstancesForTests();
        SaveDataStore.configureForTests(tmp.resolve("save-data"));
    }

    @AfterEach
    void cleanup() {
        SaveData.clearInstancesForTests();
        SaveDataStore.setCurrentSlot("default");
    }

    @Test
    void isolatesByModIdAndSlotAndSurvivesReload() {
        SaveDataStore.setCurrentSlot("slot-A");
        SaveData alpha = SaveData.forMod("mod.alpha");
        SaveData beta = SaveData.forMod("mod.beta");
        alpha.set("gold", 100).set("name", "Alpha").set("flag", true).flush();
        beta.set("gold", 7).flush();
        assertEquals(100, alpha.getInt("gold", -1));
        assertEquals(7, beta.getInt("gold", -1));
        assertTrue(Files.isRegularFile(tmp.resolve("save-data/slot-A/mod.alpha.json")));
        assertTrue(Files.isRegularFile(tmp.resolve("save-data/slot-A/mod.beta.json")));

        SaveDataStore.setCurrentSlot("slot-B");
        assertEquals(-1, alpha.getInt("gold", -1), "slot B must not see slot A data");
        alpha.set("gold", 5).flush();
        assertEquals(5, alpha.getInt("gold", -1));

        SaveDataStore.setCurrentSlot("slot-A");
        assertEquals(100, alpha.getInt("gold", -1));
        assertEquals("Alpha", alpha.getString("name", ""));
        assertTrue(alpha.getBoolean("flag", false));
        assertEquals(7, beta.getInt("gold", -1));

        // Simulate restart: in-memory instances disappear but disk files remain loadable.
        SaveData.clearInstancesForTests();
        SaveData reloaded = SaveData.forMod("mod.alpha");
        assertEquals(100, reloaded.getInt("gold", -1));
        assertTrue(reloaded.keys().contains("gold"));
        assertTrue(reloaded.snapshot().containsKey("name"));
        assertEquals("slot-A", reloaded.loadedSlot());
        assertTrue(reloaded.deleteCurrentSlot());
        assertEquals(-1, reloaded.getInt("gold", -1));
        assertFalse(Files.exists(tmp.resolve("save-data/slot-A/mod.alpha.json")));
    }

    @Test
    void lifecycleCallbacksWriteCurrentSlotAndFailSafely() throws Exception {
        SaveData data = SaveData.forMod("mod.alpha");
        data.set("counter", 3);
        SaveDataStore.setCurrentSlot("slot-1");
        // Re-set after slot change so value belongs to slot-1.
        SaveData.forMod("mod.alpha").set("counter", 4);
        SaveDataStore.setCurrentSlot("slot-1");
        SaveDataStore.onSaveBefore("slot-1");
        SaveDataStore.onSaveAfter("slot-1");
        assertTrue(Files.isRegularFile(tmp.resolve("save-data/slot-1/mod.alpha.json")));
        assertEquals(4, SaveData.forMod("mod.alpha").getInt("counter", -1));

        SaveDataStore.setCurrentSlot("slot-2");
        SaveDataStore.onLoadComplete("slot-2");
        assertEquals(-1, SaveData.forMod("mod.alpha").getInt("counter", -1));

        // Invalid mod ids and traversal paths are rejected.
        assertThrows(IllegalArgumentException.class, () -> SaveData.forMod("../evil"));
        assertThrows(IllegalArgumentException.class, () -> SaveData.forMod("a/b"));
        assertEquals("default", SaveDataStore.normalizeSlot(""));
        assertFalse(SaveDataStore.normalizeSlot("../../x").contains(".."));
    }
}
