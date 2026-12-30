package sheep.api.event;

/** Lifecycle event for per-mod save sidecar data. */
public final class SaveDataEvent {
    public enum Stage {
        BEFORE_SAVE,
        SAVE_SUCCESS,
        SAVE_FAILURE,
        LOAD_COMPLETE
    }

    private final Stage stage;
    private final String modId;
    private final String slotKey;
    private final Throwable error;

    public SaveDataEvent(Stage stage, String modId, String slotKey, Throwable error) {
        this.stage = stage == null ? Stage.BEFORE_SAVE : stage;
        this.modId = modId == null ? "" : modId;
        this.slotKey = slotKey == null ? "" : slotKey;
        this.error = error;
    }

    public Stage stage() {
        return stage;
    }

    public String modId() {
        return modId;
    }

    public String slotKey() {
        return slotKey;
    }

    public Throwable error() {
        return error;
    }

    public String errorMessage() {
        if (error == null) return "";
        String message = error.getMessage();
        return message == null ? error.getClass().getSimpleName() : (error.getClass().getSimpleName() + ": " + message);
    }

    public boolean isBeforeSave() {
        return stage == Stage.BEFORE_SAVE;
    }

    public boolean isSaveSuccess() {
        return stage == Stage.SAVE_SUCCESS;
    }

    public boolean isSaveFailure() {
        return stage == Stage.SAVE_FAILURE;
    }

    public boolean isLoadComplete() {
        return stage == Stage.LOAD_COMPLETE;
    }

    @Override
    public String toString() {
        return "SaveDataEvent{" + stage + ", modId=" + modId + ", slot=" + slotKey
                + (error == null ? "" : ", error=" + errorMessage()) + "}";
    }
}
