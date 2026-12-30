package sheep.loader.hooks;

import com.badlogic.gdx.files.FileHandle;
import sheep.loader.SheepRuntime;
import sheep.loader.api.GameHooks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;

/**
 * Static entry points injected into game bytecode by the transformer. Keep
 * method names and descriptors in sync with {@code HookTransformer} and the
 * adapter files.
 */
public final class SheepHooks {
    private SheepHooks() {
    }

    private static SheepRuntime runtime() {
        return SheepRuntime.get();
    }

    /** Injected at the start of {@code AA_Game.create()}. */
    public static void onGameCreate() {
        SheepRuntime rt = runtime();
        if (rt != null) {
            rt.handleGameCreate();
        }
    }

    /** Injected before normal returns of {@code AA_Game.create()}. */
    public static void onGameReady() {
        SheepRuntime rt = runtime();
        if (rt != null) {
            rt.handleGameReady();
        }
    }

    /** Injected before normal returns of {@code AA_Game.render()}. */
    public static void onFrame() {
        SheepRuntime rt = runtime();
        if (rt != null) {
            rt.handleFrame();
        }
    }

    /** Injected at the start of {@code AA_Game.dispose()}. */
    public static void onDispose() {
        SheepRuntime rt = runtime();
        if (rt != null) {
            rt.handleDispose();
        }
    }

    /** Injected before normal returns of {@code Game_Calendar.updateDateNextTurn()}. */
    public static void onDateChanged() {
        SheepRuntime rt = runtime();
        if (rt != null) {
            rt.handleDateChanged();
        }
    }

    /** Injected before normal returns of {@code GameThread.updateNewMonth()}. */
    public static void onMonthChanged() {
        SheepRuntime rt = runtime();
        if (rt != null) {
            rt.handleMonthChanged();
        }
    }

    /** Injected before normal returns of {@code GameThread.updateNewYear()}. */
    public static void onYearChanged() {
        SheepRuntime rt = runtime();
        if (rt != null) {
            rt.handleYearChanged();
        }
    }

    /**
     * Replaces the {@code SteamManager.init()} call inside {@code AA_Game.create()}.
     * The 2024-10-25 Windows build ships 64-bit Steamworks natives that crash in
     * {@code SteamUGC.getNumSubscribedItems()} when the Steam client is not running
     * (for example under Wine). We load the native libraries and only call the
     * original init when the Steam client is actually running. If it is not,
     * {@code SteamManager.initSteam} is set to false so the game's own guards skip
     * Steam/Workshop features while local files and Sheep mods keep working.
     * Set {@code -Dsheep.disableSteam=true} or {@code SHEEP_DISABLE_STEAM=1} to force local-only mode.
     */
    public static void steamInit() {
        SheepRuntime rt = runtime();
        boolean forceDisable = Boolean.parseBoolean(System.getProperty("sheep.disableSteam", "false"))
                || "1".equals(System.getenv("SHEEP_DISABLE_STEAM"))
                || "true".equalsIgnoreCase(System.getenv("SHEEP_DISABLE_STEAM"));
        boolean useSteam = false;
        if (!forceDisable) {
            try {
                Class<?> api = Class.forName("com.codedisaster.steamworks.SteamAPI");
                api.getMethod("loadLibraries").invoke(null);
                Object running = api.getMethod("isSteamRunning").invoke(null);
                useSteam = Boolean.TRUE.equals(running);
            } catch (Throwable t) {
                useSteam = false;
                if (rt != null) {
                    rt.log().info("Steam native libraries unavailable (" + t.getClass().getSimpleName() + "); continuing without Steam");
                }
            }
        }
        if (!useSteam) {
            try {
                Class<?> manager = Class.forName("aoc.kingdoms.lukasz.jakowski.Steam.SteamManager");
                manager.getField("initSteam").setBoolean(null, false);
                if (rt != null) {
                    rt.log().info("Steam client not running or disabled: skipping Steam/Workshop initialization; local mods are still available");
                }
            } catch (Throwable t) {
                if (rt != null) {
                    rt.log().error("Failed to switch Steam integration off", t);
                }
            }
            return;
        }
        try {
            Class<?> manager = Class.forName("aoc.kingdoms.lukasz.jakowski.Steam.SteamManager");
            manager.getMethod("init").invoke(null);
            if (rt != null) {
                rt.log().info("Steam integration initialized");
            }
        } catch (Throwable t) {
            try {
                Class<?> manager = Class.forName("aoc.kingdoms.lukasz.jakowski.Steam.SteamManager");
                manager.getField("initSteam").setBoolean(null, false);
            } catch (Throwable ignored) {
            }
            if (rt != null) {
                rt.log().error("Steam initialization failed; continuing without Steam", t);
            }
        }
    }

    /**
     * Replaces {@code SteamUserStats.requestCurrentStats()} in {@code AA_Game.create()}.
     * The receiver may be null when Steam integration is off; in that case this is a no-op.
     */
    public static boolean steamRequestCurrentStats(Object userStats) {
        if (userStats == null) {
            return false;
        }
        try {
            Object result = userStats.getClass().getMethod("requestCurrentStats").invoke(userStats);
            return result instanceof Boolean && (Boolean) result;
        } catch (Throwable t) {
            SheepRuntime rt = runtime();
            if (rt != null) {
                rt.log().debug("Steam requestCurrentStats skipped: " + t);
            }
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Extended core hooks (0.8.5): forwarded to GameHooks.
    // Every method catches Throwable so a misbehaving listener can never
    // break the game's own call path.
    // ------------------------------------------------------------------

    public static void onTurnBefore(int days) {
        GameHooks.fire(GameHooks.TURN_BEFORE, days);
    }

    public static void onTurnAfter(int days) {
        GameHooks.fire(GameHooks.TURN_AFTER, days);
    }

    public static void onDateChangedGameHook() {
        GameHooks.fire(GameHooks.DATE_CHANGED);
    }

    public static void onMonthChangedGameHook() {
        GameHooks.fire(GameHooks.MONTH_CHANGED);
    }

    public static void onYearChangedGameHook() {
        GameHooks.fire(GameHooks.YEAR_CHANGED);
    }

    public static void onSaveBefore() {
        GameHooks.fire(GameHooks.SAVE_BEFORE, currentSaveKey());
    }

    public static void onSaveAfter() {
        GameHooks.fire(GameHooks.SAVE_AFTER, currentSaveKey());
    }

    public static void onSaveFailed(Throwable error) {
        GameHooks.fire(GameHooks.SAVE_FAILED, error, currentSaveKey());
    }

    private static volatile boolean saveLoadInit = false;

    /**
     * Injected at Menu_LoadSavedGame.loadAction(int step machine) entry. The
     * method runs once per loading step, so only step 0 emits LOAD_BEFORE and
     * the final SAVE_LOADED event is emitted once from NewGame.initNewGame().
     */
    public static void onLoadBefore(Object menu) {
        int step = readIntField(menu, "iStepID", -1);
        if (step == 0) {
            saveLoadInit = false;
            GameHooks.fire(GameHooks.LOAD_BEFORE);
        }
    }

    /** Injected before NewGame.initNewGame() inside Menu_LoadSavedGame.loadAction. */
    public static void onSaveLoadInitialize() {
        saveLoadInit = true;
    }

    /** Injected at NewGame.initNewGame() RETURN; fires once for new game or save load. */
    public static void onGameInitialized() {
        boolean fromSave = saveLoadInit;
        saveLoadInit = false;
        String scenario = currentScenarioTag();
        int playerCiv = currentPlayerCivId();
        if (fromSave) {
            GameHooks.fire(GameHooks.LOAD_AFTER);
            GameHooks.fire(GameHooks.SAVE_LOADED, scenario, Integer.valueOf(playerCiv), currentSaveKey());
        } else {
            GameHooks.fire(GameHooks.NEW_GAME_STARTED, scenario, Integer.valueOf(playerCiv));
        }
    }

    /** Injected at MapScenarios.loadScenario_64() RETURN (last scenario loading step). */
    public static void onScenarioLoaded() {
        GameHooks.fire(GameHooks.SCENARIO_LOADED, currentScenarioTag());
    }

    private static String currentScenarioTag() {
        try {
            ClassLoader cl = ClassLoader.getSystemClassLoader();
            Class<?> game = Class.forName("aoc.kingdoms.lukasz.jakowski.Game", false, cl);
            Field msField = game.getDeclaredField("mapScenarios");
            msField.setAccessible(true);
            Object ms = msField.get(null);
            if (ms == null) {
                return "";
            }
            Field tagField = ms.getClass().getDeclaredField("sActiveScenarioTag");
            tagField.setAccessible(true);
            Object tag = tagField.get(ms);
            return tag == null ? "" : String.valueOf(tag);
        } catch (Throwable t) {
            return "";
        }
    }

    private static int currentPlayerCivId() {
        try {
            ClassLoader cl = ClassLoader.getSystemClassLoader();
            Class<?> game = Class.forName("aoc.kingdoms.lukasz.jakowski.Game", false, cl);
            Field playerField = game.getDeclaredField("player");
            playerField.setAccessible(true);
            Object player = playerField.get(null);
            if (player == null) {
                return -1;
            }
            Field civField = player.getClass().getDeclaredField("iCivID");
            civField.setAccessible(true);
            return civField.getInt(player);
        } catch (Throwable t) {
            return -1;
        }
    }

    private static String currentSaveKey() {
        try {
            ClassLoader cl = ClassLoader.getSystemClassLoader();
            Class<?> mgr = Class.forName("aoc.kingdoms.lukasz.jakowski.SaveLoad.LoadSavedGameManager", false, cl);
            Field keyField = mgr.getDeclaredField("key");
            keyField.setAccessible(true);
            Object key = keyField.get(null);
            if (key != null) {
                return String.valueOf(key);
            }
        } catch (Throwable ignored) {
        }
        try {
            ClassLoader cl = ClassLoader.getSystemClassLoader();
            Class<?> mgr = Class.forName("aoc.kingdoms.lukasz.jakowski.SaveLoad.SaveGameManager", false, cl);
            Field keyField = mgr.getDeclaredField("saveKey");
            keyField.setAccessible(true);
            Object key = keyField.get(null);
            if (key != null) {
                return String.valueOf(key);
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static volatile int lastViewId = Integer.MIN_VALUE;

    /** Injected at MenuManager.setViewID / setViewIDWithoutAnimation return. */
    public static void onMenuViewChanged(Object menuManager) {
        try {
            int viewId = readIntField(menuManager, "viewID", Integer.MIN_VALUE);
            if (viewId == Integer.MIN_VALUE) {
                return;
            }
            int previous;
            synchronized (SheepHooks.class) {
                previous = lastViewId;
                lastViewId = viewId;
            }
            GameHooks.fire(GameHooks.MENU_VIEW_CHANGED, Integer.valueOf(previous), Integer.valueOf(viewId));
        } catch (Throwable ignored) {
        }
    }

    /** Injected at Menu.actionElement(int) entry; returns true when a listener cancelled the click. */
    public static boolean onMenuElementAction(Object menu, int index) {
        try {
            Object[] info = menuElementInfo(menu, index);
            Object element = info[0];
            String text = (String) info[1];
            String type = (String) info[2];
            return GameHooks.fireCancellable(GameHooks.MENU_ELEMENT_CLICK,
                    menu, Integer.valueOf(index), element, text, type);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Injected at Menu.actionElementPPM(int) entry; returns true when a listener cancelled the right click. */
    public static boolean onMenuElementRightClick(Object menu, int index) {
        try {
            Object[] info = menuElementInfo(menu, index);
            Object element = info[0];
            String text = (String) info[1];
            String type = (String) info[2];
            return GameHooks.fireCancellable(GameHooks.MENU_ELEMENT_RIGHT_CLICK,
                    menu, Integer.valueOf(index), element, text, type);
        } catch (Throwable t) {
            return false;
        }
    }

    private static Object lastHoveredMenu;
    private static Object lastHoveredElement;

    /** Injected at MenuManager.actionMove(int,int) entry; emits a hover event when the hovered element changes. */
    public static void onMenuMouseMove(Object menuManager, int x, int y) {
        try {
            Object element = null;
            if (menuManager != null) {
                try {
                    Method get = menuManager.getClass().getMethod("getMenuElement", int.class, int.class);
                    get.setAccessible(true);
                    element = get.invoke(menuManager, x, y);
                } catch (Throwable ignored) {
                }
            }
            if (element == lastHoveredElement && menuManager == lastHoveredMenu) {
                return;
            }
            lastHoveredElement = element;
            lastHoveredMenu = menuManager;
            String text = "";
            String type = "";
            if (element != null) {
                text = readStringMethod(element, "getText");
                type = readStringMethod(element, "getTypeOfElement");
            }
            GameHooks.fire(GameHooks.MENU_ELEMENT_HOVER, menuManager, element, text, type);
        } catch (Throwable ignored) {
        }
    }

    /** Injected at DiplomacyManager.declareWar(int,int,boolean,List,boolean) entry; true cancels declaration. */
    public static boolean onDeclareWarBefore(int attackerCivId, int defenderCivId,
                                             boolean throughAllies, Object allies, boolean silent) {
        return GameHooks.fireCancellable(GameHooks.WAR_DECLARE_BEFORE,
                Integer.valueOf(attackerCivId), Integer.valueOf(defenderCivId));
    }

    /** Injected at Province.addBuildingConstruction(int,int) entry; true cancels construction queueing. */
    public static boolean onBuildingQueueBefore(Object province, int building, int buildingId) {
        return GameHooks.fireCancellable(GameHooks.BUILDING_QUEUE_BEFORE,
                province, Integer.valueOf(building), Integer.valueOf(buildingId));
    }

    /** Injected at Province.cancelBuildingConstruction(int,int,int) return; result is 0/1. */
    public static void onBuildingCanceledResult(int result, Object province, int arg1, int building, int buildingId) {
        if (result != 0) {
            GameHooks.fire(GameHooks.BUILDING_CANCELED, province,
                    Integer.valueOf(arg1), Integer.valueOf(building), Integer.valueOf(buildingId));
        }
    }

    /** Injected at Province.destroyBuilding(int,int) return. */
    public static void onBuildingDestroyed(Object province, int building, int buildingId) {
        GameHooks.fire(GameHooks.BUILDING_DESTROYED, province,
                Integer.valueOf(building), Integer.valueOf(buildingId));
    }

    /** Injected at Civilization.recruitArmy(ArmyRecruit) entry; true cancels recruitment. */
    public static boolean onRecruitBefore(Object civilization, Object recruit) {
        return GameHooks.fireCancellable(GameHooks.RECRUIT_BEFORE, civilization, recruit);
    }

    /** Injected at Civilization.newMove(...) entry; true cancels the move order. */
    public static boolean onArmyMoveBefore(Object civilization, int fromProvinceId, int toProvinceId,
                                           String armyKey, int arg4, int arg5) {
        return GameHooks.fireCancellable(GameHooks.ARMY_MOVE_BEFORE, civilization,
                Integer.valueOf(fromProvinceId), Integer.valueOf(toProvinceId),
                armyKey == null ? "" : armyKey, Integer.valueOf(arg4), Integer.valueOf(arg5));
    }

    /** Injected at Civilization.takeLoan() return; result is 0/1. */
    public static void onLoanTakenResult(int result, Object civilization) {
        if (result != 0) {
            GameHooks.fire(GameHooks.LOAN_TAKEN, civilization);
        }
    }

    /** Injected at Civilization.repayLoan(int) return; result is 0/1. */
    public static void onLoanRepaidResult(int result, Object civilization, int loanIndex) {
        if (result != 0) {
            GameHooks.fire(GameHooks.LOAN_REPAID, civilization, Integer.valueOf(loanIndex));
        }
    }

    /** Injected at Civilization.setTechnologyResearched(int,boolean) return. */
    public static void onTechnologyResearched(Object civilization, int techId, int researched) {
        GameHooks.fire(GameHooks.TECHNOLOGY_RESEARCHED, civilization,
                Integer.valueOf(techId), Integer.valueOf(researched));
    }

    /** Injected at Civilization.setActiveTechResearch(int) return. */
    public static void onResearchChanged(Object civilization, int techId) {
        GameHooks.fire(GameHooks.RESEARCH_CHANGED, civilization, Integer.valueOf(techId));
    }

    /** Injected at Province.setCivID_RemoveOldAddNewToCiv(int) entry; true cancels ownership change. */
    public static boolean onProvinceOwnerBefore(Object province, int newCivId) {
        int oldCivId = provinceOwnerId(province);
        return GameHooks.fireCancellable(GameHooks.PROVINCE_OWNER_BEFORE,
                province, Integer.valueOf(oldCivId), Integer.valueOf(newCivId));
    }

    /** Injected at Province.setOccupiedByCivID(int) entry. */
    public static void onProvinceControllerChange(Object province, int newCivId) {
        int oldCivId = provinceOccupiedByCivId(province);
        GameHooks.fire(GameHooks.PROVINCE_CONTROLLER_CHANGED,
                province, Integer.valueOf(oldCivId), Integer.valueOf(newCivId));
    }

    /** Injected at Province.startBattle() entry. */
    public static void onBattleStart(Object province) {
        GameHooks.fire(GameHooks.BATTLE_STARTED, province);
    }

    /** Injected at Province.updateArmy_BattleSummary(String) return. */
    public static void onBattleEnded(Object province, String armyKey) {
        GameHooks.fire(GameHooks.BATTLE_ENDED, province, armyKey == null ? "" : armyKey);
    }

    /** Injected at ProvinceData4.setIsUnderSiege_Just(boolean) entry. */
    public static void onSiegeStatus(Object data4, boolean underSiege) {
        int provinceId = provinceIdFromDataList("lProvincesData4", data4);
        GameHooks.fire(GameHooks.SIEGE_STATUS, Integer.valueOf(provinceId), Boolean.valueOf(underSiege));
    }

    /** Injected at ProvinceData4.setSiegeProgress(float) return. */
    public static void onSiegeProgress(Object data4, float progress) {
        int provinceId = provinceIdFromDataList("lProvincesData4", data4);
        GameHooks.fire(GameHooks.SIEGE_PROGRESS, Integer.valueOf(provinceId), Float.valueOf(progress));
    }

    /** Injected at LawsManager.adoptReform(int,int,int) return; result is 0/1. */
    public static void onLawAdoptedResult(int result, int civId, int lawId, int optionId) {
        if (result != 0) {
            GameHooks.fire(GameHooks.LAW_ADOPTED, Integer.valueOf(civId), Integer.valueOf(lawId), Integer.valueOf(optionId));
        }
    }

    /** Injected at EventsManager.takeEventDecision(int,int,int,int) entry. */
    public static void onEventDecision(int civId, int eventType, int eventId, int optionIndex) {
        GameHooks.fire(GameHooks.EVENT_DECISION, Integer.valueOf(civId), Integer.valueOf(eventType),
                Integer.valueOf(eventId), Integer.valueOf(optionIndex));
    }

    private static int provinceIdFromDataList(String field, Object data) {
        if (data == null) {
            return -1;
        }
        try {
            Class<?> game = Class.forName("aoc.kingdoms.lukasz.jakowski.Game", false, ClassLoader.getSystemClassLoader());
            Field f = game.getDeclaredField(field);
            f.setAccessible(true);
            Object list = f.get(null);
            if (list instanceof List) {
                return ((List<?>) list).indexOf(data);
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    /** Injected at AI_Manager.updateAll() entry. */
    public static void onAiUpdate(Object aiManager) {
        GameHooks.fire(GameHooks.AI_UPDATE, aiManager);
    }

    /** Injected at AI_Manager.update_* per-civ entry; true cancels that AI decision step. */
    public static boolean onAiDecisionBefore(String decision, Object aiManager, int civId) {
        return GameHooks.fireCancellable(GameHooks.AI_DECISION, decision,
                Integer.valueOf(civId), aiManager);
    }

    /** Injected at BattleManager.addBattle(Battle) entry. */
    public static void onBattleCreated(Object battle) {
        GameHooks.fire(GameHooks.BATTLE_CREATED, battle);
    }

    /** Injected at Battle.updateBattle() entry (called each battle update tick). */
    public static void onBattleUpdate(Object battle) {
        GameHooks.fire(GameHooks.BATTLE_UPDATE, battle);
    }

    /** Injected at PeaceTreaty.enforceDemands(boolean) entry; true cancels enforcement. */
    public static boolean onPeaceTreatyEnforceBefore(Object treaty, boolean flag) {
        return GameHooks.fireCancellable(GameHooks.PEACE_TREATY_ENFORCE_BEFORE, treaty, Boolean.valueOf(flag));
    }

    /** Injected at Event.runTriggers(int) return; result is 0/1. */
    public static void onEventTriggerResult(int result, Object event, int civId) {
        GameHooks.fire(GameHooks.EVENT_TRIGGER, event, Integer.valueOf(result), Integer.valueOf(civId));
    }

    /** Injected at EventOption.executeOutcome(int) entry; true cancels outcome execution. */
    public static boolean onEventOutcomeBefore(Object option, int civId) {
        return GameHooks.fireCancellable(GameHooks.EVENT_OUTCOME_BEFORE, option, Integer.valueOf(civId));
    }

    private static Object[] menuElementInfo(Object menu, int index) {
        Object element = null;
        String text = "";
        String type = "";
        if (menu != null) {
            try {
                Method get = menu.getClass().getMethod("getMenuElement", int.class);
                get.setAccessible(true);
                element = get.invoke(menu, index);
            } catch (Throwable ignored) {
                List<?> elements = readListField(menu, "menuElements");
                if (elements != null && index >= 0 && index < elements.size()) {
                    element = elements.get(index);
                }
            }
            if (element != null) {
                text = readStringMethod(element, "getText");
                type = readStringMethod(element, "getTypeOfElement");
            }
        }
        return new Object[]{element, text, type};
    }

    private static String readStringMethod(Object target, String name) {
        try {
            Method m = target.getClass().getMethod(name);
            m.setAccessible(true);
            Object v = m.invoke(target);
            return v == null ? "" : String.valueOf(v);
        } catch (Throwable t) {
            return "";
        }
    }

    private static int provinceIdOf(Object province) {
        if (province == null) {
            return -1;
        }
        int id = readIntField(province, "iProvinceID", Integer.MIN_VALUE);
        if (id != Integer.MIN_VALUE) {
            return id;
        }
        try {
            Class<?> game = Class.forName("aoc.kingdoms.lukasz.jakowski.Game", false, ClassLoader.getSystemClassLoader());
            Field f = game.getDeclaredField("lProvinces");
            f.setAccessible(true);
            Object list = f.get(null);
            if (list instanceof List) {
                return ((List<?>) list).indexOf(province);
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    private static Object provinceData(Object province) {
        int id = provinceIdOf(province);
        if (id < 0) {
            return null;
        }
        try {
            Class<?> game = Class.forName("aoc.kingdoms.lukasz.jakowski.Game", false, ClassLoader.getSystemClassLoader());
            Field f = game.getDeclaredField("lProvincesData");
            f.setAccessible(true);
            Object list = f.get(null);
            if (list instanceof List && id < ((List<?>) list).size()) {
                return ((List<?>) list).get(id);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static int provinceOwnerId(Object province) {
        Object data = provinceData(province);
        if (data == null) {
            return -1;
        }
        try {
            Method m = data.getClass().getMethod("getCivID");
            m.setAccessible(true);
            Object v = m.invoke(data);
            if (v instanceof Number) {
                return ((Number) v).intValue();
            }
        } catch (Throwable ignored) {
        }
        return readIntField(data, "c", -1);
    }

    private static int provinceOccupiedByCivId(Object province) {
        Object data = provinceData(province);
        if (data == null) {
            return -1;
        }
        try {
            Method m = data.getClass().getMethod("getOccupiedByCivID");
            m.setAccessible(true);
            Object v = m.invoke(data);
            if (v instanceof Number) {
                return ((Number) v).intValue();
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    /** Injected at DiplomacyManager.declareWar(int,int,boolean,List,boolean) return; result is 0/1. */
    public static void onDeclareWarResult(int result, int attackerCivId, int defenderCivId) {
        if (result != 0) {
            GameHooks.fire(GameHooks.WAR_DECLARED, Integer.valueOf(attackerCivId), Integer.valueOf(defenderCivId));
        }
    }

    /** Injected at DiplomacyManager.whitePeace(String) return; result is 0/1. */
    public static void onPeaceResult(int result, String warKey) {
        if (result != 0) {
            GameHooks.fire(GameHooks.PEACE_MADE, warKey == null ? "" : warKey);
        }
    }

    /** Injected at DiplomacyManager diplomatic action methods. */
    public static void onDiplomacyAction(String action, int civA, int civB) {
        GameHooks.fire(GameHooks.DIPLOMACY_ACTION, action, Integer.valueOf(civA), Integer.valueOf(civB));
    }

    /** Injected at DiplomacyManager.addMilitaryAccess(int,int) return; result is 0/1. */
    public static void onDiplomacyAccessResult(int result, int civA, int civB) {
        if (result != 0) {
            GameHooks.fire(GameHooks.DIPLOMACY_ACTION, "military_access.add", Integer.valueOf(civA), Integer.valueOf(civB));
        }
    }

    /** Injected at Province.addBuildingConstruction(int,int) return; result is 0/1. */
    public static void onBuildingQueuedResult(int result, Object province, int building, int buildingId) {
        if (result != 0) {
            GameHooks.fire(GameHooks.BUILDING_QUEUED, province, Integer.valueOf(building), Integer.valueOf(buildingId));
        }
    }

    /** Injected at Province.addNewBuilding(ProvinceConstructedBuilding) entry. */
    public static void onBuildingCompleted(Object province, Object constructed) {
        GameHooks.fire(GameHooks.BUILDING_COMPLETED, province, constructed);
    }

    /** Injected at Civilization.recruitArmy(ArmyRecruit) return; result is 0/1. */
    public static void onRecruitQueuedResult(int result, Object civilization, Object recruit) {
        if (result != 0) {
            GameHooks.fire(GameHooks.RECRUIT_QUEUED, civilization, recruit);
        }
    }

    /** Injected at Civilization.newMove(int,int,String,int,boolean) return; result is 0/1. */
    public static void onArmyMoveOrderedResult(int result, Object civilization, int fromProvinceId, int toProvinceId,
                                               String armyKey, int arg4, int arg5) {
        if (result != 0) {
            GameHooks.fire(GameHooks.ARMY_MOVE_ORDERED, civilization,
                    Integer.valueOf(fromProvinceId), Integer.valueOf(toProvinceId),
                    armyKey == null ? "" : armyKey, Integer.valueOf(arg4), Integer.valueOf(arg5));
        }
    }

    private static int readIntField(Object obj, String name, int fallback) {
        if (obj == null) {
            return fallback;
        }
        try {
            Field f = obj.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.getInt(obj);
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static List<?> readListField(Object obj, String name) {
        if (obj == null) {
            return null;
        }
        try {
            Field f = obj.getClass().getDeclaredField(name);
            f.setAccessible(true);
            Object v = f.get(obj);
            return v instanceof List ? (List<?>) v : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Injected at the entry of {@code FileManager.loadFile(String)}. Returns
     * the overlay file handle when the path is provided by mods, otherwise
     * null so the original lookup continues.
     */
    public static FileHandle resolveFile(String path) {
        SheepRuntime rt = runtime();
        if (rt == null || rt.overlay() == null) {
            return null;
        }
        try {
            Path resolved = rt.overlay().resolveForLoad(path);
            return resolved == null ? null : new FileHandle(resolved.toFile());
        } catch (Throwable t) {
            rt.log().error("Overlay resolution failed for '" + path + "'", t);
            return null;
        }
    }
}
