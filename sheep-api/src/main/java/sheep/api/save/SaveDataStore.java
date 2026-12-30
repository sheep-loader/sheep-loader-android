package sheep.api.save;

import sheep.api.SheepApi;
import sheep.api.core.SheepApiRuntime;
import sheep.api.event.SaveDataEvent;
import sheep.loader.json.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Stores mod save data as sidecar JSON files keyed by save slot and mod id:
 * {@code sheep-mod/.sheep/save-data/<slot>/<modId>.json}. Files are preserved
 * while a mod is disabled and reloaded when the same save slot is loaded.
 */
public final class SaveDataStore {
    private static final Object LOCK = new Object();
    private static volatile Path baseDir;
    private static volatile String currentSlot = "default";

    private SaveDataStore() {
    }

    /** Called by SheepApiRuntime during initialization. */
    public static void configure(Path saveDataDir) {
        synchronized (LOCK) {
            baseDir = saveDataDir == null ? null : saveDataDir.toAbsolutePath().normalize();
        }
    }

    public static void configureForTests(Path saveDataDir) {
        configure(saveDataDir);
        setCurrentSlot("default");
    }

    public static Path baseDir() {
        return baseDir;
    }

    public static String currentSlot() {
        return currentSlot;
    }

    public static String normalizeSlot(String raw) {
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

    public static void setCurrentSlot(String slotKey) {
        String next = normalizeSlot(slotKey);
        synchronized (LOCK) {
            if (!next.equals(currentSlot)) {
                currentSlot = next;
                SaveData.invalidateAllSlots();
            }
        }
    }

    static void validateModId(String modId) {
        if (modId == null || modId.trim().isEmpty()) {
            throw new IllegalArgumentException("modId is required");
        }
        String id = modId.trim();
        if (id.indexOf('/') >= 0 || id.indexOf('\\') >= 0 || id.contains("..")
                || id.indexOf(':') >= 0 || id.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("invalid modId: " + modId);
        }
    }

    static List<String> registeredModIds() {
        return SaveData.registeredModIds();
    }

    static Path fileFor(String modId, String slotKey) {
        validateModId(modId);
        Path root = baseDir;
        if (root == null) {
            throw new IllegalStateException("save data store is not configured");
        }
        String slot = normalizeSlot(slotKey);
        return root.resolve(slot).resolve(modId.trim() + ".json");
    }

    static Map<String, Object> read(String modId, String slotKey) {
        Path file = fileFor(modId, slotKey);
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
            throw new IllegalStateException("Unable to read save data for " + modId + " (" + slotKey + "): " + e.getMessage(), e);
        }
    }

    static void write(String modId, String slotKey, Map<String, Object> data) throws IOException {
        Path file = fileFor(modId, slotKey);
        if (file.getParent() != null) Files.createDirectories(file.getParent());
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("schema", Long.valueOf(1));
        root.put("modId", modId.trim());
        root.put("slotKey", normalizeSlot(slotKey));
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

    static boolean delete(String modId, String slotKey) {
        try {
            return Files.deleteIfExists(fileFor(modId, slotKey));
        } catch (IOException e) {
            return false;
        }
    }

    public static void onSaveBefore(String slotKey) {
        if (slotKey != null && !slotKey.trim().isEmpty()) {
            setCurrentSlot(slotKey);
        }
        String slot = currentSlot();
        for (String modId : registeredModIds()) {
            fire(SaveDataEvent.Stage.BEFORE_SAVE, modId, slot, null);
        }
    }

    public static void onSaveAfter(String slotKey) {
        if (slotKey != null && !slotKey.trim().isEmpty()) {
            setCurrentSlot(slotKey);
        }
        String slot = currentSlot();
        for (String modId : registeredModIds()) {
            try {
                SaveData data = SaveData.forMod(modId);
                data.flushInternal();
                fire(SaveDataEvent.Stage.SAVE_SUCCESS, modId, slot, null);
            } catch (Throwable t) {
                fire(SaveDataEvent.Stage.SAVE_FAILURE, modId, slot, t);
            }
        }
    }

    public static void onSaveFailed(Throwable error) {
        String slot = currentSlot();
        for (String modId : registeredModIds()) {
            fire(SaveDataEvent.Stage.SAVE_FAILURE, modId, slot, error);
        }
    }

    public static void onLoadComplete(String saveKey) {
        if (saveKey != null && !saveKey.trim().isEmpty()) {
            setCurrentSlot(saveKey);
        }
        SaveData.invalidateAllSlots();
        String slot = currentSlot();
        for (String modId : registeredModIds()) {
            fire(SaveDataEvent.Stage.LOAD_COMPLETE, modId, slot, null);
        }
    }

    private static void fire(SaveDataEvent.Stage stage, String modId, String slot, Throwable error) {
        if (SheepApiRuntime.get() == null) return;
        try {
            SaveDataEvent event = new SaveDataEvent(stage, modId, slot, error);
            SheepApi.events().post(event);
        } catch (Throwable ignored) {
        }
    }

    public static List<String> slots() {
        Path root = baseDir;
        if (root == null || !Files.isDirectory(root)) return Collections.emptyList();
        List<String> out = new ArrayList<String>();
        try (java.nio.file.DirectoryStream<Path> stream = Files.newDirectoryStream(root)) {
            for (Path p : stream) {
                if (Files.isDirectory(p)) out.add(p.getFileName().toString());
            }
        } catch (IOException ignored) {
        }
        Collections.sort(out);
        return out;
    }
}
