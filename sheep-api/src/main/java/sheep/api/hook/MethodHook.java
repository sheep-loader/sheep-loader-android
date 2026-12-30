package sheep.api.hook;

/** Callback for a generic method hook. Override only the phases you need. */
public interface MethodHook {
    default void before(MethodHookContext context) {
    }

    default void after(MethodHookContext context) {
    }
}
