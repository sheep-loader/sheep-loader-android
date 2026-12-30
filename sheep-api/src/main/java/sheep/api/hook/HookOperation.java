package sheep.api.hook;

/** Operations supported by a hookable method on the current platform. */
public enum HookOperation {
    BEFORE,
    AFTER,
    MODIFY_ARGS,
    MODIFY_RETURN,
    SKIP_ORIGINAL,
    SELF_REFERENCE,
    ERROR_CALLBACK
}
