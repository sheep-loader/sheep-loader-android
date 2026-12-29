package sheep.api.core;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.api.SheepApi;
import sheep.api.action.Actions;
import sheep.api.event.ArmyMoveOrderedEvent;
import sheep.api.event.GameHookEvent;
import sheep.api.event.DiplomacyActionEvent;
import sheep.api.event.LoadGameEvent;
import sheep.api.event.MenuCloseEvent;
import sheep.api.event.MenuOpenEvent;
import sheep.api.event.NativeElementClickEvent;
import sheep.api.event.PeaceMadeEvent;
import sheep.api.event.SaveGameEvent;
import sheep.api.event.SaveLoadedEvent;
import sheep.api.event.ScenarioLoadedEvent;
import sheep.api.event.NewGameStartedEvent;
import sheep.api.event.TurnEndEvent;
import sheep.api.event.TurnStartEvent;
import sheep.api.event.WarDeclaredEvent;
import sheep.api.event.WarDeclareEvent;
import sheep.api.event.ArmyMoveEvent;
import sheep.api.event.BuildingQueueEvent;
import sheep.api.event.LoanTakenEvent;
import sheep.api.event.NativeElementClickEvent;
import sheep.api.event.NativeElementRightClickEvent;
import sheep.api.event.ProvinceOwnerChangeEvent;
import sheep.api.event.RecruitEvent;
import sheep.api.event.TechnologyResearchedEvent;
import sheep.api.event.BattleStartedEvent;
import sheep.api.event.LawAdoptedEvent;
import sheep.api.event.EventDecisionEvent;
import sheep.api.event.SiegeProgressEvent;
import sheep.api.event.SiegeStatusEvent;
import sheep.api.event.AiDecisionEvent;
import sheep.api.event.AiUpdateEvent;
import sheep.api.event.BattleCreatedEvent;
import sheep.api.event.EventOutcomeEvent;
import sheep.api.event.EventTriggerEvent;
import sheep.api.event.PeaceTreatyEvent;
import sheep.api.hook.Hooks;
import sheep.api.action.ActionResult;
import sheep.api.game.ContentLookup;
import sheep.api.ui.ScreenId;
import sheep.api.raw.Raw;
import sheep.api.ui.NativeElement;
import sheep.api.i18n.Localization;
import sheep.api.resource.ResourceManager;
import sheep.api.ui.ScreenIds;
import sheep.loader.api.GameHooks;
import sheep.loader.api.LoaderContext;
import sheep.loader.api.LoaderInfo;
import sheep.loader.api.ModInfo;
import sheep.loader.api.SheepLogger;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ApiFeaturesTest {
    @TempDir
    Path tmp;

    private static final class SilentLogger implements SheepLogger {
        @Override public void info(String message) {}
        @Override public void warn(String message) {}
        @Override public void error(String message) {}
        @Override public void error(String message, Throwable cause) {}
        @Override public String toString() { return "test"; }
    }

    @BeforeEach
    void installFreshRuntime() {
        GameHooks.clear();
        SheepApiRuntime.resetForTests();
        SheepApiRuntime.init(fakeContext());
    }

    private LoaderContext fakeContext() {
        final ModInfo mod = new ModInfo("sheep.api", "Sheep API", "test", tmp, false);
        final LoaderInfo loader = new LoaderInfo() {
            @Override public String loaderVersion() { return "test"; }
            @Override public String adapterId() { return "test-adapter"; }
            @Override public String gameVersion() { return "test-game"; }
            @Override public Path gameRoot() { return tmp; }
            @Override public Path sheepHome() { return tmp; }
        };
        return new LoaderContext() {
            @Override public ModInfo mod() { return mod; }
            @Override public SheepLogger logger() { return new SilentLogger(); }
            @Override public Path configDir() { return tmp.resolve("config"); }
            @Override public LoaderInfo loader() { return loader; }
            @Override public void runOnMainThread(Runnable task) { task.run(); }
            @Override public boolean isModLoaded(String id) { return "sheep.api".equals(id); }
            @Override public ModInfo modInfo(String id) { return "sheep.api".equals(id) ? mod : null; }
            @Override public List<ModInfo> loadedMods() { return Arrays.asList(mod); }
        };
    }

    @Test
    void loaderHooksBridgeToTypedSheepApiEvents() {
        SheepApiRuntime.init(fakeContext());
        final List<String> seen = new ArrayList<String>();
        SheepApi.events().on(TurnEndEvent.class, e -> seen.add("turnEnd:" + e.days()));
        SheepApi.events().on(TurnStartEvent.class, e -> seen.add("turnStart:" + e.days()));
        SheepApi.events().on(SaveGameEvent.class, e -> seen.add("save:" + (e.isBefore() ? "before" : "after")));
        SheepApi.events().on(LoadGameEvent.class, e -> seen.add("load:" + (e.isBefore() ? "before" : "after")));
        SheepApi.events().on(WarDeclaredEvent.class, e -> seen.add("war:" + e.attackerCivId() + ">" + e.defenderCivId()));
        SheepApi.events().on(PeaceMadeEvent.class, e -> seen.add("peace:" + e.warKey()));
        SheepApi.events().on(DiplomacyActionEvent.class, e -> seen.add("diplo:" + e.action() + ":" + e.civA() + ":" + e.civB()));
        SheepApi.events().on(ArmyMoveOrderedEvent.class, e -> seen.add("move:" + e.civId() + ":" + e.fromProvinceId() + ">" + e.toProvinceId() + ":" + e.armyKey()));
        SheepApi.events().on(MenuOpenEvent.class, e -> seen.add("menuOpen:" + e.viewId()));
        SheepApi.events().on(MenuCloseEvent.class, e -> seen.add("menuClose:" + e.viewId()));
        SheepApi.events().on(NativeElementClickEvent.class, e -> seen.add("click:" + e.index() + ":" + e.text()));
        SheepApi.events().on(ScenarioLoadedEvent.class, e -> seen.add("scenario:" + e.scenarioTag()));
        SheepApi.events().on(NewGameStartedEvent.class, e -> seen.add("newgame:" + e.scenarioTag() + ":" + e.playerCivId()));
        SheepApi.events().on(SaveLoadedEvent.class, e -> seen.add("saveload:" + e.scenarioTag() + ":" + e.playerCivId() + ":" + e.saveKey()));

        final List<String> generic = new ArrayList<String>();
        SheepApi.events().on(GameHookEvent.class, e -> generic.add(e.hook() + ":" + e.intArg(0, -1)));
        final List<String> any = new ArrayList<String>();
        Hooks.Subscription anySub = SheepApi.hooks().onAny((hook, args) -> any.add(hook));
        GameHooks.fire(GameHooks.TURN_BEFORE, 3);
        GameHooks.fire(GameHooks.TURN_AFTER, 3);
        GameHooks.fire(GameHooks.SAVE_BEFORE);
        GameHooks.fire(GameHooks.SAVE_AFTER);
        GameHooks.fire(GameHooks.LOAD_BEFORE);
        GameHooks.fire(GameHooks.LOAD_AFTER);
        GameHooks.fire(GameHooks.WAR_DECLARED, 1, 2);
        GameHooks.fire(GameHooks.PEACE_MADE, "war_1_2");
        GameHooks.fire(GameHooks.DIPLOMACY_ACTION, "alliance.add", 3, 4);
        GameHooks.fire(GameHooks.ARMY_MOVE_ORDERED, null, 5, 6, "armyKey", 0, 0);
        GameHooks.fire(GameHooks.MENU_VIEW_CHANGED, 7, 8);
        GameHooks.fireCancellable(GameHooks.MENU_ELEMENT_CLICK, null, 2, null, "Play", "BUTTON");
        GameHooks.fire(GameHooks.SCENARIO_LOADED, "1440");
        GameHooks.fire(GameHooks.NEW_GAME_STARTED, "1440", 3);
        GameHooks.fire(GameHooks.SAVE_LOADED, "1440", 3, "Autosave1");

        assertTrue(seen.contains("turnEnd:3"), seen.toString());
        assertTrue(seen.contains("turnStart:3"), seen.toString());
        assertTrue(seen.contains("save:before"), seen.toString());
        assertTrue(seen.contains("save:after"), seen.toString());
        assertTrue(seen.contains("load:before"), seen.toString());
        assertTrue(seen.contains("load:after"), seen.toString());
        assertTrue(seen.contains("war:1>2"), seen.toString());
        assertTrue(seen.contains("peace:war_1_2"), seen.toString());
        assertTrue(seen.contains("diplo:alliance.add:3:4"), seen.toString());
        assertTrue(seen.contains("move:-1:5>6:armyKey"), seen.toString());
        assertTrue(seen.contains("menuClose:7"), seen.toString());
        assertTrue(seen.contains("menuOpen:8"), seen.toString());
        assertTrue(seen.contains("click:2:Play"), seen.toString());
        assertTrue(seen.contains("scenario:1440"), seen.toString());
        assertTrue(seen.contains("newgame:1440:3"), seen.toString());
        assertTrue(seen.contains("saveload:1440:3:Autosave1"), seen.toString());
        assertTrue(generic.contains("turn.before:3"), generic.toString());
        assertTrue(generic.contains("war.declared:1"), generic.toString());
        assertTrue(any.contains("turn.before") && any.contains("menu.element.click"), any.toString());
        anySub.close();

        assertEquals("sheep.api", SheepApi.modId());
        assertEquals(1, SheepApi.mods().size());
        assertNotNull(SheepApi.ui());
        assertNotNull(SheepApi.actions());
        assertNotNull(ScreenIds.MAIN_MENU);
    }

    @Test
    void rawReflectionEscapeHatchAndGenericHooksAndContentLookup() {
        assertEquals(Integer.valueOf(42), Raw.callStatic("java.lang.Integer", "parseInt", "42"));
        assertEquals("ABC", Raw.call("abc", "toUpperCase"));
        assertEquals(Integer.valueOf(Integer.MAX_VALUE), Raw.getStatic("java.lang.Integer", "MAX_VALUE"));
        Object list = Raw.create("java.util.ArrayList");
        Raw.call(list, "add", "x");
        Raw.call(list, "add", "y");
        assertEquals(Integer.valueOf(2), Raw.call(list, "size"));
        assertEquals("x", ((java.util.List<?>) list).get(0));
        assertTrue(Raw.hasClass("java.lang.String"));
        assertTrue(Raw.hasMethod(Raw.type("java.lang.String"), "toUpperCase"));
        assertFalse(Raw.hasMethod(Raw.type("java.lang.String"), "noSuchMethod"));
        assertThrows(IllegalArgumentException.class, () -> Raw.callStatic("java.lang.Integer", "noSuchMethod"));
        assertThrows(IllegalArgumentException.class, () -> Raw.get("x", "noSuchField"));
        assertEquals("fallback", Raw.callSafe("abc", "noSuchMethod", "fallback"));
        assertNull(sheep.api.game.ContentLookup.INSTANCE.buildings());
        assertNull(sheep.api.game.ContentLookup.INSTANCE.list("no.such.Class", "field"));
        assertNull(NativeElement.wrap(null));
    }

    @Test
    void expandedActionsFailSafelyWithoutGameState() {
        Actions a = SheepApi.actions();
        assertFailure(a.setProvinceOwner(-1, -1), "unknown province");
        assertFailure(a.setProvinceController(-1, -1), "unknown province");
        assertFailure(a.completeBuilding(-1, 0, 0), "unknown province");
        assertFailure(a.destroyBuilding(-1, 0, 0), "unknown province");
        assertFailure(a.setRelation(-1, -2, 10f), "unknown civilization");
        assertFailure(a.removeTruce(-1, -2), "unknown civilization");
        assertFailure(a.removeVassal(-1), "unknown civilization");
        assertFailure(a.disbandArmy("missing"), "army not found");
        assertFailure(a.cancelAllRecruits(-1), "unknown civilization");
        assertFailure(a.advanceDays(1), "Game_Calendar");
        assertFailure(a.moveCapital(-1, -1), "unknown civilization");
        assertFailure(a.setStabilityLost(-1, 50f), "unknown civilization");
        assertFailure(a.setGameSpeed(Float.NaN), "finite");
        assertFailure(a.repayLoan(-1, 0), "unknown civilization");
    }

    private static void assertFailure(ActionResult r, String reasonPart) {
        assertNotNull(r);
        assertFalse(r.ok(), r.toString());
        assertTrue(r.reason().contains(reasonPart), "reason=" + r.reason());
    }

    @Test
    void localizationFormattingResourcesAndSafeActions() {
        Localization.setLocale("cn_sp");
        Localization.register("cn_sp", "hello", "你好 {0}");
        Localization.register("hello", "Hello {0}");
        assertEquals("你好 世界", Localization.format("hello", "世界"));
        Localization.setLocale("de");
        assertEquals("Hello Welt", Localization.format("hello", "Welt"));
        Localization.setLocale((String) null);
        assertEquals("MyMod:key", Localization.get("MyMod:key"));

        assertEquals("1.23K", TextFormat.compact(1234));
        assertEquals("2M", TextFormat.compact(2_000_000));
        assertTrue(TextFormat.number(1234567.5).contains("1,234,567"));

        ResourceManager rm = ResourceManager.INSTANCE;
        assertTrue(rm.classpathExists("sheep-api.mixins.json"));
        assertTrue(rm.readClasspathUtf8("sheep-api.mixins.json").contains("MixinAA_Game"));
        assertThrows(IllegalArgumentException.class, () -> rm.readClasspathBytes("/absolute"));

        assertFailure(Actions.INSTANCE.declareWar(-1, -2), "unknown civilization");
        assertFailure(Actions.INSTANCE.addGold(-1, 10f), "unknown civilization");
        assertEquals(0, SheepApi.playerArmies().size());
        assertTrue(ContentLookup.INSTANCE.buildingTypes().isEmpty());
        assertTrue(ContentLookup.INSTANCE.technologyTypes().isEmpty());
        assertNull(ContentLookup.INSTANCE.buildingById(-1));
        assertNull(ContentLookup.INSTANCE.eventById("missing"));
        assertTrue(ContentLookup.INSTANCE.scenarios().isEmpty());
    }

    @Test
    void perModConfigIsIsolatedFromApiConfig() {
        assertTrue(SheepApi.isMainThread());
        java.nio.file.Path modDir = SheepApi.configDir("my.test.mod");
        assertEquals(SheepApi.gameRoot().resolve(".sheep").resolve("config").resolve("my.test.mod"), modDir);
        SheepApi.config("my.test.mod", "settings.json").set("volume", 3).save();
        assertTrue(java.nio.file.Files.isRegularFile(modDir.resolve("settings.json")));
        assertEquals(3, SheepApi.config("my.test.mod", "settings.json").getInt("volume", 0));
        // API's own dir is separate
        assertNotEquals(SheepApi.configDir(), modDir);
        assertThrows(IllegalArgumentException.class, () -> SheepApi.configDir("../escape"));
        // save failure is reported instead of silently ignored
        java.nio.file.Path blocked = tmp.resolve("blocked");
        try { java.nio.file.Files.createDirectories(blocked); } catch (Exception e) { throw new RuntimeException(e); }
        ModConfig bad = ModConfig.load(blocked);
        bad.set("x", 1);
        assertFalse(bad.trySave());
        assertThrows(IllegalStateException.class, bad::save);
    }

    @Test
    void cancellableHooksAndNewTypedEventsWork() {
        final List<String> seen = new ArrayList<String>();
        sheep.api.event.Subscription war = SheepApi.events().on(WarDeclareEvent.class, e -> {
            seen.add("warBefore:" + e.attackerCivId() + ">" + e.defenderCivId());
            e.cancel();
        });
        assertTrue(GameHooks.fireCancellable(GameHooks.WAR_DECLARE_BEFORE, 4, 5));
        assertTrue(seen.contains("warBefore:4>5"), seen.toString());
        war.close();
        assertFalse(GameHooks.fireCancellable(GameHooks.WAR_DECLARE_BEFORE, 4, 5));

        final List<String> more = new ArrayList<String>();
        sheep.api.event.Subscription bq = SheepApi.events().on(BuildingQueueEvent.class, e -> { more.add("bq:" + e.provinceId()); e.cancel(); });
        sheep.api.event.Subscription rec = SheepApi.events().on(RecruitEvent.class, e -> { more.add("rec:" + e.provinceId()); e.cancel(); });
        sheep.api.event.Subscription mv = SheepApi.events().on(ArmyMoveEvent.class, e -> { more.add("mv:" + e.armyKey()); e.cancel(); });
        sheep.api.event.Subscription own = SheepApi.events().on(ProvinceOwnerChangeEvent.class, e -> { more.add("own:" + e.oldCivId() + ">" + e.newCivId()); e.cancel(); });
        sheep.api.event.Subscription click = SheepApi.events().on(NativeElementClickEvent.class, e -> { more.add("click:" + e.text()); e.cancel(); });
        sheep.api.event.Subscription rclick = SheepApi.events().on(NativeElementRightClickEvent.class, e -> { more.add("rclick:" + e.text()); e.cancel(); });
        final List<Integer> techs = new ArrayList<Integer>();
        sheep.api.event.Subscription tech = SheepApi.events().on(TechnologyResearchedEvent.class, e -> techs.add(e.techId()));
        sheep.api.event.Subscription loan = SheepApi.events().on(LoanTakenEvent.class, e -> techs.add(e.civId()));

        // Synthetic province-like object for province id extraction
        assertTrue(GameHooks.fireCancellable(GameHooks.BUILDING_QUEUE_BEFORE, null, 2, 3));
        assertTrue(GameHooks.fireCancellable(GameHooks.RECRUIT_BEFORE, null, null));
        assertTrue(GameHooks.fireCancellable(GameHooks.ARMY_MOVE_BEFORE, null, 1, 2, "army", 0, 0));
        assertTrue(GameHooks.fireCancellable(GameHooks.PROVINCE_OWNER_BEFORE, null, 7, 8));
        assertTrue(GameHooks.fireCancellable(GameHooks.MENU_ELEMENT_CLICK, null, 0, null, "Play", "BUTTON"));
        assertTrue(GameHooks.fireCancellable(GameHooks.MENU_ELEMENT_RIGHT_CLICK, null, 0, null, "Info", "BUTTON"));
        GameHooks.fire(GameHooks.TECHNOLOGY_RESEARCHED, null, 11, 1);
        GameHooks.fire(GameHooks.LOAN_TAKEN, null);
        assertTrue(more.contains("bq:-1"), more.toString());
        assertTrue(more.contains("rec:-1"), more.toString());
        assertTrue(more.contains("mv:army"), more.toString());
        assertTrue(more.contains("own:7>8"), more.toString());
        assertTrue(more.contains("click:Play"), more.toString());
        assertTrue(more.contains("rclick:Info"), more.toString());
        assertTrue(techs.contains(11) && techs.contains(-1), techs.toString());
        bq.close(); rec.close(); mv.close(); own.close(); click.close(); rclick.close(); tech.close(); loan.close();

        final List<String> extra = new ArrayList<String>();
        sheep.api.event.Subscription e1 = SheepApi.events().on(BattleStartedEvent.class, e -> extra.add("battle:" + e.provinceId()));
        sheep.api.event.Subscription e2 = SheepApi.events().on(SiegeStatusEvent.class, e -> extra.add("siege:" + e.underSiege()));
        sheep.api.event.Subscription e3 = SheepApi.events().on(SiegeProgressEvent.class, e -> extra.add("sp:" + e.progress()));
        sheep.api.event.Subscription e4 = SheepApi.events().on(LawAdoptedEvent.class, e -> extra.add("law:" + e.lawId()));
        sheep.api.event.Subscription e5 = SheepApi.events().on(EventDecisionEvent.class, e -> extra.add("dec:" + e.optionIndex()));
        GameHooks.fire(GameHooks.BATTLE_STARTED, null);
        GameHooks.fire(GameHooks.SIEGE_STATUS, 3, Boolean.TRUE);
        GameHooks.fire(GameHooks.SIEGE_PROGRESS, 3, Float.valueOf(0.5f));
        GameHooks.fire(GameHooks.LAW_ADOPTED, 1, 2, 3);
        GameHooks.fire(GameHooks.EVENT_DECISION, 1, 0, 9, 2);
        assertTrue(extra.contains("battle:-1"), extra.toString());
        assertTrue(extra.contains("siege:true"), extra.toString());
        assertTrue(extra.contains("sp:0.5"), extra.toString());
        assertTrue(extra.contains("law:2"), extra.toString());
        assertTrue(extra.contains("dec:2"), extra.toString());
        e1.close(); e2.close(); e3.close(); e4.close(); e5.close();

        final List<String> big = new ArrayList<String>();
        sheep.api.event.Subscription f1 = SheepApi.events().on(AiUpdateEvent.class, e -> big.add("ai"));
        sheep.api.event.Subscription f2 = SheepApi.events().on(AiDecisionEvent.class, e -> { big.add("aidec:" + e.decision() + ":" + e.civId()); e.cancel(); });
        sheep.api.event.Subscription f3 = SheepApi.events().on(BattleCreatedEvent.class, e -> big.add("battle"));
        sheep.api.event.Subscription f4 = SheepApi.events().on(PeaceTreatyEvent.class, e -> { big.add("treaty:" + e.flag()); e.cancel(); });
        sheep.api.event.Subscription f5 = SheepApi.events().on(EventTriggerEvent.class, e -> big.add("trig:" + e.passed()));
        sheep.api.event.Subscription f6 = SheepApi.events().on(EventOutcomeEvent.class, e -> { big.add("out:" + e.civId()); e.cancel(); });
        GameHooks.fire(GameHooks.AI_UPDATE, "mgr");
        assertTrue(GameHooks.fireCancellable(GameHooks.AI_DECISION, "build_invest", Integer.valueOf(3), "mgr"));
        GameHooks.fire(GameHooks.BATTLE_CREATED, (Object) null);
        assertTrue(GameHooks.fireCancellable(GameHooks.PEACE_TREATY_ENFORCE_BEFORE, "treaty", Boolean.TRUE));
        GameHooks.fire(GameHooks.EVENT_TRIGGER, "event", Integer.valueOf(1), Integer.valueOf(9));
        assertTrue(GameHooks.fireCancellable(GameHooks.EVENT_OUTCOME_BEFORE, "option", Integer.valueOf(5)));
        assertTrue(big.contains("ai"), big.toString());
        assertTrue(big.contains("aidec:build_invest:3"), big.toString());
        assertTrue(big.contains("battle"), big.toString());
        assertTrue(big.contains("treaty:true"), big.toString());
        assertTrue(big.contains("trig:true"), big.toString());
        assertTrue(big.contains("out:5"), big.toString());
        f1.close(); f2.close(); f3.close(); f4.close(); f5.close(); f6.close();

        // Hook argument arrays are isolated between listeners
        final List<String> observed = new ArrayList<String>();
        Hooks.Subscription mutator = SheepApi.hooks().onAny((hook, args) -> {
            if ("test.clone".equals(hook) && args.length > 0) args[0] = "mutated";
        });
        Hooks.Subscription observer = SheepApi.hooks().on("test.clone", (hook, args) -> observed.add(String.valueOf(args[0])));
        GameHooks.fire("test.clone", "original");
        assertEquals(Arrays.asList("original"), observed);
        mutator.close(); observer.close();

        // GameHookEvent isolates args and offers typed accessors
        Object[] original = new Object[]{"x", 5, 1.5f, 2.5d, true};
        GameHookEvent ev = new GameHookEvent("h", original);
        original[0] = "changed";
        assertEquals("x", ev.stringArg(0, ""));
        assertEquals(1.5f, ev.floatArg(2, 0f));
        assertEquals(2.5d, ev.doubleArg(3, 0d));
        assertTrue(ev.booleanArg(4, false));
        assertEquals(5, ev.argCount());
    }

    @Test
    void screenIdsCoverAllMenuManagerFieldsAndScriptHelpers() {
        assertNotNull(ScreenIds.byNativeField("IN_GAME_BATTLE"));
        assertNotNull(ScreenIds.byNativeField("IN_GAME_SIEGE"));
        assertNotNull(ScreenIds.byNativeField("IN_GAME_TAKE_LOAN"));
        assertNotNull(ScreenIds.byNativeField("MAINMENU"));
        assertNull(ScreenIds.byNativeField("NOPE"));
        assertEquals(ScreenIds.IN_GAME_BATTLE, ScreenIds.byNativeField("IN_GAME_BATTLE"));
        // resource manager per-mod isolation
        try {
            java.nio.file.Path src = SheepApi.modInfo("sheep.api").source();
            java.nio.file.Files.createDirectories(src);
            java.nio.file.Files.write(src.resolve("res.txt"),
                    "hello".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception e) { throw new RuntimeException(e); }
        assertEquals("hello", ResourceManager.INSTANCE.readModUtf8("sheep.api", "res.txt"));
        assertTrue(ResourceManager.INSTANCE.modResourceExists("sheep.api", "res.txt"));
        assertFalse(ResourceManager.INSTANCE.modResourceExists("sheep.api", "missing.txt"));
        assertThrows(IllegalArgumentException.class, () -> ResourceManager.INSTANCE.readModBytes("sheep.api", "../x"));
    }
}
