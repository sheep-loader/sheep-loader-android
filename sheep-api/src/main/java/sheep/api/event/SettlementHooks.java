package sheep.api.event;

import sheep.api.hook.HookRegistration;
import sheep.api.hook.MethodHook;
import sheep.api.hook.MethodHookContext;
import sheep.api.hook.MethodHooks;
import sheep.loader.api.GameHooks;
import sheep.loader.hook.SettlementHookCatalog;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Registers the native settlement catalog as generic method hooks and converts
 * each invocation into a typed event on the loader hook bus.
 */
public final class SettlementHooks {
    private static final String GAME = "aoc/kingdoms/lukasz/jakowski/Game";
    private static final List<HookRegistration> REGISTRATIONS = new ArrayList<HookRegistration>();

    private SettlementHooks() {
    }

    /** Idempotently installs all catalog hooks; returns number of catalog entries registered. */
    public static synchronized int register() {
        boolean active = !REGISTRATIONS.isEmpty();
        if (active) {
            for (HookRegistration reg : REGISTRATIONS) {
                if (reg == null || !reg.isActive()) {
                    active = false;
                    break;
                }
            }
        }
        if (active) return REGISTRATIONS.size();
        REGISTRATIONS.clear();
        int count = 0;
        for (final SettlementHookCatalog.Entry entry : SettlementHookCatalog.all()) {
            final ThreadLocal<Object> captured = new ThreadLocal<Object>();
            MethodHook hook = new MethodHook() {
                @Override
                public void before(MethodHookContext context) {
                    Object event;
                    try {
                        event = createEvent(entry, context, true, captured);
                    } catch (Throwable t) {
                        event = null;
                    }
                    if (event == null) return;
                    if (entry.cancellable && event instanceof SurrenderEvent) {
                        SurrenderEvent surrender = (SurrenderEvent) event;
                        boolean cancelled = GameHooks.fireCancellable(entry.beforeHook, event);
                        if (cancelled || surrender.isCancelled()) {
                            if (!surrender.isCancelled()) surrender.cancel();
                            context.skipWith(Boolean.FALSE);
                            return;
                        }
                    } else {
                        GameHooks.fire(entry.beforeHook, event);
                    }
                }

                @Override
                public void after(MethodHookContext context) {
                    Object event;
                    try {
                        event = createEvent(entry, context, false, captured);
                    } catch (Throwable t) {
                        event = null;
                    } finally {
                        captured.remove();
                    }
                    if (event != null) {
                        GameHooks.fire(entry.afterHook, event);
                    }
                }
            };
            REGISTRATIONS.add(MethodHooks.INSTANCE.on(entry.selector, 0, hook));
            count++;
        }
        return count;
    }

    public static synchronized int registeredCount() {
        int n = 0;
        for (HookRegistration reg : REGISTRATIONS) {
            if (reg != null && reg.isActive()) n++;
        }
        return n;
    }

    public static synchronized void resetForTests() {
        for (HookRegistration reg : REGISTRATIONS) {
            if (reg != null) {
                try { reg.close(); } catch (Throwable ignored) {}
            }
        }
        REGISTRATIONS.clear();
    }

    private static Object createEvent(SettlementHookCatalog.Entry entry, MethodHookContext ctx,
                                      boolean before, ThreadLocal<Object> captured) {
        SettlementStage stage = before ? SettlementStage.BEFORE : SettlementStage.AFTER;
        switch (entry.category) {
            case ECONOMY:
            case FINANCE:
                return buildEconomy(entry, ctx, stage);
            case RESEARCH:
                return buildResearch(entry, ctx, stage);
            case CONSTRUCTION:
                return buildConstruction(entry, ctx, stage, captured);
            case ARMY_ARRIVAL:
                return buildArmyArrival(entry, ctx, stage);
            case CASUALTY:
                return buildCasualty(entry, ctx, stage, captured);
            case COUNTRY_ELIMINATED:
                return buildCountryEliminated(entry, ctx, stage, captured);
            case SURRENDER:
                return buildSurrender(entry, ctx, stage);
            case VICTORY_DEFEAT:
                return buildVictoryDefeat(entry, ctx, stage);
            default:
                return null;
        }
    }

    private static Object buildEconomy(SettlementHookCatalog.Entry entry, MethodHookContext ctx, SettlementStage stage) {
        int civId = civId(ctx);
        Object civ = civObject(civId, ctx.self());
        float gold = floatField(civ, "fGold", 0f);
        float income = floatField(civ, "fTotalIncomePerMonth", 0f);
        float expenses = floatField(civ, "fTotalExpensesPerMonth", 0f);
        double manpower = doubleField(civ, "fManpower", 0d);
        if (entry.category == SettlementHookCatalog.Category.ECONOMY) {
            EconomySettlementEvent.Kind kind;
            if (entry.id.contains("total_income")) kind = EconomySettlementEvent.Kind.TOTAL_INCOME;
            else if (entry.id.contains("province_income")) kind = EconomySettlementEvent.Kind.PROVINCE_INCOME_EXPENSES;
            else if (entry.id.contains("gold")) kind = EconomySettlementEvent.Kind.GOLD_UPDATE;
            else kind = EconomySettlementEvent.Kind.INCOME;
            return new EconomySettlementEvent(stage, kind, civId, entry.id, gold, income, expenses, manpower);
        }
        FinanceSettlementEvent.Kind kind;
        if (entry.id.contains("army_maintenance")) kind = FinanceSettlementEvent.Kind.ARMY_MAINTENANCE;
        else if (entry.id.contains("loans")) kind = FinanceSettlementEvent.Kind.LOANS;
        else if (entry.id.contains("legacy")) kind = FinanceSettlementEvent.Kind.LEGACY;
        else if (entry.id.contains("manpower")) kind = FinanceSettlementEvent.Kind.MANPOWER;
        else if (entry.id.contains("diplomacy")) kind = FinanceSettlementEvent.Kind.DIPLOMACY;
        else kind = FinanceSettlementEvent.Kind.GOLD_UPDATE;
        return new FinanceSettlementEvent(stage, kind, civId, entry.id, gold, income, expenses, manpower);
    }

    private static Object buildResearch(SettlementHookCatalog.Entry entry, MethodHookContext ctx, SettlementStage stage) {
        int civId = civId(ctx);
        Object civ = civObject(civId, ctx.self());
        int techId = intCall(civ, "getActiveTechResearch", -1);
        float progress = techId >= 0
                ? floatCall(civ, "getResearchProgress", 0f, new Class<?>[]{int.class}, techId)
                : floatField(civ, "fResearchProgress", 0f);
        float perMonth = floatField(civ, "fResearchPerMonth", 0f);
        int level = intCall(civ, "getResearchLevel", -1);
        float delta = 0f;
        if ("research.civ.progress".equals(entry.id) && ctx.args() != null && ctx.args().length > 0
                && ctx.args()[0] instanceof Number) {
            delta = ((Number) ctx.args()[0]).floatValue();
        }
        ResearchSettlementEvent.Kind kind;
        if (entry.id.contains("progress")) kind = ResearchSettlementEvent.Kind.RESEARCH_PROGRESS;
        else if (entry.id.contains("global.update")) kind = ResearchSettlementEvent.Kind.RESEARCH_UPDATE;
        else kind = ResearchSettlementEvent.Kind.MONTHLY_RESEARCH;
        return new ResearchSettlementEvent(stage, kind, civId, entry.id, techId, progress, perMonth, level, delta);
    }

    private static Object buildConstruction(SettlementHookCatalog.Entry entry, MethodHookContext ctx,
                                            SettlementStage stage, ThreadLocal<Object> captured) {
        ConstructionSettlementEvent.Kind kind;
        if (entry.id.contains("global.buildings")) kind = ConstructionSettlementEvent.Kind.BUILDINGS_TICK;
        else if (entry.id.contains("global.wonders")) kind = ConstructionSettlementEvent.Kind.WONDERS_TICK;
        else if (entry.id.contains("province.building")) kind = ConstructionSettlementEvent.Kind.BUILDING_PROGRESS;
        else kind = ConstructionSettlementEvent.Kind.WONDER_PROGRESS;
        Object self = ctx.self();
        int provinceId = -1;
        int civId = -1;
        int building = -1, buildingId = -1, left = -1, total = -1;
        if ("construction.province.building".equals(entry.id)) {
            provinceId = provinceId(self);
            civId = intCall(self, "getCivID", -1);
            int index = ctx.args() != null && ctx.args().length > 0 && ctx.args()[0] instanceof Number
                    ? ((Number) ctx.args()[0]).intValue() : -1;
            if (stage.isAfter() && captured != null && captured.get() instanceof ConstructionSettlementEvent) {
                ConstructionSettlementEvent prev = (ConstructionSettlementEvent) captured.get();
                building = prev.building();
                buildingId = prev.buildingId();
                total = prev.constructionTime();
                Object b = constructionAt(self, index);
                if (b != null && intField(b, "building", -1) == building
                        && intField(b, "buildingID", -1) == buildingId) {
                    left = intField(b, "iConstructionTimeLeft", 0);
                } else {
                    left = 0;
                }
            } else {
                Object b = constructionAt(self, index);
                if (b != null) {
                    building = intField(b, "building", -1);
                    buildingId = intField(b, "buildingID", -1);
                    left = intField(b, "iConstructionTimeLeft", -1);
                    total = intField(b, "iConstructionTime", -1);
                }
            }
        } else if ("construction.province.wonder".equals(entry.id)) {
            provinceId = provinceId(self);
            civId = intCall(self, "getCivID", -1);
        } else if ("construction.global.buildings".equals(entry.id)
                && ctx.args() != null && ctx.args().length > 0 && ctx.args()[0] instanceof Number) {
            provinceId = ((Number) ctx.args()[0]).intValue();
            civId = provinceCivId(provinceId);
        }
        ConstructionSettlementEvent event = new ConstructionSettlementEvent(stage, kind, civId,
                provinceId, building, buildingId, left, total, entry.id);
        if (stage.isBefore() && captured != null && provinceId >= 0) captured.set(event);
        return event;
    }

    private static Object buildArmyArrival(SettlementHookCatalog.Entry entry, MethodHookContext ctx, SettlementStage stage) {
        Object[] args = ctx.args() == null ? new Object[0] : ctx.args();
        String key = args.length > 0 && args[0] != null ? String.valueOf(args[0]) : "";
        int from = args.length > 1 && args[1] instanceof Number ? ((Number) args[1]).intValue() : -1;
        int to = args.length > 2 && args[2] instanceof Number ? ((Number) args[2]).intValue() : -1;
        int civId = armyCivId(to, key);
        if (civId < 0) civId = armyCivId(from, key);
        return new ArmyArrivalEvent(stage, key, from, to, civId, entry.id);
    }

    private static Object buildCasualty(SettlementHookCatalog.Entry entry, MethodHookContext ctx,
                                        SettlementStage stage, ThreadLocal<Object> captured) {
        if ("casualty.battle".equals(entry.id)) {
            Object battle = ctx.self();
            Object[] args = ctx.args() == null ? new Object[0] : ctx.args();
            boolean flag = args.length > 0 && Boolean.TRUE.equals(args[0]);
            Object atk = field(battle, "attackingArmy");
            Object def = field(battle, "defendingArmy");
            int provinceId = intField(battle, "provinceID", -1);
            String battleKey = stringField(battle, "key", "");
            List<Integer> atkCivs = intList(field(atk, "lCivs"));
            List<Integer> defCivs = intList(field(def, "lCivs"));
            int atkLoss = casualtyTotal(atk);
            int defLoss = casualtyTotal(def);
            List<String> atkDefeated = stringList(field(atk, "lDefeatedArmyDivisionKeys"));
            List<String> defDefeated = stringList(field(def, "lDefeatedArmyDivisionKeys"));
            return new CasualtyEvent(stage, CasualtyEvent.Kind.BATTLE_SUMMARY, provinceId, battleKey,
                    "", -1, atkLoss + defLoss, 0, atkCivs, defCivs, atkLoss, defLoss,
                    atkDefeated, defDefeated, flag, entry.id);
        }
        if ("casualty.army_destroyed".equals(entry.id)) {
            Object province = ctx.self();
            Object[] args = ctx.args() == null ? new Object[0] : ctx.args();
            String armyKey = args.length > 0 && args[0] != null ? String.valueOf(args[0]) : "";
            int provinceId = provinceId(province);
            int civId = -1;
            int regiments = 0;
            CasualtyEvent prev = captured != null && captured.get() instanceof CasualtyEvent
                    ? (CasualtyEvent) captured.get() : null;
            if (stage.isBefore()) {
                Object army = provinceArmy(provinceId, armyKey);
                if (army == null) army = provinceArmy(province, armyKey);
                if (army != null) {
                    civId = intField(army, "civID", -1);
                    regiments = intField(army, "iArmyRegimentSize", 0);
                }
            } else if (prev != null) {
                civId = prev.civId();
                regiments = prev.regiments();
            }
            CasualtyEvent event = new CasualtyEvent(stage, CasualtyEvent.Kind.ARMY_DESTROYED, provinceId,
                    "", armyKey, civId, 0, regiments, null, null, 0, 0, null, null, false, entry.id);
            if (stage.isBefore() && captured != null) captured.set(event);
            return event;
        }
        Object[] args = ctx.args() == null ? new Object[0] : ctx.args();
        int civId = args.length > 0 && args[0] instanceof Number ? ((Number) args[0]).intValue() : -1;
        int casualties = args.length > 1 && args[1] instanceof Number ? ((Number) args[1]).intValue() : 0;
        return new CasualtyEvent(stage, CasualtyEvent.Kind.WAR_TALLY, -1, "", "", civId,
                casualties, 0, null, null, 0, 0, null, null, false, entry.id);
    }

    private static Object buildCountryEliminated(SettlementHookCatalog.Entry entry, MethodHookContext ctx,
                                                 SettlementStage stage, ThreadLocal<Object> captured) {
        Object[] args = ctx.args() == null ? new Object[0] : ctx.args();
        int civId = args.length > 0 && args[0] instanceof Number ? ((Number) args[0]).intValue() : -1;
        CountryEliminatedEvent.Kind kind = "country.elimination_cleanup".equals(entry.id)
                ? CountryEliminatedEvent.Kind.DIPLOMACY_CLEANUP : CountryEliminatedEvent.Kind.REMOVED;
        String name = "", tag = "";
        int provinces = -1, capital = -1;
        if (stage.isBefore()) {
            Object civ = getCiv(civId);
            if (civ != null) {
                name = stringCall(civ, "getCivName", stringField(civ, "sCivName", ""));
                tag = stringCall(civ, "getCivTag", stringField(civ, "realTag", ""));
                provinces = intCall(civ, "getNumOfProvinces", -1);
                capital = intCall(civ, "getCapitalProvinceID", -1);
            }
        } else if (captured != null && captured.get() instanceof CountryEliminatedEvent) {
            CountryEliminatedEvent prev = (CountryEliminatedEvent) captured.get();
            name = prev.civName();
            tag = prev.civTag();
            provinces = prev.provinceCount();
            capital = prev.capitalProvinceId();
        }
        CountryEliminatedEvent event = new CountryEliminatedEvent(stage, kind, civId, name, tag,
                provinces, capital, entry.id);
        if (stage.isBefore() && captured != null) captured.set(event);
        return event;
    }

    private static Object buildSurrender(SettlementHookCatalog.Entry entry, MethodHookContext ctx, SettlementStage stage) {
        Object[] args = ctx.args() == null ? new Object[0] : ctx.args();
        String warKey = args.length > 0 && args[0] != null ? String.valueOf(args[0]) : "";
        int civId = args.length > 1 && args[1] instanceof Number ? ((Number) args[1]).intValue() : -1;
        boolean accepted = stage.isAfter() && ctx.hasReturnValue() && Boolean.TRUE.equals(ctx.returnValue());
        return new SurrenderEvent(stage, warKey, civId, accepted, entry.id);
    }

    private static Object buildVictoryDefeat(SettlementHookCatalog.Entry entry, MethodHookContext ctx, SettlementStage stage) {
        int playerCivId = playerCivId();
        int playerProvinces = -1;
        Object playerCiv = getCiv(playerCivId);
        if (playerCiv != null) playerProvinces = intCall(playerCiv, "getNumOfProvinces", -1);
        int alive = aliveCivCount();
        boolean spectator = staticBoolean(GAME, "SPECTATOR_MODE", false);
        boolean defeat = !spectator && playerCivId >= 0 && playerProvinces == 0;
        boolean victory = !spectator && playerCivId >= 0 && playerProvinces > 0 && alive == 1;
        boolean gameLostScreen = gameLostScreen();
        return new VictoryDefeatEvent(stage, playerCivId, playerProvinces, alive, spectator,
                defeat, victory, gameLostScreen, entry.id);
    }

    private static Object field(Object target, String name) {
        if (target == null) return null;
        try {
            Field f = target.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(target);
        } catch (Throwable t) {
            return null;
        }
    }

    private static int intField(Object target, String name, int fallback) {
        Object v = field(target, name);
        return v instanceof Number ? ((Number) v).intValue() : fallback;
    }

    private static float floatField(Object target, String name, float fallback) {
        Object v = field(target, name);
        return v instanceof Number ? ((Number) v).floatValue() : fallback;
    }

    private static double doubleField(Object target, String name, double fallback) {
        Object v = field(target, name);
        return v instanceof Number ? ((Number) v).doubleValue() : fallback;
    }

    private static String stringField(Object target, String name, String fallback) {
        Object v = field(target, name);
        return v == null ? fallback : String.valueOf(v);
    }

    private static Object call(Object target, String name, Class<?>[] types, Object... args) {
        if (target == null) return null;
        try {
            Class<?> c = target.getClass();
            while (c != null) {
                try {
                    Method m = c.getDeclaredMethod(name, types);
                    m.setAccessible(true);
                    return m.invoke(target, args);
                } catch (NoSuchMethodException e) {
                    c = c.getSuperclass();
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Object callStatic(String cls, String name, Class<?>[] types, Object... args) {
        try {
            Class<?> c = sheep.api.core.GameReflect.cls(cls);
            if (c == null) return null;
            Method m = c.getDeclaredMethod(name, types);
            m.setAccessible(true);
            return m.invoke(null, args);
        } catch (Throwable t) {
            return null;
        }
    }

    private static int intCall(Object target, String name, int fallback) {
        Object v = call(target, name, new Class<?>[0]);
        return v instanceof Number ? ((Number) v).intValue() : fallback;
    }

    private static float floatCall(Object target, String name, float fallback, Class<?>[] types, Object... args) {
        Object v = call(target, name, types, args);
        return v instanceof Number ? ((Number) v).floatValue() : fallback;
    }

    private static String stringCall(Object target, String name, String fallback) {
        Object v = call(target, name, new Class<?>[0]);
        return v == null ? fallback : String.valueOf(v);
    }

    private static boolean staticBoolean(String cls, String field, boolean fallback) {
        try {
            Object v = sheep.api.core.GameReflect.staticField(sheep.api.core.GameReflect.cls(cls), field);
            return v instanceof Boolean ? (Boolean) v : fallback;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static Object getCiv(int civId) {
        if (civId < 0) return null;
        Object v = callStatic(GAME, "getCiv", new Class<?>[]{int.class}, Integer.valueOf(civId));
        if (v != null) return v;
        List<?> civs = sheep.api.core.GameReflect.staticList(sheep.api.core.GameReflect.cls(GAME), "lCivs");
        return civs != null && civId < civs.size() ? civs.get(civId) : null;
    }

    private static Object civObject(int civId, Object self) {
        if (self != null && self.getClass().getName().endsWith("Civilization")) return self;
        if (self != null && intField(self, "iCivID", Integer.MIN_VALUE) != Integer.MIN_VALUE) return self;
        if (civId >= 0) return getCiv(civId);
        return null;
    }

    private static int provinceCivId(int provinceId) {
        if (provinceId < 0) return -1;
        Object prov = callStatic(GAME, "getProvince", new Class<?>[]{int.class}, Integer.valueOf(provinceId));
        return prov == null ? -1 : intCall(prov, "getCivID", -1);
    }

    private static int civId(MethodHookContext ctx) {
        Object self = ctx.self();
        if (self != null) {
            int id = intField(self, "iCivID", Integer.MIN_VALUE);
            if (id != Integer.MIN_VALUE) return id;
            id = intField(self, "civID", Integer.MIN_VALUE);
            if (id != Integer.MIN_VALUE) return id;
            int viaMethod = intCall(self, "getCivID", Integer.MIN_VALUE);
            if (viaMethod != Integer.MIN_VALUE) return viaMethod;
        }
        return -1;
    }

    private static int provinceId(Object self) {
        if (self == null) return -1;
        int id = intField(self, "iProvinceID", Integer.MIN_VALUE);
        if (id != Integer.MIN_VALUE) return id;
        id = intField(self, "provinceID", Integer.MIN_VALUE);
        if (id != Integer.MIN_VALUE) return id;
        return intCall(self, "getProvinceID", -1);
    }

    private static Object constructionAt(Object province, int index) {
        if (province == null || index < 0) return null;
        Object v = call(province, "getBuildingsConstruction", new Class<?>[]{int.class}, Integer.valueOf(index));
        if (v != null) return v;
        Object list = field(province, "buildingsConstruction");
        if (list instanceof List) {
            List<?> l = (List<?>) list;
            if (index < l.size()) return l.get(index);
        }
        return null;
    }

    private static Object provinceArmy(int provinceId, String key) {
        if (provinceId < 0 || key == null || key.isEmpty()) return null;
        Object prov = callStatic(GAME, "getProvince", new Class<?>[]{int.class}, Integer.valueOf(provinceId));
        return provinceArmy(prov, key);
    }

    private static Object provinceArmy(Object province, String key) {
        if (province == null || key == null || key.isEmpty()) return null;
        return call(province, "getArmy", new Class<?>[]{String.class}, key);
    }

    private static int armyCivId(int provinceId, String key) {
        Object army = provinceArmy(provinceId, key);
        return army == null ? -1 : intField(army, "civID", -1);
    }

    private static List<Integer> intList(Object value) {
        if (!(value instanceof List)) return Collections.emptyList();
        List<Integer> out = new ArrayList<Integer>();
        for (Object o : (List<?>) value) {
            if (o instanceof Number) out.add(Integer.valueOf(((Number) o).intValue()));
        }
        return out;
    }

    private static List<String> stringList(Object value) {
        if (!(value instanceof List)) return Collections.emptyList();
        List<String> out = new ArrayList<String>();
        for (Object o : (List<?>) value) {
            if (o != null) out.add(String.valueOf(o));
        }
        return out;
    }

    private static int casualtyTotal(Object line) {
        if (line == null) return 0;
        Object list = field(line, "lCasualties");
        if (list instanceof List) {
            int sum = 0;
            for (Object o : (List<?>) list) {
                if (o instanceof Number) sum += ((Number) o).intValue();
            }
            if (!((List<?>) list).isEmpty() || intField(line, "iCasualties", 0) == 0) return sum;
        }
        return intField(line, "iCasualties", 0);
    }

    private static int playerCivId() {
        Object player = sheep.api.core.GameReflect.staticField(sheep.api.core.GameReflect.cls(GAME), "player");
        return intField(player, "iCivID", -1);
    }

    private static int aliveCivCount() {
        List<?> civs = sheep.api.core.GameReflect.staticList(sheep.api.core.GameReflect.cls(GAME), "lCivs");
        if (civs == null) return 0;
        int count = 0;
        for (Object civ : civs) {
            if (civ != null && intCall(civ, "getNumOfProvinces", 0) > 0) count++;
        }
        return count;
    }

    private static boolean gameLostScreen() {
        try {
            Object mm = sheep.api.core.GameReflect.staticField(sheep.api.core.GameReflect.cls(GAME), "menuManager");
            if (mm == null) return false;
            int view = intCall(mm, "getViewID", Integer.MIN_VALUE);
            int lost = intField(mm, "GAME_LOST", Integer.MIN_VALUE);
            return view != Integer.MIN_VALUE && lost != Integer.MIN_VALUE && view == lost;
        } catch (Throwable t) {
            return false;
        }
    }
}
