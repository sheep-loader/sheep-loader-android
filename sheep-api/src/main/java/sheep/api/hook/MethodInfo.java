package sheep.api.hook;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Immutable metadata for one hookable game method. */
public final class MethodInfo {
    public final String id;
    /** Internal owner name using '/', e.g. aoc/kingdoms/lukasz/jakowski/Game_Calendar. */
    public final String owner;
    public final String name;
    public final String descriptor;
    public final boolean staticMethod;
    public final boolean abstractMethod;
    public final boolean nativeMethod;
    public final boolean constructor;
    public final boolean hookable;
    public final List<String> parameterDescriptors;
    public final String returnDescriptor;
    private final Set<HookOperation> capabilities;

    public MethodInfo(String id, String owner, String name, String descriptor,
                      boolean staticMethod, boolean abstractMethod, boolean nativeMethod,
                      boolean constructor, boolean hookable, Set<HookOperation> capabilities) {
        if (owner == null || owner.trim().isEmpty()) throw new IllegalArgumentException("method owner is required");
        if (name == null || name.trim().isEmpty()) throw new IllegalArgumentException("method name is required");
        if (descriptor == null || !descriptor.startsWith("(") || descriptor.indexOf(')') < 0) {
            throw new IllegalArgumentException("invalid method descriptor: " + descriptor);
        }
        this.id = id == null || id.trim().isEmpty() ? null : id.trim();
        this.owner = normalizeOwner(owner);
        this.name = name.trim();
        this.descriptor = descriptor;
        this.staticMethod = staticMethod;
        this.abstractMethod = abstractMethod;
        this.nativeMethod = nativeMethod;
        this.constructor = constructor;
        List<String> params = new ArrayList<String>();
        String ret;
        try {
            int i = 1;
            while (descriptor.charAt(i) != ')') {
                int start = i;
                i = skipType(descriptor, i);
                params.add(descriptor.substring(start, i));
            }
            ret = descriptor.substring(i + 1);
            if (ret.isEmpty()) throw new IllegalArgumentException("missing return type");
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("invalid method descriptor: " + descriptor);
        }
        this.parameterDescriptors = Collections.unmodifiableList(params);
        this.returnDescriptor = ret;
        this.hookable = hookable && !abstractMethod && !nativeMethod && !constructor;
        EnumSet<HookOperation> caps = EnumSet.noneOf(HookOperation.class);
        if (this.hookable) {
            if (capabilities == null || capabilities.isEmpty()) {
                caps = EnumSet.allOf(HookOperation.class);
                if (!staticMethod) {
                    caps.add(HookOperation.SELF_REFERENCE);
                } else {
                    caps.remove(HookOperation.SELF_REFERENCE);
                }
                if ("V".equals(returnDescriptor)) {
                    caps.remove(HookOperation.MODIFY_RETURN);
                }
            } else {
                caps.addAll(capabilities);
            }
        }
        this.capabilities = Collections.unmodifiableSet(caps);
    }

    public static MethodInfo fromSignature(String selector) {
        if (selector == null) throw new IllegalArgumentException("method selector is required");
        String s = selector.trim();
        int hash = s.indexOf('#');
        if (hash <= 0) throw new IllegalArgumentException("method selector must be owner#name(descriptor): " + selector);
        String owner = s.substring(0, hash);
        String rest = s.substring(hash + 1);
        int paren = rest.indexOf('(');
        if (paren <= 0) throw new IllegalArgumentException("invalid method selector: " + selector);
        String name = rest.substring(0, paren);
        String descriptor = rest.substring(paren);
        boolean ctor = "<init>".equals(name);
        return new MethodInfo(null, owner, name, descriptor, false, false, false, ctor, !ctor, null);
    }

    public static String normalizeOwner(String owner) {
        String o = owner.trim().replace('\\', '/');
        if (o.indexOf('/') < 0) {
            o = o.replace('.', '/');
        }
        return o;
    }

    public String ownerDotted() {
        return owner.replace('/', '.');
    }

    /** Canonical descriptor-complete method key used by bytecode wrappers and dispatch. */
    public String key() {
        return owner + "#" + name + descriptor;
    }

    /** Human/JSON friendly signature with a dotted owner. */
    public String signature() {
        return ownerDotted() + "#" + name + descriptor;
    }

    public int parameterCount() {
        return parameterDescriptors.size();
    }

    public String parameterDescriptor(int index) {
        return parameterDescriptors.get(index);
    }

    public boolean returnsVoid() {
        return "V".equals(returnDescriptor);
    }

    public Set<HookOperation> capabilities() {
        return capabilities;
    }

    public boolean supports(HookOperation operation) {
        return operation != null && capabilities.contains(operation);
    }

    public boolean isHookable() {
        return hookable;
    }

    public Object coerceParameter(int index, Object value) {
        if (index < 0 || index >= parameterDescriptors.size()) {
            throw new IndexOutOfBoundsException("parameter index " + index);
        }
        return coerce(parameterDescriptors.get(index), value, "parameter " + index);
    }

    public Object coerceReturn(Object value) {
        if (returnsVoid()) {
            throw new IllegalArgumentException("void method has no return value");
        }
        return coerce(returnDescriptor, value, "return value");
    }

    private static Object coerce(String descriptor, Object value, String what) {
        char c = descriptor.charAt(0);
        switch (c) {
            case 'Z':
                if (value == null) return Boolean.FALSE;
                if (value instanceof Boolean) return value;
                if (value instanceof Number) return Boolean.valueOf(((Number) value).intValue() != 0);
                if (value instanceof String) return Boolean.valueOf(Boolean.parseBoolean((String) value));
                throw new IllegalArgumentException(what + " must be boolean: " + value);
            case 'B':
            case 'S':
            case 'I':
                if (value == null) return Integer.valueOf(0);
                if (value instanceof Number) return Integer.valueOf(((Number) value).intValue());
                if (value instanceof Character) return Integer.valueOf(((Character) value).charValue());
                throw new IllegalArgumentException(what + " must be an integer: " + value);
            case 'C':
                if (value == null) return Character.valueOf('\0');
                if (value instanceof Character) return value;
                if (value instanceof Number) return Character.valueOf((char) ((Number) value).intValue());
                throw new IllegalArgumentException(what + " must be a char: " + value);
            case 'J':
                if (value == null) return Long.valueOf(0L);
                if (value instanceof Number) return Long.valueOf(((Number) value).longValue());
                throw new IllegalArgumentException(what + " must be a long: " + value);
            case 'F':
                if (value == null) return Float.valueOf(0f);
                if (value instanceof Number) return Float.valueOf(((Number) value).floatValue());
                throw new IllegalArgumentException(what + " must be a float: " + value);
            case 'D':
                if (value == null) return Double.valueOf(0d);
                if (value instanceof Number) return Double.valueOf(((Number) value).doubleValue());
                throw new IllegalArgumentException(what + " must be a double: " + value);
            case 'L':
                if (value == null) return null;
                String className = descriptor.substring(1, descriptor.length() - 1).replace('/', '.');
                try {
                    Class<?> expected = Class.forName(className, false, MethodInfo.class.getClassLoader());
                    if (!expected.isInstance(value)) {
                        throw new IllegalArgumentException(what + " must be " + className + ": " + value.getClass().getName());
                    }
                } catch (ClassNotFoundException ignored) {
                    // Game classes are not visible to isolated tests; runtime wrappers still enforce the JVM cast.
                }
                return value;
            case '[':
                if (value == null) return null;
                if (!value.getClass().isArray()) {
                    throw new IllegalArgumentException(what + " must be an array for " + descriptor);
                }
                return value;
            default:
                throw new IllegalArgumentException("unsupported descriptor type " + descriptor);
        }
    }

    private static int skipType(String d, int i) {
        char c = d.charAt(i);
        switch (c) {
            case 'Z': case 'B': case 'C': case 'S': case 'I': case 'J': case 'F': case 'D':
                return i + 1;
            case 'L': {
                int semi = d.indexOf(';', i);
                if (semi < 0) throw new IllegalArgumentException("unterminated object type");
                return semi + 1;
            }
            case '[': {
                int j = i;
                while (j < d.length() && d.charAt(j) == '[') j++;
                if (j >= d.length()) throw new IllegalArgumentException("bad array type");
                return skipType(d, j);
            }
            default:
                throw new IllegalArgumentException("bad descriptor type: " + c);
        }
    }

    public String toString() {
        return (id == null ? "" : id + "=") + signature();
    }
}
