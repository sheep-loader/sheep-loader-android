package sheep.api.core;

import sheep.loader.json.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/** Small typed JSON configuration stored in the mod's config directory. */
public final class ModConfig {
    private final Path file;
    private final Map<String, Object> data;

    private ModConfig(Path file, Map<String, Object> data) {
        this.file = file;
        this.data = data;
    }

    public static ModConfig load(Path configDir, String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) {
            throw new IllegalArgumentException("config fileName is required");
        }
        String name = fileName.trim();
        if (name.startsWith("/") || name.startsWith("\\") || name.contains("/") || name.contains("\\")
                || name.contains("..") || name.indexOf('\0') >= 0 || name.indexOf(':') >= 0) {
            throw new IllegalArgumentException("invalid config fileName: " + fileName);
        }
        Path dir = configDir.toAbsolutePath().normalize();
        Path file = dir.resolve(name).normalize();
        if (!dir.equals(file.getParent())) {
            throw new IllegalArgumentException("invalid config fileName: " + fileName);
        }
        return load(file);
    }

    public static ModConfig load(Path file) {
        Map<String, Object> data = new LinkedHashMap<String, Object>();
        if (Files.isRegularFile(file)) {
            try {
                Map<String, Object> parsed = Json.parseObject(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
                if (parsed != null) {
                    data.putAll(parsed);
                }
            } catch (Exception ignored) {
                // Invalid config falls back to defaults; save() will overwrite it.
            }
        }
        return new ModConfig(file, data);
    }

    public Path file() {
        return file;
    }

    public Map<String, Object> data() {
        return data;
    }

    public String getString(String key, String fallback) {
        Object v = data.get(key);
        return v instanceof String ? (String) v : fallback;
    }

    public int getInt(String key, int fallback) {
        Object v = data.get(key);
        return v instanceof Number ? ((Number) v).intValue() : fallback;
    }

    public long getLong(String key, long fallback) {
        Object v = data.get(key);
        return v instanceof Number ? ((Number) v).longValue() : fallback;
    }

    public double getDouble(String key, double fallback) {
        Object v = data.get(key);
        return v instanceof Number ? ((Number) v).doubleValue() : fallback;
    }

    public boolean getBoolean(String key, boolean fallback) {
        Object v = data.get(key);
        return v instanceof Boolean ? (Boolean) v : fallback;
    }

    public ModConfig set(String key, Object value) {
        if (value == null) {
            data.remove(key);
        } else {
            data.put(key, value);
        }
        return this;
    }

    /**
     * Saves the config as pretty JSON. Throws {@link IllegalStateException} on
     * I/O failure instead of silently losing data.
     */
    public ModConfig save() {
        try {
            if (file.getParent() != null) {
                Files.createDirectories(file.getParent());
            }
            Files.write(file, Json.stringify(data, true).getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException("Unable to save config " + file + ": " + e.getMessage(), e);
        }
        return this;
    }

    /** Like {@link #save()} but returns false instead of throwing. */
    public boolean trySave() {
        try {
            save();
            return true;
        } catch (IllegalStateException e) {
            return false;
        }
    }
}
