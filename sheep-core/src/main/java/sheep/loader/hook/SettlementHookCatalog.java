package sheep.loader.hook;

import sheep.loader.api.GameHooks;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Shared catalog of native settlement methods wrapped by the generic method
 * hook backend (PC ASM / Android smali wrapper). The API registers typed
 * listeners on these selectors and Android patches optional wrappers for them
 * at APK build time.
 */
public final class SettlementHookCatalog {
    public enum Category {
        ECONOMY,
        FINANCE,
        RESEARCH,
        CONSTRUCTION,
        ARMY_ARRIVAL,
        CASUALTY,
        COUNTRY_ELIMINATED,
        SURRENDER,
        VICTORY_DEFEAT
    }

    public static final class Entry {
        public final String id;
        public final Category category;
        /** Canonical generic MethodHooks selector: owner#name(descriptor), owner using '/'. */
        public final String selector;
        public final String beforeHook;
        public final String afterHook;
        public final String description;
        public final boolean cancellable;

        Entry(String id, Category category, String selector, String beforeHook, String afterHook,
              String description, boolean cancellable) {
            this.id = id;
            this.category = category;
            this.selector = selector;
            this.beforeHook = beforeHook;
            this.afterHook = afterHook;
            this.description = description;
            this.cancellable = cancellable;
        }

        public String key() {
            return selector;
        }
    }

    private static final String GAME = "aoc/kingdoms/lukasz/jakowski/Game";
    private static final String THREAD = "aoc/kingdoms/lukasz/jakowski/GameThreads/GameThread";
    private static final String TURNS = "aoc/kingdoms/lukasz/jakowski/GameThreads/GameThread_Turns";
    private static final String CIV = "aoc/kingdoms/lukasz/map/civilization/Civilization";
    private static final String PROVINCE = "aoc/kingdoms/lukasz/map/province/Province";
    private static final String BATTLE = "aoc/kingdoms/lukasz/map/battles/Battle";
    private static final String WAR = "aoc/kingdoms/lukasz/map/war/War";
    private static final String DIPLOMACY = "aoc/kingdoms/lukasz/map/diplomacy/DiplomacyManager";

    private static final List<Entry> ALL = Collections.unmodifiableList(Arrays.asList(
            entry("economy.global.total_income", Category.ECONOMY,
                    THREAD + "#updateTotalIncomePerMonth()V",
                    GameHooks.SETTLEMENT_ECONOMY_BEFORE, GameHooks.SETTLEMENT_ECONOMY_AFTER,
                    "GameThread.updateTotalIncomePerMonth monthly income pass"),
            entry("economy.global.gold", Category.ECONOMY,
                    THREAD + "#updateGold()V",
                    GameHooks.SETTLEMENT_ECONOMY_BEFORE, GameHooks.SETTLEMENT_ECONOMY_AFTER,
                    "GameThread.updateGold monthly gold pass"),
            entry("economy.civ.total_income", Category.ECONOMY,
                    CIV + "#updateTotalIncomePerMonth()V",
                    GameHooks.SETTLEMENT_ECONOMY_BEFORE, GameHooks.SETTLEMENT_ECONOMY_AFTER,
                    "Civilization.updateTotalIncomePerMonth"),
            entry("economy.civ.province_income", Category.ECONOMY,
                    CIV + "#updateProvincesIncomeAndExpenses()V",
                    GameHooks.SETTLEMENT_ECONOMY_BEFORE, GameHooks.SETTLEMENT_ECONOMY_AFTER,
                    "Civilization.updateProvincesIncomeAndExpenses"),
            entry("economy.civ.income", Category.ECONOMY,
                    CIV + "#updateIncome()V",
                    GameHooks.SETTLEMENT_ECONOMY_BEFORE, GameHooks.SETTLEMENT_ECONOMY_AFTER,
                    "Civilization.updateIncome"),
            entry("finance.global.gold_second", Category.FINANCE,
                    THREAD + "#updateGold_2()V",
                    GameHooks.SETTLEMENT_FINANCE_BEFORE, GameHooks.SETTLEMENT_FINANCE_AFTER,
                    "GameThread.updateGold_2 second gold pass"),
            entry("finance.global.army_maintenance", Category.FINANCE,
                    THREAD + "#updateArmyMaintenance()V",
                    GameHooks.SETTLEMENT_FINANCE_BEFORE, GameHooks.SETTLEMENT_FINANCE_AFTER,
                    "GameThread.updateArmyMaintenance monthly pass"),
            entry("finance.global.loans", Category.FINANCE,
                    THREAD + "#updateLoans()V",
                    GameHooks.SETTLEMENT_FINANCE_BEFORE, GameHooks.SETTLEMENT_FINANCE_AFTER,
                    "GameThread.updateLoans monthly pass"),
            entry("finance.global.legacy", Category.FINANCE,
                    THREAD + "#updateLegacyPerMonth()V",
                    GameHooks.SETTLEMENT_FINANCE_BEFORE, GameHooks.SETTLEMENT_FINANCE_AFTER,
                    "GameThread.updateLegacyPerMonth monthly pass"),
            entry("finance.civ.army_maintenance", Category.FINANCE,
                    CIV + "#updateArmyMaintenance()V",
                    GameHooks.SETTLEMENT_FINANCE_BEFORE, GameHooks.SETTLEMENT_FINANCE_AFTER,
                    "Civilization.updateArmyMaintenance"),
            entry("finance.civ.loans", Category.FINANCE,
                    CIV + "#updateLoans()V",
                    GameHooks.SETTLEMENT_FINANCE_BEFORE, GameHooks.SETTLEMENT_FINANCE_AFTER,
                    "Civilization.updateLoans"),
            entry("finance.civ.legacy", Category.FINANCE,
                    CIV + "#updateLegacyPerMonth()V",
                    GameHooks.SETTLEMENT_FINANCE_BEFORE, GameHooks.SETTLEMENT_FINANCE_AFTER,
                    "Civilization.updateLegacyPerMonth"),
            entry("finance.civ.manpower", Category.FINANCE,
                    CIV + "#updateManpowerPerMonth()V",
                    GameHooks.SETTLEMENT_FINANCE_BEFORE, GameHooks.SETTLEMENT_FINANCE_AFTER,
                    "Civilization.updateManpowerPerMonth"),
            entry("finance.civ.diplomacy", Category.FINANCE,
                    CIV + "#updateDiplomacyPerMonth()V",
                    GameHooks.SETTLEMENT_FINANCE_BEFORE, GameHooks.SETTLEMENT_FINANCE_AFTER,
                    "Civilization.updateDiplomacyPerMonth"),
            entry("research.global.update", Category.RESEARCH,
                    THREAD + "#updateResearch()V",
                    GameHooks.SETTLEMENT_RESEARCH_BEFORE, GameHooks.SETTLEMENT_RESEARCH_AFTER,
                    "GameThread.updateResearch"),
            entry("research.global.monthly", Category.RESEARCH,
                    THREAD + "#updateResearchPerMonth()V",
                    GameHooks.SETTLEMENT_RESEARCH_BEFORE, GameHooks.SETTLEMENT_RESEARCH_AFTER,
                    "GameThread.updateResearchPerMonth monthly pass"),
            entry("research.civ.monthly", Category.RESEARCH,
                    CIV + "#updateResearchPerMonth()V",
                    GameHooks.SETTLEMENT_RESEARCH_BEFORE, GameHooks.SETTLEMENT_RESEARCH_AFTER,
                    "Civilization.updateResearchPerMonth"),
            entry("research.civ.progress", Category.RESEARCH,
                    CIV + "#addResearchProgress(F)V",
                    GameHooks.SETTLEMENT_RESEARCH_BEFORE, GameHooks.SETTLEMENT_RESEARCH_AFTER,
                    "Civilization.addResearchProgress(float)"),
            entry("construction.global.buildings", Category.CONSTRUCTION,
                    TURNS + "#updateBuildingsUnderConstruction(I)V",
                    GameHooks.SETTLEMENT_CONSTRUCTION_BEFORE, GameHooks.SETTLEMENT_CONSTRUCTION_AFTER,
                    "GameThread_Turns.updateBuildingsUnderConstruction(int provinceId) queued pass"),
            entry("construction.global.wonders", Category.CONSTRUCTION,
                    TURNS + "#updateProvinceWonderConstruction()V",
                    GameHooks.SETTLEMENT_CONSTRUCTION_BEFORE, GameHooks.SETTLEMENT_CONSTRUCTION_AFTER,
                    "GameThread_Turns.updateProvinceWonderConstruction monthly pass"),
            entry("construction.province.building", Category.CONSTRUCTION,
                    PROVINCE + "#updateBuildingsUnderConstrucion(I)V",
                    GameHooks.SETTLEMENT_CONSTRUCTION_BEFORE, GameHooks.SETTLEMENT_CONSTRUCTION_AFTER,
                    "Province.updateBuildingsUnderConstrucion building progress"),
            entry("construction.province.wonder", Category.CONSTRUCTION,
                    PROVINCE + "#updateWonderConstruction()V",
                    GameHooks.SETTLEMENT_CONSTRUCTION_BEFORE, GameHooks.SETTLEMENT_CONSTRUCTION_AFTER,
                    "Province.updateWonderConstruction wonder progress"),
            entry("army.arrival", Category.ARMY_ARRIVAL,
                    GAME + "#updateActiveArmy_MoveUnits(Ljava/lang/String;II)V",
                    GameHooks.SETTLEMENT_ARMY_ARRIVAL_BEFORE, GameHooks.SETTLEMENT_ARMY_ARRIVAL_AFTER,
                    "Game.updateActiveArmy_MoveUnits army moved into next province"),
            entry("casualty.battle", Category.CASUALTY,
                    BATTLE + "#updateBattle_SummaryCasualties(Z)V",
                    GameHooks.SETTLEMENT_CASUALTIES_BEFORE, GameHooks.SETTLEMENT_CASUALTIES_AFTER,
                    "Battle.updateBattle_SummaryCasualties battle losses"),
            entry("casualty.army_destroyed", Category.CASUALTY,
                    PROVINCE + "#armyDestroyed(Ljava/lang/String;)V",
                    GameHooks.SETTLEMENT_CASUALTIES_BEFORE, GameHooks.SETTLEMENT_CASUALTIES_AFTER,
                    "Province.armyDestroyed army stack destroyed"),
            entry("casualty.war_tally", Category.CASUALTY,
                    WAR + "#addCasualties(II)V",
                    GameHooks.SETTLEMENT_CASUALTIES_BEFORE, GameHooks.SETTLEMENT_CASUALTIES_AFTER,
                    "War.addCasualties war casualty tally"),
            entry("country.eliminated", Category.COUNTRY_ELIMINATED,
                    GAME + "#removeCivilization(I)V",
                    GameHooks.SETTLEMENT_COUNTRY_ELIMINATED_BEFORE, GameHooks.SETTLEMENT_COUNTRY_ELIMINATED_AFTER,
                    "Game.removeCivilization civilization removed"),
            entry("country.elimination_cleanup", Category.COUNTRY_ELIMINATED,
                    DIPLOMACY + "#updateAfterRemoveCiv(I)V",
                    GameHooks.SETTLEMENT_COUNTRY_ELIMINATED_BEFORE, GameHooks.SETTLEMENT_COUNTRY_ELIMINATED_AFTER,
                    "DiplomacyManager.updateAfterRemoveCiv diplomacy cleanup"),
            entry("surrender.war", Category.SURRENDER,
                    DIPLOMACY + "#surrenderWar(Ljava/lang/String;I)Z",
                    GameHooks.SETTLEMENT_SURRENDER_BEFORE, GameHooks.SETTLEMENT_SURRENDER_AFTER,
                    "DiplomacyManager.surrenderWar war surrender", true),
            entry("victory_defeat.check", Category.VICTORY_DEFEAT,
                    THREAD + "#checkGameOver()V",
                    GameHooks.SETTLEMENT_VICTORY_DEFEAT_BEFORE, GameHooks.SETTLEMENT_VICTORY_DEFEAT_AFTER,
                    "GameThread.checkGameOver defeat/victory check")
    ));

    private SettlementHookCatalog() {
    }

    private static Entry entry(String id, Category category, String selector,
                               String beforeHook, String afterHook, String description) {
        return new Entry(id, category, selector, beforeHook, afterHook, description, false);
    }

    private static Entry entry(String id, Category category, String selector,
                               String beforeHook, String afterHook, String description, boolean cancellable) {
        return new Entry(id, category, selector, beforeHook, afterHook, description, cancellable);
    }

    public static List<Entry> all() {
        return ALL;
    }

    public static Entry byId(String id) {
        if (id == null) return null;
        for (Entry e : ALL) {
            if (e.id.equals(id)) return e;
        }
        return null;
    }

    public static List<Entry> byCategory(Category category) {
        List<Entry> out = new ArrayList<Entry>();
        for (Entry e : ALL) {
            if (e.category == category) out.add(e);
        }
        return Collections.unmodifiableList(out);
    }

    public static List<String> selectors() {
        List<String> out = new ArrayList<String>(ALL.size());
        for (Entry e : ALL) out.add(e.selector);
        return Collections.unmodifiableList(out);
    }
}
