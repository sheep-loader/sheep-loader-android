package sheep.api.event;

/** Fired around GameThread.checkGameOver() with player defeat/victory check state. */
public final class VictoryDefeatEvent {
    public enum Outcome {
        NONE,
        DEFEAT,
        VICTORY
    }

    private final SettlementStage stage;
    private final Outcome outcome;
    private final int playerCivId;
    private final int playerProvinceCount;
    private final int aliveCivCount;
    private final boolean spectatorMode;
    private final boolean defeat;
    private final boolean victory;
    private final boolean gameLostScreen;
    private final String methodId;

    public VictoryDefeatEvent(SettlementStage stage, int playerCivId, int playerProvinceCount,
                              int aliveCivCount, boolean spectatorMode, boolean defeat,
                              boolean victory, boolean gameLostScreen, String methodId) {
        this.stage = stage == null ? SettlementStage.BEFORE : stage;
        this.playerCivId = playerCivId;
        this.playerProvinceCount = playerProvinceCount;
        this.aliveCivCount = aliveCivCount;
        this.spectatorMode = spectatorMode;
        this.defeat = defeat;
        this.victory = victory;
        this.gameLostScreen = gameLostScreen;
        this.outcome = defeat ? Outcome.DEFEAT : (victory ? Outcome.VICTORY : Outcome.NONE);
        this.methodId = methodId == null ? "" : methodId;
    }

    public SettlementStage stage() { return stage; }

    public boolean isBefore() { return stage.isBefore(); }

    public boolean isAfter() { return stage.isAfter(); }

    public Outcome outcome() { return outcome; }

    public int playerCivId() { return playerCivId; }

    public int playerProvinceCount() { return playerProvinceCount; }

    public int aliveCivCount() { return aliveCivCount; }

    public boolean spectatorMode() { return spectatorMode; }

    public boolean defeat() { return defeat; }

    /** Heuristic: player is the only alive civilization and still owns provinces. */
    public boolean victory() { return victory; }

    public boolean gameLostScreen() { return gameLostScreen; }

    public String methodId() { return methodId; }

    @Override
    public String toString() {
        return "VictoryDefeatEvent{" + stage + ", " + outcome + ", playerCiv=" + playerCivId
                + ", provinces=" + playerProvinceCount + ", aliveCivs=" + aliveCivCount
                + ", gameLostScreen=" + gameLostScreen + "}";
    }
}
