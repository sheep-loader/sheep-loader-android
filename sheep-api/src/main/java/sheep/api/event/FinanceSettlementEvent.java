package sheep.api.event;

/** Typed finance settlement events (maintenance, loans, legacy, manpower, diplomacy points). */
public final class FinanceSettlementEvent {
    public enum Kind {
        GOLD_UPDATE,
        ARMY_MAINTENANCE,
        LOANS,
        LEGACY,
        MANPOWER,
        DIPLOMACY
    }

    private final SettlementStage stage;
    private final Kind kind;
    private final int civId;
    private final String methodId;
    private final float gold;
    private final float totalIncome;
    private final float totalExpenses;
    private final double manpower;

    public FinanceSettlementEvent(SettlementStage stage, Kind kind, int civId, String methodId,
                                  float gold, float totalIncome, float totalExpenses, double manpower) {
        this.stage = stage == null ? SettlementStage.BEFORE : stage;
        this.kind = kind == null ? Kind.GOLD_UPDATE : kind;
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
        return "FinanceSettlementEvent{" + stage + ", " + kind + ", civ=" + civId
                + ", gold=" + gold + ", expenses=" + totalExpenses + ", manpower=" + manpower + "}";
    }
}
