package sheep.api.ufms;

/** Result of a reserved UFMS operation (time, snapshot, provider action). */
public final class UfmsResult {
    private final String action;
    private final boolean ok;
    private final String message;

    private UfmsResult(String action, boolean ok, String message) {
        this.action = action == null ? "" : action;
        this.ok = ok;
        this.message = message == null ? "" : message;
    }

    public static UfmsResult ok(String action) {
        return new UfmsResult(action, true, "");
    }

    public static UfmsResult ok(String action, String message) {
        return new UfmsResult(action, true, message);
    }

    public static UfmsResult failure(String action, String message) {
        return new UfmsResult(action, false, message);
    }

    public static UfmsResult unsupported(String action, String message) {
        return new UfmsResult(action, false, message == null ? "not supported" : message);
    }

    public String action() { return action; }

    public boolean ok() { return ok; }

    public boolean isSuccess() { return ok; }

    public String message() { return message; }

    @Override
    public String toString() {
        return ok ? action + ": ok" + (message.isEmpty() ? "" : " (" + message + ")")
                : action + ": failed" + (message.isEmpty() ? "" : " (" + message + ")");
    }
}
