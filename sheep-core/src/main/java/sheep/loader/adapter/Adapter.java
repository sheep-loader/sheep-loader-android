package sheep.loader.adapter;

import sheep.loader.json.Json;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Version adapter descriptor for one exact original executable. */
public final class Adapter {
    public static final String LOADER_VERSION = "0.9.4";
    public static final String API_VERSION = "0.9.4";
    /**
     * Monotonic numeric build code for update comparisons. Unlike the display
     * version string this is a single increasing number: a larger value always
     * means a newer release (e.g. 0.9.4 -> 904, next release -> 905 or higher).
     */
    public static final long VERSION_CODE = 904L;

    public final String adapterId;
    public final String gameVersion;
    public final String displayName;
    public final String exeSha256;
    public final long exeSize;
    public final String loaderApi;
    public final Map<String, String> classHashes;
    public final List<HookSpec> hooks;

    private Adapter(String adapterId, String gameVersion, String displayName, String exeSha256, long exeSize,
                    String loaderApi, Map<String, String> classHashes, List<HookSpec> hooks) {
        this.adapterId = adapterId;
        this.gameVersion = gameVersion;
        this.displayName = displayName;
        this.exeSha256 = exeSha256;
        this.exeSize = exeSize;
        this.loaderApi = loaderApi;
        this.classHashes = Collections.unmodifiableMap(classHashes);
        this.hooks = Collections.unmodifiableList(hooks);
    }

    public static final class HookSpec {
        public final String id;
        public final String owner;
        public final String method;
        public final String desc;
        public final String at;
        public final String handler;
        public final boolean required;

        HookSpec(String id, String owner, String method, String desc, String at, String handler, boolean required) {
            this.id = id;
            this.owner = owner;
            this.method = method;
            this.desc = desc;
            this.at = at;
            this.handler = handler;
            this.required = required;
        }
    }

    /**
     * Loads the adapter bundled in the loader for the given executable hash.
     * Returns null when this loader build does not support that exact executable.
     */
    public static Adapter forExe(ClassLoader resourceLoader, String exeSha256) {
        String name = "sheep/adapters/" + exeSha256 + ".json";
        try (InputStream in = resourceLoader.getResourceAsStream(name)) {
            if (in == null) {
                return null;
            }
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return fromJson(new String(out.toByteArray(), StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("unable to read adapter " + name + ": " + e.getMessage(), e);
        }
    }

    public static Adapter fromJson(String text) {
        Map<String, Object> root = Json.parseObject(text);
        String adapterId = requiredString(root, "adapterId");
        String gameVersion = Json.asString(root.get("gameVersion"), adapterId);
        String displayName = Json.asString(root.get("displayName"), adapterId);
        String exeSha256 = requiredString(root, "exeSha256");
        long exeSize = root.get("exeSize") instanceof Number ? ((Number) root.get("exeSize")).longValue() : -1L;
        String loaderApi = Json.asString(root.get("loaderApi"), API_VERSION);
        Map<String, Object> classMap = Json.asObject(root.get("classHashes"));
        if (classMap == null || classMap.isEmpty()) {
            throw new IllegalArgumentException("adapter " + adapterId + " has no classHashes");
        }
        Map<String, String> classHashes = new LinkedHashMap<String, String>();
        for (Map.Entry<String, Object> e : classMap.entrySet()) {
            if (!(e.getValue() instanceof String)) {
                throw new IllegalArgumentException("adapter " + adapterId + " has a non-string class hash for " + e.getKey());
            }
            classHashes.put(e.getKey(), (String) e.getValue());
        }
        List<Adapter.HookSpec> hooks = new ArrayList<Adapter.HookSpec>();
        List<Object> hookList = Json.asArray(root.get("hooks"));
        if (hookList != null) {
            for (Object item : hookList) {
                Map<String, Object> h = Json.asObject(item);
                if (h == null) {
                    throw new IllegalArgumentException("adapter " + adapterId + " has a malformed hook entry");
                }
                hooks.add(new Adapter.HookSpec(
                        Json.asString(h.get("id"), "?"),
                        requiredString(h, "class"),
                        requiredString(h, "method"),
                        requiredString(h, "desc"),
                        Json.asString(h.get("at"), "ENTRY"),
                        requiredString(h, "handler"),
                        Json.asBoolean(h.get("required"), false)));
            }
        }
        return new Adapter(adapterId, gameVersion, displayName, exeSha256, exeSize, loaderApi, classHashes, hooks);
    }

    private static String requiredString(Map<String, Object> map, String key) {
        Object v = map.get(key);
        if (!(v instanceof String) || ((String) v).isEmpty()) {
            throw new IllegalArgumentException("adapter is missing string field '" + key + "'");
        }
        return (String) v;
    }

    public List<String> requiredHookIds() {
        List<String> ids = new ArrayList<String>();
        for (HookSpec h : hooks) {
            if (h.required && !ids.contains(h.id)) {
                ids.add(h.id);
            }
        }
        return ids;
    }
}
