package sheep.api;

import sheep.api.action.Actions;
import sheep.api.core.EventBusImpl;
import sheep.api.core.ModConfig;
import sheep.api.core.Scheduler;
import sheep.api.core.SheepApiRuntime;
import sheep.api.event.EventBus;
import sheep.api.game.Army;
import sheep.api.game.Calendar;
import sheep.api.game.ContentLookup;
import sheep.api.game.Diplomacy;
import sheep.api.game.Economy;
import sheep.api.game.GameState;
import sheep.api.resource.ResourceManager;
import sheep.api.ui.Ui;
import sheep.api.hook.Hooks;
import sheep.api.hook.MethodHooks;
import sheep.api.ui.impl.UiRuntime;
import sheep.loader.api.LoaderContext;
import sheep.loader.api.ModInfo;
import sheep.loader.api.SheepLogger;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;

/**
 * Public facade of the Sheep API mod. Available after the {@code sheep.api}
 * mod initializer has run (before the game window starts).
 */
public final class SheepApi {
    public static final String API_VERSION = "1.0.0";
    private static volatile SheepApiRuntime runtime;

    private SheepApi() {
    }

    public static void setRuntime(SheepApiRuntime rt) {
        runtime = rt;
    }

    private static SheepApiRuntime require() {
        SheepApiRuntime rt = runtime;
        if (rt == null) {
            throw new IllegalStateException("Sheep API is not initialized (is the sheep.api mod installed and enabled?)");
        }
        return rt;
    }

    public static EventBus events() {
        return require().eventsInternal();
    }

    public static Scheduler scheduler() {
        return require().schedulerInternal();
    }

    /**
     * Configuration directory of the {@code sheep.api} mod itself. For your own
     * mod use {@link #configDir(String)} / {@link #config(String, String)} or
     * the per-mod {@code LoaderContext.configDir()}.
     */
    public static Path configDir() {
        return require().context().configDir();
    }

    /**
     * Per-mod configuration directory: {@code sheep-mod/.sheep/config/<modId>}.
     * The mod id is validated against path traversal.
     */
    public static Path configDir(String modId) {
        validateModId(modId);
        return require().context().loader().sheepHome().resolve(".sheep").resolve("config").resolve(modId);
    }

    /**
     * Loads a JSON config from {@code sheep.api}'s own config directory. Kept
     * for backwards compatibility; mods should use {@link #config(String, String)}.
     */
    public static ModConfig config(String fileName) {
        return ModConfig.load(configDir(), fileName);
    }

    /** Loads a JSON config from the given mod's isolated config directory. */
    public static ModConfig config(String modId, String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) {
            throw new IllegalArgumentException("config fileName is required");
        }
        return ModConfig.load(configDir(modId), fileName);
    }

    private static void validateModId(String modId) {
        if (modId == null || modId.trim().isEmpty()) {
            throw new IllegalArgumentException("mod id is required");
        }
        if (modId.indexOf('/') >= 0 || modId.indexOf('\\') >= 0 || modId.contains("..")) {
            throw new IllegalArgumentException("invalid mod id: " + modId);
        }
    }

    /** True when the current thread is the game main/render thread. */
    public static boolean isMainThread() {
        return require().context().isMainThread();
    }

    /** True when dev mode is enabled (-Dsheep.dev=true / SHEEP_DEV=1). */
    public static boolean isDevMode() {
        return require().context().isDevMode();
    }

    /** Rebuilds the data/JSON/language overlay from disk (dev hot reload). */
    public static boolean reloadData() {
        return require().context().reloadData();
    }

    /** Disposes and reloads all JavaScript script mods and declarative rules from disk (dev hot reload). */
    public static boolean reloadScripts() {
        sheep.api.rules.RuleEngine.reloadAll(require().context());
        sheep.api.script.ScriptRuntime.reloadAll(require().context());
        return true;
    }

    /** Disposes and reloads only declarative JSON rules from disk. */
    public static boolean reloadRules() {
        sheep.api.rules.RuleEngine.reloadAll(require().context());
        return true;
    }

    /** Runs the built-in API self test and writes .sheep/reports/selftest-report.json. */
    public static sheep.api.core.SelfTest.Result runSelfTest() {
        return sheep.api.core.SelfTest.run();
    }

    public static String modId() {
        return require().context().mod().id();
    }

    public static boolean isModLoaded(String modId) {
        return require().context().isModLoaded(modId);
    }

    public static String loaderVersion() {
        return require().context().loader().loaderVersion();
    }

    public static String adapterId() {
        return require().context().loader().adapterId();
    }

    public static Path gameRoot() {
        return require().context().loader().gameRoot();
    }

    /** Mod root directory (usually {@code <gameDir>/sheep-mod}). */
    public static Path sheepHome() {
        return require().context().loader().sheepHome();
    }

    /** Read-only access to game date/time values. */
    public static Calendar calendar() {
        return Calendar.INSTANCE;
    }

    /** Read-only access to high-level game state. */
    public static GameState game() {
        return GameState.INSTANCE;
    }

    public static sheep.api.game.Civilization playerCivilization() {
        return sheep.api.game.Civilization.player();
    }

    public static sheep.api.game.Civilization civilization(int civId) {
        return sheep.api.game.Civilization.find(civId);
    }

    public static java.util.List<sheep.api.game.Civilization> civilizations() {
        return sheep.api.game.Civilization.all();
    }

    public static sheep.api.game.Province province(int provinceId) {
        return sheep.api.game.Province.find(provinceId);
    }

    public static java.util.List<sheep.api.game.Province> provinces() {
        return sheep.api.game.Province.all();
    }

    /** UI registry: custom overlays/screens, themes and native UI bridge. */
    public static Ui ui() {
        return UiRuntime.ui();
    }

    /** Map camera, coordinates, zoom and map draw hooks. */
    public static sheep.api.game.MapView mapView() {
        return sheep.api.game.MapView.INSTANCE;
    }

    /** Scenario/editor integration: active editing object, custom pages/entries and sidecar data. */
    public static sheep.api.editor.ScenarioEditor editor() {
        return sheep.api.editor.ScenarioEditor.INSTANCE;
    }

    /** Reserved Unified Fabric Multiplayer Session (UFMS) surface. */
    public static sheep.api.ufms.Ufms ufms() {
        return sheep.api.ufms.Ufms.INSTANCE;
    }

    /** Native settlement hook catalog (typed economy/finance/research/construction/casualty/surrender/victory entries). */
    public static List<sheep.api.event.SettlementCatalog.Entry> settlementCatalog() {
        return sheep.api.event.SettlementCatalog.all();
    }

    /** Programmatic gameplay actions (main thread only). */
    public static Actions actions() {
        return Actions.INSTANCE;
    }

    /** Loader hook subscriptions (same hooks that drive the typed events, plus onAny). */
    public static Hooks hooks() {
        return Hooks.INSTANCE;
    }

    /** Generic method-level hook registry (before/after args, return and skip-original). */
    public static MethodHooks methodHooks() {
        return MethodHooks.INSTANCE;
    }

    /** Invalidates the per-frame world snapshot cache after bulk object/state changes. */
    public static void refreshWorld() {
        sheep.api.game.WorldCache.invalidate();
    }

    /** Per-mod sidecar save data isolated by mod id and current save slot. */
    public static sheep.api.save.SaveData saveData(String modId) {
        return sheep.api.save.SaveData.forMod(modId);
    }

    /** Generic static content/definition tables access. */
    public static ContentLookup content() {
        return ContentLookup.INSTANCE;
    }

    public static Diplomacy diplomacy(int civId) {
        return Diplomacy.of(civId);
    }

    public static boolean atWar(int civA, int civB) {
        return Diplomacy.atWar(civA, civB);
    }

    public static boolean allied(int civA, int civB) {
        return Diplomacy.allied(civA, civB);
    }

    public static List<Army> armies() {
        return Army.all();
    }

    public static List<Army> armiesOf(int civId) {
        return Army.ofCiv(civId);
    }

    public static List<Army> playerArmies() {
        return Army.playerArmies();
    }

    public static Economy economy(int civId) {
        return Economy.of(civId);
    }

    public static ResourceManager resources() {
        return ResourceManager.INSTANCE;
    }

    public static List<ModInfo> mods() {
        List<ModInfo> list = require().context().loadedMods();
        return list == null ? Collections.<ModInfo>emptyList() : list;
    }

    public static ModInfo modInfo(String modId) {
        return require().context().modInfo(modId);
    }

    public static SheepLogger log() {
        return require().context().logger();
    }
}
