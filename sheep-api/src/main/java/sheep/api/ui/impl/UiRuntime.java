package sheep.api.ui.impl;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputMultiplexer;
import com.badlogic.gdx.InputProcessor;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.scenes.scene2d.ui.CheckBox;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.List;
import com.badlogic.gdx.scenes.scene2d.ui.ProgressBar;
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane;
import com.badlogic.gdx.scenes.scene2d.ui.SelectBox;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Slider;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.ui.Window;
import com.badlogic.gdx.utils.viewport.FitViewport;
import sheep.api.SheepApi;
import sheep.api.core.SelfTest;
import sheep.api.core.Scheduler;
import sheep.api.core.SheepApiRuntime;
import sheep.api.ui.FontManager;
import sheep.api.ui.Keybindings;
import sheep.api.ui.MenuButtons;
import sheep.api.ui.ModSettings;
import sheep.api.ui.ScreenId;
import sheep.api.ui.ScreenIds;
import sheep.api.ui.ScreenRegistry;
import sheep.api.ui.SettingsPage;
import sheep.api.ui.Ui;
import sheep.api.ui.UiContext;
import sheep.api.ui.UiKit;
import sheep.api.ui.UiLayer;
import sheep.api.ui.UiOverlay;
import sheep.api.ui.UiScreen;
import sheep.api.ui.UiScreenFactory;
import sheep.api.ui.UiTheme;
import sheep.loader.api.ModInfo;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Owns the Scene2D stage used for custom Sheep UI: full-screen replacements,
 * HUD overlays, windows, modals and tooltips. Initialized lazily on the first
 * rendered frame after the GL context exists.
 */
public final class UiRuntime {
    public static final float LOGICAL_WIDTH = 1920f;
    public static final float LOGICAL_HEIGHT = 1080f;
    private static final UiImpl UI = new UiImpl();

    private UiRuntime() {
    }

    public static Ui ui() {
        return UI;
    }

    public static final String EASTER_EGG_8218_OVERLAY_ID = "sheep.ui.easteregg.8218";
    public static final String EASTER_EGG_8218_TEXT = "团协会-rainfall-8218不出品";
    public static final String RESOLUTION_PROMPT_OVERLAY_ID = "sheep.ui.resolution.prompt";
    public static final String RESOLUTION_PROMPT_TEXT = "您当前分辨率与屏幕分辨率不符，是否改到屏幕分辨率";

    public static void onGameReady() {
        UI.gameReady = true;
    }

    private static void logUi(String message) {
        try {
            SheepApiRuntime rt = SheepApiRuntime.get();
            if (rt != null) {
                rt.context().logger().info("[sheep-ui] " + message);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void logUiWarn(String message) {
        try {
            SheepApiRuntime rt = SheepApiRuntime.get();
            if (rt != null) {
                rt.context().logger().warn("[sheep-ui] " + message);
            }
        } catch (Throwable ignored) {
        }
    }

    /** Hidden easter egg: opens a centered modal window showing the 8218 text. */
    public static void show8218Window() {
        // The display text contains CJK characters; prefer the game's bundled CJK
        // font before the first UI frame builds the skin (fall back silently if absent).
        if (UI.theme.fontPath == null || UI.theme.fontPath.trim().isEmpty()) {
            try {
                UI.theme.useDefaultCjkFont(24);
            } catch (Throwable ignored) {
            }
        }
        logUi("8218 window opened");
        UI.addOverlay(EASTER_EGG_8218_OVERLAY_ID, UiLayer.MODAL, new UiOverlay() {
            @Override
            public Actor createActor(final UiContext ctx) {
                Table root = new Table(ctx.kit().skin());
                root.setFillParent(true);
                root.setTouchable(Touchable.enabled);
                root.setBackground(ctx.kit().skin().newDrawable("white", new Color(0f, 0f, 0f, 0.55f)));
                root.addListener(new ClickListener() {
                    @Override public void clicked(InputEvent event, float x, float y) {
                        close8218Window("backdrop");
                    }
                });
                Table panel = ctx.kit().panel();
                Label heading = ctx.kit().title(EASTER_EGG_8218_TEXT);
                heading.setColor(ctx.theme().accent);
                panel.add(heading).padBottom(16f).row();
                panel.add(ctx.kit().button("OK", new Runnable() {
                    @Override public void run() {
                        close8218Window("OK");
                    }
                })).width(160f).height(46f).row();
                root.add(panel).width(900f);
                return root;
            }
        });
    }

    private static void close8218Window(String source) {
        if (UI.overlays.containsKey(EASTER_EGG_8218_OVERLAY_ID)) {
            logUi("8218 window closed (" + source + ")");
        }
        UI.removeOverlay(EASTER_EGG_8218_OVERLAY_ID);
    }

    public static void onFrame() {
        try {
            NativeBridge.flushQueued();
        } catch (Throwable ignored) {
        }
        UI.frame();
    }

    public static void onShutdown() {
        UI.shutdown();
    }

    /**
     * Called by the MenuManager Mixin: suppresses native menu drawing/actions while a screen is replaced.
     * Never throws into the game render/input loop; on any error the native UI simply stays active.
     */
    public static boolean shouldSuppressNative() {
        try {
            return UI.shouldSuppressNativeNow();
        } catch (Throwable t) {
            return false;
        }
    }

    private static final class Entry {
        final UiLayer layer;
        final UiOverlay overlay;
        Actor actor;

        Entry(UiLayer layer, UiOverlay overlay) {
            this.layer = layer;
            this.overlay = overlay;
        }
    }

    private static final class ScreenEntry {
        final ScreenId id;
        final UiScreenFactory factory;
        final UiScreen direct;
        UiScreen screen;
        Actor actor;
        boolean created;
        boolean failed;

        ScreenEntry(ScreenId id, UiScreenFactory factory, UiScreen direct) {
            this.id = id;
            this.factory = factory;
            this.direct = direct;
        }
    }

    private static final class UiImpl implements Ui, UiContext.UiImplAccess, ScreenRegistry,
            Keybindings, MenuButtons, ModSettings {
        final UiTheme theme = new UiTheme();
        final Map<String, Entry> overlays = new LinkedHashMap<String, Entry>();
        final Map<ScreenId, ScreenEntry> replacements = new LinkedHashMap<ScreenId, ScreenEntry>();
        final EnumMap<UiLayer, Group> layers = new EnumMap<UiLayer, Group>(UiLayer.class);
        boolean gameReady;
        boolean initialized;
        boolean initFailed;
        Stage stage;
        SpriteBatch batch;
        FitViewport viewport;
        Skin skin;
        UiKit kit;
        UiContext context;
        Group screenLayer;
        ScreenEntry activeScreen;
        ScreenId currentScreenId;
        int lastNativeViewId = Integer.MIN_VALUE;
        InputProcessor previousInput;
        UiInputProcessor uiInput;
        InputMultiplexer installedMultiplexer;
        boolean swallowNextTouchUp;
        boolean inputReattachLogged;
        int displayWidth = 1920;
        int displayHeight = 1080;
        int windowWidth;
        int windowHeight;
        boolean resolutionMismatch;
        final int[] touchMapping = new int[8];
        final boolean[] touchMappingLocked = new boolean[8];
        int hoverMapping = 0;
        Actor resolutionYesButton;
        Actor resolutionNoButton;
        int pendingResolutionChoice;

        // 0.8.5: key bindings, main-menu toolbar, mod settings, dialogs
        static final String TOOLBAR_OVERLAY_ID = "sheep.ui.main_menu_toolbar";
        static final String SETTINGS_HUB_ID = "sheep.ui.settings.hub";
        static final String SETTINGS_PAGE_ID = "sheep.ui.settings.page";
        static final String MOD_MANAGER_OVERLAY_ID = "sheep.ui.modmanager";
        final Map<String, KeyBindingEntry> keyBindings = new LinkedHashMap<String, KeyBindingEntry>();
        final Map<String, MenuButtonEntry> menuButtons = new LinkedHashMap<String, MenuButtonEntry>();
        final Map<String, SettingsEntry> settingsEntries = new LinkedHashMap<String, SettingsEntry>();
        final java.util.concurrent.atomic.AtomicInteger bindingSeq = new java.util.concurrent.atomic.AtomicInteger();
        Actor toolbarActor;
        boolean toolbarRebuilding;
        String modManagerLogFilter = "";
        String modManagerSelfTest = "";

        // ------------------------------------------------------------------
        // Key bindings / main-menu toolbar / mod settings (0.8.5)
        // ------------------------------------------------------------------

        private static final class KeyBindingEntry {
            final String id;
            final int keyCode;
            final Runnable action;
            KeyBindingEntry(String id, int keyCode, Runnable action) {
                this.id = id; this.keyCode = keyCode; this.action = action;
            }
        }

        private final class KeyBindingHandle implements Keybindings.Binding {
            final KeyBindingEntry entry;
            KeyBindingHandle(KeyBindingEntry entry) { this.entry = entry; }
            @Override public int keyCode() { return entry.keyCode; }
            @Override public String id() { return entry.id; }
            @Override public void close() { unbind(entry.id); }
        }

        @Override
        public Keybindings keybindings() {
            return this;
        }

        @Override
        public Keybindings.Binding bind(int keyCode, Runnable action) {
            String id = "key." + keyCode + "." + bindingSeq.incrementAndGet();
            return bind(id, keyCode, action);
        }

        @Override
        public Keybindings.Binding bind(String id, int keyCode, Runnable action) {
            if (id == null || id.trim().isEmpty()) throw new IllegalArgumentException("binding id is required");
            if (action == null) throw new NullPointerException("action");
            keyBindings.remove(id);
            KeyBindingEntry entry = new KeyBindingEntry(id, keyCode, action);
            keyBindings.put(id, entry);
            return new KeyBindingHandle(entry);
        }

        @Override
        public void unbind(int keyCode) {
            java.util.Iterator<Map.Entry<String, KeyBindingEntry>> it = keyBindings.entrySet().iterator();
            while (it.hasNext()) {
                if (it.next().getValue().keyCode == keyCode) it.remove();
            }
        }

        @Override
        public void unbind(String id) {
            keyBindings.remove(id);
        }

        @Override
        public void clear() {
            keyBindings.clear();
        }

        @Override
        public Set<Integer> boundKeys() {
            Set<Integer> out = new LinkedHashSet<Integer>();
            for (KeyBindingEntry e : keyBindings.values()) out.add(Integer.valueOf(e.keyCode));
            return out;
        }

        boolean dispatchKey(int keyCode) {
            if (keyBindings.isEmpty()) return false;
            java.util.List<KeyBindingEntry> matches = new java.util.ArrayList<KeyBindingEntry>();
            for (KeyBindingEntry e : keyBindings.values()) {
                if (e.keyCode == keyCode) matches.add(e);
            }
            if (matches.isEmpty()) return false;
            for (KeyBindingEntry e : matches) {
                try {
                    e.action.run();
                } catch (Throwable t) {
                    if (Gdx.app != null) Gdx.app.error("[sheep-ui]", "Key binding failed (" + e.id + ")", t);
                }
            }
            return true;
        }

        private static final class MenuButtonEntry {
            final String id;
            final String label;
            final Runnable onClick;
            MenuButtonEntry(String id, String label, Runnable onClick) {
                this.id = id; this.label = label; this.onClick = onClick;
            }
        }

        private final class MenuButtonHandle implements MenuButtons.Subscription {
            final String id;
            MenuButtonHandle(String id) { this.id = id; }
            @Override public void close() { remove(id); }
        }

        @Override
        public MenuButtons menuButtons() {
            return this;
        }

        @Override
        public MenuButtons.Subscription add(String id, String label, Runnable onClick) {
            if (id == null || id.trim().isEmpty()) throw new IllegalArgumentException("button id is required");
            if (onClick == null) throw new NullPointerException("onClick");
            menuButtons.put(id, new MenuButtonEntry(id, label == null ? id : label, onClick));
            rebuildMenuToolbar();
            return new MenuButtonHandle(id);
        }

        @Override
        public void remove(String id) {
            if (menuButtons.remove(id) != null) {
                rebuildMenuToolbar();
            }
        }

        @Override
        public Set<String> ids() {
            return new LinkedHashSet<String>(menuButtons.keySet());
        }

        private static final class SettingsEntry {
            final String modId;
            final String title;
            final SettingsPage page;
            SettingsEntry(String modId, String title, SettingsPage page) {
                this.modId = modId; this.title = title; this.page = page;
            }
        }

        private final class SettingsHandle implements ModSettings.Subscription {
            final String modId;
            SettingsHandle(String modId) { this.modId = modId; }
            @Override public void close() { unregister(modId); }
        }

        @Override
        public ModSettings settings() {
            return this;
        }

        @Override
        public ModSettings.Subscription register(String modId, String title, SettingsPage page) {
            if (modId == null || modId.trim().isEmpty()) throw new IllegalArgumentException("modId is required");
            if (page == null) throw new NullPointerException("page");
            SettingsEntry old = settingsEntries.remove(modId);
            if (old != null && initialized) {
                // page overlay will be disposed when removed; avoid disposing old page twice
                removeOverlay(SETTINGS_PAGE_ID);
            }
            settingsEntries.put(modId, new SettingsEntry(modId, title == null ? modId : title, page));
            rebuildMenuToolbar();
            return new SettingsHandle(modId);
        }

        @Override
        public void unregister(String modId) {
            if (settingsEntries.remove(modId) != null) {
                removeOverlay(SETTINGS_PAGE_ID);
                rebuildMenuToolbar();
            }
        }

        @Override
        public Set<String> modIds() {
            return new LinkedHashSet<String>(settingsEntries.keySet());
        }

        @Override
        public void open() {
            openSettingsHub();
        }

        private void rebuildMenuToolbar() {
            if (toolbarRebuilding) return;
            toolbarRebuilding = true;
            try {
                if (overlays.containsKey(TOOLBAR_OVERLAY_ID)) {
                    removeOverlay(TOOLBAR_OVERLAY_ID);
                }
                toolbarActor = null;
                addOverlay(TOOLBAR_OVERLAY_ID, UiLayer.WINDOW, new UiOverlay() {
                    @Override
                    public Actor createActor(final UiContext ctx) {
                        Table root = new Table(ctx.kit().skin());
                        root.setFillParent(true);
                        root.setTouchable(Touchable.childrenOnly);
                        root.bottom().left().pad(24f);
                        Table panel = ctx.kit().panel();
                        panel.add(ctx.kit().mutedLabel("Sheep")).left().padBottom(4f).row();
                        panel.add(ctx.kit().button("Mod Manager", new Runnable() {
                            @Override public void run() { openModManager(); }
                        })).width(320f).height(44f).padBottom(4f).row();
                        for (final MenuButtonEntry b : new java.util.ArrayList<MenuButtonEntry>(menuButtons.values())) {
                            panel.add(ctx.kit().button(b.label, b.onClick)).width(320f).height(44f).padBottom(4f).row();
                        }
                        if (!settingsEntries.isEmpty()) {
                            panel.add(ctx.kit().button("Mod Settings", new Runnable() {
                                @Override public void run() { openSettingsHub(); }
                            })).width(320f).height(44f).padBottom(4f).row();
                        }
                        root.add(panel);
                        toolbarActor = root;
                        root.setVisible(isMainMenuActive());
                        return root;
                    }
                });
            } finally {
                toolbarRebuilding = false;
            }
            refreshToolbarVisibility();
        }

        private static boolean isMainMenuActive() {
            try {
                return ScreenIds.MAIN_MENU.equals(NativeBridge.currentScreenId());
            } catch (Throwable t) {
                return false;
            }
        }

        private void refreshToolbarVisibility() {
            if (toolbarActor != null) {
                toolbarActor.setVisible(isMainMenuActive());
            }
        }

        private void openSettingsHub() {
            if (settingsEntries.isEmpty()) return;
            removeOverlay(SETTINGS_HUB_ID);
            addOverlay(SETTINGS_HUB_ID, UiLayer.MODAL, new UiOverlay() {
                @Override
                public Actor createActor(final UiContext ctx) {
                    Table root = new Table(ctx.kit().skin());
                    root.setFillParent(true);
                    root.setBackground(ctx.kit().skin().newDrawable("white", new Color(0f, 0f, 0f, 0.62f)));
                    Table panel = ctx.kit().panel();
                    Label title = ctx.kit().title("Mod Settings");
                    title.setColor(ctx.theme().accent);
                    panel.add(title).padBottom(12f).row();
                    for (final SettingsEntry e : new java.util.ArrayList<SettingsEntry>(settingsEntries.values())) {
                        panel.add(ctx.kit().button(e.title, new Runnable() {
                            @Override public void run() { openSettingsPage(e.modId); }
                        })).width(460f).height(48f).padBottom(6f).row();
                    }
                    panel.add(ctx.kit().button("Close", new Runnable() {
                        @Override public void run() { removeOverlay(SETTINGS_HUB_ID); }
                    })).width(200f).height(44f).padTop(8f).row();
                    root.add(panel).width(640f);
                    return root;
                }
            });
        }

        private void openSettingsPage(final String modId) {
            final SettingsEntry entry = settingsEntries.get(modId);
            if (entry == null) return;
            removeOverlay(SETTINGS_HUB_ID);
            removeOverlay(SETTINGS_PAGE_ID);
            addOverlay(SETTINGS_PAGE_ID, UiLayer.MODAL, new UiOverlay() {
                @Override
                public Actor createActor(final UiContext ctx) {
                    Table root = new Table(ctx.kit().skin());
                    root.setFillParent(true);
                    root.setBackground(ctx.kit().skin().newDrawable("white", new Color(0.02f, 0.03f, 0.05f, 0.94f)));
                    root.top().left().pad(24f);
                    Table header = new Table(ctx.kit().skin());
                    header.left();
                    header.add(ctx.kit().button("Back", new Runnable() {
                        @Override public void run() {
                            removeOverlay(SETTINGS_PAGE_ID);
                            openSettingsHub();
                        }
                    })).width(140f).height(44f).padRight(16f);
                    Label title = ctx.kit().title(entry.title);
                    title.setColor(ctx.theme().accent);
                    header.add(title).left();
                    root.add(header).left().padBottom(12f).row();
                    Actor content = entry.page.createActor(ctx);
                    if (content != null) {
                        root.add(content).expand().fill().left().top();
                    }
                    return root;
                }

                @Override
                public void update(UiContext ctx, float delta) {
                    try {
                        entry.page.update(ctx, delta);
                    } catch (Throwable ignored) {
                    }
                }

                @Override
                public void dispose() {
                    try {
                        entry.page.dispose();
                    } catch (Throwable ignored) {
                    }
                }
            });
        }

        // ------------------------------------------------------------------
        // Built-in in-game mod manager (0.8.5)
        // ------------------------------------------------------------------

        @Override
        public void openModManager() {
            removeOverlay(MOD_MANAGER_OVERLAY_ID);
            addOverlay(MOD_MANAGER_OVERLAY_ID, UiLayer.MODAL, new UiOverlay() {
                @Override
                public Actor createActor(final UiContext ctx) {
                    return buildModManagerActor(ctx);
                }
            });
        }

        @Override
        public void closeModManager() {
            removeOverlay(MOD_MANAGER_OVERLAY_ID);
        }

        @Override
        public boolean isModManagerOpen() {
            return overlays.containsKey(MOD_MANAGER_OVERLAY_ID);
        }

        private void refreshModManagerSoon() {
            Scheduler scheduler = SheepApiRuntime.schedulerInternal();
            if (scheduler != null) {
                scheduler.runLater(0L, new Runnable() {
                    @Override public void run() { openModManager(); }
                });
            } else {
                openModManager();
            }
        }

        private Actor buildModManagerActor(final UiContext ctx) {
            final java.nio.file.Path sheepHome = SheepApi.sheepHome();
            java.util.List<ModInfo> loadedMods = SheepApi.mods();
            Set<String> loadedIds = new LinkedHashSet<String>();
            for (ModInfo info : loadedMods) loadedIds.add(info.id());
            final java.util.List<ModManagerData.InstalledMod> installed = ModManagerData.scan(sheepHome, loadedIds);
            final java.util.List<String> currentOrder = new java.util.ArrayList<String>();
            for (ModManagerData.InstalledMod m : installed) currentOrder.add(m.id);

            Table root = new Table(ctx.kit().skin());
            root.setFillParent(true);
            root.setTouchable(Touchable.childrenOnly);
            root.setBackground(ctx.kit().skin().newDrawable("white", new Color(0.02f, 0.03f, 0.05f, 0.94f)));
            Table panel = ctx.kit().panel();
            panel.top().left();
            Label title = ctx.kit().title("Sheep Mod Manager");
            title.setColor(ctx.theme().accent);
            panel.add(title).left().padBottom(6f).row();
            panel.add(ctx.kit().mutedLabel("Loader " + SheepApi.loaderVersion() + "  |  API " + SheepApi.API_VERSION
                    + "  |  adapter " + SheepApi.adapterId())).left().row();
            panel.add(ctx.kit().mutedLabel("sheep-mod: " + sheepHome)).left().padBottom(4f).row();
            panel.add(ctx.kit().mutedLabel("Toggle mods / change load order for the next launch (saved to sheep-mod/config.json); sheep.api stays enabled. F10 opens this panel."))
                    .left().padBottom(8f).row();

            Table list = new Table(ctx.kit().skin());
            list.top().left();
            if (installed.isEmpty()) {
                list.add(ctx.kit().mutedLabel("No mods found in sheep-mod/.")).left().row();
            }
            for (final ModManagerData.InstalledMod mod : installed) {
                final boolean apiMod = "sheep.api".equals(mod.id);
                CheckBox cb = ctx.kit().checkBox("", !mod.disabled, new java.util.function.Consumer<Boolean>() {
                    @Override public void accept(Boolean checked) {
                        if (apiMod) return;
                        try {
                            ModManagerData.setDisabled(sheepHome, mod.id, !Boolean.TRUE.equals(checked));
                            refreshModManagerSoon();
                        } catch (Throwable t) {
                            if (Gdx.app != null) Gdx.app.error("[sheep-ui]", "Failed to update config.json", t);
                        }
                    }
                });
                cb.setDisabled(apiMod);
                list.add(cb).width(36f).padRight(4f);
                String state = mod.loaded ? "loaded" : (mod.disabled ? "disabled" : "enabled");
                String line = mod.id + "  v" + mod.version + "  —  " + mod.name + "  [" + state + "]  <" + mod.source + ">";
                list.add(ctx.kit().label(line)).left().width(1010f).padBottom(2f);
                TextButton up = ctx.kit().button("Up", new Runnable() {
                    @Override public void run() {
                        if (apiMod) return;
                        try {
                            ModManagerData.move(sheepHome, currentOrder, mod.id, -1);
                            refreshModManagerSoon();
                        } catch (Throwable t) {
                            if (Gdx.app != null) Gdx.app.error("[sheep-ui]", "Failed to move mod", t);
                        }
                    }
                });
                up.setDisabled(apiMod || currentOrder.indexOf(mod.id) <= 0);
                list.add(up).width(56f).height(32f).padRight(2f);
                TextButton down = ctx.kit().button("Dn", new Runnable() {
                    @Override public void run() {
                        if (apiMod) return;
                        try {
                            ModManagerData.move(sheepHome, currentOrder, mod.id, 1);
                            refreshModManagerSoon();
                        } catch (Throwable t) {
                            if (Gdx.app != null) Gdx.app.error("[sheep-ui]", "Failed to move mod", t);
                        }
                    }
                });
                int idx = currentOrder.indexOf(mod.id);
                down.setDisabled(apiMod || idx < 0 || idx >= currentOrder.size() - 1);
                list.add(down).width(56f).height(32f).row();
            }
            ScrollPane modScroll = new ScrollPane(list, ctx.kit().skin());
            modScroll.setFadeScrollBars(false);
            modScroll.setScrollingDisabled(true, false);
            panel.add(modScroll).width(1380f).height(310f).left().row();

            Table filterRow = new Table(ctx.kit().skin());
            filterRow.left();
            filterRow.add(ctx.kit().mutedLabel("Log filter:")).padRight(6f);
            final TextField filterField = ctx.kit().textField(modManagerLogFilter, "text to filter latest.log");
            filterRow.add(filterField).width(360f).height(38f).padRight(6f);
            filterRow.add(ctx.kit().button("Apply", new Runnable() {
                @Override public void run() {
                    modManagerLogFilter = filterField.getText() == null ? "" : filterField.getText();
                    refreshModManagerSoon();
                }
            })).width(110f).height(38f).padRight(4f);
            filterRow.add(ctx.kit().button("Clear", new Runnable() {
                @Override public void run() {
                    modManagerLogFilter = "";
                    refreshModManagerSoon();
                }
            })).width(110f).height(38f);
            panel.add(filterRow).left().padTop(8f).padBottom(2f).row();

            String rawTail = ModManagerData.readLogTail(sheepHome, 80);
            String tail = rawTail;
            if (modManagerLogFilter != null && !modManagerLogFilter.trim().isEmpty()) {
                String q = modManagerLogFilter.toLowerCase(java.util.Locale.ROOT);
                StringBuilder filtered = new StringBuilder();
                for (String line : rawTail.split("\n")) {
                    if (line.toLowerCase(java.util.Locale.ROOT).contains(q)) {
                        if (filtered.length() > 0) filtered.append('\n');
                        filtered.append(line);
                    }
                }
                tail = filtered.length() == 0 ? "(no log lines match filter)" : filtered.toString();
            }
            if (tail.length() > 4000) tail = tail.substring(tail.length() - 4000);
            Label logLabel = ctx.kit().mutedLabel(tail);
            ScrollPane logScroll = new ScrollPane(logLabel, ctx.kit().skin());
            logScroll.setFadeScrollBars(false);
            logScroll.setScrollingDisabled(true, false);
            panel.add(logScroll).width(1380f).height(150f).left().row();

            Table buttons = new Table(ctx.kit().skin());
            buttons.add(ctx.kit().button("Refresh", new Runnable() {
                @Override public void run() { refreshModManagerSoon(); }
            })).width(150f).height(42f).padRight(6f);
            buttons.add(ctx.kit().button("Self-Test", new Runnable() {
                @Override public void run() {
                    try {
                        SelfTest.Result r = SheepApi.runSelfTest();
                        modManagerSelfTest = r.summary();
                        refreshModManagerSoon();
                    } catch (Throwable t) {
                        modManagerSelfTest = "Self-test failed: " + t;
                        refreshModManagerSoon();
                    }
                }
            })).width(150f).height(42f).padRight(6f);
            buttons.add(ctx.kit().button("Reload Data", new Runnable() {
                @Override public void run() {
                    boolean ok = SheepApi.reloadData();
                    modManagerSelfTest = ok ? "Data overlay reloaded." : "Data overlay reload failed (see log).";
                    refreshModManagerSoon();
                }
            })).width(170f).height(42f).padRight(6f);
            buttons.add(ctx.kit().button("Reload Scripts", new Runnable() {
                @Override public void run() {
                    boolean ok = SheepApi.reloadScripts();
                    modManagerSelfTest = ok ? "Script mods reloaded." : "Script reload failed (see log).";
                    refreshModManagerSoon();
                }
            })).width(180f).height(42f).padRight(6f);
            buttons.add(ctx.kit().button("Close", new Runnable() {
                @Override public void run() { closeModManager(); }
            })).width(150f).height(42f);
            panel.add(buttons).padTop(8f).left().row();
            if (modManagerSelfTest != null && !modManagerSelfTest.isEmpty()) {
                panel.add(ctx.kit().mutedLabel(modManagerSelfTest.replace('\n', ' '))).left().padTop(4f).row();
            }

            root.add(panel).width(1460f);
            return root;
        }

        // ------------------------------------------------------------------
        // Overlays
        // ------------------------------------------------------------------

        @Override
        public void addOverlay(String id, UiLayer layer, UiOverlay overlay) {
            if (id == null || id.trim().isEmpty()) {
                throw new IllegalArgumentException("overlay id must not be empty");
            }
            if (layer == null || overlay == null) {
                throw new NullPointerException("layer and overlay are required");
            }
            Entry old = overlays.remove(id);
            if (old != null) {
                removeEntry(old);
            }
            Entry e = new Entry(layer, overlay);
            overlays.put(id, e);
            if (initialized) {
                createEntry(e);
            }
        }

        @Override
        public void removeOverlay(String id) {
            Entry e = overlays.remove(id);
            if (e != null) {
                removeEntry(e);
            }
        }

        @Override
        public boolean hasOverlay(String id) {
            return overlays.containsKey(id);
        }

        @Override
        public Set<String> overlayIds() {
            return new LinkedHashSet<String>(overlays.keySet());
        }

        @Override
        public UiTheme theme() {
            return theme;
        }

        @Override
        public UiKit kit() {
            return kit;
        }

        @Override
        public UiContext context() {
            return context;
        }

        @Override
        public float width() {
            return LOGICAL_WIDTH;
        }

        @Override
        public float height() {
            return LOGICAL_HEIGHT;
        }

        private final java.util.concurrent.atomic.AtomicInteger toastSeq = new java.util.concurrent.atomic.AtomicInteger();

        @Override
        public void toast(String message) {
            toast(message, 160);
        }

        @Override
        public void toast(final String message, int durationFrames) {
            final String id = "sheep.ui.toast." + toastSeq.incrementAndGet();
            final String text = message == null ? "" : message;
            addOverlay(id, UiLayer.TOOLTIP, new UiOverlay() {
                @Override
                public Actor createActor(UiContext ctx) {
                    Table root = new Table(ctx.kit().skin());
                    root.setFillParent(true);
                    root.top().padTop(32f);
                    Table panel = ctx.kit().panel();
                    panel.add(ctx.kit().label(text)).maxWidth(760f);
                    root.add(panel);
                    return root;
                }
            });
            int frames = Math.max(1, durationFrames);
            Scheduler scheduler = SheepApiRuntime.schedulerInternal();
            if (scheduler != null) {
                scheduler.runLater(frames, new Runnable() {
                    @Override
                    public void run() {
                        removeOverlay(id);
                    }
                });
            } else {
                removeOverlay(id);
            }
        }

        @Override
        public Group layerGroup(UiLayer layer) {
            return layers.get(layer);
        }

        private void removeEntry(Entry e) {
            if (e.actor != null) {
                e.actor.remove();
            }
            try {
                e.overlay.dispose();
            } catch (Throwable ignored) {
            }
        }

        private void createEntry(Entry e) {
            try {
                e.actor = e.overlay.createActor(context);
                if (e.actor != null) {
                    layers.get(e.layer).addActor(e.actor);
                }
            } catch (Throwable t) {
                Gdx.app.error("[sheep-ui]", "Overlay createActor failed (" + e.layer + ")", t);
            }
        }

        // ------------------------------------------------------------------
        // Screens
        // ------------------------------------------------------------------

        @Override
        public ScreenRegistry screens() {
            return this;
        }

        @Override
        public ScreenId currentScreen() {
            return currentScreenId != null ? currentScreenId : NativeBridge.currentScreenId();
        }

        @Override
        public void replace(ScreenId id, UiScreenFactory factory) {
            if (id == null || factory == null) {
                throw new NullPointerException("id and factory are required");
            }
            putScreen(new ScreenEntry(id, factory, null));
        }

        @Override
        public void replace(ScreenId id, UiScreen screen) {
            if (id == null || screen == null) {
                throw new NullPointerException("id and screen are required");
            }
            putScreen(new ScreenEntry(id, null, screen));
        }

        private void putScreen(ScreenEntry e) {
            ScreenEntry old = replacements.remove(e.id);
            if (old != null) {
                disposeScreenEntry(old);
            }
            replacements.put(e.id, e);
        }

        @Override
        public void restore(ScreenId id) {
            ScreenEntry old = replacements.remove(id);
            if (old != null) {
                disposeScreenEntry(old);
            }
        }

        @Override
        public boolean isReplaced(ScreenId id) {
            return replacements.containsKey(id);
        }

        private void disposeScreenEntry(ScreenEntry e) {
            boolean wasActive = (activeScreen == e);
            if (e.actor != null) {
                e.actor.remove();
            }
            if (e.screen != null) {
                if (wasActive) {
                    try {
                        e.screen.onHide();
                    } catch (Throwable ignored) {
                    }
                }
                try {
                    e.screen.dispose();
                } catch (Throwable ignored) {
                }
            }
            if (wasActive) {
                SheepApiRuntime.onScreenClose(e.id);
                activeScreen = null;
            }
        }

        boolean shouldSuppressNativeNow() {
            // Only suppress the native view once our replacement screen was actually
            // created and is currently active. On the transition frame the native UI
            // keeps drawing while the custom screen is built/drawn; if creation fails
            // the native screen stays visible instead of leaving a black frame.
            ScreenEntry active = activeScreen;
            if (active == null || active.failed || active.actor == null || active.screen == null) {
                return false;
            }
            ScreenId cur = NativeBridge.currentScreenId();
            if (cur == null || !cur.equals(active.id)) {
                return false;
            }
            return replacements.get(cur) == active;
        }

        private void ensureScreenCreated(ScreenEntry e) {
            if (e.created) {
                return;
            }
            e.created = true;
            try {
                e.screen = e.direct != null ? e.direct : e.factory.create(e.id);
                if (e.screen == null) {
                    throw new IllegalStateException("factory returned null for " + e.id);
                }
                e.actor = e.screen.createActor(context);
                if (e.actor != null) {
                    e.actor.setVisible(true);
                }
            } catch (Throwable t) {
                e.failed = true;
                Gdx.app.error("[sheep-ui]", "Failed to create custom screen " + e.id + "; native screen remains active", t);
            }
        }

        private void refreshScreen(float delta) {
            int viewId = NativeBridge.currentViewId();
            ScreenId cur = NativeBridge.currentScreenId();
            currentScreenId = cur;
            if (viewId != lastNativeViewId) {
                lastNativeViewId = viewId;
                SheepApiRuntime.onNativeScreenChanged(viewId, cur);
            }
            ScreenEntry wanted = cur == null ? null : replacements.get(cur);
            if (wanted != null && wanted.failed) {
                wanted = null;
            }
            if (wanted != activeScreen) {
                if (activeScreen != null) {
                    if (activeScreen.actor != null) {
                        activeScreen.actor.remove();
                    }
                    if (activeScreen.screen != null) {
                        try {
                            activeScreen.screen.onHide();
                        } catch (Throwable ignored) {
                        }
                    }
                    SheepApiRuntime.onScreenClose(activeScreen.id);
                }
                activeScreen = wanted;
                if (wanted != null) {
                    ensureScreenCreated(wanted);
                    if (wanted.failed) {
                        activeScreen = null;
                    } else {
                        if (wanted.actor != null && wanted.actor.getParent() == null) {
                            screenLayer.addActor(wanted.actor);
                        }
                        SheepApiRuntime.onScreenOpen(wanted.id);
                    }
                }
            }
            if (activeScreen != null && activeScreen.screen != null) {
                try {
                    activeScreen.screen.update(context, delta);
                } catch (Throwable t) {
                    Gdx.app.error("[sheep-ui]", "Screen update failed (" + activeScreen.id + ")", t);
                }
            }
        }

        // ------------------------------------------------------------------
        // Lifecycle
        // ------------------------------------------------------------------

        private void detectDisplayResolution() {
            windowWidth = Gdx.graphics.getWidth();
            windowHeight = Gdx.graphics.getHeight();
            if (Gdx.app != null
                    && Gdx.app.getType() == com.badlogic.gdx.Application.ApplicationType.Android) {
                // Android has no AWT toolkit and no desktop window/screen mismatch prompt.
                displayWidth = windowWidth > 0 ? windowWidth : 1920;
                displayHeight = windowHeight > 0 ? windowHeight : 1080;
                resolutionMismatch = false;
                logUi("resolution check: android window=" + windowWidth + "x" + windowHeight + " mismatch=false");
                return;
            }
            int screenW = 0;
            int screenH = 0;
            try {
                if (!java.awt.GraphicsEnvironment.isHeadless()) {
                    java.awt.Dimension size = java.awt.Toolkit.getDefaultToolkit().getScreenSize();
                    if (size != null) {
                        screenW = size.width;
                        screenH = size.height;
                    }
                }
            } catch (Throwable ignored) {
            }
            if (screenW <= 0 || screenH <= 0) {
                try {
                    com.badlogic.gdx.Graphics.DisplayMode mode = Gdx.graphics.getDisplayMode();
                    if (mode != null) {
                        screenW = mode.width;
                        screenH = mode.height;
                    }
                } catch (Throwable ignored) {
                }
            }
            if (screenW <= 0 || screenH <= 0) {
                screenW = 1920;
                screenH = 1080;
            }
            displayWidth = screenW;
            displayHeight = screenH;
            resolutionMismatch = resolutionDiffers(windowWidth, windowHeight, screenW, screenH);
            logUi("resolution check: window=" + windowWidth + "x" + windowHeight
                    + " screen=" + screenW + "x" + screenH + " mismatch=" + resolutionMismatch);
        }

        /**
         * Window managers report the client area (screen minus title bar/borders), so
         * a full-screen-width window like 1920x1060 on a 1920x1080 screen is not a real
         * resolution mismatch. Only larger differences are treated as mismatches.
         */
        private static boolean resolutionDiffers(int ww, int wh, int sw, int sh) {
            if (ww == sw && wh == sh) {
                return false;
            }
            if (Math.abs(ww - sw) <= 32 && Math.abs(wh - sh) <= 64) {
                return false;
            }
            return true;
        }

        private void showResolutionPrompt() {
            logUi("resolution prompt shown");
            UI.addOverlay(RESOLUTION_PROMPT_OVERLAY_ID, UiLayer.MODAL, new UiOverlay() {
                @Override
                public Actor createActor(final UiContext ctx) {
                    Table root = new Table(ctx.kit().skin());
                    root.setFillParent(true);
                    root.setTouchable(Touchable.enabled);
                    root.setBackground(ctx.kit().skin().newDrawable("white", new Color(0f, 0f, 0f, 0.58f)));
                    Table panel = ctx.kit().panel();
                    Label heading = ctx.kit().title("分辨率提示");
                    heading.setColor(ctx.theme().accent);
                    panel.add(heading).padBottom(12f).row();
                    panel.add(ctx.kit().label(RESOLUTION_PROMPT_TEXT)).padBottom(18f).row();
                    Table buttons = new Table(ctx.kit().skin());
                    TextButton yes = ctx.kit().button("是", new Runnable() {
                        @Override public void run() {
                            chooseResolution(1);
                        }
                    });
                    TextButton no = ctx.kit().button("否", new Runnable() {
                        @Override public void run() {
                            chooseResolution(2);
                        }
                    });
                    resolutionYesButton = yes;
                    resolutionNoButton = no;
                    buttons.add(yes).width(180f).height(46f).padRight(12f);
                    buttons.add(no).width(180f).height(46f);
                    panel.add(buttons).right().row();
                    root.add(panel).width(820f);
                    return root;
                }
            });
        }

        private void chooseResolution(int choice) {
            if (!overlays.containsKey(RESOLUTION_PROMPT_OVERLAY_ID)) {
                return;
            }
            pendingResolutionChoice = 0;
            resolutionYesButton = null;
            resolutionNoButton = null;
            UI.removeOverlay(RESOLUTION_PROMPT_OVERLAY_ID);
            if (choice == 1) {
                applyScreenResolution();
            } else {
                logUi("resolution prompt: keep current window resolution");
            }
        }

        private Actor hitForMapping(int mapping, int screenX, int screenY) {
            float[] p = stagePointForMapping(mapping, screenX, screenY);
            return stage.hit(p[0], p[1], true);
        }

        private static boolean isDescendantOf(Actor hit, Actor ancestor) {
            while (hit != null) {
                if (hit == ancestor) {
                    return true;
                }
                hit = hit.getParent();
            }
            return false;
        }

        private int resolutionChoiceAt(int mapping, int screenX, int screenY) {
            Actor hit = hitForMapping(mapping, screenX, screenY);
            if (resolutionYesButton != null && isDescendantOf(hit, resolutionYesButton)) {
                return 1;
            }
            if (resolutionNoButton != null && isDescendantOf(hit, resolutionNoButton)) {
                return 2;
            }
            return 0;
        }

        private static String hitName(Actor actor) {
            if (actor == null) {
                return "null";
            }
            return actor.getClass().getSimpleName();
        }

        boolean handleResolutionPointerDown(int screenX, int screenY, int button) {
            if (!overlays.containsKey(RESOLUTION_PROMPT_OVERLAY_ID)) {
                return false;
            }
            if (button != 0) {
                pendingResolutionChoice = 0;
                return false;
            }
            for (int mapping : candidateMappings()) {
                int choice = resolutionChoiceAt(mapping, screenX, screenY);
                if (choice != 0) {
                    pendingResolutionChoice = choice;
                    logUi("resolution prompt: pointer down choice=" + (choice == 1 ? "yes" : "no")
                            + " mapping=" + mapping);
                    return true;
                }
            }
            pendingResolutionChoice = 0;
            return false;
        }

        boolean handleResolutionPointerUp(int button) {
            if (!overlays.containsKey(RESOLUTION_PROMPT_OVERLAY_ID)) {
                pendingResolutionChoice = 0;
                return false;
            }
            if (pendingResolutionChoice != 0) {
                int choice = pendingResolutionChoice;
                pendingResolutionChoice = 0;
                if (button == 0) {
                    chooseResolution(choice);
                }
                return true;
            }
            return false;
        }

        boolean handleResolutionKey(int keycode) {
            if (!overlays.containsKey(RESOLUTION_PROMPT_OVERLAY_ID)) {
                return false;
            }
            if (keycode == Input.Keys.Y || keycode == Input.Keys.ENTER || keycode == Input.Keys.NUMPAD_ENTER) {
                logUi("resolution prompt: key choice=yes");
                chooseResolution(1);
                return true;
            }
            if (keycode == Input.Keys.N || keycode == Input.Keys.ESCAPE) {
                logUi("resolution prompt: key choice=no");
                chooseResolution(2);
                return true;
            }
            return false;
        }

        private void applyScreenResolution() {
            final int targetW = displayWidth;
            final int targetH = displayHeight;
            boolean fullscreen = false;
            try {
                Class<?> desktop = Class.forName("aoc.kingdoms.lukasz.jakowski.setting.SettingsDesktop");
                try {
                    java.lang.reflect.Field fs = desktop.getDeclaredField("fullscreen");
                    fs.setAccessible(true);
                    fullscreen = fs.getBoolean(null);
                } catch (Throwable ignored) {
                }
                try {
                    java.lang.reflect.Field w = desktop.getDeclaredField("iWidth");
                    w.setAccessible(true);
                    w.setInt(null, targetW);
                    java.lang.reflect.Field h = desktop.getDeclaredField("iHeight");
                    h.setAccessible(true);
                    h.setInt(null, targetH);
                } catch (Throwable ignored) {
                }
                try {
                    desktop.getMethod("saveConfig").invoke(null);
                } catch (Throwable ignored) {
                }
            } catch (Throwable ignored) {
            }
            try {
                if (fullscreen) {
                    Gdx.graphics.setFullscreenMode(Gdx.graphics.getDisplayMode());
                } else {
                    Gdx.graphics.setWindowedMode(targetW, targetH);
                }
                windowWidth = Gdx.graphics.getWidth();
                windowHeight = Gdx.graphics.getHeight();
                resolutionMismatch = resolutionDiffers(windowWidth, windowHeight, displayWidth, displayHeight);
                logUi("resolution prompt: applied " + targetW + "x" + targetH
                        + " (window now " + windowWidth + "x" + windowHeight + ")");
            } catch (Throwable t) {
                logUiWarn("resolution prompt: failed to change window resolution: " + t.getMessage());
            }
        }

        private void init() {
            detectDisplayResolution();
            // Custom UI labels may contain Chinese (mod names, prompts, mod
            // supplied text). Always default to the game's bundled CJK font
            // instead of libGDX's Latin-only BitmapFont unless a mod explicitly
            // configured UiTheme.fontPath before the first UI frame.
            if (theme.fontPath == null || theme.fontPath.trim().isEmpty()) {
                try {
                    theme.useDefaultCjkFont(theme.fontSize > 0 ? theme.fontSize : 24);
                } catch (Throwable ignored) {
                }
            }
            viewport = new FitViewport(LOGICAL_WIDTH, LOGICAL_HEIGHT);
            batch = new SpriteBatch();
            stage = new Stage(viewport, batch);
            skin = new Skin();

            BitmapFont font = null;
            BitmapFont titleFont = null;
            if (theme.fontPath != null && !theme.fontPath.trim().isEmpty()) {
                try {
                    font = FontManager.loadFont(theme.fontPath, theme.fontSize);
                    titleFont = FontManager.loadFont(theme.fontPath, Math.max(theme.fontSize + 8, Math.round(theme.fontSize * 1.6f)));
                    logUi("ui font loaded: " + theme.fontPath + " (" + theme.fontSize + ")");
                } catch (Throwable t) {
                    logUiWarn("Custom font failed (" + theme.fontPath + "); falling back to default BitmapFont: " + t.getMessage());
                    Gdx.app.error("[sheep-ui]", "Custom font failed (" + theme.fontPath + "); falling back to default BitmapFont", t);
                    font = null;
                    titleFont = null;
                }
            } else {
                logUiWarn("No UI font configured; falling back to Latin-only BitmapFont (CJK text may not render)");
            }
            if (font == null) {
                font = new BitmapFont();
                font.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
            }
            skin.add("default-font", font);
            if (titleFont == null) {
                titleFont = new BitmapFont();
                titleFont.getData().setScale(1.8f);
                titleFont.getRegion().getTexture().setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
            }
            skin.add("title-font", titleFont);

            Pixmap pix = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
            pix.setColor(Color.WHITE);
            pix.fill();
            Texture white = new Texture(pix);
            pix.dispose();
            skin.add("white", white);

            Label.LabelStyle labelStyle = new Label.LabelStyle(font, theme.text);
            skin.add("default", labelStyle, Label.LabelStyle.class);
            Label.LabelStyle titleStyle = new Label.LabelStyle(titleFont, theme.text);
            skin.add("title", titleStyle, Label.LabelStyle.class);

            TextButton.TextButtonStyle buttonStyle = new TextButton.TextButtonStyle();
            buttonStyle.font = font;
            buttonStyle.fontColor = theme.text;
            buttonStyle.downFontColor = theme.text;
            buttonStyle.overFontColor = Color.WHITE;
            buttonStyle.up = skin.newDrawable("white", theme.button);
            buttonStyle.over = skin.newDrawable("white", theme.buttonHover);
            buttonStyle.down = skin.newDrawable("white", theme.buttonPressed);
            buttonStyle.disabled = skin.newDrawable("white", new Color(0.16f, 0.18f, 0.22f, 0.8f));
            buttonStyle.pressedOffsetY = -1f;
            skin.add("default", buttonStyle, TextButton.TextButtonStyle.class);

            TextField.TextFieldStyle fieldStyle = new TextField.TextFieldStyle();
            fieldStyle.font = font;
            fieldStyle.fontColor = theme.text;
            fieldStyle.focusedFontColor = Color.WHITE;
            fieldStyle.background = skin.newDrawable("white", new Color(0.08f, 0.10f, 0.14f, 1f));
            fieldStyle.focusedBackground = skin.newDrawable("white", new Color(0.13f, 0.16f, 0.22f, 1f));
            fieldStyle.cursor = skin.newDrawable("white", theme.accent);
            fieldStyle.selection = skin.newDrawable("white", new Color(theme.accent.r, theme.accent.g, theme.accent.b, 0.35f));
            skin.add("default", fieldStyle, TextField.TextFieldStyle.class);

            CheckBox.CheckBoxStyle checkStyle = new CheckBox.CheckBoxStyle();
            checkStyle.font = font;
            checkStyle.fontColor = theme.text;
            checkStyle.checkboxOff = skin.newDrawable("white", theme.button);
            checkStyle.checkboxOn = skin.newDrawable("white", theme.accent);
            checkStyle.checkboxOver = skin.newDrawable("white", theme.buttonHover);
            skin.add("default", checkStyle, CheckBox.CheckBoxStyle.class);

            ProgressBar.ProgressBarStyle progressStyle = new ProgressBar.ProgressBarStyle();
            progressStyle.background = skin.newDrawable("white", theme.buttonPressed);
            progressStyle.knobBefore = skin.newDrawable("white", theme.accent);
            skin.add("default", progressStyle, ProgressBar.ProgressBarStyle.class);

            Slider.SliderStyle sliderStyle = new Slider.SliderStyle();
            sliderStyle.background = skin.newDrawable("white", theme.buttonPressed);
            sliderStyle.knob = skin.newDrawable("white", theme.accent);
            skin.add("default", sliderStyle, Slider.SliderStyle.class);

            ScrollPane.ScrollPaneStyle scrollStyle = new ScrollPane.ScrollPaneStyle();
            scrollStyle.vScroll = skin.newDrawable("white", new Color(0.08f, 0.10f, 0.14f, 0.8f));
            scrollStyle.vScrollKnob = skin.newDrawable("white", theme.panelBorder);
            scrollStyle.hScroll = skin.newDrawable("white", new Color(0.08f, 0.10f, 0.14f, 0.8f));
            scrollStyle.hScrollKnob = skin.newDrawable("white", theme.panelBorder);
            skin.add("default", scrollStyle, ScrollPane.ScrollPaneStyle.class);

            List.ListStyle listStyle = new List.ListStyle();
            listStyle.font = font;
            listStyle.fontColorSelected = theme.text;
            listStyle.fontColorUnselected = theme.mutedText;
            listStyle.selection = skin.newDrawable("white", theme.buttonHover);
            listStyle.background = skin.newDrawable("white", theme.background);
            skin.add("default", listStyle, List.ListStyle.class);

            SelectBox.SelectBoxStyle selectStyle = new SelectBox.SelectBoxStyle();
            selectStyle.font = font;
            selectStyle.fontColor = theme.text;
            selectStyle.overFontColor = Color.WHITE;
            selectStyle.background = skin.newDrawable("white", theme.button);
            selectStyle.backgroundOver = skin.newDrawable("white", theme.buttonHover);
            selectStyle.scrollStyle = scrollStyle;
            selectStyle.listStyle = listStyle;
            skin.add("default", selectStyle, SelectBox.SelectBoxStyle.class);

            Window.WindowStyle windowStyle = new Window.WindowStyle();
            windowStyle.titleFont = font;
            windowStyle.titleFontColor = theme.accent;
            windowStyle.background = skin.newDrawable("white", theme.panel);
            skin.add("default", windowStyle, Window.WindowStyle.class);

            kit = new UiKit(skin, theme);
            context = new UiContext(stage, theme, kit, this);

            screenLayer = new Group();
            screenLayer.setSize(LOGICAL_WIDTH, LOGICAL_HEIGHT);
            screenLayer.setTransform(false);
            screenLayer.setTouchable(Touchable.childrenOnly);
            stage.addActor(screenLayer);

            for (UiLayer layer : UiLayer.values()) {
                Group g = new Group();
                g.setSize(LOGICAL_WIDTH, LOGICAL_HEIGHT);
                g.setTransform(false);
                // Full-screen layer groups must not become hit targets themselves;
                // otherwise the topmost layer (DEBUG) swallows every click.
                g.setTouchable(Touchable.childrenOnly);
                layers.put(layer, g);
                stage.addActor(g);
            }
            for (Entry e : overlays.values()) {
                createEntry(e);
            }

            uiInput = new UiInputProcessor(stage, this);
            installedMultiplexer = null;
            previousInput = null;
            ensureInputProcessor();
            initialized = true;
            bind("sheep.builtin.modManager", Input.Keys.F10, new Runnable() {
                @Override public void run() { openModManager(); }
            });
            try {
                if (SheepApiRuntime.get() != null && SheepApiRuntime.get().context().isDevMode()) {
                    bind("sheep.builtin.reloadData", Input.Keys.F11, new Runnable() {
                        @Override public void run() { SheepApi.reloadData(); }
                    });
                    bind("sheep.builtin.reloadScripts", Input.Keys.F12, new Runnable() {
                        @Override public void run() { SheepApi.reloadScripts(); }
                    });
                }
            } catch (Throwable ignored) {
            }
            if (!overlays.containsKey(TOOLBAR_OVERLAY_ID)) {
                rebuildMenuToolbar();
            }
            if (resolutionMismatch) {
                logUiWarn("Window resolution " + windowWidth + "x" + windowHeight
                        + " does not match screen resolution " + displayWidth + "x" + displayHeight
                        + "; UI input will try multiple coordinate mappings");
                showResolutionPrompt();
            }
        }

        boolean hasModal() {
            for (Entry e : overlays.values()) {
                if (e.layer == UiLayer.MODAL) {
                    if (e.actor == null || e.actor.isVisible()) {
                        return true;
                    }
                }
            }
            return false;
        }

        boolean capturesAllInputNow() {
            if (activeScreen != null && activeScreen.screen != null && activeScreen.screen.captureAllInput()) {
                return true;
            }
            return hasModal();
        }

        /**
         * The game (and input-wrapping mods) can call Gdx.input.setInputProcessor
         * after UI init. Keep our input layer wrapped around whatever processor is
         * currently active so UI buttons/keys continue to receive events.
         */
        private void ensureInputProcessor() {
            try {
                if (Gdx.input == null || uiInput == null) {
                    return;
                }
                InputProcessor current = Gdx.input.getInputProcessor();
                if (containsInputProcessor(current, uiInput)) {
                    return;
                }
                previousInput = current;
                if (current != null) {
                    installedMultiplexer = new InputMultiplexer(uiInput, current);
                    Gdx.input.setInputProcessor(installedMultiplexer);
                } else {
                    installedMultiplexer = null;
                    Gdx.input.setInputProcessor(uiInput);
                }
                if (initialized && !inputReattachLogged) {
                    inputReattachLogged = true;
                    logUi("InputProcessor reattached after being replaced by game/mod");
                }
            } catch (Throwable ignored) {
                // Never break rendering because input reattachment failed.
            }
        }

        private boolean hasActionableHit(float stageX, float stageY) {
            try {
                Actor hit = stage.hit(stageX, stageY, true);
                while (hit != null) {
                    if (hit.getListeners().size > 0) {
                        return true;
                    }
                    hit = hit.getParent();
                }
            } catch (Throwable ignored) {
            }
            return false;
        }

        private int[] candidateMappings() {
            // 0 = normal FitViewport unproject; 1 = treat input as screen-resolution pixels
            // (top-left) and scale into the 1920x1080 UI world; 2 = raw 1920x1080 logical.
            return resolutionMismatch ? new int[]{1, 0, 2} : new int[]{0, 1, 2};
        }

        private float[] stagePointForMapping(int mapping, int screenX, int screenY) {
            if (mapping == 1) {
                float sx = (float) screenX / Math.max(1, displayWidth) * LOGICAL_WIDTH;
                float sy = LOGICAL_HEIGHT - (float) screenY / Math.max(1, displayHeight) * LOGICAL_HEIGHT;
                return new float[]{sx, sy};
            }
            if (mapping == 2) {
                return new float[]{screenX, LOGICAL_HEIGHT - screenY};
            }
            Vector2 normal = stage.screenToStageCoordinates(new Vector2(screenX, screenY));
            return new float[]{normal.x, normal.y};
        }

        private float[] inputPointForMapping(int mapping, int screenX, int screenY) {
            if (mapping == 0) {
                return new float[]{screenX, screenY};
            }
            float[] stagePoint = stagePointForMapping(mapping, screenX, screenY);
            Vector2 projected = stage.stageToScreenCoordinates(new Vector2(stagePoint[0], stagePoint[1]));
            return new float[]{projected.x, projected.y};
        }

        private boolean isActionableMapping(int mapping, int screenX, int screenY) {
            float[] p = stagePointForMapping(mapping, screenX, screenY);
            return hasActionableHit(p[0], p[1]);
        }

        private int pickMapping(int screenX, int screenY, int preferred) {
            int[] candidates = candidateMappings();
            if (preferred >= 0 && preferred <= 2) {
                if (isActionableMapping(preferred, screenX, screenY)) {
                    return preferred;
                }
                for (int candidate : candidates) {
                    if (candidate != preferred && isActionableMapping(candidate, screenX, screenY)) {
                        return candidate;
                    }
                }
                return preferred;
            }
            for (int candidate : candidates) {
                if (isActionableMapping(candidate, screenX, screenY)) {
                    return candidate;
                }
            }
            return candidates[0];
        }

        /**
         * Resolve input coordinates for this event by trying every candidate mapping,
         * not just the FitViewport one. The pointer's mapping is sticky across
         * down/drag/up so a click sequence stays consistent.
         */
        float[] mapTouchPoint(int screenX, int screenY, int pointer, boolean down) {
            boolean validPointer = pointer >= 0 && pointer < touchMapping.length;
            int previous = validPointer ? touchMapping[pointer] : 0;
            int mapping;
            if (down) {
                mapping = pickMapping(screenX, screenY, -1);
                if (validPointer) {
                    touchMapping[pointer] = mapping;
                    touchMappingLocked[pointer] = true;
                }
            } else if (validPointer && touchMappingLocked[pointer]) {
                // Keep the same coordinate mapping for the whole down/drag/up gesture.
                mapping = touchMapping[pointer];
            } else {
                mapping = pickMapping(screenX, screenY, previous);
                if (validPointer) {
                    touchMapping[pointer] = mapping;
                }
            }
            if (down) {
                float[] stagePoint = stagePointForMapping(mapping, screenX, screenY);
                String hits = "";
                for (int candidate : candidateMappings()) {
                    hits += (hits.isEmpty() ? "" : ",") + candidate + ":" + hitName(hitForMapping(candidate, screenX, screenY));
                }
                logUi("touchDown screen=(" + screenX + "," + screenY + ") window="
                        + windowWidth + "x" + windowHeight + " screen=" + displayWidth + "x" + displayHeight
                        + " mismatch=" + resolutionMismatch + " viewport="
                        + stage.getViewport().getScreenWidth() + "x" + stage.getViewport().getScreenHeight()
                        + " mapping=" + mapping + " stage=(" + stagePoint[0] + "," + stagePoint[1] + ")"
                        + " hits=[" + hits + "] modal=" + hasModal());
            }
            return inputPointForMapping(mapping, screenX, screenY);
        }

        float[] mapHoverPoint(int screenX, int screenY) {
            int mapping = pickMapping(screenX, screenY, hoverMapping);
            hoverMapping = mapping;
            return inputPointForMapping(mapping, screenX, screenY);
        }

        boolean handleEasterEggPointerDown(int button) {
            if (overlays.containsKey(RESOLUTION_PROMPT_OVERLAY_ID)) {
                swallowNextTouchUp = false;
                return false;
            }
            if (button == 0 && overlays.containsKey(EASTER_EGG_8218_OVERLAY_ID)) {
                swallowNextTouchUp = true;
                return true;
            }
            return swallowNextTouchUp;
        }

        boolean handleEasterEggPointerUp(int button) {
            if (overlays.containsKey(RESOLUTION_PROMPT_OVERLAY_ID)) {
                swallowNextTouchUp = false;
                return false;
            }
            if (swallowNextTouchUp) {
                swallowNextTouchUp = false;
                if (button == 0) {
                    close8218Window("pointer");
                }
                return true;
            }
            return false;
        }

        boolean handleEasterEggKey(int keycode) {
            if (overlays.containsKey(RESOLUTION_PROMPT_OVERLAY_ID)) {
                return false;
            }
            if (!overlays.containsKey(EASTER_EGG_8218_OVERLAY_ID)) {
                return false;
            }
            if (keycode == Input.Keys.ESCAPE || keycode == Input.Keys.ENTER
                    || keycode == Input.Keys.NUMPAD_ENTER || keycode == Input.Keys.SPACE) {
                close8218Window("key");
                return true;
            }
            return false;
        }

        private static boolean containsInputProcessor(InputProcessor root, InputProcessor wanted) {
            if (root == null) {
                return false;
            }
            if (root == wanted) {
                return true;
            }
            if (root instanceof InputMultiplexer) {
                for (InputProcessor child : ((InputMultiplexer) root).getProcessors()) {
                    if (containsInputProcessor(child, wanted)) {
                        return true;
                    }
                }
            }
            return false;
        }

        void frame() {
            if (!gameReady) {
                return;
            }
            if (!initialized) {
                if (initFailed) {
                    return;
                }
                try {
                    init();
                } catch (Throwable t) {
                    initFailed = true;
                    Gdx.app.error("[sheep-ui]", "Custom UI initialization failed; native UI remains active", t);
                    return;
                }
            }
            ensureInputProcessor();
            float delta = Math.min(Gdx.graphics.getDeltaTime(), 0.1f);
            viewport.update(Gdx.graphics.getWidth(), Gdx.graphics.getHeight(), true);
            float w = viewport.getWorldWidth();
            float h = viewport.getWorldHeight();
            screenLayer.setSize(w, h);
            for (Group g : layers.values()) {
                g.setSize(w, h);
            }
            refreshScreen(delta);
            refreshToolbarVisibility();
            for (Entry e : overlays.values()) {
                if (e.actor == null) {
                    continue;
                }
                try {
                    e.overlay.update(context, delta);
                } catch (Throwable t) {
                    Gdx.app.error("[sheep-ui]", "Overlay update failed", t);
                }
            }
            viewport.apply();
            stage.act(delta);
            stage.draw();
        }

        void shutdown() {
            if (!initialized) {
                return;
            }
            initialized = false;
            activeScreen = null;
            for (ScreenEntry e : replacements.values()) {
                if (e.screen != null) {
                    try {
                        e.screen.dispose();
                    } catch (Throwable ignored) {
                    }
                }
            }
            replacements.clear();
            for (Entry e : overlays.values()) {
                try {
                    e.overlay.dispose();
                } catch (Throwable ignored) {
                }
            }
            try {
                if (Gdx.input != null) {
                    InputProcessor current = Gdx.input.getInputProcessor();
                    if (current == installedMultiplexer || current == uiInput) {
                        Gdx.input.setInputProcessor(previousInput);
                    }
                }
            } catch (Throwable ignored) {
            }
            try {
                if (stage != null) {
                    stage.dispose();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (batch != null) {
                    batch.dispose();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (skin != null) {
                    skin.dispose();
                }
            } catch (Throwable ignored) {
            }
            try {
                FontManager.disposeAll();
            } catch (Throwable ignored) {
            }
            initialized = false;
        }
    }

    private static final class UiInputProcessor implements InputProcessor {
        private final Stage stage;
        private final UiImpl ui;

        UiInputProcessor(Stage stage, UiImpl ui) {
            this.stage = stage;
            this.ui = ui;
        }

        @Override
        public boolean keyDown(int keycode) {
            if (sheep.api.ui.UiInput.INSTANCE.dispatchKeyDown(keycode)) return true;
            if (ui.handleResolutionKey(keycode)) return true;
            if (ui.handleEasterEggKey(keycode)) return true;
            if (stage.keyDown(keycode)) return true;
            if (ui.dispatchKey(keycode)) return true;
            return ui.capturesAllInputNow();
        }

        @Override
        public boolean keyUp(int keycode) {
            if (sheep.api.ui.UiInput.INSTANCE.dispatchKeyUp(keycode)) return true;
            return stage.keyUp(keycode) || ui.capturesAllInputNow();
        }

        @Override
        public boolean keyTyped(char character) {
            if (sheep.api.ui.UiInput.INSTANCE.dispatchKeyTyped(character)) return true;
            return stage.keyTyped(character) || ui.capturesAllInputNow();
        }

        @Override
        public boolean touchDown(int screenX, int screenY, int pointer, int button) {
            if (sheep.api.ui.UiInput.INSTANCE.dispatchTouchDown(screenX, screenY, pointer, button)) return true;
            if (ui.handleResolutionPointerDown(screenX, screenY, button)) return true;
            if (ui.handleEasterEggPointerDown(button)) return true;
            float[] p = ui.mapTouchPoint(screenX, screenY, pointer, true);
            return stage.touchDown(Math.round(p[0]), Math.round(p[1]), pointer, button) || ui.capturesAllInputNow();
        }

        @Override
        public boolean touchUp(int screenX, int screenY, int pointer, int button) {
            boolean intercepted = sheep.api.ui.UiInput.INSTANCE.dispatchTouchUp(screenX, screenY, pointer, button);
            if (ui.handleResolutionPointerUp(button)) return true;
            if (ui.handleEasterEggPointerUp(button)) return true;
            float[] p = ui.mapTouchPoint(screenX, screenY, pointer, false);
            if (pointer >= 0 && pointer < ui.touchMapping.length) {
                ui.touchMapping[pointer] = 0;
                ui.touchMappingLocked[pointer] = false;
            }
            if (intercepted) return true;
            return stage.touchUp(Math.round(p[0]), Math.round(p[1]), pointer, button) || ui.capturesAllInputNow();
        }

        // Not present on libGDX 1.10 InputProcessor, but still overrides the default method on 1.12+/1.13.
        public boolean touchCancelled(int screenX, int screenY, int pointer, int button) {
            boolean intercepted = sheep.api.ui.UiInput.INSTANCE.dispatchTouchCancelled(screenX, screenY, pointer, button);
            ui.swallowNextTouchUp = false;
            ui.pendingResolutionChoice = 0;
            for (int i = 0; i < ui.touchMapping.length; i++) {
                ui.touchMapping[i] = 0;
                ui.touchMappingLocked[i] = false;
            }
            if (intercepted) return true;
            return ui.capturesAllInputNow();
        }

        @Override
        public boolean touchDragged(int screenX, int screenY, int pointer) {
            if (sheep.api.ui.UiInput.INSTANCE.dispatchTouchDragged(screenX, screenY, pointer)) return true;
            float[] p = ui.mapTouchPoint(screenX, screenY, pointer, false);
            return stage.touchDragged(Math.round(p[0]), Math.round(p[1]), pointer) || ui.capturesAllInputNow();
        }

        @Override
        public boolean mouseMoved(int screenX, int screenY) {
            if (sheep.api.ui.UiInput.INSTANCE.dispatchMouseMoved(screenX, screenY)) return true;
            float[] p = ui.mapHoverPoint(screenX, screenY);
            return stage.mouseMoved(Math.round(p[0]), Math.round(p[1])) || ui.capturesAllInputNow();
        }

        @Override
        public boolean scrolled(float amountX, float amountY) {
            if (sheep.api.ui.UiInput.INSTANCE.dispatchScrolled(amountX, amountY)) return true;
            return stage.scrolled(amountX, amountY) || ui.capturesAllInputNow();
        }
    }
}
