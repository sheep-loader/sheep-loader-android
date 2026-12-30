package sheep.api.hook;

/** Mutable invocation context passed to before/after method hooks. */
public final class MethodHookContext {
    public enum Phase { BEFORE, AFTER }

    private final Phase phase;
    private final MethodInfo info;
    private final Object self;
    private final Object[] args;
    private Object returnValue;
    private final boolean hasReturnValue;
    private boolean returnOverridden;
    private boolean skipOriginal;

    MethodHookContext(Phase phase, MethodInfo info, Object self, Object[] args,
                      Object returnValue, boolean hasReturnValue) {
        this.phase = phase;
        this.info = info;
        this.self = self;
        this.args = args == null ? new Object[0] : args;
        this.returnValue = returnValue;
        this.hasReturnValue = hasReturnValue;
        this.skipOriginal = false;
        this.returnOverridden = false;
    }

    public Phase phase() {
        return phase;
    }

    public boolean isBefore() {
        return phase == Phase.BEFORE;
    }

    public boolean isAfter() {
        return phase == Phase.AFTER;
    }

    public MethodInfo method() {
        return info;
    }

    public String methodId() {
        return info.id;
    }

    public String methodKey() {
        return info.key();
    }

    /** Receiver for instance methods, or null for static methods. */
    public Object self() {
        return self;
    }

    /** Mutable argument array (already boxed). Changes are applied before the original executes. */
    public Object[] args() {
        return args;
    }

    public Object arg(int index) {
        return args[index];
    }

    public void setArg(int index, Object value) {
        if (index < 0 || index >= info.parameterCount()) {
            throw new IndexOutOfBoundsException("parameter index " + index);
        }
        args[index] = info.coerceParameter(index, value);
    }

    /** Current return value (original result in AFTER, null in BEFORE). */
    public Object returnValue() {
        return returnValue;
    }

    public boolean hasReturnValue() {
        return hasReturnValue;
    }

    /** Replaces the return value; in BEFORE this is used together with skipOriginal(). */
    public void setReturnValue(Object value) {
        if (!hasReturnValue) {
            throw new IllegalArgumentException("void method has no return value");
        }
        returnValue = info.coerceReturn(value);
        returnOverridden = true;
    }

    /** Marks the original method body to be skipped. Only valid in BEFORE phase. */
    public void skipOriginal() {
        if (phase != Phase.BEFORE) {
            throw new IllegalStateException("skipOriginal is only valid in BEFORE hooks");
        }
        skipOriginal = true;
    }

    /** Convenience: skip the original method and return the given value (non-void only). */
    public void skipWith(Object value) {
        setReturnValue(value);
        skipOriginal();
    }

    public boolean isSkipOriginal() {
        return skipOriginal;
    }

    public boolean isReturnOverridden() {
        return returnOverridden;
    }
}
