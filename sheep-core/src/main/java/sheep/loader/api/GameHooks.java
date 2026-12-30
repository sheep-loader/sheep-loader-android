package sheep.loader.api;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Loader-level hook bus. Core ASM hooks fire named events here with plain
 * {@code Object[]} arguments; {@code sheep-api} and other mods can subscribe
 * without depending on a specific game version's classes.
 */
public final class GameHooks {
    public static final String TURN_BEFORE = "turn.before";
    public static final String TURN_AFTER = "turn.after";
    public static final String DATE_CHANGED = "date.changed";
    public static final String MONTH_CHANGED = "month.changed";
    public static final String YEAR_CHANGED = "year.changed";
    public static final String SAVE_BEFORE = "save.before";
    public static final String SAVE_AFTER = "save.after";
    public static final String SAVE_FAILED = "save.failed";
    public static final String LOAD_BEFORE = "load.before";
    public static final String LOAD_AFTER = "load.after";
    public static final String MENU_VIEW_CHANGED = "menu.view.changed";
    public static final String MENU_ELEMENT_CLICK = "menu.element.click";
    public static final String WAR_DECLARED = "war.declared";
    public static final String PEACE_MADE = "peace.made";
    public static final String DIPLOMACY_ACTION = "diplomacy.action";
    public static final String BUILDING_QUEUED = "building.queued";
    public static final String BUILDING_COMPLETED = "building.completed";
    public static final String RECRUIT_QUEUED = "recruit.queued";
    public static final String ARMY_MOVE_ORDERED = "army.move.ordered";
    public static final String SCENARIO_LOADED = "scenario.loaded";
    public static final String NEW_GAME_STARTED = "newgame.started";
    public static final String SAVE_LOADED = "save.loaded";
    // 0.8.5: before/cancellable hooks and additional gameplay notifications
    public static final String WAR_DECLARE_BEFORE = "war.declare.before";
    public static final String BUILDING_QUEUE_BEFORE = "building.queue.before";
    public static final String BUILDING_CANCELED = "building.canceled";
    public static final String BUILDING_DESTROYED = "building.destroyed";
    public static final String RECRUIT_BEFORE = "recruit.before";
    public static final String ARMY_MOVE_BEFORE = "army.move.before";
    public static final String LOAN_TAKEN = "loan.taken";
    public static final String LOAN_REPAID = "loan.repaid";
    public static final String TECHNOLOGY_RESEARCHED = "technology.researched";
    public static final String RESEARCH_CHANGED = "research.changed";
    public static final String PROVINCE_OWNER_BEFORE = "province.owner.before";
    public static final String PROVINCE_CONTROLLER_CHANGED = "province.controller.changed";
    public static final String MENU_ELEMENT_RIGHT_CLICK = "menu.element.right_click";
    public static final String MENU_ELEMENT_HOVER = "menu.element.hover";
    public static final String BATTLE_STARTED = "battle.started";
    public static final String BATTLE_ENDED = "battle.ended";
    public static final String SIEGE_STATUS = "siege.status";
    public static final String SIEGE_PROGRESS = "siege.progress";
    public static final String LAW_ADOPTED = "law.adopted";
    public static final String EVENT_DECISION = "event.decision";
    // 0.8.5: AI decisions, battle internals, peace treaty, event trigger/outcome
    public static final String AI_UPDATE = "ai.update";
    public static final String AI_DECISION = "ai.decision";
    public static final String BATTLE_CREATED = "battle.created";
    public static final String BATTLE_UPDATE = "battle.update";
    public static final String PEACE_TREATY_ENFORCE_BEFORE = "peace.treaty.enforce.before";
    public static final String EVENT_TRIGGER = "event.trigger";
    public static final String EVENT_OUTCOME_BEFORE = "event.outcome.before";
    // Native settlement catalog hooks (0.9.6+ additive): arg[0] is the typed event object.
    public static final String SETTLEMENT_ECONOMY_BEFORE = "settlement.economy.before";
    public static final String SETTLEMENT_ECONOMY_AFTER = "settlement.economy.after";
    public static final String SETTLEMENT_FINANCE_BEFORE = "settlement.finance.before";
    public static final String SETTLEMENT_FINANCE_AFTER = "settlement.finance.after";
    public static final String SETTLEMENT_RESEARCH_BEFORE = "settlement.research.before";
    public static final String SETTLEMENT_RESEARCH_AFTER = "settlement.research.after";
    public static final String SETTLEMENT_CONSTRUCTION_BEFORE = "settlement.construction.before";
    public static final String SETTLEMENT_CONSTRUCTION_AFTER = "settlement.construction.after";
    public static final String SETTLEMENT_ARMY_ARRIVAL_BEFORE = "settlement.army.arrival.before";
    public static final String SETTLEMENT_ARMY_ARRIVAL_AFTER = "settlement.army.arrival.after";
    public static final String SETTLEMENT_CASUALTIES_BEFORE = "settlement.casualties.before";
    public static final String SETTLEMENT_CASUALTIES_AFTER = "settlement.casualties.after";
    public static final String SETTLEMENT_COUNTRY_ELIMINATED_BEFORE = "settlement.country.eliminated.before";
    public static final String SETTLEMENT_COUNTRY_ELIMINATED_AFTER = "settlement.country.eliminated.after";
    public static final String SETTLEMENT_SURRENDER_BEFORE = "settlement.surrender.before";
    public static final String SETTLEMENT_SURRENDER_AFTER = "settlement.surrender.after";
    public static final String SETTLEMENT_VICTORY_DEFEAT_BEFORE = "settlement.victory_defeat.before";
    public static final String SETTLEMENT_VICTORY_DEFEAT_AFTER = "settlement.victory_defeat.after";

    private static final Map<String, CopyOnWriteArrayList<Listener>> LISTENERS =
            new ConcurrentHashMap<String, CopyOnWriteArrayList<Listener>>();
    private static final CopyOnWriteArrayList<Listener> ANY_LISTENERS = new CopyOnWriteArrayList<Listener>();
    private static final Map<String, CopyOnWriteArrayList<CancellableListener>> CANCELLABLE_LISTENERS =
            new ConcurrentHashMap<String, CopyOnWriteArrayList<CancellableListener>>();

    /** Optional diagnostics sink wired by the active loader runtime (desktop or Android runtime). */
    public interface Diagnostics {
        void debug(String message);
        void error(String message, Throwable t);
    }

    private static volatile Diagnostics diagnostics;

    public static void setDiagnostics(Diagnostics sink) {
        diagnostics = sink;
    }

    private GameHooks() {
    }

    /** Hook listener. Runs on whichever game thread fired the hook; use Scheduler for main-thread work. */
    public interface Listener {
        void onHook(String hook, Object[] args);
    }

    public interface Subscription extends AutoCloseable {
        @Override
        void close();
    }

    /**
     * Listener for a before/cancellable hook. Return {@code true} to cancel the
     * game action being intercepted. All listeners are consulted even after one
     * cancels, so every observer sees the event.
     */
    public interface CancellableListener {
        boolean onHookCancellable(String hook, Object[] args);
    }

    /** Subscribes to a cancellable hook. */
    public static Subscription onCancellable(String hook, CancellableListener listener) {
        if (hook == null || hook.isEmpty()) {
            throw new IllegalArgumentException("hook must not be empty");
        }
        if (listener == null) {
            throw new NullPointerException("listener");
        }
        CopyOnWriteArrayList<CancellableListener> list = CANCELLABLE_LISTENERS.get(hook);
        if (list == null) {
            CopyOnWriteArrayList<CancellableListener> created = new CopyOnWriteArrayList<CancellableListener>();
            CopyOnWriteArrayList<CancellableListener> existing = CANCELLABLE_LISTENERS.putIfAbsent(hook, created);
            list = existing != null ? existing : created;
        }
        final CopyOnWriteArrayList<CancellableListener> owner = list;
        final CancellableListener entry = listener;
        owner.add(entry);
        return new Subscription() {
            @Override
            public void close() {
                owner.remove(entry);
            }
        };
    }

    /**
     * Fires a cancellable hook. Regular listeners are notified first, then
     * cancellable listeners; returns true when at least one listener cancelled.
     */
    public static boolean fireCancellable(String hook, Object... args) {
        if (hook == null || hook.isEmpty()) {
            return false;
        }
        Object[] safeArgs = args == null ? new Object[0] : args;
        fire(hook, safeArgs);
        CopyOnWriteArrayList<CancellableListener> cancellables = CANCELLABLE_LISTENERS.get(hook);
        if (cancellables == null || cancellables.isEmpty()) {
            return false;
        }
        Diagnostics sink = diagnostics;
        boolean cancelled = false;
        for (CancellableListener listener : cancellables) {
            try {
                if (listener.onHookCancellable(hook, safeArgs)) {
                    cancelled = true;
                }
            } catch (Throwable t) {
                if (sink != null) {
                    sink.error("Cancellable hook listener failed for " + hook + ": " + t, t);
                } else {
                    System.err.println("[sheep] Cancellable hook listener failed for " + hook + ": " + t);
                }
            }
        }
        return cancelled;
    }

    public static Subscription on(String hook, Listener listener) {
        if (hook == null || hook.isEmpty()) {
            throw new IllegalArgumentException("hook must not be empty");
        }
        if (listener == null) {
            throw new NullPointerException("listener");
        }
        CopyOnWriteArrayList<Listener> list = LISTENERS.get(hook);
        if (list == null) {
            CopyOnWriteArrayList<Listener> created = new CopyOnWriteArrayList<Listener>();
            CopyOnWriteArrayList<Listener> existing = LISTENERS.putIfAbsent(hook, created);
            list = existing != null ? existing : created;
        }
        final CopyOnWriteArrayList<Listener> owner = list;
        final Listener entry = listener;
        owner.add(entry);
        return new Subscription() {
            @Override
            public void close() {
                owner.remove(entry);
            }
        };
    }

    /** Subscribes to every hook fired through this bus. */
    public static Subscription onAny(Listener listener) {
        if (listener == null) {
            throw new NullPointerException("listener");
        }
        final Listener entry = listener;
        ANY_LISTENERS.add(entry);
        return new Subscription() {
            @Override
            public void close() {
                ANY_LISTENERS.remove(entry);
            }
        };
    }

    /** Fires a hook. Listener exceptions are isolated and logged. */
    public static void fire(String hook, Object... args) {
        if (hook == null || hook.isEmpty()) {
            return;
        }
        Object[] safeArgs = args == null ? new Object[0] : args;
        Diagnostics sink = diagnostics;
        if (sink != null) {
            sink.debug("GameHook " + hook + " " + summarize(safeArgs));
        }
        CopyOnWriteArrayList<Listener> list = LISTENERS.get(hook);
        if (list != null && !list.isEmpty()) {
            for (Listener listener : list) {
                notifyListener(listener, hook, safeArgs, sink);
            }
        }
        if (!ANY_LISTENERS.isEmpty()) {
            for (Listener listener : ANY_LISTENERS) {
                notifyListener(listener, hook, safeArgs, sink);
            }
        }
    }

    private static void notifyListener(Listener listener, String hook, Object[] safeArgs, Diagnostics sink) {
        try {
            listener.onHook(hook, safeArgs);
        } catch (Throwable t) {
            if (sink != null) {
                sink.error("Game hook listener failed for " + hook + ": " + t, t);
            } else {
                System.err.println("[sheep] Game hook listener failed for " + hook + ": " + t);
            }
        }
    }

    private static String summarize(Object[] args) {
        if (args == null || args.length == 0) {
            return "[]";
        }
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < args.length; i++) {
            if (i > 0) {
                sb.append(", ");
            }
            Object a = args[i];
            if (a == null) {
                sb.append("null");
            } else if (a instanceof Number || a instanceof Boolean || a instanceof String) {
                sb.append(a);
            } else {
                sb.append(a.getClass().getSimpleName());
            }
        }
        return sb.append(']').toString();
    }

    public static int listenerCount(String hook) {
        List<Listener> list = hook == null ? null : LISTENERS.get(hook);
        return list == null ? 0 : list.size();
    }

    public static int cancellableListenerCount(String hook) {
        CopyOnWriteArrayList<CancellableListener> list = hook == null ? null : CANCELLABLE_LISTENERS.get(hook);
        return list == null ? 0 : list.size();
    }

    public static void clear() {
        LISTENERS.clear();
        ANY_LISTENERS.clear();
        CANCELLABLE_LISTENERS.clear();
    }
}
