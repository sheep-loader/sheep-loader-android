package sheep.mobile;

import sheep.loader.api.LoaderContext;
import sheep.loader.api.LoaderInfo;
import sheep.loader.api.ModInfo;
import sheep.loader.api.SheepLogger;
import sheep.loader.mod.ModManifest;
import sheep.loader.util.EmbeddedCode;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Per-mod context handed to DEX mod initializers. */
public final class MobileLoaderContext implements LoaderContext, SheepLogger {
    private final SheepMobileRuntime runtime;
    private final ModInfo modInfo;
    private final ModManifest manifest;
    private final Map<String, byte[]> decryptedEntries;
    private final Path configDir;
    private ClassLoader embeddedLoader;

    MobileLoaderContext(SheepMobileRuntime runtime, ModInfo modInfo) {
        this(runtime, modInfo, null, null);
    }

    MobileLoaderContext(SheepMobileRuntime runtime, ModInfo modInfo, ModManifest manifest) {
        this(runtime, modInfo, manifest, null);
    }

    MobileLoaderContext(SheepMobileRuntime runtime, ModInfo modInfo, ModManifest manifest,
                        Map<String, byte[]> decryptedEntries) {
        this.runtime = runtime;
        this.modInfo = modInfo;
        this.manifest = manifest;
        this.decryptedEntries = decryptedEntries;
        Path dir = runtime.sheepHome().resolve(".sheep").resolve("config").resolve(modInfo.id());
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            runtime.log().warn("Unable to create config dir for " + modInfo.id() + ": " + e.getMessage());
        }
        this.configDir = dir;
    }

    @Override
    public ModInfo mod() {
        return modInfo;
    }

    @Override
    public SheepLogger logger() {
        return this;
    }

    @Override
    public Path configDir() {
        return configDir;
    }

    @Override
    public boolean isMainThread() {
        return runtime.isMainThread();
    }

    @Override
    public byte[] readResource(String relativePath) throws IOException {
        if (relativePath == null) {
            throw new IllegalArgumentException("resource path is required");
        }
        if (relativePath.startsWith("/") || relativePath.startsWith("\\")) {
            throw new IllegalArgumentException("resource path must be relative: " + relativePath);
        }
        String normalized = relativePath.replace('\\', '/');
        if (normalized.isEmpty()) {
            return null;
        }
        for (String part : normalized.split("/")) {
            if ("..".equals(part) || ".".equals(part) || part.isEmpty()) {
                throw new IllegalArgumentException("invalid resource path: " + relativePath);
            }
        }
        if (decryptedEntries != null) {
            byte[] decrypted = decryptedEntries.get(normalized);
            if (decrypted != null) {
                return decrypted.clone();
            }
        }
        Path source = modInfo.source();
        if (source == null) {
            return null;
        }
        if (modInfo.archive()) {
            if (!Files.isRegularFile(source)) {
                return null;
            }
            try (ZipFile zip = new ZipFile(source.toFile())) {
                ZipEntry entry = zip.getEntry(normalized);
                if (entry == null || entry.isDirectory()) {
                    return null;
                }
                try (InputStream in = zip.getInputStream(entry)) {
                    return readAll(in);
                }
            }
        }
        if (!Files.isDirectory(source)) {
            return null;
        }
        Path root = source.toAbsolutePath().normalize();
        Path file = root.resolve(normalized).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            return null;
        }
        return Files.readAllBytes(file);
    }

    @Override
    public boolean hasEmbeddedCode() {
        return manifest != null && manifest.embeddedDex != null;
    }

    @Override
    public Object runEmbeddedCode(String... args) throws Exception {
        if (manifest == null || manifest.embeddedDex == null) {
            throw new IllegalStateException("mod " + modInfo.id() + " did not declare embeddedCode.dex in mod.json");
        }
        byte[] bytes = readResource(manifest.embeddedDex);
        if (bytes == null) {
            throw new java.io.FileNotFoundException("embedded dex not found: " + manifest.embeddedDex);
        }
        if (bytes.length < 8 || bytes[0] != 'd' || bytes[1] != 'e' || bytes[2] != 'x' || bytes[3] != '\n') {
            throw new IllegalArgumentException("embeddedCode.dex is not a DEX file: " + manifest.embeddedDex);
        }
        ClassLoader loader;
        synchronized (this) {
            if (embeddedLoader == null) {
                embeddedLoader = runtime.loadEmbeddedDex(modInfo.id(), bytes);
            }
            loader = embeddedLoader;
        }
        runtime.log().info(prefix() + "running embedded dex " + manifest.embeddedDex);
        try {
            return EmbeddedCode.invoke(loader, manifest.embeddedEntry, manifest.embeddedMethod, args);
        } catch (Exception e) {
            runtime.log().error(prefix() + "embedded dex failed: " + manifest.embeddedDex, e);
            throw e;
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    @Override
    public LoaderInfo loader() {
        return runtime.loaderInfo();
    }

    @Override
    public boolean reloadData() {
        return runtime.reloadOverlays();
    }

    @Override
    public void runOnMainThread(Runnable task) {
        runtime.runOnMainThread(task);
    }

    @Override
    public boolean isModLoaded(String id) {
        return runtime.modInfo(id) != null;
    }

    @Override
    public ModInfo modInfo(String id) {
        return runtime.modInfo(id);
    }

    @Override
    public List<ModInfo> loadedMods() {
        return runtime.loadedMods();
    }

    private String prefix() {
        return "[mod:" + modInfo.id() + "] ";
    }

    @Override
    public void info(String message) {
        runtime.log().info(prefix() + message);
    }

    @Override
    public void warn(String message) {
        runtime.log().warn(prefix() + message);
    }

    @Override
    public void error(String message) {
        runtime.log().error(prefix() + message);
    }

    @Override
    public void error(String message, Throwable cause) {
        runtime.log().error(prefix() + message, cause);
    }
}
