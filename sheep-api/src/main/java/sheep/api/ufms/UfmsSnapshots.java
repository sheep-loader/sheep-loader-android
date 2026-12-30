package sheep.api.ufms;

import sheep.api.game.Army;
import sheep.api.game.Calendar;
import sheep.api.game.Civilization;
import sheep.api.game.GameState;
import sheep.api.game.Province;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reserved world snapshot capture/restore API. Capture currently records
 * lightweight world metadata only; full serialization/restore requires a UFMS
 * provider (no-op restore reports unsupported).
 */
public final class UfmsSnapshots {
    public static final class Snapshot {
        private final String label;
        private final long createdAtMillis;
        private final int turn;
        private final int year;
        private final int month;
        private final int day;
        private final int scenarioId;
        private final int playerCivId;
        private final int civCount;
        private final int provinceCount;
        private final int armyCount;
        private final Map<String, Object> metadata;

        Snapshot(String label, long createdAtMillis, int turn, int year, int month, int day,
                 int scenarioId, int playerCivId, int civCount, int provinceCount, int armyCount,
                 Map<String, Object> metadata) {
            this.label = label == null ? "" : label;
            this.createdAtMillis = createdAtMillis;
            this.turn = turn;
            this.year = year;
            this.month = month;
            this.day = day;
            this.scenarioId = scenarioId;
            this.playerCivId = playerCivId;
            this.civCount = civCount;
            this.provinceCount = provinceCount;
            this.armyCount = armyCount;
            this.metadata = metadata == null ? Collections.<String, Object>emptyMap()
                    : Collections.unmodifiableMap(new LinkedHashMap<String, Object>(metadata));
        }

        public String label() { return label; }

        public long createdAtMillis() { return createdAtMillis; }

        public int turn() { return turn; }

        public int year() { return year; }

        public int month() { return month; }

        public int day() { return day; }

        public int scenarioId() { return scenarioId; }

        public int playerCivId() { return playerCivId; }

        public int civCount() { return civCount; }

        public int provinceCount() { return provinceCount; }

        public int armyCount() { return armyCount; }

        public Map<String, Object> metadata() { return metadata; }

        @Override
        public String toString() {
            return "Snapshot{" + (label.isEmpty() ? "" : "label=" + label + ", ")
                    + "turn=" + turn + ", date=" + year + "-" + month + "-" + day
                    + ", civs=" + civCount + ", provinces=" + provinceCount + ", armies=" + armyCount + "}";
        }
    }

    private final Ufms ufms;
    private volatile Snapshot last;

    UfmsSnapshots(Ufms ufms) {
        this.ufms = ufms;
    }

    public Snapshot capture() {
        return capture("", null);
    }

    public Snapshot capture(String label) {
        return capture(label, null);
    }

    /** Captures lightweight metadata; this is not a full world-state snapshot yet. */
    public Snapshot capture(String label, Map<String, Object> metadata) {
        Calendar cal = Calendar.INSTANCE;
        GameState state = GameState.INSTANCE;
        Snapshot s = new Snapshot(label, System.currentTimeMillis(), cal.turn(), cal.year(),
                cal.month(), cal.day(), state.scenarioId(), state.playerCivId(),
                safeSize(Civilization.all()), safeSize(Province.all()), safeSize(Army.all()), metadata);
        last = s;
        return s;
    }

    private static int safeSize(java.util.List<?> list) {
        return list == null ? 0 : list.size();
    }

    public Snapshot last() {
        return last;
    }

    public boolean canRestore() {
        UfmsProvider p = ufms.provider();
        if (p == null) return false;
        try {
            return p.supportsSnapshotRestore();
        } catch (Throwable t) {
            return false;
        }
    }

    /** Restores a snapshot through the installed provider; unsupported by default. */
    public UfmsResult restore(Snapshot snapshot) {
        if (snapshot == null) return UfmsResult.failure("snapshot.restore", "snapshot is required");
        UfmsProvider p = ufms.provider();
        if (p == null || !canRestore()) {
            return UfmsResult.unsupported("snapshot.restore",
                    "world snapshot restore is reserved for a future UFMS provider");
        }
        try {
            UfmsResult r = p.restoreSnapshot(snapshot);
            return r == null ? UfmsResult.failure("snapshot.restore", "provider returned no result") : r;
        } catch (Throwable t) {
            return UfmsResult.failure("snapshot.restore", String.valueOf(t.getMessage()));
        }
    }
}
