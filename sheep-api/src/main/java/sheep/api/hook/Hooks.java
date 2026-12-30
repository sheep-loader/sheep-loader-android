package sheep.api.hook;

import sheep.loader.api.GameHooks;

/**
 * Subscription API for loader core hooks (same bus used internally by the
 * typed events). Mods can listen to known hook names or use {@link #onAny}
 * to observe every hook with its raw argument array.
 */
public final class Hooks {
    public static final Hooks INSTANCE = new Hooks();

    public interface HookListener {
        void onHook(String hook, Object[] args);
    }

    /** Listener for a before/cancellable hook; return true to cancel the game action. */
    public interface CancellableHookListener {
        boolean onHookCancellable(String hook, Object[] args);
    }

    public interface Subscription extends AutoCloseable {
        @Override
        void close();
    }

    private Hooks() {
    }

    /** Subscribes to one named hook. Names are available as constants below. */
    public Subscription on(String hook, final HookListener listener) {
        if (listener == null) throw new NullPointerException("listener");
        final GameHooks.Subscription sub = GameHooks.on(hook, new GameHooks.Listener() {
            @Override
            public void onHook(String h, Object[] args) {
                listener.onHook(h, args == null ? new Object[0] : args.clone());
            }
        });
        return new Subscription() {
            @Override
            public void close() {
                sub.close();
            }
        };
    }

    /** Subscribes to a before/cancellable hook; return true from the listener to veto the action. */
    public Subscription onCancellable(String hook, final CancellableHookListener listener) {
        if (listener == null) throw new NullPointerException("listener");
        final GameHooks.Subscription sub = GameHooks.onCancellable(hook, new GameHooks.CancellableListener() {
            @Override
            public boolean onHookCancellable(String h, Object[] args) {
                return listener.onHookCancellable(h, args == null ? new Object[0] : args.clone());
            }
        });
        return new Subscription() {
            @Override
            public void close() {
                sub.close();
            }
        };
    }

    /** Subscribes to every hook. */
    public Subscription onAny(final HookListener listener) {
        if (listener == null) throw new NullPointerException("listener");
        final GameHooks.Subscription sub = GameHooks.onAny(new GameHooks.Listener() {
            @Override
            public void onHook(String h, Object[] args) {
                listener.onHook(h, args == null ? new Object[0] : args.clone());
            }
        });
        return new Subscription() {
            @Override
            public void close() {
                sub.close();
            }
        };
    }

    // Hook names mirrored from sheep.loader.api.GameHooks.
    public static final String TURN_BEFORE = GameHooks.TURN_BEFORE;
    public static final String TURN_AFTER = GameHooks.TURN_AFTER;
    public static final String DATE_CHANGED = GameHooks.DATE_CHANGED;
    public static final String MONTH_CHANGED = GameHooks.MONTH_CHANGED;
    public static final String YEAR_CHANGED = GameHooks.YEAR_CHANGED;
    public static final String SAVE_BEFORE = GameHooks.SAVE_BEFORE;
    public static final String SAVE_AFTER = GameHooks.SAVE_AFTER;
    public static final String SAVE_FAILED = GameHooks.SAVE_FAILED;
    public static final String LOAD_BEFORE = GameHooks.LOAD_BEFORE;
    public static final String LOAD_AFTER = GameHooks.LOAD_AFTER;
    public static final String MENU_VIEW_CHANGED = GameHooks.MENU_VIEW_CHANGED;
    public static final String MENU_ELEMENT_CLICK = GameHooks.MENU_ELEMENT_CLICK;
    public static final String MENU_ELEMENT_RIGHT_CLICK = GameHooks.MENU_ELEMENT_RIGHT_CLICK;
    public static final String MENU_ELEMENT_HOVER = GameHooks.MENU_ELEMENT_HOVER;
    public static final String WAR_DECLARED = GameHooks.WAR_DECLARED;
    public static final String WAR_DECLARE_BEFORE = GameHooks.WAR_DECLARE_BEFORE;
    public static final String PEACE_MADE = GameHooks.PEACE_MADE;
    public static final String DIPLOMACY_ACTION = GameHooks.DIPLOMACY_ACTION;
    public static final String BUILDING_QUEUED = GameHooks.BUILDING_QUEUED;
    public static final String BUILDING_QUEUE_BEFORE = GameHooks.BUILDING_QUEUE_BEFORE;
    public static final String BUILDING_COMPLETED = GameHooks.BUILDING_COMPLETED;
    public static final String BUILDING_CANCELED = GameHooks.BUILDING_CANCELED;
    public static final String BUILDING_DESTROYED = GameHooks.BUILDING_DESTROYED;
    public static final String RECRUIT_QUEUED = GameHooks.RECRUIT_QUEUED;
    public static final String RECRUIT_BEFORE = GameHooks.RECRUIT_BEFORE;
    public static final String ARMY_MOVE_ORDERED = GameHooks.ARMY_MOVE_ORDERED;
    public static final String ARMY_MOVE_BEFORE = GameHooks.ARMY_MOVE_BEFORE;
    public static final String SCENARIO_LOADED = GameHooks.SCENARIO_LOADED;
    public static final String NEW_GAME_STARTED = GameHooks.NEW_GAME_STARTED;
    public static final String SAVE_LOADED = GameHooks.SAVE_LOADED;
    public static final String LOAN_TAKEN = GameHooks.LOAN_TAKEN;
    public static final String LOAN_REPAID = GameHooks.LOAN_REPAID;
    public static final String TECHNOLOGY_RESEARCHED = GameHooks.TECHNOLOGY_RESEARCHED;
    public static final String RESEARCH_CHANGED = GameHooks.RESEARCH_CHANGED;
    public static final String PROVINCE_OWNER_BEFORE = GameHooks.PROVINCE_OWNER_BEFORE;
    public static final String PROVINCE_CONTROLLER_CHANGED = GameHooks.PROVINCE_CONTROLLER_CHANGED;
    public static final String BATTLE_STARTED = GameHooks.BATTLE_STARTED;
    public static final String BATTLE_ENDED = GameHooks.BATTLE_ENDED;
    public static final String SIEGE_STATUS = GameHooks.SIEGE_STATUS;
    public static final String SIEGE_PROGRESS = GameHooks.SIEGE_PROGRESS;
    public static final String LAW_ADOPTED = GameHooks.LAW_ADOPTED;
    public static final String EVENT_DECISION = GameHooks.EVENT_DECISION;
    public static final String AI_UPDATE = GameHooks.AI_UPDATE;
    public static final String AI_DECISION = GameHooks.AI_DECISION;
    public static final String BATTLE_CREATED = GameHooks.BATTLE_CREATED;
    public static final String BATTLE_UPDATE = GameHooks.BATTLE_UPDATE;
    public static final String PEACE_TREATY_ENFORCE_BEFORE = GameHooks.PEACE_TREATY_ENFORCE_BEFORE;
    public static final String EVENT_TRIGGER = GameHooks.EVENT_TRIGGER;
    public static final String EVENT_OUTCOME_BEFORE = GameHooks.EVENT_OUTCOME_BEFORE;
    public static final String SETTLEMENT_ECONOMY_BEFORE = GameHooks.SETTLEMENT_ECONOMY_BEFORE;
    public static final String SETTLEMENT_ECONOMY_AFTER = GameHooks.SETTLEMENT_ECONOMY_AFTER;
    public static final String SETTLEMENT_FINANCE_BEFORE = GameHooks.SETTLEMENT_FINANCE_BEFORE;
    public static final String SETTLEMENT_FINANCE_AFTER = GameHooks.SETTLEMENT_FINANCE_AFTER;
    public static final String SETTLEMENT_RESEARCH_BEFORE = GameHooks.SETTLEMENT_RESEARCH_BEFORE;
    public static final String SETTLEMENT_RESEARCH_AFTER = GameHooks.SETTLEMENT_RESEARCH_AFTER;
    public static final String SETTLEMENT_CONSTRUCTION_BEFORE = GameHooks.SETTLEMENT_CONSTRUCTION_BEFORE;
    public static final String SETTLEMENT_CONSTRUCTION_AFTER = GameHooks.SETTLEMENT_CONSTRUCTION_AFTER;
    public static final String SETTLEMENT_ARMY_ARRIVAL_BEFORE = GameHooks.SETTLEMENT_ARMY_ARRIVAL_BEFORE;
    public static final String SETTLEMENT_ARMY_ARRIVAL_AFTER = GameHooks.SETTLEMENT_ARMY_ARRIVAL_AFTER;
    public static final String SETTLEMENT_CASUALTIES_BEFORE = GameHooks.SETTLEMENT_CASUALTIES_BEFORE;
    public static final String SETTLEMENT_CASUALTIES_AFTER = GameHooks.SETTLEMENT_CASUALTIES_AFTER;
    public static final String SETTLEMENT_COUNTRY_ELIMINATED_BEFORE = GameHooks.SETTLEMENT_COUNTRY_ELIMINATED_BEFORE;
    public static final String SETTLEMENT_COUNTRY_ELIMINATED_AFTER = GameHooks.SETTLEMENT_COUNTRY_ELIMINATED_AFTER;
    public static final String SETTLEMENT_SURRENDER_BEFORE = GameHooks.SETTLEMENT_SURRENDER_BEFORE;
    public static final String SETTLEMENT_SURRENDER_AFTER = GameHooks.SETTLEMENT_SURRENDER_AFTER;
    public static final String SETTLEMENT_VICTORY_DEFEAT_BEFORE = GameHooks.SETTLEMENT_VICTORY_DEFEAT_BEFORE;
    public static final String SETTLEMENT_VICTORY_DEFEAT_AFTER = GameHooks.SETTLEMENT_VICTORY_DEFEAT_AFTER;
}
