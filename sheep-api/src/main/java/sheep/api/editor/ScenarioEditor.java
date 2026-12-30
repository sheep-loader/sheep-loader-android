package sheep.api.editor;

import sheep.api.SheepApi;
import sheep.api.core.GameReflect;
import sheep.api.game.ContentLookup;
import sheep.api.game.GameObject;
import sheep.api.game.ScenarioInfo;
import sheep.api.ui.NativeUi;
import sheep.api.ui.ScreenId;
import sheep.api.ui.ScreenIds;
import sheep.api.ui.UiLayer;
import sheep.api.ui.UiOverlay;
import sheep.api.ui.UiScreenFactory;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Scenario/editor integration facade.
 *
 * <p>Reads the current editing details, mounts mod pages and native entries,
 * and provides per-mod/per-scenario sidecar data. All UI mutations follow the
 * normal UI thread rules (main thread or deferred via {@link NativeUi}).</p>
 */
public final class ScenarioEditor {
    public static final ScenarioEditor INSTANCE = new ScenarioEditor();

    public static final String GAME = "aoc.kingdoms.lukasz.jakowski.Game";
    public static final String MAP_SCENARIOS = "aoc.kingdoms.lukasz.map.map.MapScenarios";
    private static final String PAGE_PREFIX = "sheep.editor.page.";

    private final Map<String, PageEntry> pages = new LinkedHashMap<String, PageEntry>();
    private final Map<String, List<EntryRegistration>> entries = new LinkedHashMap<String, List<EntryRegistration>>();

    private ScenarioEditor() {
    }

    public interface PageRegistration extends AutoCloseable {
        String id();

        void open();

        @Override
        void close();
    }

    public interface EntryRegistration extends AutoCloseable {
        String id();

        @Override
        void close();
    }

    private static final class PageEntry {
        final String modId;
        final String pageId;
        final String title;
        final UiOverlay overlay;
        final String fullId;
        PageRegistration registration;
        boolean open;

        PageEntry(String modId, String pageId, String title, UiOverlay overlay) {
            this.modId = modId;
            this.pageId = pageId;
            this.title = title == null ? pageId : title;
            this.overlay = overlay;
            this.fullId = PAGE_PREFIX + modId + "." + pageId;
        }
    }

    private static final class MultiEntryRegistration implements EntryRegistration {
        final String id;
        final List<NativeUi.Registration> delegate;

        MultiEntryRegistration(String id, List<NativeUi.Registration> delegate) {
            this.id = id;
            this.delegate = delegate;
        }

        @Override public String id() { return id; }

        @Override public void close() {
            for (NativeUi.Registration r : delegate) {
                try { r.close(); } catch (Throwable ignored) {}
            }
        }
    }

    // ------------------------------------------------------------------
    // Current editing object
    // ------------------------------------------------------------------

    private static Object editorDetailsRaw() {
        try {
            return GameReflect.staticField(GameReflect.cls(MAP_SCENARIOS), "scenarioEditorDetails");
        } catch (Throwable t) {
            return null;
        }
    }

    /** True when the game has an active scenario editor Details object. */
    public boolean isEditingScenario() {
        return editorDetailsRaw() != null;
    }

    /** True when the current native screen is an editor or scenario-editor view. */
    public boolean isEditorScreenActive() {
        ScreenId id = SheepApi.ui().currentScreen();
        return id != null && isEditorScreen(id);
    }

    public boolean isMapEditor() {
        ScreenId id = SheepApi.ui().currentScreen();
        return id != null && id.id().startsWith("editor_maps");
    }

    public boolean isEditorScreen(ScreenId id) {
        if (id == null) return false;
        String s = id.id();
        return "editor".equals(s) || s.startsWith("editor_") || s.startsWith("scenario_");
    }

    /** All known editor and scenario-editor screen ids. */
    public List<ScreenId> editorScreens() {
        List<ScreenId> out = new ArrayList<ScreenId>();
        for (ScreenId id : ScreenIds.all()) {
            if (isEditorScreen(id)) out.add(id);
        }
        return Collections.unmodifiableList(out);
    }

    /** Active scenario editor tag, or the runtime scenario tag when available. */
    public String scenarioTag() {
        try {
            Object ms = GameReflect.staticField(GameReflect.cls(GAME), "mapScenarios");
            Object tag = ms == null ? null : GameReflect.instanceField(ms, "sActiveScenarioTag");
            if (tag instanceof String && !((String) tag).trim().isEmpty()) {
                return ((String) tag).trim();
            }
            List<ScenarioInfo> scenarios = ContentLookup.INSTANCE.scenarios();
            int id = GameReflect.intField(GameReflect.cls(GAME), "scenarioID", -1);
            if (id >= 0 && id < scenarios.size()) {
                ScenarioInfo info = scenarios.get(id);
                if (info != null) return info.tag();
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    public boolean isCampaign() {
        try {
            Object ms = GameReflect.staticField(GameReflect.cls(GAME), "mapScenarios");
            return ms != null && GameReflect.booleanField(ms, "scenarioEditor_isCampaign", false);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Raw scenario editor Details object as a generic read/write object, or null. */
    public GameObject details() {
        Object raw = editorDetailsRaw();
        return raw == null ? null : GameObject.of(raw);
    }

    /** Typed view of the active editing Details (tag + fields), or null when not editing. */
    public ScenarioInfo scenario() {
        Object raw = editorDetailsRaw();
        if (raw == null) return null;
        return ScenarioInfo.of(scenarioTag(), raw);
    }

    /** Active province id (or -1 when not in game/editor). */
    public int activeProvinceId() {
        return GameReflect.intField(GameReflect.cls(GAME), "iActiveProvince", -1);
    }

    /** Hovered province id (or -1). */
    public int hoveredProvinceId() {
        return GameReflect.intField(GameReflect.cls(GAME), "iHoveredProvinceID", -1);
    }

    /** Sidecar data for a mod bound to the current scenario tag. */
    public EditorData data(String modId) {
        return EditorData.forCurrent(modId);
    }

    /** Sidecar data for a mod bound to a specific scenario tag. */
    public EditorData data(String modId, String scenarioTag) {
        return EditorData.forMod(modId, scenarioTag);
    }

    // ------------------------------------------------------------------
    // Custom pages / entries
    // ------------------------------------------------------------------

    private static String validateId(String label, String value) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(label + " is required");
        }
        String v = value.trim();
        if (v.indexOf('/') >= 0 || v.indexOf('\\') >= 0 || v.contains("..")
                || v.indexOf(':') >= 0 || v.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("invalid " + label + ": " + value);
        }
        return v;
    }

    private static String key(String modId, String pageId) {
        return validateId("modId", modId) + "." + validateId("pageId", pageId);
    }

    /**
     * Registers a custom editor page rendered as a modal overlay. Use
     * {@link #openPage(String, String)} or attach an entry button.
     */
    public synchronized PageRegistration addPage(String modId, String pageId, String title, UiOverlay overlay) {
        if (overlay == null) throw new IllegalArgumentException("overlay is required");
        String mod = validateId("modId", modId);
        String page = validateId("pageId", pageId);
        String k = mod + "." + page;
        PageEntry old = pages.remove(k);
        if (old != null) {
            closePageEntry(old);
            removeEntries(k);
        }
        final PageEntry entry = new PageEntry(mod, page, title, overlay);
        entry.registration = new PageRegistration() {
            @Override public String id() { return entry.modId + "." + entry.pageId; }
            @Override public void open() { openPageEntry(entry); }
            @Override public void close() {
                synchronized (ScenarioEditor.this) {
                    closePageEntry(entry);
                    if (pages.get(entry.modId + "." + entry.pageId) == entry) {
                        pages.remove(entry.modId + "." + entry.pageId);
                    }
                    removeEntries(entry.modId + "." + entry.pageId);
                }
            }
        };
        pages.put(k, entry);
        return entry.registration;
    }

    public synchronized PageRegistration addPage(String modId, String pageId, UiOverlay overlay) {
        return addPage(modId, pageId, pageId, overlay);
    }

    private static void openPageEntry(PageEntry entry) {
        try {
            SheepApi.ui().addOverlay(entry.fullId, UiLayer.MODAL, entry.overlay);
            entry.open = true;
        } catch (Throwable ignored) {
        }
    }

    private void closePageEntry(PageEntry entry) {
        try {
            if (entry.open || SheepApi.ui().hasOverlay(entry.fullId)) {
                SheepApi.ui().removeOverlay(entry.fullId);
            }
        } catch (Throwable ignored) {
        }
        entry.open = false;
    }

    /** Opens a registered custom page as a modal overlay. Returns false if unknown. */
    public synchronized boolean openPage(String modId, String pageId) {
        PageEntry entry = pages.get(key(modId, pageId));
        if (entry == null) return false;
        openPageEntry(entry);
        return true;
    }

    public synchronized void closePage(String modId, String pageId) {
        PageEntry entry = pages.get(key(modId, pageId));
        if (entry != null) closePageEntry(entry);
    }

    public synchronized boolean isPageOpen(String modId, String pageId) {
        PageEntry entry = pages.get(key(modId, pageId));
        return entry != null && entry.open;
    }

    /**
     * Attaches a native entry button on {@code screen} that opens a registered
     * custom page. Coordinates use the game's native menu pixel space.
     */
    public EntryRegistration addEntry(String modId, String pageId, ScreenId screen, String label,
                                      int x, int y, int width, int height) {
        if (screen == null) throw new IllegalArgumentException("screen is required");
        String mod = validateId("modId", modId);
        String page = validateId("pageId", pageId);
        String k = mod + "." + page;
        final PageEntry entry;
        synchronized (this) {
            entry = pages.get(k);
        }
        if (entry == null) throw new IllegalArgumentException("editor page is not registered: " + k);
        final String nativeId = "sheep.editor.entry." + k + "." + screen.id();
        NativeUi.Registration reg = NativeUi.addButton(screen, nativeId,
                label == null || label.trim().isEmpty() ? entry.title : label,
                x, y, width, height, new Runnable() {
                    @Override public void run() { openPageEntry(entry); }
                });
        EntryRegistration er = new EntryRegistration() {
            @Override public String id() { return nativeId; }
            @Override public void close() { NativeUi.removeButton(nativeId); }
        };
        synchronized (this) {
            List<EntryRegistration> list = entries.get(k);
            if (list == null) {
                list = new ArrayList<EntryRegistration>();
                entries.put(k, list);
            }
            list.add(er);
        }
        return er;
    }

    /** Attaches the same entry button to several editor/scenario screens. */
    public EntryRegistration addEntry(String modId, String pageId, Collection<ScreenId> screens,
                                      String label, int x, int y, int width, int height) {
        if (screens == null || screens.isEmpty()) return new MultiEntryRegistration("", Collections.<NativeUi.Registration>emptyList());
        List<NativeUi.Registration> out = new ArrayList<NativeUi.Registration>();
        final String id = "sheep.editor.entry." + validateId("modId", modId) + "." + validateId("pageId", pageId);
        for (ScreenId screen : screens) {
            if (screen == null) continue;
            EntryRegistration r = addEntry(modId, pageId, screen, label, x, y, width, height);
            final String nativeId = r.id();
            out.add(new NativeUi.Registration() {
                @Override public String id() { return nativeId; }
                @Override public void close() { r.close(); }
            });
        }
        return new MultiEntryRegistration(id, out);
    }

    /** Convenience: attach an entry on every known editor and scenario screen. */
    public EntryRegistration addEntryToEditorScreens(String modId, String pageId, String label,
                                                     int x, int y, int width, int height) {
        return addEntry(modId, pageId, editorScreens(), label, x, y, width, height);
    }

    private void removeEntries(String pageKey) {
        List<EntryRegistration> list = entries.remove(pageKey);
        if (list == null) return;
        for (EntryRegistration r : list) {
            try { r.close(); } catch (Throwable ignored) {}
        }
    }

    /** Replaces a native screen with a custom full-screen implementation. */
    public void replaceScreen(ScreenId screen, UiScreenFactory factory) {
        SheepApi.ui().screens().replace(screen, factory);
    }

    /** Restores a native screen previously replaced with {@link #replaceScreen}. */
    public void restoreScreen(ScreenId screen) {
        SheepApi.ui().screens().restore(screen);
    }
}
