package sheep.api.ui;

import java.util.Set;

/**
 * Custom UI registry. Overlays are rendered after the native game UI each
 * frame; mods can combine this with Mixins/native bridge for full UI
 * replacement or editing (expanded in later API phases).
 */
public interface Ui {
    /** Adds or replaces an overlay. Must be called on the main thread. */
    void addOverlay(String id, UiLayer layer, UiOverlay overlay);

    void removeOverlay(String id);

    boolean hasOverlay(String id);

    Set<String> overlayIds();

    UiTheme theme();

    UiKit kit();

    /** Replace/restore native screens with custom full-screen implementations. */
    ScreenRegistry screens();

    /** Currently mapped native screen id, or null when the view is unknown/unmapped. */
    ScreenId currentScreen();

    /** Non-null after the first rendered frame (GL context ready). */
    UiContext context();

    /** Current logical width/height of the custom UI viewport (1920x1080). */
    float width();

    float height();

    /** Shows a short auto-dismissing toast notification on the custom UI layer. */
    void toast(String message);

    /** Shows a toast for the given number of main-thread frames. */
    void toast(String message, int durationFrames);

    /** Global key bindings handled on the main thread. */
    Keybindings keybindings();

    /** Buttons shown on the native main-menu toolbar overlay. */
    MenuButtons menuButtons();

    /** Mod settings pages reachable from the main-menu toolbar. */
    ModSettings settings();

    /** Raw, priority-ordered input interceptors that run before the UI stage and game input. */
    default UiInput input() {
        return UiInput.INSTANCE;
    }

    /** Opens the built-in in-game mod manager overlay (also bound to F10 by default). */
    void openModManager();

    void closeModManager();

    boolean isModManagerOpen();
}
