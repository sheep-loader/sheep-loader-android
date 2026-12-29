package sheep.mobile;

import com.badlogic.gdx.Files;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import sheep.api.core.SheepApiRuntime;
import sheep.loader.adapter.Adapter;
import sheep.loader.api.GameHooks;
import sheep.loader.api.LoaderInfo;
import sheep.loader.api.ModInfo;
import sheep.loader.api.ModInitializer;
import sheep.loader.crypto.EncryptedArchiveHandler;
import sheep.loader.crypto.EncryptedModSupport;
import sheep.loader.fs.OverlayEngine;
import sheep.loader.fs.OverlayFileHandle;
import sheep.loader.fs.SheepFiles;
import sheep.loader.log.SheepLog;
import sheep.loader.mod.AndroidPermissions;
import sheep.loader.mod.ModConfig;
import sheep.loader.mod.ModManifest;
import sheep.loader.mod.ModResolution;
import sheep.loader.mod.ModResolver;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Mobile runtime: public mod folder discovery, overlay file wrapper, DEX mod
 * loading and sheep-api bootstrap. Every entry point is fail-safe so a broken
 * mod or missing permission never crashes the game.
 */
public final class SheepMobileRuntime {
    public static final String ADAPTER_ID = "aoh3-android-1.035";
    public static final String GAME_VERSION = "aoh3";

    private static volatile SheepMobileRuntime INSTANCE;

    private final MobilePlatform platform;
    private final Object activity;
    private final Files originalFiles;
    private final Path sheepHome;
    private final Thread mainThread;
    private final ConcurrentLinkedQueue<Runnable> mainQueue = new ConcurrentLinkedQueue<Runnable>();
    private final List<ModManifest> activeMods = new ArrayList<ModManifest>();
    private final Map<String, ModInfo> activeInfos = new LinkedHashMap<String, ModInfo>();
    private final Map<String, MobileLoaderContext> contexts = new LinkedHashMap<String, MobileLoaderContext>();
    private final Map<String, ClassLoader> modClassLoaders = new LinkedHashMap<String, ClassLoader>();

    private SheepLog log;
    private Adapter adapter;
    private ModResolution resolution;
    private OverlayEngine overlay;
    private SheepFiles filesWrapper;
    private ModInfo apiInfo;
    private ClassLoader modClassLoaderChain;
    private volatile boolean disabled;
    private volatile boolean safeMode;
    private String disabledReason = "";
    private boolean apiInitialized;
    private boolean filesInstalled;
    private boolean readyLogged;
    private boolean disposed;
    private boolean restartToastShown;

    private SheepMobileRuntime(MobilePlatform platform, Object activity, Files originalFiles, File modDir) {
        this.platform = platform;
        this.activity = activity;
        this.originalFiles = originalFiles;
        this.sheepHome = modDir.toPath().toAbsolutePath().normalize();
        this.mainThread = Thread.currentThread();
    }

    /** The patcher may embed assets/sheep-mobile-dir.txt to override the default public mod directory. */
    private static File resolveModDir(MobilePlatform platform, Files files) {
        if (files != null) {
            try {
                FileHandle h = files.internal("sheep-mobile-dir.txt");
                if (h.exists()) {
                    String text = h.readString("UTF-8").trim();
                    if (text.startsWith("/") && text.length() < 240 && !text.contains("..")) {
                        return new File(text);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return platform.modDir();
    }

    public static SheepMobileRuntime get() {
        return INSTANCE;
    }

    static synchronized SheepMobileRuntime getOrBoot(MobilePlatform platform, Object activity, Files currentFiles) {
        if (INSTANCE != null) {
            return INSTANCE;
        }
        if (platform == null) {
            return null;
        }
        SheepMobileRuntime rt = new SheepMobileRuntime(platform, activity, currentFiles,
                resolveModDir(platform, currentFiles));
        INSTANCE = rt;
        rt.start();
        return rt;
    }

    private void start() {
        boolean permitted;
        try {
            permitted = platform.hasStoragePermission(activity);
        } catch (Throwable t) {
            permitted = false;
        }
        if (!permitted) {
            disabled = true;
            disabledReason = "permission";
            platform.logcat("INFO", "Sheep Mobile: storage permission not granted; mods are disabled for this run");
            return;
        }
        try {
            log = new SheepLog(sheepHome.resolve(".sheep").resolve("logs"), "mobile", false);
            final SheepLog runtimeLog = log;
            GameHooks.setDiagnostics(new GameHooks.Diagnostics() {
                @Override public void debug(String message) {
                    // Mobile defaults to info level to keep the public log small.
                }
                @Override public void error(String message, Throwable t) {
                    runtimeLog.error(message, t);
                }
            });
            log.info("Sheep Mobile loader " + Adapter.LOADER_VERSION + " starting; mod dir=" + sheepHome);
            if (!java.nio.file.Files.isDirectory(sheepHome)) {
                java.nio.file.Files.createDirectories(sheepHome);
            }
            if (!java.nio.file.Files.isDirectory(sheepHome)) {
                throw new IOException("mod directory is not accessible: " + sheepHome);
            }
            MobileModConfig mc = MobileModConfig.load(sheepHome.toFile());
            safeMode = mc.safeMode;
            ModConfig base = ModConfig.load(sheepHome, log);
            ModConfig config = ModConfig.withDisabled(base, mc.disabledMods);
            adapter = buildAdapter();
            if (safeMode) {
                log.info("Safe mode enabled by sheep-mobile.properties; mods are not loaded");
                initApi();
                return;
            }
            EncryptedArchiveHandler decryptor = loadDecryptorHandler();
            resolution = ModResolver.resolveAndroid(sheepHome, adapter, config, log, decryptor);
            activeMods.addAll(resolution.ordered);
            requestDeclaredPermissions();
            List<OverlayEngine.Source> sources = new ArrayList<OverlayEngine.Source>();
            int order = 0;
            for (ModManifest m : activeMods) {
                ModInfo info = new ModInfo(m.id, m.name, m.version, m.source, m.archive);
                activeInfos.put(m.id, info);
                Map<String, byte[]> decrypted = resolution.entriesFor(m.id);
                if (decrypted != null) {
                    sources.add(new OverlayEngine.Source(m.id, order++, decrypted));
                } else {
                    sources.add(new OverlayEngine.Source(m.id, order++, m.source, m.archive));
                }
            }
            if (originalFiles == null) {
                log.warn("Gdx.files is null at game create; overlay file wrapper was not installed");
            } else {
                overlay = new OverlayEngine(new MobileBaseFileSource(originalFiles),
                        sheepHome.resolve(".sheep").resolve("cache"), sources, log);
                filesWrapper = new SheepFiles(originalFiles, overlay);
                Gdx.files = filesWrapper;
                filesInstalled = true;
                log.info("Installed overlay file system wrapper");
            }
            logActiveMods();
            initApi();
            for (ModManifest m : activeMods) {
                if (!m.hasEntrypoint(true)) {
                    continue;
                }
                loadCodeMod(m);
            }
            log.info("Sheep Mobile boot complete: mods=" + activeMods.size()
                    + ", overlay paths=" + (overlay == null ? 0 : overlay.overlayPaths().size())
                    + (resolution.errors.isEmpty() ? "" : ", mod problems=" + resolution.errors.size()));
        } catch (Throwable t) {
            disabled = true;
            disabledReason = "boot error";
            if (log != null) {
                log.error("Sheep Mobile boot failed; mods disabled for this run: " + t.getMessage(), t);
            }
            platform.logcat("ERROR", "Sheep Mobile boot failed: " + t);
        }
    }

    /** Requests Android permissions declared by mods with embeddedCode.dex. */
    private void requestDeclaredPermissions() {
        try {
            List<String> declaredByMods = new ArrayList<String>();
            for (ModManifest m : activeMods) {
                if (!m.hasEmbeddedCode() || m.embeddedDex == null) {
                    continue;
                }
                try {
                    List<String> permissions = AndroidPermissions.load(m);
                    if (permissions != null) {
                        for (String p : permissions) {
                            if (!declaredByMods.contains(p)) {
                                declaredByMods.add(p);
                            }
                        }
                    }
                } catch (Throwable t) {
                    if (log != null) {
                        log.error("Mod " + m.id + ": invalid " + AndroidPermissions.FILE_NAME + ": " + t.getMessage());
                    }
                }
            }
            if (declaredByMods.isEmpty()) {
                return;
            }
            List<String> toRequest = new ArrayList<String>();
            for (String permission : declaredByMods) {
                if (!platform.isPermissionDeclared(activity, permission)) {
                    if (log != null) {
                        log.warn("Permission " + permission + " is requested by a mod but not declared in patched APK manifest; skipped");
                    }
                    continue;
                }
                if (platform.hasPermission(activity, permission)) {
                    if (log != null) {
                        log.info("Android permission already granted: " + permission);
                    }
                } else {
                    toRequest.add(permission);
                }
            }
            if (!toRequest.isEmpty()) {
                if (log != null) {
                    log.info("Requesting Android permissions for embedded-code mods: " + toRequest);
                }
                platform.requestPermissions(activity, toRequest.toArray(new String[0]));
            }
        } catch (Throwable t) {
            if (log != null) {
                log.error("Unable to request mod Android permissions: " + t, t);
            }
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
                sb.append(", ");
            }
            sb.append(m.id).append('@').append(m.version);
        }
        log.info(sb.toString());
    }

    private Adapter buildAdapter() {
        return Adapter.fromJson("{"
                + "\"adapterId\":\"" + ADAPTER_ID + "\","
                + "\"gameVersion\":\"" + GAME_VERSION + "\","
                + "\"displayName\":\"Age of History 3 Android (patched)\","
                + "\"exeSha256\":\"android\","
                + "\"exeSize\":0,"
                + "\"loaderApi\":\"" + Adapter.API_VERSION + "\","
                + "\"classHashes\":{\"mobile\":\"1\"},"
                + "\"hooks\":[]"
                + "}");
    }

    private void initApi() {
        try {
            apiInfo = new ModInfo("sheep.api", "Sheep API", Adapter.API_VERSION, null, false);
            MobileLoaderContext ctx = new MobileLoaderContext(this, apiInfo);
            SheepApiRuntime.init(ctx);
            apiInitialized = true;
        } catch (Throwable t) {
            if (log != null) {
                log.error("Failed to initialize sheep-api", t);
            }
        }
    }

    private MobileLoaderContext contextFor(ModManifest m) {
        MobileLoaderContext ctx = contexts.get(m.id);
        if (ctx == null) {
            Map<String, byte[]> decrypted = resolution == null ? null : resolution.entriesFor(m.id);
            ctx = new MobileLoaderContext(this, activeInfos.get(m.id), m, decrypted);
            contexts.put(m.id, ctx);
        }
        return ctx;
    }

    /** Loads the sheep.crypto decryptor provider early (before mod resolution/overlay). */
    private EncryptedArchiveHandler loadDecryptorHandler() {
        Path source = EncryptedModSupport.findDecryptorSource(sheepHome);
        if (source == null) {
            return null;
        }
        try {
            List<Path> jars = new ArrayList<Path>();
            if (java.nio.file.Files.isRegularFile(source)) {
                jars.add(source);
            } else {
                Path lib = source.resolve("lib");
                if (java.nio.file.Files.isDirectory(lib)) {
                    try (java.nio.file.DirectoryStream<Path> stream =
                                 java.nio.file.Files.newDirectoryStream(lib, "*.jar")) {
                        for (Path jar : stream) {
                            if (java.nio.file.Files.isRegularFile(jar)) {
                                jars.add(jar);
                            }
                        }
                    }
                }
            }
            List<byte[]> dexFiles = new ArrayList<byte[]>();
            for (Path jar : jars) {
                try (ZipFile zip = new ZipFile(jar.toFile())) {
                    List<DexEntry> parts = new ArrayList<DexEntry>();
                    Enumeration<? extends ZipEntry> en = zip.entries();
                    while (en.hasMoreElements()) {
                        ZipEntry e = en.nextElement();
                        if (e.isDirectory()) {
                            continue;
                        }
                        int idx = dexIndex(e.getName());
                        if (idx <= 0) {
                            continue;
                        }
                        try (InputStream in = zip.getInputStream(e)) {
                            parts.add(new DexEntry(idx, readAll(in)));
                        }
                    }
                    Collections.sort(parts, new Comparator<DexEntry>() {
                        @Override public int compare(DexEntry a, DexEntry b) {
                            return Integer.compare(a.index, b.index);
                        }
                    });
                    for (DexEntry part : parts) {
                        dexFiles.add(part.bytes);
                    }
                }
            }
            if (dexFiles.isEmpty()) {
                log.warn("Decryptor mod " + source.getFileName() + " has no classes*.dex; encrypted mods unavailable");
                return null;
            }
            ClassLoader loader = platform.loadDex("sheep.crypto", dexFiles,
                    SheepMobileRuntime.class.getClassLoader());
            Class<?> cls = Class.forName(EncryptedModSupport.PROVIDER_CLASS, true, loader);
            Object instance = cls.getDeclaredConstructor().newInstance();
            if (!(instance instanceof EncryptedArchiveHandler)) {
                throw new IllegalStateException("decryptor provider does not implement EncryptedArchiveHandler");
            }
            log.info("Loaded content decryptor from " + source.getFileName());
            return (EncryptedArchiveHandler) instance;
        } catch (Throwable t) {
            log.warn("Unable to load decryptor mod " + source.getFileName() + ": " + t.getMessage());
            return null;
        }
    }

    /** Loads an explicitly declared embedded DEX with the owning mod's classloader as parent. */
    ClassLoader loadEmbeddedDex(String modId, byte[] dex) throws Exception {
        ClassLoader parent = modClassLoaders.get(modId);
        if (parent == null) {
            parent = modClassLoaderChain != null ? modClassLoaderChain : SheepMobileRuntime.class.getClassLoader();
        }
        return platform.loadDex(modId + ".embedded", Collections.singletonList(dex), parent);
    }

    private void loadCodeMod(ModManifest m) {
        try {
            Map<String, byte[]> decrypted = resolution == null ? null : resolution.entriesFor(m.id);
            List<byte[]> dexFiles = readDexFiles(m, decrypted);
            if (dexFiles.isEmpty()) {
                log.error("Mod " + m.id + ": no classes.dex found in code jar(s); use 'sheep mobile pack-mod'");
                return;
            }
            ClassLoader parent = modClassLoaderChain != null ? modClassLoaderChain : SheepMobileRuntime.class.getClassLoader();
            ClassLoader loader = platform.loadDex(m.id, dexFiles, parent);
            modClassLoaderChain = loader;
            modClassLoaders.put(m.id, loader);
            List<String> entryClasses = m.entrypointClasses(true);
            if (entryClasses.isEmpty()) {
                return;
            }
            for (String entryClass : entryClasses) {
                Class<?> cls = Class.forName(entryClass, true, loader);
                Object instance = cls.getDeclaredConstructor().newInstance();
                if (!(instance instanceof ModInitializer)) {
                    log.error("Mod " + m.id + ": entrypoint " + entryClass + " does not implement sheep.loader.api.ModInitializer");
                    continue;
                }
                ((ModInitializer) instance).onLoad(contextFor(m));
                log.info("Loaded code mod " + m.id + " (" + entryClass + ")");
            }
        } catch (Throwable t) {
            log.error("Failed to load code mod " + m.id + ": " + t.getMessage(), t);
        }
    }

    private static List<byte[]> readDexFiles(ModManifest m, Map<String, byte[]> decrypted) throws IOException {
        List<DexEntry> entries = new ArrayList<DexEntry>();
        if (decrypted != null) {
            for (Map.Entry<String, byte[]> e : decrypted.entrySet()) {
                int idx = dexIndex(e.getKey());
                if (idx > 0) {
                    entries.add(new DexEntry(idx, e.getValue()));
                }
            }
            Collections.sort(entries, new Comparator<DexEntry>() {
                @Override public int compare(DexEntry a, DexEntry b) {
                    return Integer.compare(a.index, b.index);
                }
            });
            List<byte[]> out = new ArrayList<byte[]>();
            for (DexEntry e : entries) {
                out.add(e.bytes);
            }
            return out;
        }
        for (Path jar : m.codeJars) {
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                Enumeration<? extends ZipEntry> en = zip.entries();
                while (en.hasMoreElements()) {
                    ZipEntry e = en.nextElement();
                    if (e.isDirectory()) {
                        continue;
                    }
                    int idx = dexIndex(e.getName());
                    if (idx <= 0) {
                        continue;
                    }
                    byte[] bytes = readAll(zip.getInputStream(e));
                    entries.add(new DexEntry(idx, bytes));
                }
            }
        }
        Collections.sort(entries, new Comparator<DexEntry>() {
            @Override public int compare(DexEntry a, DexEntry b) {
                return Integer.compare(a.index, b.index);
            }
        });
        List<byte[]> out = new ArrayList<byte[]>();
        for (DexEntry e : entries) {
            out.add(e.bytes);
        }
        return out;
    }

    private static int dexIndex(String name) {
        if ("classes.dex".equals(name)) {
            return 1;
        }
        if (name.startsWith("classes") && name.endsWith(".dex")) {
            String mid = name.substring("classes".length(), name.length() - ".dex".length());
            try {
                int n = Integer.parseInt(mid);
                return n >= 2 ? n : -1;
            } catch (NumberFormatException ignored) {
                return -1;
            }
        }
        return -1;
    }

    private static byte[] readAll(InputStream in) throws IOException {
        try (InputStream src = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = src.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static final class DexEntry {
        final int index;
        final byte[] bytes;
        DexEntry(int index, byte[] bytes) {
            this.index = index;
            this.bytes = bytes;
        }
    }

    // ------------------------------------------------------------------
    // Hook callbacks
    // ------------------------------------------------------------------

    void handleGameReady() {
        try {
            drainMainQueue();
            if (!disabled && !readyLogged) {
                readyLogged = true;
                if (log != null) {
                    log.info("Game ready (mods active=" + activeMods.size() + (safeMode ? ", safe mode" : "") + ")");
                }
            }
            if (apiInitialized) {
                SheepApiRuntime.onGameReady();
            }
        } catch (Throwable t) {
            if (log != null) {
                log.error("Game ready handler failed", t);
            }
        }
    }

    void handleFrame() {
        try {
            drainMainQueue();
            if (disabled && "permission".equals(disabledReason) && !restartToastShown) {
                if (platform.hasStoragePermission(activity)) {
                    restartToastShown = true;
                    platform.toast(activity, "已获得存储权限，请重新启动游戏以加载 Mod");
                    platform.logcat("INFO", "Sheep Mobile: storage permission granted; restart the game to load mods");
                }
            }
            if (apiInitialized) {
                SheepApiRuntime.onFrame();
            }
        } catch (Throwable t) {
            if (log != null) {
                log.error("Frame handler failed", t);
            }
        }
    }

    void handleDispose() {
        if (disposed) {
            return;
        }
        disposed = true;
        if (apiInitialized) {
            try {
                SheepApiRuntime.onShutdown();
            } catch (Throwable ignored) {
            }
        }
        if (log != null) {
            log.info("Game dispose: mobile loader shutting down");
            log.close();
        }
    }

    public boolean isMainThread() {
        return Thread.currentThread() == mainThread;
    }

    public void runOnMainThread(Runnable task) {
        if (task == null) {
            throw new NullPointerException("task");
        }
        if (Thread.currentThread() == mainThread) {
            task.run();
        } else {
            mainQueue.add(task);
        }
    }

    private void drainMainQueue() {
        for (int i = 0; i < 10000; i++) {
            Runnable task = mainQueue.poll();
            if (task == null) {
                return;
            }
            try {
                task.run();
            } catch (Throwable t) {
                if (log != null) {
                    log.error("Main-thread task failed: " + t, t);
                }
            }
        }
    }

    FileHandle resolveFile(String path) {
        if (overlay == null) {
            return null;
        }
        try {
            OverlayEngine.ResolvedFile resolved = overlay.resolveEntry(path);
            return OverlayFileHandle.wrap(resolved, path);
        } catch (Throwable t) {
            if (log != null) {
                log.error("Overlay resolution failed for '" + path + "'", t);
            }
            return null;
        }
    }

    /**
     * Rebuilds the overlay from the active mods on disk (dev/data hot reload).
     * Android mods still cannot hot reload DEX bytecode, only overlay/JSON/language data.
     */
    public synchronized boolean reloadOverlays() {
        try {
            if (originalFiles == null) {
                return false;
            }
            List<OverlayEngine.Source> sources = new ArrayList<OverlayEngine.Source>();
            int order = 0;
            for (ModManifest m : activeMods) {
                sources.add(new OverlayEngine.Source(m.id, order++, m.source, m.archive));
            }
            OverlayEngine next = new OverlayEngine(new MobileBaseFileSource(originalFiles),
                    sheepHome.resolve(".sheep").resolve("cache"), sources, log);
            overlay = next;
            if (filesWrapper != null) {
                filesWrapper.setOverlay(next);
            }
            if (log != null) {
                log.info("Reloaded data overlay (" + next.overlayPaths().size() + " target(s))");
            }
            return true;
        } catch (Throwable t) {
            if (log != null) {
                log.error("Overlay reload failed", t);
            }
            return false;
        }
    }

    // ------------------------------------------------------------------
    // Accessors
    // ------------------------------------------------------------------

    public SheepLog log() {
        return log;
    }

    public OverlayEngine overlay() {
        return overlay;
    }

    public Adapter adapter() {
        return adapter;
    }

    public Path sheepHome() {
        return sheepHome;
    }

    public boolean isDisabled() {
        return disabled;
    }

    public boolean filesInstalled() {
        return filesInstalled;
    }

    public ModInfo modInfo(String id) {
        if ("sheep.api".equals(id) && apiInfo != null) {
            return apiInfo;
        }
        return activeInfos.get(id);
    }

    public List<ModInfo> loadedMods() {
        List<ModInfo> out = new ArrayList<ModInfo>();
        if (apiInfo != null) {
            out.add(apiInfo);
        }
        for (ModInfo info : activeInfos.values()) {
            if (apiInfo != null && apiInfo.id().equals(info.id())) {
                continue;
            }
            out.add(info);
        }
        return out;
    }

    public LoaderInfo loaderInfo() {
        final Adapter a = adapter;
        return new LoaderInfo() {
            @Override public String loaderVersion() {
                return Adapter.LOADER_VERSION;
            }
            @Override public String adapterId() {
                return a == null ? ADAPTER_ID : a.adapterId;
            }
            @Override public String gameVersion() {
                return a == null ? GAME_VERSION : a.gameVersion;
            }
            @Override public Path gameRoot() {
                return sheepHome;
            }
            @Override public Path sheepHome() {
                return sheepHome;
            }
        };
    }

    /** Test helper: drop the singleton so a new boot can be exercised in the same JVM. */
    static synchronized void resetForTests() {
        SheepMobileRuntime rt = INSTANCE;
        if (rt != null) {
            if (rt.apiInitialized) {
                try {
                    SheepApiRuntime.onShutdown();
                } catch (Throwable ignored) {
                }
            }
            if (rt.log != null) {
                rt.log.close();
            }
        }
        INSTANCE = null;
        GameHooks.clear();
        GameHooks.setDiagnostics(null);
    }
}
