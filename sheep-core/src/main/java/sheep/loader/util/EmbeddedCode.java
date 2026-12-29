package sheep.loader.util;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * Invokes the entry method of an explicitly declared embedded jar/dex payload.
 * The loader never calls this automatically; a mod invokes it through
 * LoaderContext.runEmbeddedCode(...) when needed.
 */
public final class EmbeddedCode {
    private EmbeddedCode() {
    }

    /**
     * Loads {@code entryClass} from {@code loader} and invokes the public static
     * method {@code methodName}(String[]) or {@code methodName}(). The return
     * value of the method is returned (null for void). Invocation exceptions
     * from the payload are unwrapped and rethrown.
     */
    public static Object invoke(ClassLoader loader, String entryClass, String methodName, String[] args) throws Exception {
        if (loader == null) {
            throw new IllegalArgumentException("class loader is required");
        }
        if (entryClass == null || entryClass.trim().isEmpty()) {
            throw new IllegalArgumentException("embedded code entry class is required");
        }
        String entry = entryClass.trim();
        String method = methodName == null || methodName.trim().isEmpty() ? "main" : methodName.trim();
        Class<?> cls;
        try {
            cls = Class.forName(entry, true, loader);
        } catch (ClassNotFoundException e) {
            throw new ClassNotFoundException("embedded code entry class not found: " + entry, e);
        }
        Method target = findMethod(cls, method, true);
        if (target == null) {
            target = findMethod(cls, method, false);
        }
        if (target == null) {
            throw new NoSuchMethodException("embedded code entry " + entry
                    + " has no public static " + method + "(String[]) or " + method + "()");
        }
        Object[] callArgs = target.getParameterTypes().length == 1
                ? new Object[]{args == null ? new String[0] : args}
                : new Object[0];
        try {
            return target.invoke(null, callArgs);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception) {
                throw (Exception) cause;
            }
            if (cause instanceof Error) {
                throw (Error) cause;
            }
            throw new RuntimeException(cause);
        }
    }

    private static Method findMethod(Class<?> cls, String name, boolean withArgs) {
        try {
            Method m = withArgs ? cls.getMethod(name, String[].class) : cls.getMethod(name);
            int mods = m.getModifiers();
            return Modifier.isPublic(mods) && Modifier.isStatic(mods) ? m : null;
        } catch (NoSuchMethodException e) {
            return null;
        }
    }
}
