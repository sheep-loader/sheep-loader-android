package sheep.api.event;

/** Before/after phase for native settlement catalog events. */
public enum SettlementStage {
    BEFORE,
    AFTER;

    public boolean isBefore() {
        return this == BEFORE;
    }

    public boolean isAfter() {
        return this == AFTER;
    }
}
