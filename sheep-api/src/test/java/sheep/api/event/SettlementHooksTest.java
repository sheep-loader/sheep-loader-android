package sheep.api.event;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.api.SheepApi;
import sheep.api.core.SheepApiRuntime;
import sheep.api.hook.MethodHooks;
import sheep.loader.api.GameHooks;
import sheep.loader.api.LoaderContext;
import sheep.loader.api.LoaderInfo;
import sheep.loader.api.ModInfo;
import sheep.loader.api.SheepLogger;
import sheep.loader.hook.MethodHookBridge;
import sheep.loader.hook.SettlementHookCatalog;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class SettlementHooksTest {
    @TempDir
    Path tmp;

    @BeforeEach
    void setUp() {
        SettlementHooks.resetForTests();
        SheepApiRuntime.resetForTests();
        MethodHooks.clearForTests();
        SettlementHooks.register();
    }

    @AfterEach
    void tearDown() {
        SettlementHooks.resetForTests();
        MethodHooks.clearForTests();
        SheepApiRuntime.resetForTests();
    }

    private static List<Object> capture(String hook) {
        final List<Object> out = new ArrayList<Object>();
        GameHooks.on(hook, new GameHooks.Listener() {
            @Override public void onHook(String h, Object[] args) {
                if (args != null && args.length > 0) out.add(args[0]);
            }
        });
        return out;
    }

    private static String selector(String id) {
        SettlementHookCatalog.Entry e = SettlementHookCatalog.byId(id);
        assertNotNull(e, id);
        return e.selector;
    }

    @Test
    void catalogListsAllCategoriesAndSelectors() {
        assertEquals(30, SettlementHookCatalog.all().size());
        assertEquals(SettlementHookCatalog.all().size(), SettlementCatalog.all().size());
        for (SettlementHookCatalog.Category category : SettlementHookCatalog.Category.values()) {
            assertFalse(SettlementCatalog.byCategory(category.name()).isEmpty(), category.name());
        }
        SettlementCatalog.Entry entry = SettlementCatalog.byId("surrender.war");
        assertNotNull(entry);
        assertEquals("surrender", entry.eventName());
        assertTrue(entry.cancellable());
        assertTrue(entry.selector().contains("DiplomacyManager#surrenderWar"));
        assertTrue(MethodHooks.isHookedKey(entry.selector()));
    }

    @Test
    void economyFinanceResearchAndConstructionEventsExposeState() {
        List<Object> econ = capture(GameHooks.SETTLEMENT_ECONOMY_AFTER);
        List<Object> fin = capture(GameHooks.SETTLEMENT_FINANCE_AFTER);
        List<Object> res = capture(GameHooks.SETTLEMENT_RESEARCH_AFTER);
        List<Object> con = capture(GameHooks.SETTLEMENT_CONSTRUCTION_AFTER);

        FakeCiv civ = new FakeCiv();
        Object[] noArgs = new Object[0];
        String econKey = selector("economy.civ.total_income");
        MethodHookBridge.before(econKey, civ, noArgs);
        MethodHookBridge.after(econKey, civ, noArgs, null, false);
        assertEquals(1, econ.size());
        EconomySettlementEvent ee = (EconomySettlementEvent) econ.get(0);
        assertTrue(ee.isAfter());
        assertEquals(EconomySettlementEvent.Kind.TOTAL_INCOME, ee.kind());
        assertEquals(4, ee.civId());
        assertEquals(100f, ee.gold());
        assertEquals(5f, ee.totalIncome());
        assertEquals(2f, ee.totalExpenses());
        assertEquals(50d, ee.manpower());

        String finKey = selector("finance.civ.army_maintenance");
        MethodHookBridge.after(finKey, civ, noArgs, null, false);
        assertEquals(1, fin.size());
        FinanceSettlementEvent fe = (FinanceSettlementEvent) fin.get(0);
        assertEquals(FinanceSettlementEvent.Kind.ARMY_MAINTENANCE, fe.kind());
        assertEquals(4, fe.civId());

        String resKey = selector("research.civ.monthly");
        MethodHookBridge.after(resKey, civ, noArgs, null, false);
        String progKey = selector("research.civ.progress");
        MethodHookBridge.after(progKey, civ, new Object[]{Float.valueOf(0.25f)}, null, false);
        assertEquals(2, res.size());
        ResearchSettlementEvent r1 = (ResearchSettlementEvent) res.get(0);
        assertEquals(ResearchSettlementEvent.Kind.MONTHLY_RESEARCH, r1.kind());
        assertEquals(7, r1.techId());
        assertEquals(0.4f, r1.progress());
        assertEquals(3f, r1.researchPerMonth());
        assertEquals(2, r1.researchLevel());
        ResearchSettlementEvent r2 = (ResearchSettlementEvent) res.get(1);
        assertEquals(ResearchSettlementEvent.Kind.RESEARCH_PROGRESS, r2.kind());
        assertEquals(0.25f, r2.delta());

        FakeProvince province = new FakeProvince();
        province.building.iConstructionTimeLeft = 3;
        String buildingKey = selector("construction.province.building");
        MethodHookBridge.before(buildingKey, province, new Object[]{Integer.valueOf(0)});
        province.building.iConstructionTimeLeft = 2;
        MethodHookBridge.after(buildingKey, province, new Object[]{Integer.valueOf(0)}, null, false);
        assertEquals(1, con.size());
        ConstructionSettlementEvent ce = (ConstructionSettlementEvent) con.get(0);
        assertEquals(ConstructionSettlementEvent.Kind.BUILDING_PROGRESS, ce.kind());
        assertEquals(9, ce.provinceId());
        assertEquals(4, ce.civId());
        assertEquals(11, ce.building());
        assertEquals(22, ce.buildingId());
        assertEquals(5, ce.constructionTime());
        assertEquals(2, ce.constructionTimeLeft(), "AFTER should read decremented time left");
    }

    @Test
    void armyArrivalCasualtiesCountrySurrenderAndVictoryEventsFire() {
        List<Object> arrivals = capture(GameHooks.SETTLEMENT_ARMY_ARRIVAL_AFTER);
        String arrival = selector("army.arrival");
        Object[] arrArgs = new Object[]{"army:7", Integer.valueOf(1), Integer.valueOf(2)};
        MethodHookBridge.before(arrival, null, arrArgs);
        MethodHookBridge.after(arrival, null, arrArgs, null, false);
        assertEquals(1, arrivals.size());
        ArmyArrivalEvent ae = (ArmyArrivalEvent) arrivals.get(0);
        assertEquals("army:7", ae.armyKey());
        assertEquals(1, ae.fromProvinceId());
        assertEquals(2, ae.toProvinceId());

        List<Object> casualties = capture(GameHooks.SETTLEMENT_CASUALTIES_AFTER);
        FakeBattle battle = new FakeBattle();
        battle.attackingArmy.lCivs = Arrays.asList(Integer.valueOf(1));
        battle.attackingArmy.lCasualties = Arrays.asList(Integer.valueOf(10));
        battle.attackingArmy.lDefeatedArmyDivisionKeys = Arrays.asList("a1");
        battle.defendingArmy.lCivs = Arrays.asList(Integer.valueOf(2));
        battle.defendingArmy.lCasualties = Arrays.asList(Integer.valueOf(5));
        battle.defendingArmy.lDefeatedArmyDivisionKeys = Arrays.asList("d1");
        String battleKey = selector("casualty.battle");
        MethodHookBridge.after(battleKey, battle, new Object[]{Boolean.TRUE}, null, false);
        FakeProvince province = new FakeProvince();
        String destroyedKey = selector("casualty.army_destroyed");
        MethodHookBridge.before(destroyedKey, province, new Object[]{"army:9"});
        province.army = null;
        MethodHookBridge.after(destroyedKey, province, new Object[]{"army:9"}, null, false);
        String tallyKey = selector("casualty.war_tally");
        MethodHookBridge.after(tallyKey, new Object(), new Object[]{Integer.valueOf(4), Integer.valueOf(15)}, null, false);
        assertEquals(3, casualties.size());
        CasualtyEvent cb = (CasualtyEvent) casualties.get(0);
        assertEquals(CasualtyEvent.Kind.BATTLE_SUMMARY, cb.kind());
        assertEquals("b1", cb.battleKey());
        assertEquals(10, cb.attackerCasualties());
        assertEquals(5, cb.defenderCasualties());
        assertEquals(Arrays.asList(Integer.valueOf(1)), cb.attackerCivs());
        assertEquals(Arrays.asList("a1"), cb.attackerDefeatedArmies());
        CasualtyEvent cd = (CasualtyEvent) casualties.get(1);
        assertEquals(CasualtyEvent.Kind.ARMY_DESTROYED, cd.kind());
        assertEquals("army:9", cd.armyKey());
        assertEquals(4, cd.civId());
        assertEquals(6, cd.regiments());
        CasualtyEvent ct = (CasualtyEvent) casualties.get(2);
        assertEquals(CasualtyEvent.Kind.WAR_TALLY, ct.kind());
        assertEquals(4, ct.civId());
        assertEquals(15, ct.casualties());

        List<Object> countries = capture(GameHooks.SETTLEMENT_COUNTRY_ELIMINATED_AFTER);
        String removeCiv = selector("country.eliminated");
        MethodHookBridge.before(removeCiv, null, new Object[]{Integer.valueOf(3)});
        MethodHookBridge.after(removeCiv, null, new Object[]{Integer.valueOf(3)}, null, false);
        assertEquals(1, countries.size());
        CountryEliminatedEvent ce = (CountryEliminatedEvent) countries.get(0);
        assertEquals(CountryEliminatedEvent.Kind.REMOVED, ce.kind());
        assertEquals(3, ce.civId());

        List<Object> surrenders = capture(GameHooks.SETTLEMENT_SURRENDER_AFTER);
        String surrenderKey = selector("surrender.war");
        Object[] sargs = new Object[]{"war:1", Integer.valueOf(2)};
        MethodHookBridge.before(surrenderKey, null, sargs);
        MethodHookBridge.after(surrenderKey, null, sargs, Boolean.TRUE, true);
        assertEquals(1, surrenders.size());
        SurrenderEvent se = (SurrenderEvent) surrenders.get(0);
        assertTrue(se.isAfter());
        assertEquals("war:1", se.warKey());
        assertEquals(2, se.civId());
        assertTrue(se.accepted());

        List<Object> victory = capture(GameHooks.SETTLEMENT_VICTORY_DEFEAT_AFTER);
        String checkKey = selector("victory_defeat.check");
        MethodHookBridge.before(checkKey, null, new Object[0]);
        MethodHookBridge.after(checkKey, null, new Object[0], null, false);
        assertEquals(1, victory.size());
        VictoryDefeatEvent ve = (VictoryDefeatEvent) victory.get(0);
        assertEquals(SettlementStage.AFTER, ve.stage());
        assertEquals("victory_defeat.check", ve.methodId());
    }

    @Test
    void surrenderBeforeCanBeCancelledAndTypedEventsForwardThroughRuntime() {
        SheepApiRuntime.resetForTests();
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

        final List<EconomySettlementEvent> economy = new ArrayList<EconomySettlementEvent>();
        SheepApi.events().on(EconomySettlementEvent.class, economy::add);
        FakeCiv civ = new FakeCiv();
        String econKey = selector("economy.civ.income");
        MethodHookBridge.before(econKey, civ, new Object[0]);
        MethodHookBridge.after(econKey, civ, new Object[0], null, false);
        assertEquals(2, economy.size());
        assertTrue(economy.get(0).isBefore());
        assertTrue(economy.get(1).isAfter());

        final AtomicBoolean cancel = new AtomicBoolean(true);
        final List<SurrenderEvent> surrenders = new ArrayList<SurrenderEvent>();
        SheepApi.events().on(SurrenderEvent.class, e -> {
            surrenders.add(e);
            if (e.isBefore() && cancel.get()) e.cancel();
        });
        String surrenderKey = selector("surrender.war");
        Object[] args1 = new Object[]{"war:2", Integer.valueOf(5)};
        MethodHookBridge.Decision cancelled = MethodHookBridge.before(surrenderKey, null, args1);
        assertNotNull(cancelled);
        assertTrue(cancelled.skipOriginal);
        assertTrue(cancelled.hasReturnValue);
        assertEquals(Boolean.FALSE, cancelled.returnValue);
        assertEquals(1, surrenders.size());
        assertTrue(surrenders.get(0).isCancelled());

        cancel.set(false);
        Object[] args2 = new Object[]{"war:3", Integer.valueOf(6)};
        MethodHookBridge.Decision allowed = MethodHookBridge.before(surrenderKey, null, args2);
        assertNotNull(allowed);
        assertFalse(allowed.skipOriginal);
        MethodHookBridge.after(surrenderKey, null, args2, Boolean.TRUE, true);
        assertEquals(3, surrenders.size());
        assertTrue(surrenders.get(2).isAfter());
        assertTrue(surrenders.get(2).accepted());
    }

    private static final class FakeCiv {
        int iCivID = 4;
        float fGold = 100f;
        float fTotalIncomePerMonth = 5f;
        float fTotalExpensesPerMonth = 2f;
        double fManpower = 50d;
        float fResearchPerMonth = 3f;

        int getActiveTechResearch() { return 7; }
        float getResearchProgress(int techId) { return 0.4f; }
        int getResearchLevel() { return 2; }
        int getCivID() { return iCivID; }
        String getCivName() { return "Testland"; }
        String getCivTag() { return "TST"; }
        int getNumOfProvinces() { return 3; }
        int getCapitalProvinceID() { return 10; }
    }

    private static final class FakeConstruction {
        int building = 11;
        int buildingID = 22;
        int iConstructionTimeLeft = 3;
        int iConstructionTime = 5;
    }

    private static final class FakeProvince {
        int iProvinceID = 9;
        FakeConstruction building = new FakeConstruction();
        FakeArmy army = new FakeArmy();

        int getCivID() { return 4; }
        Object getBuildingsConstruction(int index) { return index == 0 ? building : null; }
        Object getArmy(String key) { return army; }
    }

    private static final class FakeArmy {
        int civID = 4;
        int iArmyRegimentSize = 6;
    }

    private static final class FakeLine {
        List<Integer> lCivs = new ArrayList<Integer>();
        List<Integer> lCasualties = new ArrayList<Integer>();
        List<String> lDefeatedArmyDivisionKeys = new ArrayList<String>();
        int iCasualties = 0;
    }

    private static final class FakeBattle {
        int provinceID = 12;
        String key = "b1";
        FakeLine attackingArmy = new FakeLine();
        FakeLine defendingArmy = new FakeLine();
    }
}
