package sheep.api.save;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-mod sidecar save data. Data is keyed by the current save slot and stored
 * separately for each mod id, so disabling a mod does not delete its data.
 */
public final class SaveData {
    private static final Map<String, SaveData> INSTANCES = new LinkedHashMap<String, SaveData>();

    private final String modId;
    private Map<String, Object> data = new LinkedHashMap<String, Object>();
    private String loadedSlot;
    private boolean dirty;

    private SaveData(String modId) {
        this.modId = modId;
    }

    public static SaveData forMod(String modId) {
        SaveDataStore.validateModId(modId);
        String id = modId.trim();
        synchronized (INSTANCES) {
            SaveData sd = INSTANCES.get(id);
            if (sd == null) {
                sd = new SaveData(id);
                INSTANCES.put(id, sd);
            }
            return sd;
        }
    }

    static List<String> registeredModIds() {
        synchronized (INSTANCES) {
            return new ArrayList<String>(INSTANCES.keySet());
        }
    }

    static void invalidateAllSlots() {
        synchronized (INSTANCES) {
            for (SaveData sd : INSTANCES.values()) {
                sd.loadedSlot = null;
                sd.dirty = false;
                sd.data = new LinkedHashMap<String, Object>();
            }
        }
    }

    public static void clearInstancesForTests() {
        synchronized (INSTANCES) {
            INSTANCES.clear();
        }
    }

    public String modId() {
        return modId;
    }

    private synchronized void ensureLoaded() {
        String slot = SaveDataStore.currentSlot();
        if (loadedSlot == null || !loadedSlot.equals(slot)) {
            data = SaveDataStore.read(modId, slot);
            loadedSlot = slot;
            dirty = false;
        }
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

    public synchronized SaveData set(String key, Object value) {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalArgumentException("save data key is required");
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
        return dirty;
    }

    public synchronized String loadedSlot() {
        ensureLoaded();
        return loadedSlot;
    }

    /** Writes the current slot's sidecar data atomically. */
    public synchronized SaveData flush() {
        ensureLoaded();
        try {
            SaveDataStore.write(modId, loadedSlot, data);
            dirty = false;
            return this;
        } catch (Exception e) {
            throw new IllegalStateException("Unable to save mod data for " + modId + ": " + e.getMessage(), e);
        }
    }

    public synchronized boolean tryFlush() {
        try {
            flush();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    void flushInternal() throws Exception {
        ensureLoaded();
        SaveDataStore.write(modId, loadedSlot, data);
        dirty = false;
    }

    /** Forces a reload from disk for the current save slot. */
    public synchronized SaveData reload() {
        loadedSlot = null;
        ensureLoaded();
        return this;
    }

    /** Deletes the current slot's sidecar file and clears in-memory data. */
    public synchronized boolean deleteCurrentSlot() {
        ensureLoaded();
        boolean deleted = SaveDataStore.delete(modId, loadedSlot);
        data.clear();
        dirty = false;
        return deleted;
    }
}
