package sheep.loader;

import com.badlogic.gdx.Gdx;
import sheep.loader.adapter.Adapter;
import sheep.loader.adapter.AdapterGenerator;
import sheep.loader.api.LoaderInfo;
import sheep.loader.api.ModInfo;
import sheep.loader.asm.SheepTransformer;
import sheep.loader.fs.OverlayEngine;
import sheep.loader.fs.SheepFiles;
import sheep.loader.json.Json;
import sheep.loader.log.SheepLog;
import sheep.loader.mixin.MixinManager;
import sheep.loader.mod.ModConfig;
import sheep.loader.mod.ModManifest;
import sheep.loader.mod.ModResolution;
import sheep.loader.mod.ModResolver;
import sheep.loader.util.GameTarget;
import sheep.loader.util.Hashes;

import java.io.IOException;
import java.io.InputStream;
import java.lang.instrument.Instrumentation;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Loader runtime owned by the Java agent. In 0.2.0 code mods and Mixin runtime
 * share the system class loader (mod jars appended by the agent), while the
 * loader keeps its core hooks for file overlay, lifecycle and Steam safety.
 */
public final class SheepRuntime {
    private static volatile SheepRuntime INSTANCE;

    private final Path gameRoot;
    private final Path sheepHome;
    private final Path logsDir;
    private final Path cacheDir;
    private final boolean debug;
    private final boolean safeMode;
    private final boolean devMode;
    private volatile SheepFiles filesWrapper;
    private final SheepLog log;
    private final Thread mainThread;
    private String runStartedAt;
    private boolean runRecordEnabled;

    private Adapter adapter;
    private ModConfig config;
    private ModResolution resolution;
    private OverlayEngine overlay;
    private LoaderInfo loaderInfo;
    private final List<ModManifest> activeMods = new ArrayList<ModManifest>();
    private final Map<String, ModInfo> activeInfos = new LinkedHashMap<String, ModInfo>();
    private final Map<String, LoaderContextImpl> contexts = new LinkedHashMap<String, LoaderContextImpl>();
    private final List<JarFile> appendedJars = new ArrayList<JarFile>();
    private final List<String> mixinErrors = Collections.synchronizedList(new ArrayList<String>());

    private final ConcurrentLinkedQueue<Runnable> mainThreadQueue = new ConcurrentLinkedQueue<Runnable>();
    private final AtomicLong frameCounter = new AtomicLong();
    private final Set<String> appliedHooks = ConcurrentHashMap.newKeySet();
    private final Set<String> failedHooks = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean filesInstalled = new AtomicBoolean();
    private final AtomicBoolean gameReady = new AtomicBoolean();
    private final AtomicBoolean disposed = new AtomicBoolean();

    private SheepRuntime(Path gameRoot, Path sheepHome, boolean debug) {
        this.gameRoot = gameRoot.toAbsolutePath().normalize();
        this.sheepHome = sheepHome.toAbsolutePath().normalize();
        this.logsDir = this.sheepHome.resolve(".sheep").resolve("logs");
        this.cacheDir = this.sheepHome.resolve(".sheep").resolve("cache");
        this.debug = debug;
        this.safeMode = isSafeModeRequested();
        this.devMode = isDevModeRequested();
        this.mainThread = Thread.currentThread();
        this.log = new SheepLog(logsDir, "premain", debug);
        final SheepLog runtimeLog = this.log;
        final boolean debugEnabled = this.debug;
        sheep.loader.api.GameHooks.setDiagnostics(new sheep.loader.api.GameHooks.Diagnostics() {
            @Override public void debug(String message) {
                if (debugEnabled) runtimeLog.debug(message);
            }
            @Override public void error(String message, Throwable t) {
                runtimeLog.error(message, t);
            }
        });
    }

    private static boolean isSafeModeRequested() {
        String prop = System.getProperty("sheep.safeMode", "");
        if ("true".equalsIgnoreCase(prop) || "1".equals(prop)) {
            return true;
        }
        String env = System.getenv("SHEEP_SAFE_MODE");
        return "1".equals(env) || "true".equalsIgnoreCase(env);
    }

    private static boolean isDevModeRequested() {
        String prop = System.getProperty("sheep.dev", "");
        if ("true".equalsIgnoreCase(prop) || "1".equals(prop)) return true;
        String env = System.getenv("SHEEP_DEV");
        return "1".equals(env) || "true".equalsIgnoreCase(env);
    }

    private static java.util.Set<String> forcedDisabledMods() {
        String raw = System.getProperty("sheep.disableMods", "");
        if (raw == null || raw.trim().isEmpty()) {
            raw = System.getenv("SHEEP_DISABLE_MODS");
        }
        java.util.Set<String> out = new java.util.LinkedHashSet<String>();
        if (raw == null) {
            return out;
        }
        for (String part : raw.split(",")) {
            String id = part.trim();
            if (!id.isEmpty()) {
                out.add(id);
            }
        }
        return out;
    }

    public static SheepRuntime get() {
        return INSTANCE;
    }

    public static SheepRuntime boot(Instrumentation inst, Path gameRoot, Path sheepHome, boolean debug) {
        if (INSTANCE != null) {
            return INSTANCE;
        }
        SheepRuntime runtime = new SheepRuntime(gameRoot, sheepHome, debug);
        INSTANCE = runtime;
        try {
            runtime.start(inst);
            return runtime;
        } catch (Throwable t) {
            runtime.log.error("Fatal boot error", t);
            runtime.closeJars();
            runtime.log.close();
            INSTANCE = null;
            if (t instanceof RuntimeException) {
                throw (RuntimeException) t;
            }
            throw new IllegalStateException("Sheep loader failed to start", t);
        }
    }

    private void start(Instrumentation inst) throws Exception {
        Files.createDirectories(cacheDir);
        log.info("Sheep loader " + Adapter.LOADER_VERSION + " (API " + Adapter.API_VERSION + ") starting");
        log.info("Game root: " + gameRoot);
        log.info("Mod root: " + sheepHome);
        log.info("JRE: " + System.getProperty("java.version") + " (" + System.getProperty("java.vm.name") + ", " + System.getProperty("os.arch") + ")");

        Path exe = GameTarget.resolve(gameRoot);
        if (exe == null) {
            throw new IllegalStateException("aoh3.exe / game.jar was not found in game root " + gameRoot);
        }
        final String targetName = GameTarget.name(exe);
        String exeSha = Hashes.sha256Hex(exe);
        long exeSize = Files.size(exe);
        adapter = Adapter.forExe(SheepRuntime.class.getClassLoader(), exeSha);
        if (adapter == null) {
            Path autoFile = sheepHome.resolve(".sheep").resolve("adapters").resolve(exeSha + ".json");
            if (Files.isRegularFile(autoFile)) {
                adapter = Adapter.fromJson(new String(Files.readAllBytes(autoFile), StandardCharsets.UTF_8));
                log.warn("Using adapter from sheep-mod/.sheep/adapters for unknown build " + exeSha);
            } else {
                AdapterGenerator.Result gen = AdapterGenerator.generate(exe);
                if (!gen.supported) {
                    StringBuilder sb = new StringBuilder();
                    sb.append("Unsupported game archive " + targetName + " (sha256=").append(exeSha).append("). No bundled adapter and auto-adaptation failed");
                    if (!gen.missingRequired.isEmpty()) sb.append("; missing required: ").append(gen.missingRequired);
                    if (!gen.errors.isEmpty()) sb.append("; errors: ").append(gen.errors);
                    throw new IllegalStateException(sb.toString());
                }
                adapter = Adapter.fromJson(gen.json);
                try {
                    Files.createDirectories(autoFile.getParent());
                    Files.write(autoFile, gen.json.getBytes(StandardCharsets.UTF_8));
                } catch (IOException ignored) {
                }
                log.warn("No bundled adapter for " + targetName + " " + exeSha + "; auto-generated " + gen.adapterId
                        + " (missing optional hooks: " + gen.missingOptional.size() + ")");
            }
        }
        if (!adapter.exeSha256.equalsIgnoreCase(exeSha)) {
            throw new IllegalStateException("Adapter exeSha256 mismatch");
        }
        if (adapter.exeSize >= 0 && adapter.exeSize != exeSize) {
            throw new IllegalStateException(targetName + " size " + exeSize + " does not match adapter size " + adapter.exeSize);
        }
        verifyClassHashes(exe);
        log.info("Adapter: " + adapter.adapterId + " (" + adapter.displayName + ")");
        log.info(targetName + " sha256: " + exeSha);

        config = ModConfig.load(sheepHome, log);
        java.util.Set<String> forcedDisabled = forcedDisabledMods();
        if (safeMode) {
            log.warn("SAFE MODE: all mods are disabled for this launch (SHEEP_SAFE_MODE / -Dsheep.safeMode=true)");
            resolution = new ModResolution(Collections.<ModManifest>emptyList(),
                    Collections.<String, String>emptyMap(), Collections.<String>emptyList());
        } else {
            ModConfig effectiveConfig = ModConfig.withDisabled(config, forcedDisabled);
            if (!forcedDisabled.isEmpty()) {
                log.warn("Forced disabled mods (SHEEP_DISABLE_MODS / -Dsheep.disableMods): " + forcedDisabled);
            }
            resolution = ModResolver.resolve(sheepHome, adapter, effectiveConfig, log);
        }
        loaderInfo = new LoaderInfoImpl(gameRoot, sheepHome, adapter);
        beginRunRecord();

        // 1. Make all code mod jars visible to the system classloader before Mixin/initializers run.
        appendModJars(inst);

        // 2. Mixin bootstrap and config registration (before the game main class loads).
        bootstrapMixins(inst);

        // 3. Register composite transformer: core hooks -> Mixins.
        inst.addTransformer(new SheepTransformer(this), false);

        // 4. Run loader-level ModInitializer entrypoints (Mixin configs are active).
        initMods();

        // 5. Build read-only data/resource overlay from all resolved mods.
        buildOverlay();

        logActiveMods();
        log.info("Loader boot complete; mixin configs=" + MixinManager.configs().size() + ", code mods=" + contexts.size()
                + (safeMode ? " [safe mode]" : "") + (devMode ? " [dev mode]" : ""));
        Runtime.getRuntime().addShutdownHook(new Thread(new Runnable() {
            @Override
            public void run() {
                log.close();
            }
        }, "sheep-log-shutdown"));
    }

    // ------------------------------------------------------------------
    // Run-state / crash recovery
    // ------------------------------------------------------------------

    private void beginRunRecord() {
        try {
            Path dotSheep = sheepHome.resolve(".sheep");
            Files.createDirectories(dotSheep);
            Path lastRun = dotSheep.resolve("last-run.json");
            if (Files.isRegularFile(lastRun)) {
                try {
                    Map<String, Object> previous = Json.parseObject(new String(Files.readAllBytes(lastRun), StandardCharsets.UTF_8));
                    String stage = Json.asString(previous.get("stage"), "");
                    if ("initializing".equals(stage)) {
                        Files.copy(lastRun, dotSheep.resolve("last-failure.json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        int failures = readFailureCount(dotSheep) + 1;
                        writeFailureCount(dotSheep, failures);
                        if (failures >= 2) {
                            Files.write(dotSheep.resolve("recovery-needed"), ("consecutiveFailures=" + failures + "\n").getBytes(StandardCharsets.UTF_8));
                            log.warn("Previous launch did not reach game ready (consecutive failures=" + failures
                                    + "); recovery mode will be suggested on next launch");
                        }
                        log.warn("Previous launch did not reach game ready (stage=" + stage + ", mods=" + previous.get("mods")
                                + "); start with sheep-safe-mode / SHEEP_SAFE_MODE=1 to launch without mods");
                    }
                } catch (Exception e) {
                    log.warn("Unable to read previous run state: " + e.getMessage());
                }
            }
            runStartedAt = java.time.Instant.now().toString();
            runRecordEnabled = true;
            writeRunRecord("initializing");
        } catch (Exception e) {
            log.warn("Unable to write run state: " + e.getMessage());
        }
    }

    private void writeRunRecord(String stage) {
        if (!runRecordEnabled) {
            return;
        }
        try {
            Map<String, Object> obj = new LinkedHashMap<String, Object>();
            obj.put("stage", stage);
            obj.put("startedAt", runStartedAt);
            obj.put("updatedAt", java.time.Instant.now().toString());
            obj.put("loaderVersion", Adapter.LOADER_VERSION);
            obj.put("adapterId", adapter == null ? null : adapter.adapterId);
            obj.put("safeMode", safeMode);
            List<Object> mods = new ArrayList<Object>();
            if (activeMods.isEmpty() && resolution != null) {
                for (ModManifest m : resolution.ordered) {
                    mods.add(m.id + "@" + m.version);
                }
            } else {
                for (ModManifest m : activeMods) {
                    mods.add(m.id + "@" + m.version);
                }
            }
            obj.put("mods", mods);
            Path file = sheepHome.resolve(".sheep").resolve("last-run.json");
            Files.createDirectories(file.getParent());
            Files.write(file, Json.stringify(obj, true).getBytes(StandardCharsets.UTF_8));
            if ("ready".equals(stage)) {
                Path dotSheep = sheepHome.resolve(".sheep");
                Files.deleteIfExists(dotSheep.resolve("last-failure.json"));
                Files.deleteIfExists(dotSheep.resolve("recovery-needed"));
                writeFailureCount(dotSheep, 0);
            }
        } catch (Exception e) {
            log.warn("Unable to update run state: " + e.getMessage());
        }
    }

    private static int readFailureCount(Path dotSheep) {
        Path file = dotSheep.resolve("recovery.json");
        if (!Files.isRegularFile(file)) return 0;
        try {
            Map<String, Object> obj = Json.parseObject(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            Object v = obj.get("consecutiveFailures");
            return v instanceof Number ? ((Number) v).intValue() : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private static void writeFailureCount(Path dotSheep, int failures) {
        try {
            Map<String, Object> obj = new LinkedHashMap<String, Object>();
            obj.put("consecutiveFailures", Integer.valueOf(failures));
            obj.put("updatedAt", java.time.Instant.now().toString());
            Files.write(dotSheep.resolve("recovery.json"), Json.stringify(obj, true).getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    private void appendModJars(Instrumentation inst) throws IOException {
        for (ModManifest m : resolution.ordered) {
            for (Path jar : m.classpathJars()) {
                JarFile jarFile = new JarFile(jar.toFile());
                inst.appendToSystemClassLoaderSearch(jarFile);
                appendedJars.add(jarFile);
                log.info("Classpath += " + jar.getFileName() + " (mod " + m.id + ")");
            }
        }
    }

    private void bootstrapMixins(Instrumentation inst) {
        boolean anyConfigs = false;
        for (ModManifest m : resolution.ordered) {
            if (m.hasMixins()) {
                anyConfigs = true;
            }
        }
        try {
            MixinManager.bootstrap(inst, gameRoot);
            for (ModManifest m : resolution.ordered) {
                for (String cfg : m.mixins) {
                    MixinManager.registerConfig(cfg);
                    log.info("Registered Mixin config " + cfg + " from " + m.id);
                }
            }
            MixinManager.finishBootstrap();
            if (!MixinManager.isReady() && anyConfigs) {
                throw new IllegalStateException("Mixin transformer is not available after bootstrap");
            }
            if (MixinManager.isReady()) {
                log.info("Mixin subsystem ready");
            }
        } catch (Throwable t) {
            if (anyConfigs) {
                throw new IllegalStateException("Mixin subsystem failed to start: " + t, t);
            }
            log.warn("Mixin subsystem unavailable and no mod requests Mixin: " + t);
        }
    }

    private void initMods() throws Exception {
        for (ModManifest m : resolution.ordered) {
            ModInfo info = new ModInfo(m.id, m.name, m.version, m.source, m.archive, m.rainfall);
            activeInfos.put(m.id, info);
            activeMods.add(m);
            LoaderContextImpl ctx = new LoaderContextImpl(this, m, info, loaderInfo);
            contexts.put(m.id, ctx);
            if (!m.hasEntrypoint()) {
                continue;
            }
            try {
                Class<?> cls = Class.forName(m.mainClass, true, ClassLoader.getSystemClassLoader());
                if (!sheep.loader.api.ModInitializer.class.isAssignableFrom(cls)) {
                    throw new IllegalStateException("entrypoint " + m.mainClass + " does not implement sheep.loader.api.ModInitializer");
                }
                Constructor<?> ctor = cls.getDeclaredConstructor();
                ctor.setAccessible(true);
                sheep.loader.api.ModInitializer initializer = (sheep.loader.api.ModInitializer) ctor.newInstance();
                initializer.onLoad(ctx);
                log.info("Mod initializer finished: " + m.id + " " + m.version + " (" + m.mainClass + ")");
            } catch (Throwable t) {
                log.error("Mod initializer failed: " + m.id + " (" + m.mainClass + ")", t);
                throw new IllegalStateException("Mod initializer failed for " + m.id + ": " + t, t);
            }
        }
    }

    private void buildOverlay() {
        List<OverlayEngine.Source> sources = new ArrayList<OverlayEngine.Source>();
        int order = 0;
        for (ModManifest m : activeMods) {
            sources.add(new OverlayEngine.Source(m.id, order++, m.source, m.archive));
        }
        overlay = new OverlayEngine(gameRoot, cacheDir, sources, log);
    }

    public boolean isDevMode() {
        return devMode;
    }

    /**
     * Rebuilds the data/resource/language overlay from active mods (dev hot
     * reload). Safe to call from the main thread; existing file objects created
     * by the game may still point to the old resolved cache until reloaded.
     */
    public synchronized boolean reloadOverlays() {
        try {
            OverlayEngine previous = overlay;
            buildOverlay();
            SheepFiles wrapper = filesWrapper;
            if (wrapper != null) {
                wrapper.setOverlay(overlay);
            }
            log.info("Reloaded data overlay (" + overlay.overlayPaths().size() + " target(s))");
            return true;
        } catch (Throwable t) {
            log.error("Overlay reload failed", t);
            return false;
        }
    }

    private void logActiveMods() {
        if (activeMods.isEmpty()) {
            log.info("Enabled mods: none");
            return;
        }
        StringBuilder sb = new StringBuilder("Enabled mods (load order, low to high): ");
        for (int i = 0; i < activeMods.size(); i++) {
            ModManifest m = activeMods.get(i);
            if (i > 0) {
                sb.append(" -> ");
            }
            sb.append(m.id).append('@').append(m.version);
            if (m.hasEntrypoint()) {
                sb.append(" [init]");
            }
            if (m.hasMixins()) {
                sb.append(" [mixins=").append(m.mixins.size()).append(']');
            }
            if (!m.hasCode()) {
                sb.append(" [data]");
            }
        }
        log.info(sb.toString());
    }

    private void closeJars() {
        for (JarFile jar : appendedJars) {
            try {
                jar.close();
            } catch (IOException ignored) {
            }
        }
        appendedJars.clear();
    }

    private void verifyClassHashes(Path exe) throws IOException {
        try (ZipFile zip = new ZipFile(exe.toFile())) {
            for (Map.Entry<String, String> e : adapter.classHashes.entrySet()) {
                ZipEntry entry = zip.getEntry(e.getKey() + ".class");
                if (entry == null) {
                    throw new IllegalStateException("Adapter expects class " + e.getKey() + " which is absent from " + GameTarget.name(exe));
                }
                byte[] bytes;
                try (InputStream in = zip.getInputStream(entry)) {
                    bytes = sheep.loader.util.FileUtil.readAll(in);
                }
                String actual = Hashes.sha256Hex(bytes);
                if (!actual.equalsIgnoreCase(e.getValue())) {
                    throw new IllegalStateException("Class hash mismatch for " + e.getKey() + ": expected " + e.getValue() + ", got " + actual);
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Hook status (called by HookTransformer / SheepTransformer)
    // ------------------------------------------------------------------

    public void hookApplied(String owner, String method, String desc, String handler) {
        String key = key(owner, method, desc, handler);
        appliedHooks.add(key);
        log.debug("Hook applied: " + key);
    }

    public void hookFailed(String owner, String method, String desc, String handler, Throwable cause) {
        String key = key(owner, method, desc, handler);
        failedHooks.add(key);
        log.error("Hook failed: " + key, cause);
    }

    public void recordMixinError(String className, Throwable cause) {
        String msg = className + ": " + (cause == null ? "unknown" : cause.toString());
        mixinErrors.add(msg);
        log.error("Mixin transformation failed for " + className, cause);
    }

    private static String key(String owner, String method, String desc, String handler) {
        return owner + "#" + method + desc + "->" + handler;
    }

    private boolean verifyRequiredHooks() {
        boolean ok = true;
        for (Adapter.HookSpec h : adapter.hooks) {
            if (!h.required) {
                continue;
            }
            String key = key(h.owner, h.method, h.desc, h.handler);
            if (!appliedHooks.contains(key)) {
                ok = false;
                log.error("Required hook was not applied: " + key);
            }
        }
        return ok;
    }

    // ------------------------------------------------------------------
    // Core hook handlers (called by sheep.loader.hooks.SheepHooks)
    // ------------------------------------------------------------------

    public void handleGameCreate() {
        if (!filesInstalled.compareAndSet(false, true)) {
            return;
        }
        try {
            if (Gdx.files == null) {
                log.error("Gdx.files is null at game create; overlay file wrapper was not installed");
                return;
            }
            if (!(Gdx.files instanceof SheepFiles)) {
                SheepFiles wrapper = new SheepFiles(Gdx.files, overlay, gameRoot);
                filesWrapper = wrapper;
                Gdx.files = wrapper;
                log.info("Installed overlay file system wrapper");
            } else {
                filesWrapper = (SheepFiles) Gdx.files;
            }
        } catch (Throwable t) {
            log.error("Failed to install overlay file system wrapper", t);
        }
    }

    public void handleGameReady() {
        if (!gameReady.compareAndSet(false, true)) {
            return;
        }
        drainMainQueue();
        boolean hooksOk = verifyRequiredHooks();
        int mixinErrorCount;
        synchronized (mixinErrors) {
            mixinErrorCount = mixinErrors.size();
        }
        if (!hooksOk || mixinErrorCount > 0) {
            String msg = "Sheep loader startup failed: hooksOk=" + hooksOk + ", mixinErrors=" + mixinErrorCount
                    + ", mixinConfigs=" + MixinManager.configs();
            log.error(msg);
            throw new IllegalStateException(msg + "; see " + (log.logFile() == null ? "loader log" : log.logFile().toString()));
        }
        log.info("Game ready (mods active=" + activeMods.size() + ", mixin configs=" + MixinManager.configs().size()
                + (safeMode ? ", safe mode" : "") + ")");
        writeRunRecord("ready");
    }

    public void handleFrame() {
        drainMainQueue();
        frameCounter.incrementAndGet();
    }

    public void handleDateChanged() {
        // Loader core has no gameplay events; sheep-api Mixins dispatch those.
    }

    public void handleMonthChanged() {
    }

    public void handleYearChanged() {
    }

    public void handleDispose() {
        if (!disposed.compareAndSet(false, true)) {
            return;
        }
        log.info("Game dispose: loader shutting down");
        writeRunRecord("disposed");
        closeJars();
        log.close();
    }

    public boolean onMainThread() {
        return Thread.currentThread() == mainThread;
    }

    public void runOnMainThread(Runnable task) {
        if (task == null) {
            throw new NullPointerException("task");
        }
        if (Thread.currentThread() == mainThread) {
            task.run();
        } else {
            mainThreadQueue.add(task);
        }
    }

    private void drainMainQueue() {
        for (int i = 0; i < 10000; i++) {
            Runnable task = mainThreadQueue.poll();
            if (task == null) {
                return;
            }
            try {
                task.run();
            } catch (Throwable t) {
                log.error("Main-thread task failed", t);
            }
        }
        if (!mainThreadQueue.isEmpty()) {
            log.warn("Main-thread task limit reached in one frame; remaining tasks deferred");
        }
    }

    // ------------------------------------------------------------------
    // Accessors
    // ------------------------------------------------------------------

    public OverlayEngine overlay() {
        return overlay;
    }

    public SheepLog log() {
        return log;
    }

    public Adapter adapter() {
        return adapter;
    }

    public ModResolution resolution() {
        return resolution;
    }

    public List<ModManifest> activeMods() {
        return activeMods;
    }

    public ModInfo modInfo(String id) {
        return activeInfos.get(id);
    }

    public List<ModInfo> activeModInfos() {
        return Collections.unmodifiableList(new ArrayList<ModInfo>(activeInfos.values()));
    }

    public Path gameRoot() {
        return gameRoot;
    }

    public Path sheepHome() {
        return sheepHome;
    }

    public boolean isDisposed() {
        return disposed.get();
    }

    public boolean isDebug() {
        return debug;
    }

    public boolean isSafeMode() {
        return safeMode;
    }
}
