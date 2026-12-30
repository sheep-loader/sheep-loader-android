package sheep.api.event;

/** Fired when a civilization is removed (and during its diplomacy cleanup). */
public final class CountryEliminatedEvent {
    public enum Kind {
        REMOVED,
        DIPLOMACY_CLEANUP
    }

    private final SettlementStage stage;
    private final Kind kind;
    private final int civId;
    private final String civName;
    private final String civTag;
    private final int provinceCount;
    private final int capitalProvinceId;
    private final String methodId;

    public CountryEliminatedEvent(SettlementStage stage, Kind kind, int civId, String civName,
                                  String civTag, int provinceCount, int capitalProvinceId,
                                  String methodId) {
        this.stage = stage == null ? SettlementStage.BEFORE : stage;
        this.kind = kind == null ? Kind.REMOVED : kind;
        this.civId = civId;
        this.civName = civName == null ? "" : civName;
        this.civTag = civTag == null ? "" : civTag;
        this.provinceCount = provinceCount;
        this.capitalProvinceId = capitalProvinceId;
        this.methodId = methodId == null ? "" : methodId;
    }

    public SettlementStage stage() { return stage; }

    public boolean isBefore() { return stage.isBefore(); }

    public boolean isAfter() { return stage.isAfter(); }

    public Kind kind() { return kind; }

    public int civId() { return civId; }

    public String civName() { return civName; }

    public String civTag() { return civTag; }

    public int provinceCount() { return provinceCount; }

    public int capitalProvinceId() { return capitalProvinceId; }

    public String methodId() { return methodId; }

    @Override
    public String toString() {
        return "CountryEliminatedEvent{" + stage + ", " + kind + ", civ=" + civId
                + ", name=" + civName + ", provinces=" + provinceCount + "}";
    }
}
