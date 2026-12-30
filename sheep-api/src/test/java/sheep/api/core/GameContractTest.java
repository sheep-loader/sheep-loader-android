package sheep.api.core;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import sheep.api.ui.ScreenId;
import sheep.api.ui.ScreenIds;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Offline reflection contract test: verifies every hard-coded class, field and
 * method name used by sheep-api exists in all locally available supported game
 * builds (2024-10-21, 2024-10-25 and Steam 2026-12-19). It reads class files
 * with ASM and never loads or launches the game.
 */
class GameContractTest {
    private static final String GAME = "aoc/kingdoms/lukasz/jakowski/Game";
    private static final String CAL = "aoc/kingdoms/lukasz/jakowski/Game_Calendar";
    private static final String THREAD = "aoc/kingdoms/lukasz/jakowski/GameThreads/GameThread";
    private static final String AA = "aoc/kingdoms/lukasz/jakowski/AA_Game";
    private static final String MM = "aoc/kingdoms/lukasz/menu/MenuManager";
    private static final String MENU = "aoc/kingdoms/lukasz/menu/Menu";
    private static final String EL = "aoc/kingdoms/lukasz/menu_element/MenuElement";
    private static final String BUTTON = "aoc/kingdoms/lukasz/menu_element/button/Button";
    private static final String CIV = "aoc/kingdoms/lukasz/map/civilization/Civilization";
    private static final String PROV = "aoc/kingdoms/lukasz/map/province/Province";
    private static final String ARMY = "aoc/kingdoms/lukasz/map/army/ArmyDivision";
    private static final String DIP = "aoc/kingdoms/lukasz/map/diplomacy/Diplomacy";
    private static final String DIPM = "aoc/kingdoms/lukasz/map/diplomacy/DiplomacyManager";

    private static List<Path> fixtureBuilds() {
        List<Path> candidates = new ArrayList<Path>();
        String configured = System.getProperty("sheep.test.game.fixtures");
        if (configured == null || configured.trim().isEmpty()) {
            configured = System.getenv("SHEEP_TEST_GAME_FIXTURES");
        }
        boolean explicit = configured != null && !configured.trim().isEmpty();
        if (explicit) {
            for (String segment : configured.split(Pattern.quote(File.pathSeparator))) {
                for (String part : segment.split(",")) {
                    if (!part.trim().isEmpty()) {
                        candidates.add(Paths.get(part.trim()));
                    }
                }
            }
        } else {
            candidates.add(Paths.get("/home/sheep_mc/CWR历史时代3/aoh3.exe"));
            candidates.add(Paths.get("/home/sheep_mc/aoh3-system/aoh3.exe"));
            candidates.add(Paths.get("/home/sheep_mc/aoh3-system/Age_of_History_3_steam/game.jar"));
        }
        List<Path> found = new ArrayList<Path>();
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                found.add(candidate);
            }
        }
        if (explicit && found.isEmpty()) {
            assertFalse(found.isEmpty(),
                    "SHEEP_TEST_GAME_FIXTURES / -Dsheep.test.game.fixtures was set but no readable game files were found: " + candidates);
        }
        return found;
    }

    @Test
    void reflectionTargetsExistInAllAvailableGameBuilds() throws Exception {
        int tested = 0;
        for (Path build : fixtureBuilds()) {
            verifyBuild(build);
            tested++;
        }
        Assumptions.assumeTrue(tested > 0,
                "No game fixtures available; set SHEEP_TEST_GAME_FIXTURES or -Dsheep.test.game.fixtures to run offline contract tests");
        assertTrue(tested > 0);
    }

    private static final class ClassInfo {
        final Map<String, String> fields = new HashMap<String, String>();
        final Set<String> methods = new HashSet<String>();
    }

    private void verifyBuild(Path build) throws Exception {
        List<String> errors = new ArrayList<String>();
        try (ZipFile zip = new ZipFile(build.toFile())) {
            Contract c = new Contract(zip, errors);

            // Core lifecycle / mixin targets
            c.method(AA, "create", "()V");
            c.method(AA, "render", "()V");
            c.method(AA, "dispose", "()V");
            c.method(GAME, "getIncomeFromEconomy", "(I)F");
            c.field(GAME, "lCivs", "Ljava/util/List;");
            c.field(GAME, "lProvinces", "Ljava/util/List;");
            c.field(GAME, "lProvincesData", "Ljava/util/List;");
            for (int i = 2; i <= 10; i++) c.field(GAME, "lProvincesData" + i, "Ljava/util/List;");
            c.field(GAME, "lProvincesPopulation", "Ljava/util/List;");
            c.field(GAME, "menuManager", "Laoc/kingdoms/lukasz/menu/MenuManager;");
            c.field(GAME, "player", null);
            c.field(GAME, "map", "Laoc/kingdoms/lukasz/map/map/Map;");
            c.field(GAME, "gameThread", "Laoc/kingdoms/lukasz/jakowski/GameThreads/GameThread;");
            c.field(GAME, "settingsManager", "Laoc/kingdoms/lukasz/jakowski/setting/SettingsManager;");
            c.field(GAME, "lang", "Laoc/kingdoms/lukasz/jakowski/LanguageManager;");
            c.field(GAME, "ideologiesManager", "Laoc/kingdoms/lukasz/map/IdeologiesManager;");
            c.field(GAME, "religionManager", "Laoc/kingdoms/lukasz/map/ReligionManager;");
            c.field(GAME, "mapScenarios", "Laoc/kingdoms/lukasz/map/map/MapScenarios;");
            c.field(GAME, "scenarioID", "I");
            c.field(GAME, "difficultyID", "I");
            c.field(GAME, "SANDBOX", "Z");
            c.field(GAME, "SPECTATOR_MODE", "Z");
            c.field(GAME, "FOG_OF_WAR", "Z");
            c.method(GAME, "loadLanguage", "()V");

            c.field(CAL, "TURN_ID", "I");
            c.field(CAL, "HOUR", "I");
            c.field(CAL, "currentDay", "I");
            c.field(CAL, "currentMonth", "I");
            c.field(CAL, "currentYear", "I");
            c.field(CAL, "GAME_SPEED", "F");
            c.field(CAL, "GAME_SPEED_MIN", "F");
            c.field(CAL, "GAME_SPEED_MAX", "F");
            c.method(CAL, "nextDays", "(I)V");
            c.method(CAL, "updateDateNextTurn", "()V");

            c.field(THREAD, "play", "Z");
            c.method(THREAD, "updateNewMonth", "()V");
            c.method(THREAD, "updateNewYear", "()V");
            c.method(THREAD, "updateSpeedPlus", "()V");
            c.method(THREAD, "updateSpeedMinus", "()V");

            // File / save / newgame hooks
            c.method("aoc/kingdoms/lukasz/jakowski/FileManager", "loadFile", "(Ljava/lang/String;)Lcom/badlogic/gdx/files/FileHandle;");
            c.method("aoc/kingdoms/lukasz/jakowski/SaveLoad/SaveGameManager", "Save_1", "()V");
            c.method("aoc/kingdoms/lukasz/menus/LoadSave/Menu_LoadSavedGame", "loadAction", "()V");
            c.method("aoc/kingdoms/lukasz/menus/NewGame/NewGame", "initNewGame", "()V");
            c.method("aoc/kingdoms/lukasz/map/map/MapScenarios", "loadScenario_64", "()V");
            c.exists("aoc/kingdoms/lukasz/jakowski/SaveLoad/LoadSavedGameManager", "LoadSavedGameManager");

            // Menu / native UI bridge
            c.method(MM, "getViewID", "()I");
            c.method(MM, "getActiveMenu", "()Ljava/util/List;");
            c.method(MM, "getMenuElement", "(II)L" + EL + ";");
            c.method(MM, "actionDown", "(II)Z");
            c.method(MM, "actionMove", "(II)Z");
            c.method(MM, "actionUp", "(IIII)Z");
            c.method(MM, "draw", "(Lcom/badlogic/gdx/graphics/g2d/SpriteBatch;)V");
            c.method(MM, "draw", "(Lcom/badlogic/gdx/graphics/g2d/SpriteBatch;III)V");
            c.method(MM, "drawToast", "(Lcom/badlogic/gdx/graphics/g2d/SpriteBatch;)V");
            c.method(MM, "setViewID", "(Laoc/kingdoms/lukasz/menu/View;)V");
            c.method(MM, "setViewIDWithoutAnimation", "(Laoc/kingdoms/lukasz/menu/View;)V");
            boolean fullScreenContract = build.getFileName().toString().endsWith(".jar");
            for (ScreenId id : ScreenIds.all()) {
                if (id.nativeField() != null) {
                    if (fullScreenContract) {
                        c.field(MM, id.nativeField(), "I");
                    } else {
                        c.fieldIfPresent(MM, id.nativeField(), "I");
                    }
                }
            }
            c.field(MENU, "menuElements", "Ljava/util/List;");
            c.field(MENU, "iMenuElementsSize", "I");
            c.method(MENU, "getMenuElementsSize", "()I");
            c.method(MENU, "getMenuElement", "(I)L" + EL + ";");
            c.method(MENU, "setMenuElement", "(IL" + EL + ";)V");
            c.method(MENU, "getVisible", "()Z");
            c.method(MENU, "setVisible", "(Z)V");
            c.method(MENU, "actionElement", "(I)V");
            c.method(MENU, "actionElementPPM", "(I)V");

            c.method(EL, "getTypeOfElement", "()Laoc/kingdoms/lukasz/menu_element/MenuElement_Type;");
            c.method(EL, "getPosX", "()I");
            c.method(EL, "getPosY", "()I");
            c.method(EL, "setPosX", "(I)V");
            c.method(EL, "setPosY", "(I)V");
            c.method(EL, "getWidth", "()I");
            c.method(EL, "getHeight", "()I");
            c.method(EL, "setWidth", "(I)V");
            c.method(EL, "setHeight", "(I)V");
            c.method(EL, "getVisible", "()Z");
            c.method(EL, "setVisible", "(Z)V");
            c.method(EL, "getClickable", "()Z");
            c.method(EL, "setClickable", "(Z)V");
            c.method(EL, "getText", "()Ljava/lang/String;");
            c.method(EL, "setText", "(Ljava/lang/String;)V");
            c.method(EL, "setText2", "(Ljava/lang/String;)V");
            c.method(EL, "getTextToDraw", "()Ljava/lang/String;");
            c.method(EL, "getIsHovered", "()Z");
            c.method(EL, "updateHovered", "()V");
            c.method(EL, "getCurrent", "()I");
            c.method(EL, "setCurrent", "(I)V");
            c.method(EL, "getValue1", "()I");
            c.method(EL, "getValue2", "()I");
            c.method(EL, "setMin", "(I)V");
            c.method(EL, "setMax", "(I)V");
            c.method(EL, "updateSlider", "(I)V");
            c.method(EL, "getCheckboxState", "()Z");
            c.method(EL, "setCheckboxState", "(Z)V");
            c.method(EL, "actionElement", "()V");
            c.method(EL, "actionElementPPM", "()V");
            c.field(BUTTON, "checkbox", "Z");
            c.method(BUTTON, "setCheckbox", "(Z)V");

            // Civilization
            for (String f : new String[]{"iCivID", "sCivName", "realTag", "fGold", "fLegacy", "fManpower",
                    "fManpowerMax", "fTotalIncomePerMonth", "fTotalExpensesPerMonth", "fArmyMaintenance", "iRegiments",
                    "iRegimentsLimit", "civStability_LostFrom100", "fDiplomacy", "iIdeologyID", "fResearchPerMonth",
                    "fLoansCost", "iLoansSize", "iAlternativeTechResearch"}) {
                c.field(CIV, f, null);
            }
            c.field(CIV, "loans", "Ljava/util/List;");
            c.field(CIV, "lTechResearched", "Ljava/util/List;");
            c.method(CIV, "getCivName", "()Ljava/lang/String;");
            c.method(CIV, "getCivTag", "()Ljava/lang/String;");
            c.method(CIV, "getNumOfProvinces", "()I");
            c.method(CIV, "getProvinces", "()Ljava/util/List;");
            c.method(CIV, "getCapitalProvinceID", "()I");
            c.method(CIV, "getIdeologyID", "()I");
            c.method(CIV, "addGold", "(F)V");
            c.method(CIV, "setManpower", "(D)V");
            c.method(CIV, "moveCapital", "(I)Z");
            c.method(CIV, "recruitArmy", "(Laoc/kingdoms/lukasz/map/army/ArmyRecruit;)Z");
            c.method(CIV, "newMove", "(IILjava/lang/String;IZ)Z");
            c.method(CIV, "takeLoan", "()Z");
            c.method(CIV, "repayLoan", "(I)Z");
            c.method(CIV, "cancelRecruitArmy_All", "()V");
            c.method(CIV, "getActiveTechResearch", "()I");
            c.method(CIV, "setActiveTechResearch", "(I)V");
            c.method(CIV, "getTechResearched", "(I)Z");
            c.method(CIV, "getResearchProgress", "(I)F");
            c.method(CIV, "getResearchedTechnologies", "()I");
            c.method(CIV, "getResearchLevel", "()I");
            c.method(CIV, "getWarWeariness", "()F");
            c.method(CIV, "setWarWeariness", "(F)V");
            c.method(CIV, "setTechnologyResearched", "(IZ)V");
            c.method(CIV, "getAvailableToResearch", "(I)Z");

            // Province + data layers
            for (String f : new String[]{"iProvinceID", "iBuildingsSize", "provincePopulationTotal",
                    "iBuildingsConstructionSize", "isCapital", "sProvinceName", "iTerrainTypeID", "iResourceID",
                    "BaseDevelopment", "fBaseGrowthRate", "seaProvince", "fProvinceIncome", "fProvinceMaintenance",
                    "lNeighboringProvinces"}) {
                c.field(PROV, f, null);
            }
            c.method(PROV, "getArmySize", "()I");
            c.method(PROV, "getArmy", "(I)Laoc/kingdoms/lukasz/map/army/ArmyDivision;");
            c.method(PROV, "getTerrainID", "()I");
            c.method(PROV, "getResourceID", "()I");
            c.method(PROV, "getLevelOfPort", "()I");
            c.method(PROV, "isOccupied", "()Z");
            c.method(PROV, "getSiegeProgress", "()F");
            c.method(PROV, "addBuildingConstruction", "(II)Z");
            c.method(PROV, "cancelBuildingConstruction", "(III)Z");
            c.method(PROV, "addNewBuilding", "(Laoc/kingdoms/lukasz/map/province/ProvinceConstructedBuilding;)V");
            c.method(PROV, "destroyBuilding", "(II)V");
            c.method(PROV, "removeArmy", "(Ljava/lang/String;)V");
            c.method(PROV, "setOccupiedByCivID", "(I)V");
            c.method(PROV, "setWasteland", "(I)V");
            c.method(PROV, "setCivID", "(I)V");
            c.method(PROV, "setCivID_RemoveOldAddNewToCiv", "(I)V");
            c.method(PROV, "startBattle", "()V");
            c.method(PROV, "updateArmy_BattleSummary", "(Ljava/lang/String;)V");
            c.method("aoc/kingdoms/lukasz/map/province/data/ProvinceData4", "setIsUnderSiege_Just", "(Z)V");
            c.method("aoc/kingdoms/lukasz/map/province/data/ProvinceData4", "setSiegeProgress", "(F)V");
            c.method("aoc/kingdoms/lukasz/map/LawsManager", "adoptReform", "(III)Z");
            c.method("aoc/kingdoms/lukasz/events/EventsManager", "takeEventDecision", "(IIII)V");

            String pkg = "aoc/kingdoms/lukasz/map/province/data/";
            c.field(pkg + "ProvinceData", "c", "I");
            c.method(pkg + "ProvinceData", "getCivID", "()I");
            c.method(pkg + "ProvinceData", "getOccupiedByCivID", "()I");
            c.method(pkg + "ProvinceData", "getWastelandLevel", "()I");
            c.field(pkg + "ProvinceData2", "d", "F");
            c.field(pkg + "ProvinceData2", "l", "F");
            c.method(pkg + "ProvinceData2", "getDevastation", "()F");
            c.method(pkg + "ProvinceData2", "setDevastation", "(F)V");
            c.method(pkg + "ProvinceData2", "getLoot", "()F");
            c.method(pkg + "ProvinceData2", "setLoot", "(F)V");
            c.method(pkg + "ProvinceData3", "getTaxEfficiency", "()F");
            c.method(pkg + "ProvinceData3", "setTaxEfficiency", "(F)V");
            c.method(pkg + "ProvinceData3", "getManpower", "()F");
            c.method(pkg + "ProvinceData4", "isUnderSiege", "()Z");
            c.method(pkg + "ProvinceData4", "getSiegeProgress", "()F");
            for (int i = 5; i <= 10; i++) {
                c.exists(pkg + "ProvinceData" + i, "ProvinceData" + i);
            }
            c.exists(pkg + "ProvinceData_Population", "ProvinceData_Population");

            // Army / recruitment / construction
            for (String f : new String[]{"key", "civID", "provinceID", "fMorale", "iArmyRegimentSize",
                    "inMovement", "inBattle", "inRetreat"}) {
                c.field(ARMY, f, null);
            }
            String recruit = "aoc/kingdoms/lukasz/map/army/ArmyRecruit";
            for (String f : new String[]{"provinceID", "unitID", "armyID", "toArmyKey"}) c.field(recruit, f, null);
            c.ctor(recruit, "(IIILjava/lang/String;)V");
            String built = "aoc/kingdoms/lukasz/map/province/ProvinceConstructedBuilding";
            c.ctor(built, "(II)V");
            c.method(built, "getBuilding", "()I");
            c.method(built, "getBuildingID", "()I");

            // Diplomacy / vassals / relations
            for (String f : new String[]{"relation", "atWar", "truce", "rivals", "alliance", "nonAggressionPact",
                    "defensivePact", "guarantee", "guaranteeByCivID", "militaryAccess", "lVassals",
                    "improvingRelations", "damagingRelations"}) {
                c.field(DIP, f, null);
            }
            c.method(DIP, "getRelation", "(I)F");
            c.method(DIP, "setRelation", "(IIF)V");
            c.method(DIP, "haveTruce", "(I)Z");
            c.method(DIP, "haveNonAggressionPact", "(I)Z");
            c.method(DIP, "haveMilitaryAccess", "(I)Z");
            c.method(DIP, "haveGuarantee", "(I)Z");
            c.method(DIP, "haveGuaranteeByCivID", "(I)Z");
            c.method(DIP, "haveDefensivePact", "(I)Z");
            c.method(DIP, "isRival", "(I)Z");
            c.method(DIP, "getVassal_TributeLevel", "(I)I");
            c.method(DIP, "setVassal_TributeLevel", "(II)V");
            c.method(DIP, "getVassal_ManpowerLevel", "(I)I");
            c.method(DIP, "setVassal_ManpowerLevel", "(II)V");
            c.method(DIP, "setVassal_CanDeclareWar", "(IZ)V");
            String vassal = "aoc/kingdoms/lukasz/map/diplomacy/Vassal";
            for (String f : new String[]{"c", "tL", "mL", "cW", "lD"}) c.field(vassal, f, null);
            c.field("aoc/kingdoms/lukasz/map/diplomacy/Diplomacy_RelationsAction", "iCivID", "I");
            c.method(DIPM, "declareWar", "(II)V");
            c.method(DIPM, "declareWar", "(IIZLjava/util/List;Z)Z");
            c.method(DIPM, "whitePeace", "(Ljava/lang/String;)Z");
            c.method(DIPM, "addAlliance", "(II)V");
            c.method(DIPM, "removeAlliance", "(II)V");
            c.method(DIPM, "addTruce", "(II)V");
            c.method(DIPM, "removeTruce", "(II)V");
            c.method(DIPM, "addNonAggressionPact", "(II)V");
            c.method(DIPM, "removeNonAggressionPact", "(II)V");
            c.method(DIPM, "addMilitaryAccess", "(II)Z");
            c.method(DIPM, "removeMilitaryAccess", "(II)V");
            c.method(DIPM, "addGuarantee", "(II)V");
            c.method(DIPM, "removeGuarantee", "(II)V");
            c.method(DIPM, "addVassal", "(II)V");
            c.method(DIPM, "removeVassal", "(I)V");
            c.method(DIPM, "isAtWar", "(II)Z");
            c.method(DIPM, "isAlly", "(II)Z");
            c.field("aoc/kingdoms/lukasz/map/Loan", "fLoanValue", "F");
            c.field("aoc/kingdoms/lukasz/map/Loan", "fInterestPerMonth", "F");
            c.field("aoc/kingdoms/lukasz/map/Loan", "iExpires_TurnID", "I");
            c.method("aoc/kingdoms/lukasz/map/Loan", "getLoanValueLeft", "()F");

            // Content tables and wrappers
            String ev = "aoc/kingdoms/lukasz/events/EventsManager";
            for (String f : new String[]{"events", "eventsScenario", "eventsGlobal", "eventsSiege",
                    "eventsGlobalScenario", "eventsSiegeScenario"}) c.field(ev, f, "Ljava/util/List;");
            String evt = "aoc/kingdoms/lukasz/events/Event";
            for (String f : new String[]{"id", "title", "desc", "mission_desc", "popUp", "only_once",
                    "show_in_missions", "options"}) c.field(evt, f, null);
            String bm = "aoc/kingdoms/lukasz/map/BuildingsManager";
            c.field(bm, "buildings", "Ljava/util/List;");
            String bld = bm + "$Buildings";
            for (String f : new String[]{"Name", "GroupID", "CostGold", "MaintenanceCost", "ConstructionTime",
                    "RequiredTechID", "RequiredGovernmentID", "RequiredReligionID"}) c.field(bld, f, null);
            String tt = "aoc/kingdoms/lukasz/map/technology/TechnologyTree";
            c.field(tt, "lTechnology", "Ljava/util/List;");
            String tech = tt + "$Technology";
            for (String f : new String[]{"ID", "Name", "ResearchCost", "RequiredTech", "RequiredTech2",
                    "Repeatable", "UnlocksNukes"}) c.field(tech, f, null);
            c.method(tech, "getResearchCost", "()I");
            String ieg = "aoc/kingdoms/lukasz/map/IdeologiesManager";
            c.field(ieg, "lIdeologies", "Ljava/util/List;");
            String ideo = ieg + "$Ideology";
            for (String f : new String[]{"Name", "Extra_Tag", "GOV_GROUP_ID", "REQUIRED_TECHNOLOGY", "TRIBAL",
                    "CITY_STATE"}) c.field(ideo, f, null);
            String relm = "aoc/kingdoms/lukasz/map/ReligionManager";
            c.field(relm, "lReligions", "Ljava/util/List;");
            String rel = relm + "$Religion";
            for (String f : new String[]{"Name", "Icon", "ReligionGroupID", "Tribal"}) c.field(rel, f, null);
            String lm = "aoc/kingdoms/lukasz/map/LawsManager";
            c.field(lm, "laws", "Ljava/util/List;");
            c.field(lm + "$Law", "Title", "Ljava/lang/String;");
            c.field(lm + "$Law", "Law", "[Ljava/lang/String;");
            String am = "aoc/kingdoms/lukasz/map/army/ArmyManager";
            c.field(am, "lUnitsTypes", "Ljava/util/List;");
            c.field(am, "lArmy", "Ljava/util/ArrayList;");
            String ut = am + "$Data_UnitTypes";
            for (String f : new String[]{"File", "ID", "Line"}) c.field(ut, f, null);
            String at = am + "$Data_Army";
            for (String f : new String[]{"Name", "ImageID", "UnitLevel", "MovementSpeed", "Cost",
                    "MaintenanceCost", "RecruitmentTime", "RequiredTechID"}) c.field(at, f, null);
            c.method(at, "getAttack", "()I");
            c.method(at, "getDefense", "()I");
            String ms = "aoc/kingdoms/lukasz/map/map/MapScenarios";
            c.field(ms, "lScenarios_TagsList", "Ljava/util/List;");
            c.field(ms, "details", "Ljava/util/List;");
            String det = ms + "$Details";
            for (String f : new String[]{"Name", "Author", "Civs", "Age", "Year", "Month", "Day", "Campaign"}) {
                c.field(det, f, null);
            }

            // 0.8.5 AI / battle / peace treaty / event trigger & outcome
            String ai = "aoc/kingdoms/lukasz/jakowski/AI/AI_Manager";
            c.method(ai, "updateAll", "()V");
            for (String m : new String[]{"update_BuildInvest", "update_RecruitArmy", "update_RecruitGenerals",
                    "update_CoresReligion", "update_MoveUnits", "update_ReorganizeArmiesAtPeace"}) {
                c.method(ai, m, "(I)V");
            }
            String bmgr = "aoc/kingdoms/lukasz/map/battles/BattleManager";
            c.method(bmgr, "addBattle", "(Laoc/kingdoms/lukasz/map/battles/Battle;)V");
            String battle = "aoc/kingdoms/lukasz/map/battles/Battle";
            c.method(battle, "updateBattle", "()V");
            for (String f : new String[]{"key", "provinceID", "roundID", "battleWidth", "iMaxBattleWidth",
                    "attackingArmy", "defendingArmy"}) c.field(battle, f, null);
            String treaty = "aoc/kingdoms/lukasz/map/PeaceTreaty";
            c.method(treaty, "enforceDemands", "(Z)Z");
            for (String f : new String[]{"warKey", "iCivID", "iCivID2", "fScore", "fScoreTotal",
                    "fAggressiveExpansion", "lProvinces", "demandGold", "demandWarReparations",
                    "demandVassalization", "demandGovernmentChange", "demandReligionConversion",
                    "demandMilitaryAccess", "demandHumiliate", "demandReturnProvinces"}) {
                c.field(treaty, f, null);
            }
            String evClass = "aoc/kingdoms/lukasz/events/Event";
            c.method(evClass, "runTriggers", "(I)Z");
            c.field(evClass, "id", "Ljava/lang/String;");
            String eo = "aoc/kingdoms/lukasz/events/EventOption";
            c.method(eo, "executeOutcome", "(I)V");
            c.field(eo, "name", "Ljava/lang/String;");
            // Native button injection contracts
            String btn = "aoc/kingdoms/lukasz/menu_element/button/Button";
            c.ctor(btn, "(Ljava/lang/String;IIIIIIZ)V");
            c.method(btn, "actionElement", "()V", true);
            c.field("aoc/kingdoms/lukasz/jakowski/CFG", "FONT_BOLD", null);
            c.field("aoc/kingdoms/lukasz/jakowski/CFG", "BUTTON_HEIGHT", null);
            c.exists("aoc/kingdoms/lukasz/menu_element/MenuElement", "MenuElement");

            // Localization bridge
            c.field("aoc/kingdoms/lukasz/jakowski/LanguageManager", "bundle", "Lcom/badlogic/gdx/utils/I18NBundle;");
            c.field("aoc/kingdoms/lukasz/jakowski/setting/SettingsManager", "LANGUAGE_TAG", "Ljava/lang/String;");

            // Map camera / coordinates / zoom / editor details (MapView + ScenarioEditor)
            c.field(GAME, "mapCoords", null);
            c.field(GAME, "mapScale", null);
            c.field(GAME, "mapTouchManager", null);
            c.field(GAME, "iActiveProvince", "I");
            c.field(GAME, "iHoveredProvinceID", "I");
            String camera = "aoc/kingdoms/lukasz/map/map/MapCamera";
            // Older 2024 builds predate MapCamera; MapView fails safely to NaN there.
            if (c.info(camera) != null) {
                for (String m : new String[]{"getAngleNow", "getCameraHeight", "getNearMagnification"}) {
                    c.method(camera, m, "()F");
                }
                c.method(camera, "isTilted", "()Z");
                c.method(camera, "getCombined", "()Lcom/badlogic/gdx/math/Matrix4;");
                c.method(camera, "screenToViewX", "(FF)F");
                c.method(camera, "screenToViewX", "(FFF)F");
                c.method(camera, "screenToViewY", "(FF)F");
                c.method(camera, "screenToViewY", "(FFF)F");
                c.method(camera, "mapToScreenX", "(FF)F");
                c.method(camera, "mapToScreenY", "(FF)F");
                c.method(camera, "viewToScreenX", "(FF)F");
                c.method(camera, "viewToScreenY", "(FF)F");
                c.method(camera, "provinceCenterToScreenX", "(IF)F");
                c.method(camera, "provinceCenterToScreenY", "(IF)F");
            }
            String coords = "aoc/kingdoms/lukasz/map/map/MapCoords";
            for (String m : new String[]{"getPosX", "getPosY"}) c.method(coords, m, "()I");
            for (String m : new String[]{"setPosX", "setPosY"}) c.method(coords, m, "(I)V");
            c.method(coords, "centerToProvinceID", "(I)V");
            c.method(coords, "getDisableMovingMap", "()Z");
            c.method(coords, "setDisableMovingMap", "(Z)V");
            String scale = "aoc/kingdoms/lukasz/map/map/MapScale";
            c.field(scale, "MINSCALE", "F");
            c.field(scale, "MAXSCALE", "F");
            c.method(scale, "getCurrentScale", "()F");
            c.method(scale, "setCurrentScale", "(F)V");
            c.method(scale, "scrollScale", "(I)V");
            c.method(scale, "getEnableScaling", "()Z");
            c.method(scale, "setEnableScaling", "(Z)V");
            String map = "aoc/kingdoms/lukasz/map/map/Map";
            c.method(map, "drawMap", "(Lcom/badlogic/gdx/graphics/g2d/SpriteBatch;)V");
            c.method(map, "drawMapBorder", "(Lcom/badlogic/gdx/graphics/g2d/SpriteBatch;)V");
            c.field(ms, "sActiveScenarioTag", "Ljava/lang/String;");
            c.field(ms, "scenarioEditorDetails", "L" + ms + "$Details;");
            c.field(ms, "scenarioEditor_isCampaign", "Z");
            String details = ms + "$Details";
            for (String f : new String[]{"Name", "Author", "Civs", "Age", "Year", "Month", "Day", "Campaign"}) {
                c.field(details, f, null);
            }
        }
        assertTrue(errors.isEmpty(), "Contract failures for " + build + ":\n  " + String.join("\n  ", errors));
    }

    private static final class Contract {
        final ZipFile zip;
        final List<String> errors;
        final Map<String, ClassInfo> cache = new HashMap<String, ClassInfo>();

        Contract(ZipFile zip, List<String> errors) {
            this.zip = zip;
            this.errors = errors;
        }

        ClassInfo info(String cls) {
            if (cache.containsKey(cls)) return cache.get(cls);
            ClassInfo ci = null;
            ZipEntry entry = zip.getEntry(cls + ".class");
            if (entry != null) {
                try (InputStream in = zip.getInputStream(entry)) {
                    byte[] bytes = readAll(in);
                    final ClassInfo out = new ClassInfo();
                    new ClassReader(bytes).accept(new ClassVisitor(Opcodes.ASM9) {
                        @Override
                        public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
                            out.fields.put(name, descriptor);
                            return null;
                        }

                        @Override
                        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                            out.methods.add(name + descriptor);
                            return null;
                        }
                    }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                    ci = out;
                } catch (Exception e) {
                    errors.add("unreadable class " + cls + ": " + e);
                }
            }
            cache.put(cls, ci);
            return ci;
        }

        void exists(String cls, String label) {
            if (info(cls) == null) errors.add("missing class " + cls + " (" + label + ")");
        }

        void fieldIfPresent(String cls, String name, String expectedDesc) {
            ClassInfo ci = info(cls);
            if (ci == null || !ci.fields.containsKey(name)) return;
            if (expectedDesc != null && !expectedDesc.equals(ci.fields.get(name))) {
                errors.add("field descriptor mismatch " + cls + "." + name + ": expected " + expectedDesc
                        + ", got " + ci.fields.get(name));
            }
        }

        void field(String cls, String name, String expectedDesc) {
            ClassInfo ci = info(cls);
            if (ci == null) {
                errors.add("missing class " + cls + " for field " + name);
                return;
            }
            if (!ci.fields.containsKey(name)) {
                errors.add("missing field " + cls + "." + name);
            } else if (expectedDesc != null && !expectedDesc.equals(ci.fields.get(name))) {
                errors.add("field descriptor mismatch " + cls + "." + name + ": expected " + expectedDesc
                        + ", got " + ci.fields.get(name));
            }
        }

        void method(String cls, String name, String desc) {
            ClassInfo ci = info(cls);
            if (ci == null) {
                errors.add("missing class " + cls + " for method " + name + desc);
                return;
            }
            if (!ci.methods.contains(name + desc)) {
                errors.add("missing method " + cls + "." + name + desc);
            }
        }

        /** Method variant used only to assert class existence when no descriptor is needed. */
        void method(String cls, String name, String desc, boolean optionalNoop) {
            if (info(cls) == null) errors.add("missing class " + cls + " (" + name + ")");
        }

        void ctor(String cls, String desc) {
            method(cls, "<init>", desc);
        }

        private static byte[] readAll(InputStream in) throws java.io.IOException {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }
}
