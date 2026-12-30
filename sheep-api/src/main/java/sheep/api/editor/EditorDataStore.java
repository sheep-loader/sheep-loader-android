package sheep.api.editor;

import sheep.loader.json.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Stores editor sidecar JSON files under
 * {@code <sheepHome>/.sheep/editor-data/<modId>/<scenarioTag>.json}.
 */
public final class EditorDataStore {
    private static final Object LOCK = new Object();
    private static volatile Path baseDir;

    private EditorDataStore() {
    }

    public static void configure(Path editorDataDir) {
        synchronized (LOCK) {
            baseDir = editorDataDir == null ? null : editorDataDir.toAbsolutePath().normalize();
        }
    }

    public static void configureForTests(Path dir) {
        configure(dir);
    }

    public static Path baseDir() {
        return baseDir;
    }

    static String validateModId(String modId) {
        if (modId == null || modId.trim().isEmpty()) {
            throw new IllegalArgumentException("modId is required");
        }
        String id = modId.trim();
        if (id.indexOf('/') >= 0 || id.indexOf('\\') >= 0 || id.contains("..")
                || id.indexOf(':') >= 0 || id.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("invalid modId: " + modId);
        }
        return id;
    }

    public static String normalizeScenarioTag(String raw) {
        String s = raw == null ? "" : raw.trim();
        if (s.isEmpty()) return "default";
        if (s.length() > 96) {
            s = s.substring(0, 48) + "_" + Integer.toHexString(s.hashCode());
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == '-') {
                sb.append(c);
            } else {
                sb.append('_');
            }
        }
        String out = sb.toString();
        while (out.startsWith(".")) out = "_" + out.substring(1);
        if (out.contains("..")) out = out.replace("..", "__");
        return out.isEmpty() || ".".equals(out) ? "default" : out;
    }

    private static Path fileFor(String modId, String scenarioTag) {
        String mod = validateModId(modId);
        Path root = baseDir;
        if (root == null) {
            throw new IllegalStateException("editor data store is not configured");
        }
        String scenario = normalizeScenarioTag(scenarioTag);
        return root.resolve(mod).resolve(scenario + ".json");
    }

    static Map<String, Object> read(String modId, String scenarioTag) {
        Path file = fileFor(modId, scenarioTag);
        if (!Files.isRegularFile(file)) {
            return new LinkedHashMap<String, Object>();
        }
        try {
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            Map<String, Object> root = Json.parseObject(text);
            if (root == null) return new LinkedHashMap<String, Object>();
            Map<String, Object> data = Json.asObject(root.get("data"));
            Map<String, Object> src = data != null ? data : root;
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.putAll(src);
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("Unable to read editor data for " + modId
                    + " (" + scenarioTag + "): " + e.getMessage(), e);
        }
    }

    static void write(String modId, String scenarioTag, Map<String, Object> data) throws IOException {
        Path file = fileFor(modId, scenarioTag);
        writeFile(file, modId, normalizeScenarioTag(scenarioTag), data);
    }

    private static void writeFile(Path file, String modId, String scenarioTag, Map<String, Object> data) throws IOException {
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("schema", Long.valueOf(1));
        root.put("modId", modId);
        root.put("scenarioTag", scenarioTag);
        Map<String, Object> copy = new LinkedHashMap<String, Object>();
        if (data != null) copy.putAll(data);
        root.put("data", copy);
        byte[] bytes = Json.stringify(root, true).getBytes(StandardCharsets.UTF_8);
        Path temp = file.resolveSibling(file.getFileName().toString() + ".tmp");
        try {
            Files.write(temp, bytes);
            try {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException atomicUnsupported) {
                Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
            }
        }
    }

    static boolean delete(String modId, String scenarioTag) {
        try {
            return Files.deleteIfExists(fileFor(modId, scenarioTag));
        } catch (IOException e) {
            return false;
        }
    }

    static void export(String modId, String scenarioTag, Map<String, Object> data, Path target) {
        if (target == null) throw new IllegalArgumentException("export target is required");
        try {
            writeFile(target.toAbsolutePath().normalize(), modId, normalizeScenarioTag(scenarioTag), data);
        } catch (IOException e) {
            throw new IllegalStateException("Unable to export editor data to " + target + ": " + e.getMessage(), e);
        }
    }

    static Map<String, Object> importFile(Path source, String expectedModId, String expectedScenario) {
        if (source == null || !Files.isRegularFile(source)) {
            throw new IllegalArgumentException("editor data file not found: " + source);
        }
        try {
            String text = new String(Files.readAllBytes(source), StandardCharsets.UTF_8);
            Map<String, Object> root = Json.parseObject(text);
            if (root == null) return new LinkedHashMap<String, Object>();
            Map<String, Object> data = Json.asObject(root.get("data"));
            Map<String, Object> src = data != null ? data : root;
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            out.putAll(src);
            return out;
        } catch (Exception e) {
            throw new IllegalStateException("Unable to import editor data from " + source + ": " + e.getMessage(), e);
        }
    }
}
