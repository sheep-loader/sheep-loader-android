package sheep.api.hook;

import sheep.loader.api.SheepLogger;
import sheep.loader.hook.MethodHookBridge;
import sheep.loader.json.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * Generic method hook registry shared by desktop and Android backends.
 *
 * Selectors accept either a canonical signature ({@code owner#name(descriptor)})
 * or a stable interface id previously registered with {@link #registerMethod}.
 * Higher priority hooks run first; equal priorities keep registration order.
 * Listener exceptions are isolated and never escape into game code.
 */
public final class MethodHooks {
    public static final MethodHooks INSTANCE = new MethodHooks();

    private static final Map<String, MethodInfo> BY_KEY = new LinkedHashMap<String, MethodInfo>();
    private static final Map<String, String> BY_ID = new LinkedHashMap<String, String>();
    private static final Map<String, List<HookRegistration>> REGISTRATIONS =
            new LinkedHashMap<String, List<HookRegistration>>();
    private static final AtomicLong SEQUENCE = new AtomicLong();
    private static volatile SheepLogger logger;
    private static volatile int runtimeErrors;
    private static volatile String lastError = "";
    private static volatile boolean bootstrapped;

    static {
        MethodHookBridge.setDispatcher(new BridgeDispatcher());
    }

    private MethodHooks() {
    }

    /** Installs the bridge dispatcher and optional logger (call once during API init). */
    public static void bootstrap(SheepLogger log) {
        if (log != null) {
            logger = log;
        }
        MethodHookBridge.setDispatcher(new BridgeDispatcher());
        bootstrapped = true;
    }

    public static boolean isBootstrapped() {
        return bootstrapped;
    }

    /** Registers method metadata so hooks can be attached by stable id or queried. */
    public static void registerMethod(MethodInfo info) {
        if (info == null) {
            throw new IllegalArgumentException("method info is required");
        }
        synchronized (MethodHooks.class) {
            BY_KEY.put(info.key(), info);
            if (info.id != null) {
                BY_ID.put(info.id, info.key());
            }
        }
    }

    public static void registerMethods(Iterable<MethodInfo> methods) {
        if (methods == null) return;
        for (MethodInfo m : methods) registerMethod(m);
    }

    /** Registers a stable id alias for an actual method selector. */
    public static void registerAlias(String stableId, String actualSelector) {
        if (stableId == null || stableId.trim().isEmpty()) {
            throw new IllegalArgumentException("stable id is required");
        }
        MethodInfo info = methodInfo(actualSelector);
        if (info == null) {
            throw new IllegalArgumentException("unknown method selector: " + actualSelector);
        }
        registerMethod(info);
        synchronized (MethodHooks.class) {
            BY_ID.put(stableId.trim(), info.key());
        }
    }

    /**
     * Loads methods from an index JSON (schema 1, PC or Android index format).
     * Entries may include an "id" field for stable interface ids; classes[].methods
     * and top-level methods[] are both supported. Returns the number of methods registered.
     */
    public static int loadIndexJson(String json) {
        if (json == null || json.trim().isEmpty()) return 0;
        Map<String, Object> root = Json.parseObject(json);
        if (root == null) return 0;
        int count = 0;
        List<Object> classes = Json.asArray(root.get("classes"));
        if (classes != null) {
            for (Object c : classes) {
                Map<String, Object> co = Json.asObject(c);
                if (co == null) continue;
                String classOwner = Json.asString(co.get("name"), null);
                List<Object> methods = Json.asArray(co.get("methods"));
                if (methods != null) {
                    for (Object m : methods) count += registerFromIndex(Json.asObject(m), classOwner);
                }
            }
        }
        List<Object> flat = Json.asArray(root.get("methods"));
        if (flat != null) {
            for (Object m : flat) count += registerFromIndex(Json.asObject(m), null);
        }
        return count;
    }

    public static int loadIndexFile(Path file) throws IOException {
        if (file == null || !Files.isRegularFile(file)) return 0;
        String json = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        return loadIndexJson(json);
    }

    private static int registerFromIndex(Map<String, Object> m, String ownerFromClass) {
        if (m == null) return 0;
        String owner = Json.asString(m.get("owner"), ownerFromClass);
        String name = Json.asString(m.get("name"), Json.asString(m.get("method"), null));
        String desc = Json.asString(m.get("desc"), Json.asString(m.get("descriptor"), null));
        if (owner == null || name == null || desc == null) return 0;
        boolean isStatic = Json.asBoolean(m.get("static"), Json.asBoolean(m.get("staticMethod"), false));
        boolean isAbstract = Json.asBoolean(m.get("abstract"), Json.asBoolean(m.get("abstractMethod"), false));
        boolean isNative = Json.asBoolean(m.get("native"), Json.asBoolean(m.get("nativeMethod"), false));
        boolean isCtor = Json.asBoolean(m.get("constructor"), "<init>".equals(name) || "<clinit>".equals(name));
        boolean hookable = Json.asBoolean(m.get("hookable"), !(isAbstract || isNative || isCtor));
        Set<HookOperation> caps = null;
        List<Object> capList = Json.asArray(m.get("capabilities"));
        if (capList != null) {
            EnumSet<HookOperation> set = EnumSet.noneOf(HookOperation.class);
            for (Object c : capList) {
                if (c instanceof String) {
                    try {
                        set.add(HookOperation.valueOf(((String) c).trim().toUpperCase(java.util.Locale.ROOT)));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
            caps = set;
        }
        try {
            MethodInfo info = new MethodInfo(Json.asString(m.get("id"), null), owner, name, desc,
                    isStatic, isAbstract, isNative, isCtor, hookable, caps);
            registerMethod(info);
            return 1;
        } catch (IllegalArgumentException e) {
            return 0;
        }
    }

    /** Resolves a selector to metadata; returns null when a stable id is unknown. */
    public static MethodInfo methodInfo(String selector) {
        if (selector == null || selector.trim().isEmpty()) {
            return null;
        }
        String s = selector.trim();
        if (s.indexOf('#') >= 0) {
            String key = canonicalKey(s);
            synchronized (MethodHooks.class) {
                MethodInfo existing = BY_KEY.get(key);
                if (existing != null) return existing;
                try {
                    return MethodInfo.fromSignature(s);
                } catch (IllegalArgumentException e) {
                    return null;
                }
            }
        }
        synchronized (MethodHooks.class) {
            String key = BY_ID.get(s);
            return key == null ? null : BY_KEY.get(key);
        }
    }

    public static boolean isHookable(String selector) {
        MethodInfo info = methodInfo(selector);
        return info != null && info.isHookable();
    }

    public static Set<HookOperation> capabilities(String selector) {
        MethodInfo info = methodInfo(selector);
        return info == null ? Collections.<HookOperation>emptySet() : info.capabilities();
    }

    public static boolean supports(String selector, HookOperation operation) {
        MethodInfo info = methodInfo(selector);
        return info != null && info.supports(operation);
    }

    public static List<MethodInfo> methods() {
        synchronized (MethodHooks.class) {
            return Collections.unmodifiableList(new ArrayList<MethodInfo>(BY_KEY.values()));
        }
    }

    public HookRegistration on(String selector, MethodHook hook) {
        return on(selector, 0, hook);
    }

    public HookRegistration on(String selector, int priority, MethodHook hook) {
        if (hook == null) throw new IllegalArgumentException("hook is required");
        MethodInfo info = methodInfo(selector);
        if (info == null) {
            throw new IllegalArgumentException("unknown method id: " + selector
                    + " (use a full owner#name(descriptor) signature or register method metadata first)");
        }
        if (!info.isHookable()) {
            throw new IllegalArgumentException("method is not hookable: " + selector);
        }
        registerMethod(info);
        HookRegistration reg = new HookRegistration(info.key(), hook, priority, SEQUENCE.incrementAndGet());
        synchronized (MethodHooks.class) {
            List<HookRegistration> list = REGISTRATIONS.get(info.key());
            if (list == null) {
                list = new ArrayList<HookRegistration>();
                REGISTRATIONS.put(info.key(), list);
            }
            int pos = 0;
            while (pos < list.size()) {
                HookRegistration cur = list.get(pos);
                if (cur.priority() > priority || (cur.priority() == priority && cur.sequence < reg.sequence)) {
                    pos++;
                } else {
                    break;
                }
            }
            list.add(pos, reg);
        }
        return reg;
    }

    /** Registers only when the selector is known and hookable; returns null otherwise. */
    public HookRegistration onIfAvailable(String selector, MethodHook hook) {
        return onIfAvailable(selector, 0, hook);
    }

    public HookRegistration onIfAvailable(String selector, int priority, MethodHook hook) {
        if (hook == null) throw new IllegalArgumentException("hook is required");
        if (!isHookable(selector)) return null;
        return on(selector, priority, hook);
    }

    public HookRegistration before(String selector, Consumer<MethodHookContext> listener) {
        return on(selector, consumerHook(listener, true));
    }

    public HookRegistration before(String selector, int priority, Consumer<MethodHookContext> listener) {
        return on(selector, priority, consumerHook(listener, true));
    }

    public HookRegistration after(String selector, Consumer<MethodHookContext> listener) {
        return on(selector, consumerHook(listener, false));
    }

    public HookRegistration after(String selector, int priority, Consumer<MethodHookContext> listener) {
        return on(selector, priority, consumerHook(listener, false));
    }

    private static MethodHook consumerHook(final Consumer<MethodHookContext> listener, final boolean before) {
        if (listener == null) throw new IllegalArgumentException("listener is required");
        return new MethodHook() {
            @Override
            public void before(MethodHookContext context) {
                if (before) listener.accept(context);
            }

            @Override
            public void after(MethodHookContext context) {
                if (!before) listener.accept(context);
            }
        };
    }

    static void remove(HookRegistration reg) {
        if (reg == null) return;
        synchronized (MethodHooks.class) {
            List<HookRegistration> list = REGISTRATIONS.get(reg.methodKey());
            if (list != null) {
                list.remove(reg);
                if (list.isEmpty()) {
                    REGISTRATIONS.remove(reg.methodKey());
                }
            }
        }
    }

    public static boolean isHookedKey(String key) {
        synchronized (MethodHooks.class) {
            List<HookRegistration> list = REGISTRATIONS.get(key);
            return list != null && !list.isEmpty();
        }
    }

    public static int errorCount() {
        return runtimeErrors;
    }

    public static String lastError() {
        return lastError;
    }

    public static String diagnostics() {
        int hooks;
        int methods;
        synchronized (MethodHooks.class) {
            methods = REGISTRATIONS.size();
            hooks = 0;
            for (List<HookRegistration> list : REGISTRATIONS.values()) {
                hooks += list.size();
            }
        }
        return "methods=" + methods + ", hooks=" + hooks + ", runtimeErrors=" + runtimeErrors
                + (lastError.isEmpty() ? "" : ", lastError=" + lastError);
    }

    /** Test/reload cleanup: removes hooks and registered metadata but keeps the bridge installed. */
    public static void clearForTests() {
        synchronized (MethodHooks.class) {
            for (List<HookRegistration> list : REGISTRATIONS.values()) {
                for (HookRegistration reg : list) reg.markInactive();
            }
            REGISTRATIONS.clear();
            BY_KEY.clear();
            BY_ID.clear();
            runtimeErrors = 0;
            lastError = "";
        }
        MethodHookBridge.setDispatcher(new BridgeDispatcher());
    }

    private static void recordError(Throwable t) {
        runtimeErrors++;
        lastError = t == null ? "" : (t.getClass().getSimpleName() + ": " + (t.getMessage() == null ? "" : t.getMessage()));
        SheepLogger log = logger;
        if (log != null) {
            try {
                log.error("Method hook failed: " + lastError, t);
            } catch (Throwable ignored) {
            }
        }
    }

    private static final class BridgeDispatcher implements MethodHookBridge.Dispatcher {
        @Override
        public boolean isHooked(String methodKey) {
            return isHookedKey(methodKey);
        }

        @Override
        public MethodHookBridge.Decision before(String methodKey, Object self, Object[] args) {
            MethodInfo info;
            List<HookRegistration> snapshot;
            synchronized (MethodHooks.class) {
                info = BY_KEY.get(methodKey);
                List<HookRegistration> list = REGISTRATIONS.get(methodKey);
                if (list == null || list.isEmpty()) return null;
                snapshot = new ArrayList<HookRegistration>(list);
            }
            if (info == null) info = fallbackInfo(methodKey);
            MethodHookContext ctx = new MethodHookContext(MethodHookContext.Phase.BEFORE, info, self, args, null,
                    !info.returnsVoid());
            for (HookRegistration reg : snapshot) {
                if (!reg.isActive()) continue;
                try {
                    reg.hook.before(ctx);
                } catch (Throwable t) {
                    recordError(t);
                }
            }
            if (ctx.isSkipOriginal()) {
                return new MethodHookBridge.Decision(true, ctx.isReturnOverridden(), ctx.returnValue());
            }
            return new MethodHookBridge.Decision(false, false, null);
        }

        @Override
        public Object after(String methodKey, Object self, Object[] args, Object returnValue, boolean hasReturnValue) {
            MethodInfo info;
            List<HookRegistration> snapshot;
            synchronized (MethodHooks.class) {
                info = BY_KEY.get(methodKey);
                List<HookRegistration> list = REGISTRATIONS.get(methodKey);
                if (list == null || list.isEmpty()) return returnValue;
                snapshot = new ArrayList<HookRegistration>(list);
            }
            if (info == null) info = fallbackInfo(methodKey);
            MethodHookContext ctx = new MethodHookContext(MethodHookContext.Phase.AFTER, info, self, args,
                    returnValue, hasReturnValue);
            for (HookRegistration reg : snapshot) {
                if (!reg.isActive()) continue;
                try {
                    reg.hook.after(ctx);
                } catch (Throwable t) {
                    recordError(t);
                }
            }
            return hasReturnValue ? ctx.returnValue() : returnValue;
        }

        private static MethodInfo fallbackInfo(String key) {
            try {
                return MethodInfo.fromSignature(key);
            } catch (RuntimeException e) {
                return new MethodInfo(null, "unknown/Owner", "unknown", "()V",
                        false, false, false, false, false, Collections.<HookOperation>emptySet());
            }
        }
    }

    private static String canonicalKey(String signature) {
        try {
            return MethodInfo.fromSignature(signature).key();
        } catch (RuntimeException e) {
            int hash = signature.indexOf('#');
            if (hash <= 0) return signature;
            String owner = MethodInfo.normalizeOwner(signature.substring(0, hash));
            return owner + signature.substring(hash);
        }
    }
}
