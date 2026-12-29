package sheep.loader.mod;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Result of discovering and ordering mods. {@code ordered} is low-to-high priority. */
public final class ModResolution {
    public final List<ModManifest> ordered;
    public final Map<String, String> errors;
    public final List<String> disabledByConfig;
    /** Decrypted logical entries for encrypted mods, keyed by mod id. */
    public final Map<String, Map<String, byte[]>> decryptedEntries;

    public ModResolution(List<ModManifest> ordered, Map<String, String> errors, List<String> disabledByConfig) {
        this(ordered, errors, disabledByConfig, Collections.<String, Map<String, byte[]>>emptyMap());
    }

    public ModResolution(List<ModManifest> ordered, Map<String, String> errors, List<String> disabledByConfig,
                         Map<String, Map<String, byte[]>> decryptedEntries) {
        this.ordered = Collections.unmodifiableList(ordered);
        this.errors = Collections.unmodifiableMap(new LinkedHashMap<String, String>(errors));
        this.disabledByConfig = Collections.unmodifiableList(disabledByConfig);
        Map<String, Map<String, byte[]>> copy = new LinkedHashMap<String, Map<String, byte[]>>();
        if (decryptedEntries != null) {
            for (Map.Entry<String, Map<String, byte[]>> e : decryptedEntries.entrySet()) {
                copy.put(e.getKey(), Collections.unmodifiableMap(new LinkedHashMap<String, byte[]>(e.getValue())));
            }
        }
        this.decryptedEntries = Collections.unmodifiableMap(copy);
    }

    /** Returns decrypted entries for an encrypted mod, or null for normal mods. */
    public Map<String, byte[]> entriesFor(String modId) {
        return modId == null ? null : decryptedEntries.get(modId);
    }
}
