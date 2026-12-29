package sheep.loader.mod;

import sheep.loader.json.Json;
import sheep.loader.util.SemVer;
import sheep.loader.util.VersionRequirement;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Parsed schemaVersion 3 {@code mod.json} plus the package location on disk. */
public final class ModManifest {
    public static final int SCHEMA_VERSION = 3;
    private static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9][a-z0-9_.-]{1,63}");
    private static final Pattern CLASS_PATTERN = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*");
    private static final Set<String> KNOWN_FIELDS = new LinkedHashSet<String>(java.util.Arrays.asList(
            "$schema", "schemaVersion", "id", "version", "name", "description", "authors", "contributors",
            "contact", "license", "icon", "environment", "entrypoints", "mixins", "depends", "recommends",
            "suggests", "breaks", "conflicts", "provides", "jars", "custom"));

    public final int schemaVersion;
    public final String id;
    public final String name;
    public final String description;
    /** Display string derived from {@link #authors}; signature identity is the key fingerprint. */
    public final String author;
    public final List<Person> authors;
    public final List<Person> contributors;
    public final Map<String, String> contact;
    public final List<String> licenses;
    public final Map<Integer, String> icons;
    /** Platform filter: {@code *}, {@code pc} or {@code android}. Game-build matching was removed. */
    public final String environment;
    public final String version;
    public final Map<String, List<Entrypoint>> entrypoints;
    /** First {@code entrypoints.main} class, kept as a convenience for logs/legacy internals. */
    public final String mainClass;
    public final List<MixinConfig> mixinConfigs;
    /** All declared mixin config paths (regardless of environment). */
    public final List<String> mixins;
    public final Map<String, List<String>> dependencies;
    public final Map<String, List<String>> recommends;
    public final Map<String, List<String>> suggests;
    public final Map<String, List<String>> breaks;
    public final Map<String, List<String>> conflicts;
    public final List<String> provides;
    public final List<String> jars;
    public final Map<String, Object> custom;
    public final List<String> loadAfter;
    public final int priority;
    public final List<String> rules;
    public final List<String> scripts;
    public final boolean scriptSandbox;
    /** Optional opt-in embedded code declaration; files are never executed automatically. */
    public final String embeddedJar;
    public final String embeddedDex;
    public final String embeddedEntry;
    public final String embeddedMethod;
    /** Optional encrypted archive declaration; decrypted by the sheep.crypto mod before overlay/code loading. */
    public final EncryptedArchive encryptedArchive;
    /** Optional raw metadata flag used by the 8218 easter egg; only meaningful with name "8218". */
    public final boolean rainfall;
    public final Path source;
    public final boolean archive;
    /** Code jars discovered for the package (including extracted nested jars). */
    public final List<Path> codeJars;
    public final List<String> warnings;

    public static final class Person {
        public final String name;
        public final Map<String, String> contact;

        Person(String name, Map<String, String> contact) {
            this.name = name;
            this.contact = contact == null ? Collections.<String, String>emptyMap() : Collections.unmodifiableMap(contact);
        }
    }

    public static final class Entrypoint {
        public final String value;
        public final String adapter;

        Entrypoint(String value, String adapter) {
            this.value = value;
            this.adapter = adapter;
        }
    }

    public static final class MixinConfig {
        public final String config;
        public final String environment;

        MixinConfig(String config, String environment) {
            this.config = config;
            this.environment = environment;
        }

        public boolean matches(boolean android) {
            return "*".equals(environment) || (android ? "android" : "pc").equals(environment);
        }
    }

    /** Parsed {@code custom.sheep.encryptedArchive} block in an outer encrypted mod manifest. */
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

    private ModManifest(int schemaVersion, String id, String name, String description,
                        List<Person> authors, List<Person> contributors, Map<String, String> contact,
                        List<String> licenses, Map<Integer, String> icons, String environment, String version,
                        Map<String, List<Entrypoint>> entrypoints, String mainClass,
                        List<MixinConfig> mixinConfigs, List<String> mixins,
                        Map<String, List<String>> dependencies, Map<String, List<String>> recommends,
                        Map<String, List<String>> suggests, Map<String, List<String>> breaks,
                        Map<String, List<String>> conflicts, List<String> provides, List<String> jars,
                        Map<String, Object> custom, List<String> loadAfter, int priority,
                        List<String> rules, List<String> scripts, boolean scriptSandbox,
                        String embeddedJar, String embeddedDex, String embeddedEntry, String embeddedMethod,
                        EncryptedArchive encryptedArchive, boolean rainfall, Path source, boolean archive,
                        List<Path> codeJars, List<String> warnings) {
        this.schemaVersion = schemaVersion;
        this.id = id;
        this.name = name;
        this.description = description;
        this.authors = Collections.unmodifiableList(authors);
        this.contributors = Collections.unmodifiableList(contributors);
        this.author = joinAuthors(authors);
        this.contact = Collections.unmodifiableMap(contact);
        this.licenses = Collections.unmodifiableList(licenses);
        this.icons = Collections.unmodifiableMap(icons);
        this.environment = environment;
        this.version = version;
        this.entrypoints = Collections.unmodifiableMap(entrypoints);
        this.mainClass = mainClass;
        this.mixinConfigs = Collections.unmodifiableList(mixinConfigs);
        this.mixins = Collections.unmodifiableList(mixins);
        this.dependencies = Collections.unmodifiableMap(dependencies);
        this.recommends = Collections.unmodifiableMap(recommends);
        this.suggests = Collections.unmodifiableMap(suggests);
        this.breaks = Collections.unmodifiableMap(breaks);
        this.conflicts = Collections.unmodifiableMap(conflicts);
        this.provides = Collections.unmodifiableList(provides);
        this.jars = Collections.unmodifiableList(jars);
        this.custom = Collections.unmodifiableMap(custom);
        this.loadAfter = Collections.unmodifiableList(loadAfter);
        this.priority = priority;
        this.rules = Collections.unmodifiableList(rules);
        this.scripts = Collections.unmodifiableList(scripts);
        this.scriptSandbox = scriptSandbox;
        this.embeddedJar = embeddedJar;
        this.embeddedDex = embeddedDex;
        this.embeddedEntry = embeddedEntry;
        this.embeddedMethod = embeddedMethod;
        this.encryptedArchive = encryptedArchive;
        this.rainfall = rainfall;
        this.source = source;
        this.archive = archive;
        this.codeJars = codeJars;
        this.warnings = Collections.unmodifiableList(warnings);
    }

    private static String joinAuthors(List<Person> authors) {
        StringBuilder sb = new StringBuilder();
        for (Person person : authors) {
            if (person.name == null || person.name.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(person.name);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    public boolean environmentMatches(boolean android) {
        return "*".equals(environment) || (android ? "android" : "pc").equals(environment);
    }

    public List<String> entrypointClasses(boolean android) {
        List<String> out = new ArrayList<String>();
        addEntrypointClasses(out, "main");
        addEntrypointClasses(out, android ? "android" : "pc");
        return out;
    }

    private void addEntrypointClasses(List<String> out, String key) {
        List<Entrypoint> list = entrypoints.get(key);
        if (list == null) {
            return;
        }
        for (Entrypoint e : list) {
            if (!out.contains(e.value)) {
                out.add(e.value);
            }
        }
    }

    public List<String> activeMixins(boolean android) {
        List<String> out = new ArrayList<String>();
        for (MixinConfig config : mixinConfigs) {
            if (config.matches(android)) {
                out.add(config.config);
            }
        }
        return out;
    }

    public boolean hasEntrypoint() {
        for (List<Entrypoint> list : entrypoints.values()) {
            if (list != null && !list.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    public boolean hasEntrypoint(boolean android) {
        return !entrypointClasses(android).isEmpty();
    }

    public boolean hasMixins() {
        return !mixins.isEmpty();
    }

    public boolean hasMixins(boolean android) {
        return !activeMixins(android).isEmpty();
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
        return hasEntrypoint() || !mixins.isEmpty() || (!archive && !codeJars.isEmpty());
    }

    public boolean hasCode(boolean android) {
        return hasEntrypoint(android) || !activeMixins(android).isEmpty() || (!archive && !codeJars.isEmpty());
    }

    /** Jars that must be visible on the system classloader (code jars of code mods). */
    public List<Path> classpathJars() {
        if (!hasCode()) {
            return Collections.emptyList();
        }
        return Collections.unmodifiableList(new ArrayList<Path>(codeJars));
    }

    /** Internal resolver hook for nested / extracted code jars. */
    public void addCodeJar(Path jar) {
        if (jar != null && !codeJars.contains(jar)) {
            codeJars.add(jar);
        }
    }

    public static ModManifest parse(Path source, boolean archive, String text) throws IOException {
        Map<String, Object> root;
        try {
            root = Json.parseObject(text);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("invalid mod.json: " + e.getMessage());
        }
        if (root == null) {
            throw new IllegalArgumentException("mod.json root must be an object");
        }
        if (!root.containsKey("schemaVersion")) {
            if (root.containsKey("schema") || root.containsKey("loaderApi") || root.containsKey("game")
                    || root.containsKey("dependencies")) {
                throw new IllegalArgumentException("legacy schema 2 mod.json is no longer supported; migrate to schemaVersion 3");
            }
            throw new IllegalArgumentException("missing required field 'schemaVersion'");
        }
        Object rawSchema = root.get("schemaVersion");
        if (!(rawSchema instanceof Number)) {
            throw new IllegalArgumentException("'schemaVersion' must be a number");
        }
        double schemaNumber = ((Number) rawSchema).doubleValue();
        if (schemaNumber != Math.rint(schemaNumber)
                || schemaNumber < Integer.MIN_VALUE || schemaNumber > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("'schemaVersion' must be an integer");
        }
        int schemaVersion = (int) schemaNumber;
        if (schemaVersion != SCHEMA_VERSION) {
            throw new IllegalArgumentException("unsupported schemaVersion " + schemaVersion + " (this loader supports " + SCHEMA_VERSION + ")");
        }
        List<String> warnings = new ArrayList<String>();
        for (String key : root.keySet()) {
            if (!KNOWN_FIELDS.contains(key)) {
                warnings.add("unknown field '" + key + "' ignored");
            }
        }

        String id = requiredString(root, "id");
        if (!ID_PATTERN.matcher(id).matches() || id.contains("..")) {
            throw new IllegalArgumentException("invalid mod id '" + id + "' (expected lowercase letters, digits, '_', '-', '.'; 2-64 chars)");
        }
        if ("sheeploader".equals(id)) {
            throw new IllegalArgumentException("mod id 'sheeploader' is reserved for the loader");
        }
        String name = optionalString(root.get("name"), id, "name");
        if (name.isEmpty()) {
            name = id;
        }
        String description = optionalString(root.get("description"), "", "description");
        String version = requiredString(root, "version");
        try {
            SemVer.Version.parse(version);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("invalid mod version '" + version + "'");
        }
        String environment = parseEnvironment(root.get("environment"), "environment");
        List<Person> authors = parsePeople(root.get("authors"), "authors", warnings);
        List<Person> contributors = parsePeople(root.get("contributors"), "contributors", warnings);
        Map<String, String> contact = parseContact(root.get("contact"), "contact");
        List<String> licenses = parseLicenses(root.get("license"));
        Map<Integer, String> icons = parseIcons(root.get("icon"));
        Map<String, List<Entrypoint>> entrypoints = parseEntrypoints(root.get("entrypoints"));
        String mainClass = null;
        List<Entrypoint> mainEntries = entrypoints.get("main");
        if (mainEntries != null && !mainEntries.isEmpty()) {
            mainClass = mainEntries.get(0).value;
        }
        List<MixinConfig> mixinConfigs = new ArrayList<MixinConfig>();
        List<String> mixins = new ArrayList<String>();
        parseMixins(root.get("mixins"), mixinConfigs, mixins, warnings);
        Map<String, List<String>> depends = parseDependencyContainer(root.get("depends"), "depends", id, "sheeploader");
        Map<String, List<String>> recommends = parseDependencyContainer(root.get("recommends"), "recommends", id, "sheeploader");
        Map<String, List<String>> suggests = parseDependencyContainer(root.get("suggests"), "suggests", id, "sheeploader");
        Map<String, List<String>> breaks = parseDependencyContainer(root.get("breaks"), "breaks", id, "sheeploader");
        Map<String, List<String>> conflicts = parseDependencyContainer(root.get("conflicts"), "conflicts", id, "sheeploader");
        List<String> provides = parseProvides(root.get("provides"), id);
        List<String> jars = parseJars(root.get("jars"), warnings);
        Map<String, Object> custom = parseCustom(root.get("custom"), warnings);
        Map<String, Object> sheep = customSheep(custom);

        List<String> rules = parseStringOrList(sheep.get("rules"), "custom.sheep.rules");
        validateRelativePaths(rules, "custom.sheep.rules");
        List<String> scripts = parseStringOrList(sheep.get("scripts"), "custom.sheep.scripts");
        validateRelativePaths(scripts, "custom.sheep.scripts");
        boolean scriptSandbox = false;
        if (sheep.get("scriptSandbox") != null) {
            if (!(sheep.get("scriptSandbox") instanceof Boolean)) {
                throw new IllegalArgumentException("'custom.sheep.scriptSandbox' must be a boolean");
            }
            scriptSandbox = (Boolean) sheep.get("scriptSandbox");
        }
        List<String> loadAfter = parseStringList(sheep.get("loadAfter"), "custom.sheep.loadAfter");
        for (String after : loadAfter) {
            validateModId(after, "custom.sheep.loadAfter");
        }
        int priority = 0;
        Object rawPriority = sheep.get("priority");
        if (rawPriority instanceof Number) {
            priority = ((Number) rawPriority).intValue();
        } else if (rawPriority != null) {
            throw new IllegalArgumentException("'custom.sheep.priority' must be a number");
        }
        String embeddedJar = null;
        String embeddedDex = null;
        String embeddedEntry = null;
        String embeddedMethod = "main";
        Object rawEmbedded = sheep.get("embeddedCode");
        if (rawEmbedded != null) {
            Map<String, Object> embedded = Json.asObject(rawEmbedded);
            if (embedded == null) {
                throw new IllegalArgumentException("'custom.sheep.embeddedCode' must be an object");
            }
            embeddedJar = embeddedPath(embedded.get("jar"), ".jar", "custom.sheep.embeddedCode.jar");
            embeddedDex = embeddedPath(embedded.get("dex"), ".dex", "custom.sheep.embeddedCode.dex");
            if (embeddedJar == null && embeddedDex == null) {
                throw new IllegalArgumentException("'custom.sheep.embeddedCode' requires a 'jar' or 'dex' path");
            }
            Object rawEntry = embedded.get("entry");
            if (rawEntry != null) {
                if (!(rawEntry instanceof String) || ((String) rawEntry).trim().isEmpty()) {
                    throw new IllegalArgumentException("'custom.sheep.embeddedCode.entry' must be a non-empty class name");
                }
                String entry = ((String) rawEntry).trim();
                if (!CLASS_PATTERN.matcher(entry).matches()) {
                    throw new IllegalArgumentException("invalid 'custom.sheep.embeddedCode.entry' class name '" + entry + "'");
                }
                embeddedEntry = entry;
            }
            Object rawMethod = embedded.get("method");
            if (rawMethod != null) {
                if (!(rawMethod instanceof String) || ((String) rawMethod).trim().isEmpty()) {
                    throw new IllegalArgumentException("'custom.sheep.embeddedCode.method' must be a non-empty method name");
                }
                String method = ((String) rawMethod).trim();
                if (!method.matches("[A-Za-z_$][A-Za-z0-9_$]*")) {
                    throw new IllegalArgumentException("invalid 'custom.sheep.embeddedCode.method' name '" + method + "'");
                }
                embeddedMethod = method;
            }
            if (embeddedDex != null && embeddedEntry == null) {
                throw new IllegalArgumentException("'custom.sheep.embeddedCode.dex' requires 'custom.sheep.embeddedCode.entry' class name");
            }
        }
        EncryptedArchive encryptedArchive = parseEncryptedArchive(sheep.get("encryptedArchive"));
        boolean rainfall = truthy(sheep.get("rainfall"));

        List<Path> codeJars = new ArrayList<Path>();
        if (archive) {
            codeJars.add(source);
        } else {
            Path lib = source.resolve("lib");
            if (Files.isDirectory(lib)) {
                List<Path> jarsFound = new ArrayList<Path>();
                try (DirectoryStream<Path> stream = Files.newDirectoryStream(lib, "*.jar")) {
                    for (Path jar : stream) {
                        if (!Files.isRegularFile(jar)) {
                            continue;
                        }
                        String rel = source.relativize(jar).toString().replace('\\', '/');
                        if (embeddedJar != null && embeddedJar.equals(rel)) {
                            continue;
                        }
                        jarsFound.add(jar);
                    }
                }
                Collections.sort(jarsFound);
                codeJars.addAll(jarsFound);
            }
        }
        return new ModManifest(schemaVersion, id, name, description, authors, contributors, contact, licenses, icons,
                environment, version, entrypoints, mainClass, mixinConfigs, mixins,
                depends, recommends, suggests, breaks, conflicts, provides, jars, custom,
                loadAfter, priority, rules, scripts, scriptSandbox,
                embeddedJar, embeddedDex, embeddedEntry, embeddedMethod, encryptedArchive, rainfall,
                source, archive, codeJars, warnings);
    }

    private static String parseEnvironment(Object raw, String field) {
        if (raw == null) {
            return "*";
        }
        if (!(raw instanceof String)) {
            throw new IllegalArgumentException("'" + field + "' must be a string");
        }
        String env = ((String) raw).trim().toLowerCase(Locale.ROOT);
        if (env.isEmpty() || "*".equals(env)) {
            return "*";
        }
        if ("pc".equals(env) || "android".equals(env)) {
            return env;
        }
        throw new IllegalArgumentException("invalid environment '" + raw + "' (expected *, pc or android)");
    }

    private static List<Person> parsePeople(Object raw, String field, List<String> warnings) {
        List<Person> out = new ArrayList<Person>();
        if (raw == null) {
            return out;
        }
        List<Object> list = Json.asArray(raw);
        if (list == null) {
            throw new IllegalArgumentException("'" + field + "' must be an array");
        }
        for (Object item : list) {
            if (item instanceof String) {
                String name = ((String) item).trim();
                if (name.isEmpty()) {
                    throw new IllegalArgumentException("'" + field + "' entries must not be empty");
                }
                out.add(new Person(name, Collections.<String, String>emptyMap()));
            } else if (item instanceof Map) {
                Map<String, Object> obj = Json.asObject(item);
                String name = optionalString(obj.get("name"), null, field + ".name");
                if (name == null || name.isEmpty()) {
                    throw new IllegalArgumentException("'" + field + "' person object requires a non-empty 'name'");
                }
                Map<String, String> contact = parseContact(obj.get("contact"), field + ".contact");
                for (String key : obj.keySet()) {
                    if (!"name".equals(key) && !"contact".equals(key)) {
                        warnings.add("unknown field '" + field + "." + key + "' ignored");
                    }
                }
                out.add(new Person(name, contact));
            } else {
                throw new IllegalArgumentException("'" + field + "' entries must be strings or objects");
            }
        }
        return out;
    }

    private static Map<String, String> parseContact(Object raw, String field) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (raw == null) {
            return out;
        }
        Map<String, Object> obj = Json.asObject(raw);
        if (obj == null) {
            throw new IllegalArgumentException("'" + field + "' must be an object");
        }
        for (Map.Entry<String, Object> e : obj.entrySet()) {
            if (!(e.getValue() instanceof String)) {
                throw new IllegalArgumentException("'" + field + "." + e.getKey() + "' must be a string");
            }
            out.put(e.getKey(), ((String) e.getValue()).trim());
        }
        return out;
    }

    private static List<String> parseLicenses(Object raw) {
        List<String> out = new ArrayList<String>();
        if (raw == null) {
            return out;
        }
        if (raw instanceof String) {
            String s = ((String) raw).trim();
            if (s.isEmpty()) {
                throw new IllegalArgumentException("'license' must not be empty");
            }
            out.add(s);
            return out;
        }
        List<Object> list = Json.asArray(raw);
        if (list == null) {
            throw new IllegalArgumentException("'license' must be a string or array of strings");
        }
        for (Object item : list) {
            if (!(item instanceof String) || ((String) item).trim().isEmpty()) {
                throw new IllegalArgumentException("'license' array must contain non-empty strings");
            }
            out.add(((String) item).trim());
        }
        return out;
    }

    private static Map<Integer, String> parseIcons(Object raw) {
        Map<Integer, String> out = new LinkedHashMap<Integer, String>();
        if (raw == null) {
            return out;
        }
        if (raw instanceof String) {
            out.put(Integer.valueOf(0), validateRelativePath((String) raw, "icon", null));
            return out;
        }
        Map<String, Object> obj = Json.asObject(raw);
        if (obj == null) {
            throw new IllegalArgumentException("'icon' must be a path string or object of size -> path");
        }
        if (obj.isEmpty()) {
            throw new IllegalArgumentException("'icon' object must not be empty");
        }
        for (Map.Entry<String, Object> e : obj.entrySet()) {
            int size;
            try {
                size = Integer.parseInt(e.getKey());
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("invalid icon size '" + e.getKey() + "'");
            }
            if (size < 1) {
                throw new IllegalArgumentException("icon size must be positive");
            }
            if (!(e.getValue() instanceof String)) {
                throw new IllegalArgumentException("'icon." + e.getKey() + "' must be a path string");
            }
            out.put(Integer.valueOf(size), validateRelativePath((String) e.getValue(), "icon." + e.getKey(), null));
        }
        return out;
    }

    private static Map<String, List<Entrypoint>> parseEntrypoints(Object raw) {
        Map<String, List<Entrypoint>> out = new LinkedHashMap<String, List<Entrypoint>>();
        if (raw == null) {
            return out;
        }
        Map<String, Object> obj = Json.asObject(raw);
        if (obj == null) {
            throw new IllegalArgumentException("'entrypoints' must be an object");
        }
        for (Map.Entry<String, Object> e : obj.entrySet()) {
            String key = e.getKey() == null ? "" : e.getKey().trim();
            if (key.isEmpty()) {
                throw new IllegalArgumentException("entrypoint key must not be empty");
            }
            List<Object> list;
            if (e.getValue() instanceof String) {
                list = Collections.<Object>singletonList(e.getValue());
            } else {
                list = Json.asArray(e.getValue());
            }
            if (list == null) {
                throw new IllegalArgumentException("'entrypoints." + key + "' must be a string or array");
            }
            List<Entrypoint> entries = new ArrayList<Entrypoint>();
            for (Object item : list) {
                String value;
                String adapter = "default";
                if (item instanceof String) {
                    value = ((String) item).trim();
                } else if (item instanceof Map) {
                    Map<String, Object> ep = Json.asObject(item);
                    value = optionalString(ep.get("value"), null, "entrypoints." + key + ".value");
                    if (value == null || value.isEmpty()) {
                        throw new IllegalArgumentException("entrypoint object in '" + key + "' requires 'value'");
                    }
                    String adapterRaw = optionalString(ep.get("adapter"), "default", "entrypoints." + key + ".adapter");
                    adapter = adapterRaw.isEmpty() ? "default" : adapterRaw;
                    for (String unknown : ep.keySet()) {
                        if (!"value".equals(unknown) && !"adapter".equals(unknown)) {
                            throw new IllegalArgumentException("unknown field 'entrypoints." + key + "." + unknown + "'");
                        }
                    }
                } else {
                    throw new IllegalArgumentException("'entrypoints." + key + "' entries must be strings or objects");
                }
                if (value.isEmpty() || !CLASS_PATTERN.matcher(value).matches()) {
                    throw new IllegalArgumentException("invalid entrypoint class name '" + value + "' in 'entrypoints." + key + "'");
                }
                if (!"default".equals(adapter)) {
                    throw new IllegalArgumentException("unsupported entrypoint adapter '" + adapter + "' in 'entrypoints." + key + "'");
                }
                entries.add(new Entrypoint(value, adapter));
            }
            out.put(key, entries);
        }
        return out;
    }

    private static void parseMixins(Object raw, List<MixinConfig> configs, List<String> paths, List<String> warnings) {
        if (raw == null) {
            return;
        }
        List<Object> list;
        if (raw instanceof String) {
            list = Collections.<Object>singletonList(raw);
        } else {
            list = Json.asArray(raw);
            if (list == null) {
                throw new IllegalArgumentException("'mixins' must be an array or string");
            }
        }
        for (Object item : list) {
            String config;
            String environment = "*";
            if (item instanceof String) {
                config = (String) item;
            } else if (item instanceof Map) {
                Map<String, Object> obj = Json.asObject(item);
                config = optionalString(obj.get("config"), null, "mixins.config");
                if (config == null || config.isEmpty()) {
                    throw new IllegalArgumentException("mixin object requires 'config'");
                }
                environment = parseEnvironment(obj.get("environment"), "mixins.environment");
                for (String key : obj.keySet()) {
                    if (!"config".equals(key) && !"environment".equals(key)) {
                        warnings.add("unknown field 'mixins." + key + "' ignored");
                    }
                }
            } else {
                throw new IllegalArgumentException("'mixins' entries must be strings or objects");
            }
            String normalized = validateRelativePath(config, "mixins.config", ".json");
            configs.add(new MixinConfig(normalized, environment));
            paths.add(normalized);
        }
    }

    private static Map<String, List<String>> parseDependencyContainer(Object raw, String field, String ownerId, String loaderId) {
        Map<String, List<String>> out = new LinkedHashMap<String, List<String>>();
        if (raw == null) {
            return out;
        }
        Map<String, Object> obj = Json.asObject(raw);
        if (obj == null) {
            throw new IllegalArgumentException("'" + field + "' must be an object");
        }
        for (Map.Entry<String, Object> e : obj.entrySet()) {
            String target = e.getKey() == null ? "" : e.getKey().trim();
            validateModId(target, field);
            if (target.equals(ownerId)) {
                throw new IllegalArgumentException("mod '" + ownerId + "' cannot declare itself in '" + field + "'");
            }
            List<String> ranges = new ArrayList<String>();
            Object value = e.getValue();
            if (value instanceof String) {
                ranges.add(((String) value).trim());
            } else {
                List<Object> arr = Json.asArray(value);
                if (arr == null || arr.isEmpty()) {
                    throw new IllegalArgumentException("'" + field + "." + target + "' must be a non-empty string or string array");
                }
                for (Object item : arr) {
                    if (!(item instanceof String) || ((String) item).trim().isEmpty()) {
                        throw new IllegalArgumentException("'" + field + "." + target + "' array must contain non-empty strings");
                    }
                    ranges.add(((String) item).trim());
                }
            }
            for (String range : ranges) {
                try {
                    VersionRequirement.parse(range);
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException("invalid version range in '" + field + "." + target + "': " + ex.getMessage());
                }
            }
            out.put(target, Collections.unmodifiableList(ranges));
        }
        return out;
    }

    private static List<String> parseProvides(Object raw, String ownerId) {
        List<String> out = new ArrayList<String>();
        if (raw == null) {
            return out;
        }
        List<Object> list = Json.asArray(raw);
        if (list == null) {
            throw new IllegalArgumentException("'provides' must be an array of mod ids");
        }
        for (Object item : list) {
            if (!(item instanceof String)) {
                throw new IllegalArgumentException("'provides' must contain mod id strings");
            }
            String id = ((String) item).trim();
            validateModId(id, "provides");
            if (id.equals(ownerId) || out.contains(id)) {
                throw new IllegalArgumentException("invalid or duplicate provided id '" + id + "'");
            }
            out.add(id);
        }
        return out;
    }

    private static List<String> parseJars(Object raw, List<String> warnings) {
        List<String> out = new ArrayList<String>();
        if (raw == null) {
            return out;
        }
        List<Object> list = Json.asArray(raw);
        if (list == null) {
            throw new IllegalArgumentException("'jars' must be an array");
        }
        for (Object item : list) {
            Map<String, Object> obj = Json.asObject(item);
            if (obj == null) {
                throw new IllegalArgumentException("'jars' entries must be objects with a 'file' field");
            }
            Object file = obj.get("file");
            if (!(file instanceof String) || ((String) file).trim().isEmpty()) {
                throw new IllegalArgumentException("'jars' entry requires a non-empty 'file' string");
            }
            String path = validateRelativePath((String) file, "jars.file", ".jar");
            for (String key : obj.keySet()) {
                if (!"file".equals(key)) {
                    warnings.add("unknown field 'jars." + key + "' ignored");
                }
            }
            if (!out.contains(path)) {
                out.add(path);
            }
        }
        return out;
    }

    private static Map<String, Object> parseCustom(Object raw, List<String> warnings) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (raw == null) {
            return out;
        }
        Map<String, Object> obj = Json.asObject(raw);
        if (obj == null) {
            throw new IllegalArgumentException("'custom' must be an object");
        }
        for (Map.Entry<String, Object> e : obj.entrySet()) {
            out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    private static Map<String, Object> customSheep(Map<String, Object> custom) {
        Object raw = custom.get("sheep");
        if (raw == null) {
            return Collections.emptyMap();
        }
        Map<String, Object> sheep = Json.asObject(raw);
        if (sheep == null) {
            throw new IllegalArgumentException("'custom.sheep' must be an object");
        }
        return sheep;
    }

    private static List<String> parseStringList(Object raw, String field) {
        List<String> out = new ArrayList<String>();
        if (raw == null) {
            return out;
        }
        List<Object> list = Json.asArray(raw);
        if (list == null) {
            throw new IllegalArgumentException("'" + field + "' must be an array of strings");
        }
        for (Object item : list) {
            if (!(item instanceof String) || ((String) item).trim().isEmpty()) {
                throw new IllegalArgumentException("'" + field + "' must contain non-empty strings");
            }
            out.add(((String) item).trim());
        }
        return out;
    }

    private static List<String> parseStringOrList(Object raw, String field) {
        if (raw == null) {
            return new ArrayList<String>();
        }
        if (raw instanceof String) {
            String s = ((String) raw).trim();
            if (s.isEmpty()) {
                throw new IllegalArgumentException("'" + field + "' must not be empty");
            }
            return new ArrayList<String>(Collections.singletonList(s));
        }
        return parseStringList(raw, field);
    }

    private static void validateRelativePaths(List<String> paths, String field) {
        for (String path : paths) {
            validateRelativePath(path, field, null);
        }
    }

    private static void validateModId(String id, String field) {
        if (id == null || !ID_PATTERN.matcher(id).matches() || id.contains("..")) {
            throw new IllegalArgumentException("invalid mod id '" + id + "' in '" + field + "'");
        }
    }

    private static String validateRelativePath(String raw, String field, String requiredExtension) {
        if (raw == null) {
            throw new IllegalArgumentException("'" + field + "' requires a path string");
        }
        String path = raw.trim();
        if (path.isEmpty() || path.startsWith("/") || path.endsWith("/") || path.indexOf(':') >= 0
                || path.indexOf('\\') >= 0 || path.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("invalid '" + field + "' path '" + raw + "'");
        }
        for (String part : path.split("/")) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                throw new IllegalArgumentException("invalid '" + field + "' path '" + raw + "'");
            }
        }
        if (requiredExtension != null && !path.toLowerCase(Locale.ROOT).endsWith(requiredExtension)) {
            throw new IllegalArgumentException("'" + field + "' must end with " + requiredExtension);
        }
        return path;
    }

    private static EncryptedArchive parseEncryptedArchive(Object raw) {
        if (raw == null) {
            return null;
        }
        Map<String, Object> obj = Json.asObject(raw);
        if (obj == null) {
            throw new IllegalArgumentException("'custom.sheep.encryptedArchive' must be an object");
        }
        String path = embeddedPath(obj.get("archive"), ".zip", "custom.sheep.encryptedArchive.archive");
        if (path == null) {
            throw new IllegalArgumentException("'custom.sheep.encryptedArchive' requires an 'archive' path");
        }
        String format = optionalString(obj.get("format"), "sheep-crypt-v1", "custom.sheep.encryptedArchive.format");
        if (format == null || format.isEmpty()) {
            format = "sheep-crypt-v1";
        }
        String keyId = optionalString(obj.get("keyId"), "", "custom.sheep.encryptedArchive.keyId");
        String keyMode = optionalString(obj.get("keyMode"), "", "custom.sheep.encryptedArchive.keyMode");
        String wrappedKey = optionalString(obj.get("wrappedKey"), "", "custom.sheep.encryptedArchive.wrappedKey");
        String ephemeralPublicKey = optionalString(obj.get("ephemeralPublicKey"), "", "custom.sheep.encryptedArchive.ephemeralPublicKey");
        String keySalt = optionalString(obj.get("keySalt"), "", "custom.sheep.encryptedArchive.keySalt");
        if (keyMode.isEmpty()) {
            keyMode = wrappedKey.isEmpty() ? "server" : "offline";
        }
        keyMode = keyMode.toLowerCase(Locale.ROOT);
        if (!"offline".equals(keyMode) && !"server".equals(keyMode)) {
            throw new IllegalArgumentException("'custom.sheep.encryptedArchive.keyMode' must be 'offline' or 'server'");
        }
        return new EncryptedArchive(path, format, keyId, keyMode, wrappedKey, ephemeralPublicKey, keySalt,
                optionalString(obj.get("serverUrl"), "", "custom.sheep.encryptedArchive.serverUrl"),
                optionalString(obj.get("clientToken"), "", "custom.sheep.encryptedArchive.clientToken"),
                optionalString(obj.get("expectedServerToken"), "", "custom.sheep.encryptedArchive.expectedServerToken"));
    }

    private static String embeddedPath(Object raw, String extension, String field) {
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof String)) {
            throw new IllegalArgumentException("'" + field + "' must be a path string");
        }
        return validateRelativePath((String) raw, field, extension);
    }

    private static boolean truthy(Object raw) {
        if (raw instanceof Boolean) {
            return (Boolean) raw;
        }
        if (raw instanceof Number) {
            return ((Number) raw).intValue() == 1;
        }
        if (raw instanceof String) {
            String s = ((String) raw).trim();
            return "true".equalsIgnoreCase(s) || "1".equals(s) || "yes".equalsIgnoreCase(s);
        }
        return false;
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

    private static String requiredString(Map<String, Object> root, String key) {
        Object value = root.get(key);
        if (!(value instanceof String) || ((String) value).trim().isEmpty()) {
            throw new IllegalArgumentException("missing required string field '" + key + "'");
        }
        return ((String) value).trim();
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
}
