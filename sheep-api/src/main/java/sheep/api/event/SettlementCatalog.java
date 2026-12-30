package sheep.api.event;

import sheep.loader.hook.SettlementHookCatalog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Public directory of native settlement hook catalog entries and their typed events. */
public final class SettlementCatalog {
    public static final class Entry {
        private final String id;
        private final String category;
        private final String selector;
        private final String beforeHook;
        private final String afterHook;
        private final Class<?> eventType;
        private final String description;
        private final boolean cancellable;
        private final String eventName;

        Entry(SettlementHookCatalog.Entry source, Class<?> eventType, String eventName) {
            this.id = source.id;
            this.category = source.category.name();
            this.selector = source.selector;
            this.beforeHook = source.beforeHook;
            this.afterHook = source.afterHook;
            this.eventType = eventType;
            this.description = source.description;
            this.cancellable = source.cancellable;
            this.eventName = eventName;
        }

        public String id() { return id; }

        public String category() { return category; }

        public String selector() { return selector; }

        public String beforeHook() { return beforeHook; }

        public String afterHook() { return afterHook; }

        public Class<?> eventType() { return eventType; }

        /** Lower-case script/rule event name (e.g. economySettlement -> "economysettlement"). */
        public String eventName() { return eventName; }

        public String description() { return description; }

        public boolean cancellable() { return cancellable; }

        @Override
        public String toString() {
            return id + " [" + category + "] " + selector + " -> " + eventType.getSimpleName();
        }
    }

    private static final List<Entry> ALL;

    static {
        List<Entry> out = new ArrayList<Entry>();
        for (SettlementHookCatalog.Entry src : SettlementHookCatalog.all()) {
            out.add(new Entry(src, eventType(src.category), eventName(src.category)));
        }
        ALL = Collections.unmodifiableList(out);
    }

    private SettlementCatalog() {
    }

    private static Class<?> eventType(SettlementHookCatalog.Category category) {
        switch (category) {
            case ECONOMY: return EconomySettlementEvent.class;
            case FINANCE: return FinanceSettlementEvent.class;
            case RESEARCH: return ResearchSettlementEvent.class;
            case CONSTRUCTION: return ConstructionSettlementEvent.class;
            case ARMY_ARRIVAL: return ArmyArrivalEvent.class;
            case CASUALTY: return CasualtyEvent.class;
            case COUNTRY_ELIMINATED: return CountryEliminatedEvent.class;
            case SURRENDER: return SurrenderEvent.class;
            case VICTORY_DEFEAT: return VictoryDefeatEvent.class;
            default: return Object.class;
        }
    }

    private static String eventName(SettlementHookCatalog.Category category) {
        switch (category) {
            case ECONOMY: return "economysettlement";
            case FINANCE: return "financesettlement";
            case RESEARCH: return "researchsettlement";
            case CONSTRUCTION: return "constructionsettlement";
            case ARMY_ARRIVAL: return "armyarrival";
            case CASUALTY: return "casualty";
            case COUNTRY_ELIMINATED: return "countryeliminated";
            case SURRENDER: return "surrender";
            case VICTORY_DEFEAT: return "victorydefeat";
            default: return "";
        }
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

    public static List<Entry> byCategory(String category) {
        if (category == null) return Collections.emptyList();
        List<Entry> out = new ArrayList<Entry>();
        for (Entry e : ALL) {
            if (e.category.equalsIgnoreCase(category.trim())) out.add(e);
        }
        return Collections.unmodifiableList(out);
    }
}
