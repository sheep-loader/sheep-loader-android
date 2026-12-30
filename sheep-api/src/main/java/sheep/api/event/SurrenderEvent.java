package sheep.api.event;

/** Fired around DiplomacyManager.surrenderWar(warKey, civId). Cancel BEFORE to prevent surrender. */
public final class SurrenderEvent implements Cancellable {
    private final SettlementStage stage;
    private final String warKey;
    private final int civId;
    private final boolean accepted;
    private final String methodId;
    private volatile boolean cancelled;

    public SurrenderEvent(SettlementStage stage, String warKey, int civId, boolean accepted, String methodId) {
        this.stage = stage == null ? SettlementStage.BEFORE : stage;
        this.warKey = warKey == null ? "" : warKey;
        this.civId = civId;
        this.accepted = accepted;
        this.methodId = methodId == null ? "" : methodId;
    }

    public SettlementStage stage() { return stage; }

    public boolean isBefore() { return stage.isBefore(); }

    public boolean isAfter() { return stage.isAfter(); }

    public String warKey() { return warKey; }

    public int civId() { return civId; }

    /** Result of surrenderWar (always false in BEFORE; actual result in AFTER). */
    public boolean accepted() { return accepted; }

    public String methodId() { return methodId; }

    @Override public boolean isCancelled() { return cancelled; }

    @Override public void cancel() { this.cancelled = true; }

    @Override
    public String toString() {
        return "SurrenderEvent{" + stage + ", war=" + warKey + ", civ=" + civId
                + ", accepted=" + accepted + ", cancelled=" + cancelled + "}";
    }
}
