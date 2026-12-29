package sheep.loader.mod;

import sheep.loader.json.Json;
import sheep.loader.util.SemVer;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Parsed {@code mod.json} plus the package location on disk. */
public final class ModManifest {
    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9][a-z0-9_.-]{1,63}");

    public final String id;
    public final String name;
    /** Optional author/publisher display name from mod.json; identity is bound by signature fingerprint. */
    public final String author;
    public final String version;
    public final String loaderApi;
    public final List<String> gameVersions;
    public final Map<String, String> dependencies;
    /** Declarative conflicts: target mod id -> SemVer range (empty range means any version). */
    public final Map<String, String> conflicts;
    public final List<String> loadAfter;
    public final String mainClass;
    public final List<String> mixins;
    /** Optional opt-in embedded code declaration; files are never executed automatically. */
    public final String embeddedJar;
    public final String embeddedDex;
    public final String embeddedEntry;
    public final String embeddedMethod;
    /** Optional encrypted archive declaration; decrypted by the sheep.crypto mod before overlay/code loading. */
    public final EncryptedArchive encryptedArchive;
    /** Optional raw metadata flag used by the 8218 easter egg; only meaningful with name "8218". */
    public final boolean rainfall;
    public final int priority;
    public final Path source;
    public final boolean archive;
    public final List<Path> codeJars;

    /** Parsed {@code encryptedArchive} block in an outer encrypted mod manifest. */
    public static final class EncryptedArchive {
        public final String path;
        public final String format;
        public final String keyId;
        public final String keyMode;
        public final String wrappedKey;
        public final String ephemeralPublicKey;
        public final String keySalt;
        public final String serverUrl;
        public final String clientToken;
        public final String expectedServerToken;

        EncryptedArchive(String path, String format, String keyId, String keyMode,
                         String wrappedKey, String ephemeralPublicKey, String keySalt,
                         String serverUrl, String clientToken, String expectedServerToken) {
            this.path = path;
            this.format = format;
            this.keyId = keyId;
            this.keyMode = keyMode;
            this.wrappedKey = wrappedKey;
            this.ephemeralPublicKey = ephemeralPublicKey;
            this.keySalt = keySalt;
            this.serverUrl = serverUrl;
            this.clientToken = clientToken;
            this.expectedServerToken = expectedServerToken;
        }
    }

    private ModManifest(String id, String name, String author, String version, String loaderApi, List<String> gameVersions,
                        Map<String, String> dependencies, Map<String, String> conflicts, List<String> loadAfter,
                        String mainClass, List<String> mixins,
                        String embeddedJar, String embeddedDex, String embeddedEntry, String embeddedMethod,
                        EncryptedArchive encryptedArchive,
                        boolean rainfall, int priority, Path source, boolean archive, List<Path> codeJars) {
        this.id = id;
        this.name = name;
        this.author = author;
        this.version = version;
        this.loaderApi = loaderApi;
        this.gameVersions = Collections.unmodifiableList(gameVersions);
        this.dependencies = Collections.unmodifiableMap(dependencies);
        this.conflicts = Collections.unmodifiableMap(conflicts);
        this.loadAfter = Collections.unmodifiableList(loadAfter);
        this.mainClass = mainClass;
        this.mixins = Collections.unmodifiableList(mixins);
        this.embeddedJar = embeddedJar;
        this.embeddedDex = embeddedDex;
        this.embeddedEntry = embeddedEntry;
        this.embeddedMethod = embeddedMethod;
        this.encryptedArchive = encryptedArchive;
        this.rainfall = rainfall;
        this.priority = priority;
        this.source = source;
        this.archive = archive;
        this.codeJars = Collections.unmodifiableList(codeJars);
    }

    public boolean hasEntrypoint() {
        return mainClass != null;
    }

    public boolean hasMixins() {
        return !mixins.isEmpty();
    }

    /** True when the manifest explicitly declared an embedded jar/dex capability. */
    public boolean hasEmbeddedCode() {
        return embeddedJar != null || embeddedDex != null;
    }

    /** True when this mod package carries an encrypted archive handled by sheep.crypto. */
    public boolean hasEncryptedArchive() {
        return encryptedArchive != null;
    }

    public boolean hasCodeJars() {
        return !codeJars.isEmpty();
    }

    /** True when the package carries an entrypoint, Mixin configs or lib/*.jar code. */
    public boolean hasCode() {
        return hasEntrypoint() || hasMixins() || (!archive && hasCodeJars());
    }

    /** Jars that must be visible on the system classloader (code jars of code mods). */
    public List<Path> classpathJars() {
        if (!hasCode()) {
            return Collections.emptyList();
        }
        return codeJars;
    }

    public static ModManifest parse(Path source, boolean archive, String text) throws IOException {
        Map<String, Object> root;
        try {
            root = Json.parseObject(text);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("invalid mod.json: " + e.getMessage());
        }
        String id = requiredString(root, "id");
        if (!ID_PATTERN.matcher(id).matches()) {
            throw new IllegalArgumentException("invalid mod id '" + id + "' (expected lowercase letters, digits, '_', '-', '.'; 2-64 chars)");
        }
        if (id.contains("..")) {
            throw new IllegalArgumentException("mod id must not contain '..'");
        }
        String name = Json.asString(root.get("name"), id);
        String author = optionalString(root.get("author"), null, "author");
        if (author != null && author.isEmpty()) {
            author = null;
        }
        String version = requiredString(root, "version");
        try {
            SemVer.Version.parse(version);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("invalid mod version '" + version + "'");
        }
        String loaderApi = Json.asString(root.get("loaderApi"), "*");
        List<String> game = stringList(root.get("game"), Collections.<String>singletonList("*"));
        Map<String, String> deps = stringMap(root.get("dependencies"));
        Map<String, String> conflicts = parseConflicts(root.get("conflicts"), id);
        List<String> after = stringList(root.get("loadAfter"), Collections.<String>emptyList());
        Map<String, Object> entrypoints = Json.asObject(root.get("entrypoints"));
        String mainClass = null;
        if (entrypoints != null) {
            mainClass = Json.asString(entrypoints.get("main"), null);
            if (mainClass != null && mainClass.trim().isEmpty()) {
                mainClass = null;
            }
        }
        List<String> mixins = new ArrayList<String>();
        Object rawMixins = root.get("mixins");
        if (rawMixins instanceof String) {
            mixins.add((String) rawMixins);
        } else if (rawMixins != null) {
            mixins.addAll(stringList(rawMixins, Collections.<String>emptyList()));
        }
        for (String cfg : mixins) {
            String n = cfg == null ? "" : cfg.trim();
            if (n.isEmpty() || n.startsWith("/") || n.contains("..") || !n.endsWith(".json")) {
                throw new IllegalArgumentException("invalid mixin config name '" + cfg + "'");
            }
        }
        int priority = 0;
        Object p = root.get("priority");
        if (p instanceof Number) {
            priority = ((Number) p).intValue();
        } else if (p != null) {
            throw new IllegalArgumentException("'priority' must be a number");
        }
        String embeddedJar = null;
        String embeddedDex = null;
        String embeddedEntry = null;
        String embeddedMethod = "main";
        Object rawEmbedded = root.get("embeddedCode");
        if (rawEmbedded != null) {
            Map<String, Object> embedded = Json.asObject(rawEmbedded);
            if (embedded == null) {
                throw new IllegalArgumentException("'embeddedCode' must be an object");
            }
            embeddedJar = embeddedPath(embedded.get("jar"), ".jar", "embeddedCode.jar");
            embeddedDex = embeddedPath(embedded.get("dex"), ".dex", "embeddedCode.dex");
            if (embeddedJar == null && embeddedDex == null) {
                throw new IllegalArgumentException("'embeddedCode' requires a 'jar' or 'dex' path");
            }
            Object rawEntry = embedded.get("entry");
            if (rawEntry != null) {
                if (!(rawEntry instanceof String) || ((String) rawEntry).trim().isEmpty()) {
                    throw new IllegalArgumentException("'embeddedCode.entry' must be a non-empty class name");
                }
                String entry = ((String) rawEntry).trim();
                if (!entry.matches("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*")) {
                    throw new IllegalArgumentException("invalid 'embeddedCode.entry' class name '" + entry + "'");
                }
                embeddedEntry = entry;
            }
            Object rawMethod = embedded.get("method");
            if (rawMethod != null) {
                if (!(rawMethod instanceof String) || ((String) rawMethod).trim().isEmpty()) {
                    throw new IllegalArgumentException("'embeddedCode.method' must be a non-empty method name");
                }
                String method = ((String) rawMethod).trim();
                if (!method.matches("[A-Za-z_$][A-Za-z0-9_$]*")) {
                    throw new IllegalArgumentException("invalid 'embeddedCode.method' name '" + method + "'");
                }
                embeddedMethod = method;
            }
            if (embeddedDex != null && embeddedEntry == null) {
                throw new IllegalArgumentException("'embeddedCode.dex' requires 'embeddedCode.entry' class name");
            }
        }
        EncryptedArchive encryptedArchive = parseEncryptedArchive(root.get("encryptedArchive"));
        boolean rainfall = hasRainfallFlag(root);

        List<Path> codeJars = new ArrayList<Path>();
        if (archive) {
            codeJars.add(source);
        } else {
            Path lib = source.resolve("lib");
            if (Files.isDirectory(lib)) {
                List<Path> jars = new ArrayList<Path>();
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(lib, "*.jar")) {
                    for (Path jar : stream) {
                        if (!Files.isRegularFile(jar)) {
                            continue;
                        }
                        String rel = source.relativize(jar).toString().replace('\\', '/');
                        // Explicit embeddedCode.jar is loaded lazily by the owning mod, never auto-added to classpath.
                        if (embeddedJar != null && embeddedJar.equals(rel)) {
                            continue;
                        }
                        jars.add(jar);
                    }
                }
                Collections.sort(jars);
                codeJars.addAll(jars);
            }
        }
        Map<String, Object> metadata = Json.asObject(root.get("metadata"));
        if (!rainfall && metadata != null) {
            rainfall = hasRainfallFlag(metadata);
        }
        return new ModManifest(id, name, author, version, loaderApi, game, deps, conflicts, after, mainClass, mixins,
                embeddedJar, embeddedDex, embeddedEntry, embeddedMethod, encryptedArchive,
                rainfall, priority, source, archive, codeJars);
    }

    private static EncryptedArchive parseEncryptedArchive(Object raw) {
        if (raw == null) {
            return null;
        }
        Map<String, Object> obj = Json.asObject(raw);
        if (obj == null) {
            throw new IllegalArgumentException("'encryptedArchive' must be an object");
        }
        String path = embeddedPath(obj.get("archive"), ".zip", "encryptedArchive.archive");
        if (path == null) {
            throw new IllegalArgumentException("'encryptedArchive' requires an 'archive' path");
        }
        String format = optionalString(obj.get("format"), "sheep-crypt-v1", "encryptedArchive.format");
        if (format == null || format.isEmpty()) {
            format = "sheep-crypt-v1";
        }
        String keyId = optionalString(obj.get("keyId"), "", "encryptedArchive.keyId");
        String keyMode = optionalString(obj.get("keyMode"), "", "encryptedArchive.keyMode");
        String wrappedKey = optionalString(obj.get("wrappedKey"), "", "encryptedArchive.wrappedKey");
        String ephemeralPublicKey = optionalString(obj.get("ephemeralPublicKey"), "", "encryptedArchive.ephemeralPublicKey");
        String keySalt = optionalString(obj.get("keySalt"), "", "encryptedArchive.keySalt");
        if (keyMode.isEmpty()) {
            keyMode = wrappedKey.isEmpty() ? "server" : "offline";
        }
        keyMode = keyMode.toLowerCase(Locale.ROOT);
        if (!"offline".equals(keyMode) && !"server".equals(keyMode)) {
            throw new IllegalArgumentException("'encryptedArchive.keyMode' must be 'offline' or 'server'");
        }
        return new EncryptedArchive(path, format, keyId, keyMode, wrappedKey, ephemeralPublicKey, keySalt,
                optionalString(obj.get("serverUrl"), "", "encryptedArchive.serverUrl"),
                optionalString(obj.get("clientToken"), "", "encryptedArchive.clientToken"),
                optionalString(obj.get("expectedServerToken"), "", "encryptedArchive.expectedServerToken"));
    }

    private static String optionalString(Object raw, String fallback, String field) {
        if (raw == null) {
            return fallback;
        }
        if (!(raw instanceof String)) {
            throw new IllegalArgumentException("'" + field + "' must be a string");
        }
        return ((String) raw).trim();
    }

    private static Map<String, String> parseConflicts(Object raw, String ownerId) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (raw == null) {
            return out;
        }
        List<Object> list = Json.asArray(raw);
        if (list != null) {
            for (Object item : list) {
                if (!(item instanceof String) || ((String) item).trim().isEmpty()) {
                    throw new IllegalArgumentException("'conflicts' array must contain non-empty mod ids");
                }
                String target = ((String) item).trim();
                validateConflictTarget(target, ownerId);
                out.put(target, "*");
            }
            return out;
        }
        Map<String, Object> map = Json.asObject(raw);
        if (map == null) {
            throw new IllegalArgumentException("'conflicts' must be an object of mod id to version range or an array of mod ids");
        }
        for (Map.Entry<String, Object> e : map.entrySet()) {
            String target = e.getKey() == null ? "" : e.getKey().trim();
            validateConflictTarget(target, ownerId);
            if (!(e.getValue() instanceof String) || ((String) e.getValue()).trim().isEmpty()) {
                throw new IllegalArgumentException("'conflicts." + target + "' must be a non-empty version range string");
            }
            out.put(target, ((String) e.getValue()).trim());
        }
        return out;
    }

    private static void validateConflictTarget(String target, String ownerId) {
        if (!ID_PATTERN.matcher(target).matches() || target.contains("..")) {
            throw new IllegalArgumentException("invalid mod id '" + target + "' in 'conflicts'");
        }
        if (target.equals(ownerId)) {
            throw new IllegalArgumentException("mod '" + ownerId + "' cannot conflict with itself");
        }
    }

    private static String embeddedPath(Object raw, String extension, String field) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String)) {
            throw new IllegalArgumentException("'" + field + "' must be a path string");
        }
        String path = ((String) raw).trim().replace('\\', '/');
        if (path.isEmpty() || path.startsWith("/") || path.endsWith("/") || path.indexOf(':') >= 0) {
            throw new IllegalArgumentException("invalid '" + field + "' path '" + raw + "'");
        }
        for (String part : path.split("/")) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                throw new IllegalArgumentException("invalid '" + field + "' path '" + raw + "'");
            }
        }
        if (!path.toLowerCase(Locale.ROOT).endsWith(extension)) {
            throw new IllegalArgumentException("'" + field + "' must end with " + extension);
        }
        return path;
    }

    private static boolean hasRainfallFlag(Map<String, Object> obj) {
        Object direct = obj.get("rainfall");
        if (direct instanceof Boolean) {
            return (Boolean) direct;
        }
        if (direct instanceof Number) {
            return ((Number) direct).intValue() == 1;
        }
        if (direct instanceof String) {
            String s = ((String) direct).trim();
            if ("true".equalsIgnoreCase(s) || "1".equals(s) || "yes".equalsIgnoreCase(s)) {
                return true;
            }
        }
        for (Object value : obj.values()) {
            if (value instanceof String) {
                String s = ((String) value).replace(" ", "");
                if ("rainfall=true".equalsIgnoreCase(s)) {
                    return true;
                }
            }
        }
        return false;
    }

    public static String readModJsonFromJar(Path jar) throws IOException {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
            java.util.zip.ZipEntry entry = zip.getEntry("mod.json");
            if (entry == null) {
                return null;
            }
            try (java.io.InputStream in = zip.getInputStream(entry)) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buffer = new byte[8192];
                int read;
                while ((read = in.read(buffer)) != -1) {
                    out.write(buffer, 0, read);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        }
    }

    private static String requiredString(Map<String, Object> root, String key) {
        Object value = root.get(key);
        if (!(value instanceof String) || ((String) value).trim().isEmpty()) {
            throw new IllegalArgumentException("missing required string field '" + key + "'");
        }
        return (String) value;
    }

    private static List<String> stringList(Object raw, List<String> fallback) {
        if (raw == null) {
            return new ArrayList<String>(fallback);
        }
        List<Object> arr = Json.asArray(raw);
        if (arr == null) {
            throw new IllegalArgumentException("expected an array of strings");
        }
        List<String> out = new ArrayList<String>();
        for (Object item : arr) {
            if (!(item instanceof String)) {
                throw new IllegalArgumentException("expected an array of strings");
            }
            out.add((String) item);
        }
        return out;
    }

    private static Map<String, String> stringMap(Object raw) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (raw == null) {
            return out;
        }
        Map<String, Object> obj = Json.asObject(raw);
        if (obj == null) {
            throw new IllegalArgumentException("expected an object with string values");
        }
        for (Map.Entry<String, Object> e : obj.entrySet()) {
            if (!(e.getValue() instanceof String)) {
                throw new IllegalArgumentException("expected a string value for key '" + e.getKey() + "'");
            }
            out.put(e.getKey(), (String) e.getValue());
        }
        return out;
    }
}
