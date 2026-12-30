package sheep.api.hook;

/** Handle returned when registering a method hook; closing removes it. */
public final class HookRegistration implements AutoCloseable {
    private final String methodKey;
    final MethodHook hook;
    private final int priority;
    final long sequence;
    private volatile boolean active = true;

    HookRegistration(String methodKey, MethodHook hook, int priority, long sequence) {
        this.methodKey = methodKey;
        this.hook = hook;
        this.priority = priority;
        this.sequence = sequence;
    }

    public String methodKey() {
        return methodKey;
    }

    public int priority() {
        return priority;
    }

    public boolean isActive() {
        return active;
    }

    void markInactive() {
        active = false;
    }

    @Override
    public void close() {
        if (!active) {
            return;
        }
        active = false;
        MethodHooks.remove(this);
    }
}
