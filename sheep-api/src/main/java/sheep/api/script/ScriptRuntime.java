package sheep.api.script;

import sheep.api.SheepApi;
import sheep.loader.api.LoaderContext;
import sheep.loader.api.ModInfo;
import sheep.loader.api.SheepLogger;
import sheep.loader.json.Json;

import javax.script.ScriptEngine;
import javax.script.ScriptEngineFactory;
import javax.script.ScriptEngineManager;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Loads JavaScript script mods through the JSR-223 engine bundled with the
 * game's Java 8 runtime (Nashorn). Script mods are regular data mods whose
 * mod.json declares e.g. {@code "scripts": ["scripts/main.js"]}; paths are
 * relative to the mod root and script files usually live under the mod's
 * {@code scripts/} directory (excluded from overlay files).
 */
public final class ScriptRuntime {
    private static final List<String> LOADED = Collections.synchronizedList(new ArrayList<String>());
    private static final List<ScriptFacade> ACTIVE = new ArrayList<ScriptFacade>();
    private static int disabledRuntimeErrors = 0;
    private static String lastDisabledRuntimeError = "";
    private static volatile int loadFailureCount;
    private static volatile String lastLoadError = "";

    private ScriptRuntime() {
    }

    public static List<String> loadedScripts() {
        synchronized (LOADED) {
            return Collections.unmodifiableList(new ArrayList<String>(LOADED));
        }
    }

    public static int loadFailureCount() {
        return loadFailureCount;
    }

    public static String lastLoadError() {
        return lastLoadError;
    }

    private static void recordLoadFailure(String id, String reason, Throwable t) {
        loadFailureCount++;
        String message = id + ": " + reason;
        if (t != null && t.getMessage() != null && !t.getMessage().isEmpty()) {
            message += " (" + t.getMessage() + ")";
        }
        lastLoadError = message;
    }

    /** Compact diagnostics for SelfTest / logs. */
    public static String diagnosticsSummary() {
        List<ScriptFacade> copy;
        synchronized (ACTIVE) {
            copy = new ArrayList<ScriptFacade>(ACTIVE);
        }
        int activeErrors = disabledRuntimeErrors;
        String activeLastError = lastDisabledRuntimeError;
        for (ScriptFacade f : copy) {
            int n = f.errorCount();
            if (n > 0) {
                activeErrors += n;
                String e = f.lastError();
                if (e != null && !e.isEmpty()) {
                    activeLastError = e;
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append("loaded=").append(loadedScripts().size())
                .append(", active=").append(copy.size())
                .append(", loadFailures=").append(loadFailureCount)
                .append(", runtimeErrors=").append(activeErrors);
        if (!lastLoadError.isEmpty()) {
            sb.append(", lastLoadError=").append(lastLoadError);
        }
        if (!activeLastError.isEmpty()) {
            sb.append(", lastRuntimeError=").append(activeLastError);
        }
        return sb.toString();
    }

    public static void loadAll(LoaderContext context) {
        if (context == null) return;
        SheepLogger log = context.logger();
        disposeAll();
        List<Object[]> jobs = new ArrayList<Object[]>();
        for (ModInfo mod : context.loadedMods()) {
            if ("sheep.api".equals(mod.id())) continue;
            List<String> scripts = manifestScripts(mod);
            for (String script : scripts) {
                jobs.add(new Object[]{mod, script, Boolean.valueOf(manifestSandbox(mod))});
            }
        }
        if (jobs.isEmpty()) {
            return; // lazy: do not start a JS engine when no script mods exist
        }
        ScriptEngineManager manager = new ScriptEngineManager(ScriptRuntime.class.getClassLoader());
        boolean anyEngine = createEngine(manager) != null || createSandboxEngine() != null;
        if (!anyEngine) {
            log.warn("Script mods skipped: no JavaScript (Nashorn) engine in this JRE");
            return;
        }
        for (Object[] job : jobs) {
            ModInfo mod = (ModInfo) job[0];
            String script = (String) job[1];
            boolean sandbox = Boolean.TRUE.equals(job[2]);
            loadScript(manager, context, mod, script, sandbox);
        }
        log.info("Script runtime: " + diagnosticsSummary());
    }

    public static void reloadAll(LoaderContext context) {
        loadAll(context);
    }

    static void onFacadeDisabled(ScriptFacade facade) {
        if (facade == null) {
            return;
        }
        disabledRuntimeErrors += facade.errorCount();
        String last = facade.lastError();
        if (last != null && !last.isEmpty()) {
            lastDisabledRuntimeError = last;
        }
        synchronized (ACTIVE) {
            ACTIVE.remove(facade);
        }
        synchronized (LOADED) {
            LOADED.remove(facade.fullId());
        }
    }

    public static synchronized void disposeAll() {
        List<ScriptFacade> copy = new ArrayList<ScriptFacade>(ACTIVE);
        ACTIVE.clear();
        LOADED.clear();
        for (ScriptFacade f : copy) {
            try { f.dispose(); } catch (Throwable ignored) {}
        }
        loadFailureCount = 0;
        lastLoadError = "";
        disabledRuntimeErrors = 0;
        lastDisabledRuntimeError = "";
    }

    static boolean manifestSandbox(ModInfo mod) {
        try {
            String json = readResourceText(mod, "mod.json");
            if (json == null) return false;
            Map<String, Object> root = Json.parseObject(json);
            Map<String, Object> custom = Json.asObject(root.get("custom"));
            Map<String, Object> sheep = custom == null ? null : Json.asObject(custom.get("sheep"));
            Object v = sheep == null ? null : sheep.get("scriptSandbox");
            return Boolean.TRUE.equals(v) || "true".equalsIgnoreCase(String.valueOf(v));
        } catch (Throwable t) {
            return false;
        }
    }

    static ScriptEngine createEngine() {
        return createEngine(new ScriptEngineManager(ScriptRuntime.class.getClassLoader()));
    }

    static ScriptEngine createEngine(ScriptEngineManager manager) {
        if (manager == null) return null;
        ScriptEngine engine = manager.getEngineByName("nashorn");
        if (engine == null) engine = manager.getEngineByName("Nashorn");
        if (engine == null) engine = manager.getEngineByName("JavaScript");
        if (engine == null) engine = manager.getEngineByName("javascript");
        if (engine != null) return engine;
        for (ScriptEngineFactory factory : manager.getEngineFactories()) {
            for (String name : factory.getNames()) {
                String lower = name.toLowerCase(java.util.Locale.ROOT);
                if (lower.contains("nashorn") || lower.contains("javascript") || lower.contains("ecmascript")) {
                    try {
                        return factory.getScriptEngine();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
        return null;
    }

    /**
     * Creates a Nashorn engine with a ClassFilter that blocks Java.type access
     * to everything except a small safe allow-list. Uses reflection so the
     * code compiles on both Java 8 (jdk.nashorn) and standalone nashorn-core.
     */
    static ScriptEngine createSandboxEngine() {
        ClassLoader cl = ScriptRuntime.class.getClassLoader();
        String[][] candidates = {
                {"jdk.nashorn.api.scripting.NashornScriptEngineFactory", "jdk.nashorn.api.scripting.ClassFilter"},
                {"org.openjdk.nashorn.api.scripting.NashornScriptEngineFactory", "org.openjdk.nashorn.api.scripting.ClassFilter"}
        };
        final java.util.Set<String> allowed = new java.util.HashSet<String>(java.util.Arrays.asList(
                "java.lang.String", "java.lang.StringBuilder", "java.lang.Math", "java.lang.Integer",
                "java.lang.Long", "java.lang.Double", "java.lang.Float", "java.lang.Boolean",
                "java.util.ArrayList", "java.util.HashMap", "java.util.HashSet", "java.util.Arrays",
                "java.util.Collections", "java.util.List", "java.util.Map", "java.util.Set"
        ));
        for (String[] names : candidates) {
            try {
                Class<?> factoryCls = Class.forName(names[0], true, cl);
                final Class<?> filterCls = Class.forName(names[1], true, cl);
                Object factory = factoryCls.getConstructor().newInstance();
                Object filter = Proxy.newProxyInstance(cl, new Class<?>[]{filterCls}, new java.lang.reflect.InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) {
                        if ("exposeToScripts".equals(method.getName()) && args != null && args.length == 1) {
                            String name = String.valueOf(args[0]);
                            return Boolean.valueOf(allowed.contains(name));
                        }
                        return Boolean.FALSE;
                    }
                });
                Method getEngine = factoryCls.getMethod("getScriptEngine", filterCls);
                Object raw = getEngine.invoke(factory, filter);
                if (raw instanceof ScriptEngine) return (ScriptEngine) raw;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static void loadScript(ScriptEngineManager manager, LoaderContext context, ModInfo mod,
                                   String scriptPath, boolean sandbox) {
        SheepLogger log = context.logger();
        String id = mod.id() + ":" + scriptPath;
        String source;
        try {
            source = readResourceText(mod, scriptPath);
        } catch (Throwable t) {
            recordLoadFailure(id, "could not be read", t);
            log.error("Script " + id + " could not be read: " + t.getMessage());
            return;
        }
        if (source == null) {
            recordLoadFailure(id, "not found in mod " + mod.id(), null);
            log.error("Script " + id + " not found in mod " + mod.id()
                    + " (paths are relative to the mod root, e.g. \"scripts\": [\"scripts/main.js\"])");
            return;
        }
        ScriptEngine engine = sandbox ? createSandboxEngine() : createEngine(manager);
        if (engine == null) {
            recordLoadFailure(id, "no JavaScript engine", null);
            log.error("Script " + id + " skipped: unable to create " + (sandbox ? "sandboxed " : "")
                    + "JavaScript engine");
            return;
        }
        ScriptFacade facade = new ScriptFacade(mod.id(), scriptPath, log);
        engine.put("Sheep", facade);
        engine.put("modId", mod.id());
        engine.put("scriptId", scriptPath);
        try {
            engine.eval(source);
            LOADED.add(id);
            synchronized (ACTIVE) {
                ACTIVE.add(facade);
            }
            log.info("Loaded script mod script " + id + (sandbox ? " [sandbox]" : ""));
        } catch (Throwable t) {
            facade.dispose();
            recordLoadFailure(id, "failed to load", t);
            log.error("Script " + id + " failed to load: " + t.getMessage(), t);
        }
    }

    /** Reads script declarations from a mod's mod.json: scripts array (or single script string). */
    static List<String> manifestScripts(ModInfo mod) {
        List<String> out = new ArrayList<String>();
        try {
            String json = readResourceText(mod, "mod.json");
            if (json == null) return out;
            Map<String, Object> root = Json.parseObject(json);
            Map<String, Object> custom = Json.asObject(root.get("custom"));
            Map<String, Object> sheep = custom == null ? null : Json.asObject(custom.get("sheep"));
            Object raw = sheep == null ? null : sheep.get("scripts");
            if (raw instanceof String) {
                String s = ((String) raw).trim();
                if (!s.isEmpty()) out.add(s);
            } else if (raw instanceof List) {
                for (Object item : (List<?>) raw) {
                    if (item instanceof String && !((String) item).trim().isEmpty()) {
                        out.add(((String) item).trim());
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    static String readResourceText(ModInfo mod, String relativePath) throws IOException {
        byte[] bytes = readResourceBytes(mod, relativePath);
        return bytes == null ? null : new String(bytes, StandardCharsets.UTF_8);
    }

    static byte[] readResourceBytes(ModInfo mod, String relativePath) throws IOException {
        if (mod == null || relativePath == null) return null;
        String path = relativePath.replace('\\', '/');
        while (path.startsWith("/")) path = path.substring(1);
        if (path.isEmpty()) return null;
        for (String part : path.split("/")) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                throw new IOException("invalid script path: " + relativePath);
            }
        }
        Path source = mod.source();
        if (source == null) return null;
        if (mod.archive()) {
            if (!Files.isRegularFile(source)) return null;
            try (ZipFile zip = new ZipFile(source.toFile())) {
                ZipEntry entry = zip.getEntry(path);
                if (entry == null || entry.isDirectory()) return null;
                try (InputStream in = zip.getInputStream(entry)) {
                    return readAll(in);
                }
            }
        }
        if (!Files.isDirectory(source)) return null;
        Path root = source.toAbsolutePath().normalize();
        Path file = root.resolve(path).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) return null;
        return Files.readAllBytes(file);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }
}
