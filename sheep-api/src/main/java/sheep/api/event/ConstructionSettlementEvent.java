package sheep.api.event;

/** Typed construction settlement events for province buildings and wonders. */
public final class ConstructionSettlementEvent {
    public enum Kind {
        BUILDINGS_TICK,
        WONDERS_TICK,
        BUILDING_PROGRESS,
        WONDER_PROGRESS
    }

    private final SettlementStage stage;
    private final Kind kind;
    private final int civId;
    private final int provinceId;
    private final int building;
    private final int buildingId;
    private final int constructionTimeLeft;
    private final int constructionTime;
    private final String methodId;

    public ConstructionSettlementEvent(SettlementStage stage, Kind kind, int civId, int provinceId,
                                       int building, int buildingId, int constructionTimeLeft,
                                       int constructionTime, String methodId) {
        this.stage = stage == null ? SettlementStage.BEFORE : stage;
        this.kind = kind == null ? Kind.BUILDINGS_TICK : kind;
        this.civId = civId;
        this.provinceId = provinceId;
        this.building = building;
        this.buildingId = buildingId;
        this.constructionTimeLeft = constructionTimeLeft;
        this.constructionTime = constructionTime;
        this.methodId = methodId == null ? "" : methodId;
    }

    public SettlementStage stage() { return stage; }

    public boolean isBefore() { return stage.isBefore(); }

    public boolean isAfter() { return stage.isAfter(); }

    public Kind kind() { return kind; }

    /** Civilization id, or -1 for global passes / unknown. */
    public int civId() { return civId; }

    /** Province id, or -1 for global GameThread_Turns passes. */
    public int provinceId() { return provinceId; }

    public int building() { return building; }

    public int buildingId() { return buildingId; }

    public int constructionTimeLeft() { return constructionTimeLeft; }

    public int constructionTime() { return constructionTime; }

    public String methodId() { return methodId; }

    @Override
    public String toString() {
        return "ConstructionSettlementEvent{" + stage + ", " + kind + ", civ=" + civId
                + ", province=" + provinceId + ", building=" + building + "/" + buildingId
                + ", left=" + constructionTimeLeft + "/" + constructionTime + "}";
    }
}
