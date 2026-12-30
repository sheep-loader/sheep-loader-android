package sheep.api.editor;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.api.ui.ScreenIds;
import sheep.api.ui.UiOverlay;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class EditorDataTest {
    @TempDir
    Path tmp;

    @BeforeEach
    void setUp() {
        EditorData.clearInstancesForTests();
        EditorDataStore.configureForTests(tmp.resolve("editor-data"));
    }

    @AfterEach
    void tearDown() {
        EditorData.clearInstancesForTests();
    }

    @Test
    void savesReloadsCopiesExportsAndImportsPerModAndScenario() throws Exception {
        EditorData data = EditorData.forMod("mod.editor", "scenario_a");
        data.set("province", 12).set("name", "Alpha").set("flag", true);
        assertTrue(data.isDirty());
        data.save();
        assertFalse(data.isDirty());
        Path file = tmp.resolve("editor-data/mod.editor/scenario_a.json");
        assertTrue(Files.isRegularFile(file));

        EditorData.clearInstancesForTests();
        EditorData reloaded = EditorData.forMod("mod.editor", "scenario_a");
        assertEquals(12, reloaded.getInt("province", -1));
        assertEquals("Alpha", reloaded.getString("name", ""));
        assertTrue(reloaded.getBoolean("flag", false));

        reloaded.copyTo("scenario_b");
        assertTrue(Files.isRegularFile(tmp.resolve("editor-data/mod.editor/scenario_b.json")));
        reloaded.set("name", "Changed").save();
        EditorData copy = EditorData.forMod("mod.editor", "scenario_b");
        assertEquals("Alpha", copy.getString("name", ""), "copy must be independent");

        Path exported = tmp.resolve("exports/scenario_a.json");
        reloaded.exportTo(exported);
        assertTrue(Files.isRegularFile(exported));
        EditorData imported = EditorData.forMod("mod.editor", "scenario_c");
        imported.importFrom(exported);
        assertEquals("Changed", imported.getString("name", ""));
        assertEquals(12, imported.getInt("province", -1));
        imported.save();
        assertTrue(Files.isRegularFile(tmp.resolve("editor-data/mod.editor/scenario_c.json")));

        assertEquals(3, imported.keys().size());
        assertTrue(imported.keys().contains("flag"));
        assertTrue(imported.delete());
        assertFalse(Files.exists(tmp.resolve("editor-data/mod.editor/scenario_c.json")));
    }

    @Test
    void validatesIdsAndNormalizesScenarioPaths() {
        assertThrows(IllegalArgumentException.class, () -> EditorData.forMod("../evil", "a"));
        assertThrows(IllegalArgumentException.class, () -> EditorData.forMod("a/b", "a"));
        String normalized = EditorDataStore.normalizeScenarioTag("../../evil name");
        assertFalse(normalized.contains(".."));
        assertFalse(normalized.contains("/"));
        assertEquals("default", EditorDataStore.normalizeScenarioTag(""));
        assertFalse(EditorData.forMod("mod.ok", "tag").summary().isEmpty());
    }

    @Test
    void mountsPagesEntriesAndListsEditorScreens() {
        UiOverlay overlay = new UiOverlay() {
            @Override public com.badlogic.gdx.scenes.scene2d.Actor createActor(sheep.api.ui.UiContext context) {
                return null;
            }
        };
        ScenarioEditor editor = ScenarioEditor.INSTANCE;
        ScenarioEditor.PageRegistration page = editor.addPage("mod.editor", "summary", "Summary", overlay);
        assertTrue(editor.openPage("mod.editor", "summary"));
        assertTrue(editor.isPageOpen("mod.editor", "summary"));
        assertTrue(sheep.api.ui.impl.UiRuntime.ui().hasOverlay("sheep.editor.page.mod.editor.summary"));
        editor.closePage("mod.editor", "summary");
        assertFalse(editor.isPageOpen("mod.editor", "summary"));
        assertFalse(sheep.api.ui.impl.UiRuntime.ui().hasOverlay("sheep.editor.page.mod.editor.summary"));

        ScenarioEditor.EntryRegistration entry = editor.addEntry("mod.editor", "summary",
                ScreenIds.EDITOR, "Open summary", 10, 10, 120, 32);
        assertTrue(entry.id().startsWith("sheep.editor.entry.mod.editor.summary."));
        entry.close();
        page.close();
        assertFalse(editor.openPage("mod.editor", "summary"));

        assertTrue(editor.editorScreens().contains(ScreenIds.EDITOR));
        assertTrue(editor.editorScreens().contains(ScreenIds.SCENARIO_SETTINGS));
        assertFalse(editor.editorScreens().contains(ScreenIds.MAIN_MENU));
        assertFalse(editor.isEditingScenario());
        assertNull(editor.details());
        assertNull(editor.scenario());
    }
}
