package sheep.api.event;

/** Typed research settlement events from monthly research/progress updates. */
public final class ResearchSettlementEvent {
    public enum Kind {
        RESEARCH_UPDATE,
        MONTHLY_RESEARCH,
        RESEARCH_PROGRESS
    }

    private final SettlementStage stage;
    private final Kind kind;
    private final int civId;
    private final String methodId;
    private final int techId;
    private final float progress;
    private final float researchPerMonth;
    private final int researchLevel;
    private final float delta;

    public ResearchSettlementEvent(SettlementStage stage, Kind kind, int civId, String methodId,
                                   int techId, float progress, float researchPerMonth,
                                   int researchLevel, float delta) {
        this.stage = stage == null ? SettlementStage.BEFORE : stage;
        this.kind = kind == null ? Kind.MONTHLY_RESEARCH : kind;
        this.civId = civId;
        this.methodId = methodId == null ? "" : methodId;
        this.techId = techId;
        this.progress = progress;
        this.researchPerMonth = researchPerMonth;
        this.researchLevel = researchLevel;
        this.delta = delta;
    }

    public SettlementStage stage() { return stage; }

    public boolean isBefore() { return stage.isBefore(); }

    public boolean isAfter() { return stage.isAfter(); }

    public Kind kind() { return kind; }

    /** Civilization id, or -1 for global GameThread passes. */
    public int civId() { return civId; }

    public String methodId() { return methodId; }

    public int techId() { return techId; }

    public float progress() { return progress; }

    public float researchPerMonth() { return researchPerMonth; }

    public int researchLevel() { return researchLevel; }

    /** Research progress delta argument for addResearchProgress(float), or 0. */
    public float delta() { return delta; }

    @Override
    public String toString() {
        return "ResearchSettlementEvent{" + stage + ", " + kind + ", civ=" + civId + ", tech=" + techId
                + ", progress=" + progress + ", perMonth=" + researchPerMonth + "}";
    }
}
