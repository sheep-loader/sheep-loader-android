package sheep.api.game;

import sheep.api.raw.Raw;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Generic handle around any native game object, with reflective field/method access. */
public final class GameObject {
    private final Object raw;

    private GameObject(Object raw) {
        this.raw = raw;
    }

    public static GameObject of(Object raw) {
        return raw == null ? null : new GameObject(raw);
    }

    public Object raw() {
        return raw;
    }

    public Object unwrap() {
        return raw;
    }

    public boolean isValid() {
        return raw != null;
    }

    public boolean valid() {
        return isValid();
    }

    public String typeName() {
        return raw == null ? "" : raw.getClass().getName();
    }

    /** Reads a field (superclasses included). */
    public Object get(String field) {
        requireRaw("read field " + field);
        return Raw.get(raw, field);
    }

    public Object getSafe(String field, Object fallback) {
        try {
            return get(field);
        } catch (Throwable t) {
            return fallback;
        }
    }

    /** Writes a field with type coercion; throws on invalid field/type. */
    public void set(String field, Object value) {
        requireRaw("write field " + field);
        Raw.set(raw, field, value);
    }

    /** Safe/convenience variant: returns false instead of throwing on failure. */
    public boolean trySet(String field, Object value) {
        try {
            set(field, value);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Calls a native method with argument matching/coercion (same as Raw.call). */
    public Object call(String method, Object... args) {
        requireRaw("call method " + method);
        return Raw.call(raw, method, args);
    }

    public Object callSafe(String method, Object fallback, Object... args) {
        try {
            return call(method, args);
        } catch (Throwable t) {
            return fallback;
        }
    }

    public List<String> fieldNames() {
        if (raw == null) return Collections.emptyList();
        List<String> out = new ArrayList<String>();
        Class<?> c = raw.getClass();
        while (c != null && c != Object.class) {
            for (Field f : c.getDeclaredFields()) {
                if (!f.isSynthetic() && !out.contains(f.getName())) {
                    out.add(f.getName());
                }
            }
            c = c.getSuperclass();
        }
        Collections.sort(out);
        return out;
    }

    public List<String> methodNames() {
        if (raw == null) return Collections.emptyList();
        List<String> out = new ArrayList<String>();
        Class<?> c = raw.getClass();
        while (c != null && c != Object.class) {
            for (Method m : c.getDeclaredMethods()) {
                if (m.isBridge() || m.isSynthetic() || Modifier.isStatic(m.getModifiers())) continue;
                if (!out.contains(m.getName())) out.add(m.getName());
            }
            c = c.getSuperclass();
        }
        Collections.sort(out);
        return out;
    }

    private void requireRaw(String action) {
        if (raw == null) {
            throw new IllegalStateException("cannot " + action + ": object is null/invalid");
        }
    }

    @Override
    public String toString() {
        return "GameObject{" + typeName() + "}";
    }
}
