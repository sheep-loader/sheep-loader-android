package sheep.api.event;

/** Typed economy settlement events from the native settlement catalog. */
public final class EconomySettlementEvent {
    public enum Kind {
        INCOME,
        PROVINCE_INCOME_EXPENSES,
        TOTAL_INCOME,
        GOLD_UPDATE
    }

    private final SettlementStage stage;
    private final Kind kind;
    private final int civId;
    private final String methodId;
    private final float gold;
    private final float totalIncome;
    private final float totalExpenses;
    private final double manpower;

    public EconomySettlementEvent(SettlementStage stage, Kind kind, int civId, String methodId,
                                  float gold, float totalIncome, float totalExpenses, double manpower) {
        this.stage = stage == null ? SettlementStage.BEFORE : stage;
        this.kind = kind == null ? Kind.TOTAL_INCOME : kind;
        this.civId = civId;
        this.methodId = methodId == null ? "" : methodId;
        this.gold = gold;
        this.totalIncome = totalIncome;
        this.totalExpenses = totalExpenses;
        this.manpower = manpower;
    }

    public SettlementStage stage() { return stage; }

    public boolean isBefore() { return stage.isBefore(); }

    public boolean isAfter() { return stage.isAfter(); }

    public Kind kind() { return kind; }

    /** Civilization id, or -1 for global GameThread passes. */
    public int civId() { return civId; }

    public String methodId() { return methodId; }

    public float gold() { return gold; }

    public float totalIncome() { return totalIncome; }

    public float totalExpenses() { return totalExpenses; }

    public double manpower() { return manpower; }

    @Override
    public String toString() {
        return "EconomySettlementEvent{" + stage + ", " + kind + ", civ=" + civId
                + ", gold=" + gold + ", income=" + totalIncome + ", expenses=" + totalExpenses + "}";
    }
}
