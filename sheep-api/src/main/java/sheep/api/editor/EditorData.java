package sheep.api.editor;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-mod, per-scenario editor sidecar data. Files live outside normal save
 * slots so editing metadata survives game reloads and mod disable/enable.
 */
public final class EditorData {
    private static final Map<String, EditorData> INSTANCES = new LinkedHashMap<String, EditorData>();

    private final String modId;
    private final String scenarioTag;
    private Map<String, Object> data = new LinkedHashMap<String, Object>();
    private boolean loaded;
    private boolean dirty;

    private EditorData(String modId, String scenarioTag) {
        this.modId = modId;
        this.scenarioTag = scenarioTag;
    }

    public static EditorData forMod(String modId, String scenarioTag) {
        String mod = EditorDataStore.validateModId(modId);
        String scenario = EditorDataStore.normalizeScenarioTag(scenarioTag);
        String key = mod + "\n" + scenario;
        synchronized (INSTANCES) {
            EditorData ed = INSTANCES.get(key);
            if (ed == null) {
                ed = new EditorData(mod, scenario);
                INSTANCES.put(key, ed);
            }
            return ed;
        }
    }

    public static EditorData forCurrent(String modId) {
        return forMod(modId, ScenarioEditor.INSTANCE.scenarioTag());
    }

    public static void clearInstancesForTests() {
        synchronized (INSTANCES) {
            INSTANCES.clear();
        }
    }

    public String modId() {
        return modId;
    }

    public String scenarioTag() {
        return scenarioTag;
    }

    private synchronized void ensureLoaded() {
        if (loaded) return;
        data = EditorDataStore.read(modId, scenarioTag);
        loaded = true;
        dirty = false;
    }

    public synchronized Map<String, Object> snapshot() {
        ensureLoaded();
        return Collections.unmodifiableMap(new LinkedHashMap<String, Object>(data));
    }

    public synchronized List<String> keys() {
        ensureLoaded();
        List<String> out = new ArrayList<String>(data.keySet());
        Collections.sort(out);
        return out;
    }

    public synchronized boolean containsKey(String key) {
        ensureLoaded();
        return data.containsKey(key);
    }

    public synchronized Object get(String key, Object fallback) {
        ensureLoaded();
        Object v = data.get(key);
        return v == null ? fallback : v;
    }

    public synchronized String getString(String key, String fallback) {
        ensureLoaded();
        Object v = data.get(key);
        return v instanceof String ? (String) v : fallback;
    }

    public synchronized int getInt(String key, int fallback) {
        ensureLoaded();
        Object v = data.get(key);
        return v instanceof Number ? ((Number) v).intValue() : fallback;
    }

    public synchronized long getLong(String key, long fallback) {
        ensureLoaded();
        Object v = data.get(key);
        return v instanceof Number ? ((Number) v).longValue() : fallback;
    }

    public synchronized double getDouble(String key, double fallback) {
        ensureLoaded();
        Object v = data.get(key);
        return v instanceof Number ? ((Number) v).doubleValue() : fallback;
    }

    public synchronized boolean getBoolean(String key, boolean fallback) {
        ensureLoaded();
        Object v = data.get(key);
        return v instanceof Boolean ? (Boolean) v : fallback;
    }

    public synchronized EditorData set(String key, Object value) {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalArgumentException("editor data key is required");
        }
        ensureLoaded();
        if (value == null) {
            data.remove(key.trim());
        } else {
            data.put(key.trim(), value);
        }
        dirty = true;
        return this;
    }

    public synchronized Object remove(String key) {
        ensureLoaded();
        Object removed = data.remove(key);
        if (removed != null) dirty = true;
        return removed;
    }

    public synchronized void clear() {
        ensureLoaded();
        if (!data.isEmpty()) {
            data.clear();
            dirty = true;
        }
    }

    public synchronized boolean isDirty() {
        ensureLoaded();
        return dirty;
    }

    /** Writes the scenario sidecar atomically. */
    public synchronized EditorData save() {
        ensureLoaded();
        try {
            EditorDataStore.write(modId, scenarioTag, data);
            dirty = false;
            return this;
        } catch (Exception e) {
            throw new IllegalStateException("Unable to save editor data for " + modId
                    + " (" + scenarioTag + "): " + e.getMessage(), e);
        }
    }

    public synchronized boolean trySave() {
        try {
            save();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Re-reads this scenario sidecar from disk, replacing unsaved in-memory changes. */
    public synchronized EditorData reload() {
        data = EditorDataStore.read(modId, scenarioTag);
        loaded = true;
        dirty = false;
        return this;
    }

    /** Loads another scenario tag from disk into memory without changing save slots. */
    public synchronized EditorData load(String otherScenarioTag) {
        String other = EditorDataStore.normalizeScenarioTag(otherScenarioTag);
        data = EditorDataStore.read(modId, other);
        loaded = true;
        dirty = false;
        return this;
    }

    /** Saves current data and copies it to another scenario tag under the same mod id. */
    public synchronized EditorData copyTo(String targetScenarioTag) {
        ensureLoaded();
        String target = EditorDataStore.normalizeScenarioTag(targetScenarioTag);
        try {
            EditorDataStore.write(modId, target, data);
        } catch (Exception e) {
            throw new IllegalStateException("Unable to copy editor data to " + target + ": " + e.getMessage(), e);
        }
        return this;
    }

    /** Exports current data as a standalone JSON sidecar file. */
    public synchronized void exportTo(java.nio.file.Path target) {
        ensureLoaded();
        EditorDataStore.export(modId, scenarioTag, data, target);
    }

    /** Replaces in-memory data from an exported JSON sidecar (call save() to persist). */
    public synchronized EditorData importFrom(java.nio.file.Path source) {
        data = EditorDataStore.importFile(source, modId, scenarioTag);
        loaded = true;
        dirty = true;
        return this;
    }

    public synchronized boolean delete() {
        ensureLoaded();
        boolean deleted = EditorDataStore.delete(modId, scenarioTag);
        data.clear();
        dirty = false;
        return deleted;
    }

    /** Downloads no code, only the summary used by documentation/tests. */
    public synchronized String summary() {
        ensureLoaded();
        return "mod=" + modId + ", scenario=" + scenarioTag + ", keys=" + data.size() + ", dirty=" + dirty;
    }
}
