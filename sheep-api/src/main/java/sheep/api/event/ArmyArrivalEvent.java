package sheep.api.event;

/** Fired around Game.updateActiveArmy_MoveUnits when an army arrives in the next province. */
public final class ArmyArrivalEvent {
    private final SettlementStage stage;
    private final String armyKey;
    private final int fromProvinceId;
    private final int toProvinceId;
    private final int civId;
    private final String methodId;

    public ArmyArrivalEvent(SettlementStage stage, String armyKey, int fromProvinceId,
                            int toProvinceId, int civId, String methodId) {
        this.stage = stage == null ? SettlementStage.BEFORE : stage;
        this.armyKey = armyKey == null ? "" : armyKey;
        this.fromProvinceId = fromProvinceId;
        this.toProvinceId = toProvinceId;
        this.civId = civId;
        this.methodId = methodId == null ? "" : methodId;
    }

    public SettlementStage stage() { return stage; }

    public boolean isBefore() { return stage.isBefore(); }

    public boolean isAfter() { return stage.isAfter(); }

    public String armyKey() { return armyKey; }

    public int fromProvinceId() { return fromProvinceId; }

    public int toProvinceId() { return toProvinceId; }

    public int civId() { return civId; }

    public String methodId() { return methodId; }

    @Override
    public String toString() {
        return "ArmyArrivalEvent{" + stage + ", army=" + armyKey + ", " + fromProvinceId + "->"
                + toProvinceId + ", civ=" + civId + "}";
    }
}
