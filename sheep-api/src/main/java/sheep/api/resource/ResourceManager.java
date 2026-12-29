package sheep.api.resource;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Reads resources from the mod classpath (all code mod jars share the system
 * classloader) or from game files through the overlay-aware Gdx.files wrapper.
 */
public final class ResourceManager {
    public static final ResourceManager INSTANCE = new ResourceManager();

    private ResourceManager() {
    }

    public byte[] readClasspathBytes(String path) {
        if (path == null || path.startsWith("/")) {
            throw new IllegalArgumentException("classpath resource must be a relative path");
        }
        InputStream in = ResourceManager.class.getClassLoader().getResourceAsStream(path);
        if (in == null) {
            throw new IllegalArgumentException("classpath resource not found: " + path);
        }
        try {
            try {
                return readAll(in);
            } finally {
                in.close();
            }
        } catch (IOException e) {
            throw new IllegalStateException("failed reading classpath resource " + path + ": " + e.getMessage(), e);
        }
    }

    public String readClasspathUtf8(String path) {
        return new String(readClasspathBytes(path), StandardCharsets.UTF_8);
    }

    public boolean classpathExists(String path) {
        return path != null && !path.startsWith("/")
                && ResourceManager.class.getClassLoader().getResource(path) != null;
    }

    /**
     * Reads a resource from a specific mod's jar/directory, isolated from other
     * mods that share the system classloader. Returns null when absent.
     */
    public byte[] readModBytes(String modId, String path) {
        if (modId == null || modId.trim().isEmpty()) {
            throw new IllegalArgumentException("mod id is required");
        }
        String normalized = normalizeResourcePath(path);
        sheep.api.core.SheepApiRuntime rt = sheep.api.core.SheepApiRuntime.get();
        if (rt == null) {
            throw new IllegalStateException("Sheep API is not initialized");
        }
        sheep.loader.api.ModInfo info = rt.context().modInfo(modId);
        if (info == null) {
            return null;
        }
        try {
            return readFromSource(info, normalized);
        } catch (IOException e) {
            throw new IllegalStateException("failed reading resource " + normalized + " from mod " + modId + ": " + e.getMessage(), e);
        }
    }

    public String readModUtf8(String modId, String path) {
        byte[] bytes = readModBytes(modId, path);
        if (bytes == null) {
            throw new IllegalArgumentException("mod resource not found: " + modId + ":" + path);
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    public boolean modResourceExists(String modId, String path) {
        try {
            return readModBytes(modId, path) != null;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String normalizeResourcePath(String path) {
        if (path == null || path.trim().isEmpty()) {
            throw new IllegalArgumentException("resource path is required");
        }
        if (path.startsWith("/") || path.startsWith("\\")) {
            throw new IllegalArgumentException("resource path must be relative: " + path);
        }
        String normalized = path.replace('\\', '/');
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("resource path is required");
        }
        for (String part : normalized.split("/")) {
            if ("..".equals(part) || ".".equals(part) || part.isEmpty()) {
                throw new IllegalArgumentException("invalid resource path: " + path);
            }
        }
        return normalized;
    }

    private static byte[] readFromSource(sheep.loader.api.ModInfo info, String normalized) throws IOException {
        java.nio.file.Path source = info.source();
        if (source == null) {
            return null;
        }
        if (info.archive()) {
            if (!java.nio.file.Files.isRegularFile(source)) {
                return null;
            }
            try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(source.toFile())) {
                java.util.zip.ZipEntry entry = zip.getEntry(normalized);
                if (entry == null || entry.isDirectory()) {
                    return null;
                }
                try (InputStream in = zip.getInputStream(entry)) {
                    return readAll(in);
                }
            }
        }
        if (!java.nio.file.Files.isDirectory(source)) {
            return null;
        }
        java.nio.file.Path root = source.toAbsolutePath().normalize();
        java.nio.file.Path file = root.resolve(normalized).normalize();
        if (!file.startsWith(root) || !java.nio.file.Files.isRegularFile(file)) {
            return null;
        }
        return java.nio.file.Files.readAllBytes(file);
    }

    /** Reads a game-relative file through Gdx.files (overlay-aware). */
    public byte[] readGameBytes(String gameRelativePath) {
        if (Gdx.files == null) {
            throw new IllegalStateException("Gdx.files is not available yet");
        }
        FileHandle handle = Gdx.files.internal(gameRelativePath);
        return handle.readBytes();
    }

    public String readGameUtf8(String gameRelativePath) {
        return new String(readGameBytes(gameRelativePath), StandardCharsets.UTF_8);
    }

    public boolean gameFileExists(String gameRelativePath) {
        return Gdx.files != null && Gdx.files.internal(gameRelativePath).exists();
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
}
