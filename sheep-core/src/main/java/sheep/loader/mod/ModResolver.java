package sheep.loader.mod;

import sheep.loader.adapter.Adapter;
import sheep.loader.log.SheepLog;
import sheep.loader.util.SemVer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Discovers mod packages directly under {@code sheep-mod/} and resolves
 * compatibility, dependencies, load order and code-package conflicts.
 */
public final class ModResolver {
    private ModResolver() {
    }

    public static ModResolution resolve(Path sheepHome, Adapter adapter, ModConfig config, SheepLog log) {
        return resolve(sheepHome, adapter, config, log, false);
    }

    /** Android variant: code jars must contain DEX (classes*.dex), Mixin configs are rejected. */
    public static ModResolution resolveAndroid(Path sheepHome, Adapter adapter, ModConfig config, SheepLog log) {
        return resolve(sheepHome, adapter, config, log, true);
    }

    private static ModResolution resolve(Path sheepHome, Adapter adapter, ModConfig config, SheepLog log, boolean androidDex) {
        Map<String, ModManifest> candidates = new TreeMap<String, ModManifest>();
        Map<String, String> errors = new LinkedHashMap<String, String>();
        discover(sheepHome, candidates, errors, log);

        Set<String> failed = new LinkedHashSet<String>();
        Set<String> disabledByConfig = new LinkedHashSet<String>();

        for (ModManifest m : new ArrayList<ModManifest>(candidates.values())) {
            if (config.disabled.contains(m.id)) {
                failed.add(m.id);
                disabledByConfig.add(m.id);
                log.info("Mod disabled by config: " + m.id);
                continue;
            }
            if (!SemVer.satisfies(Adapter.API_VERSION, m.loaderApi)) {
                failed.add(m.id);
                errors.put(m.id, "requires loader API " + m.loaderApi + " but loader provides " + Adapter.API_VERSION);
            } else if (!gameMatches(m, adapter)) {
                failed.add(m.id);
                errors.put(m.id, "not compatible with game adapter " + adapter.adapterId + " (mod supports " + m.gameVersions + ")");
            }
        }

        List<ModManifest> ordered = null;
        Map<String, Set<String>> claimedClasses = new HashMap<String, Set<String>>();
        while (true) {
            boolean newlyFailed = false;

            // 1. Required dependencies must exist among active mods and satisfy the version range.
            for (ModManifest m : candidates.values()) {
                if (failed.contains(m.id)) {
                    continue;
                }
                for (Map.Entry<String, String> dep : m.dependencies.entrySet()) {
                    ModManifest target = candidates.get(dep.getKey());
                    String reason = null;
                    if (target == null && androidDex && "sheep.api".equals(dep.getKey())) {
                        // The Android runtime embeds sheep-api instead of loading sheep-api.jar from sheep-mod/.
                        if (!SemVer.satisfies(Adapter.API_VERSION, dep.getValue())) {
                            reason = "dependency 'sheep.api' version " + Adapter.API_VERSION + " does not satisfy " + dep.getValue();
                        }
                    } else if (target == null) {
                        reason = "missing dependency '" + dep.getKey() + "' (" + dep.getValue() + ")";
                    } else if (failed.contains(target.id)) {
                        reason = "dependency '" + dep.getKey() + "' is disabled";
                    } else if (!SemVer.satisfies(target.version, dep.getValue())) {
                        reason = "dependency '" + dep.getKey() + "' version " + target.version + " does not satisfy " + dep.getValue();
                    }
                    if (reason != null) {
                        failed.add(m.id);
                        errors.put(m.id, reason);
                        newlyFailed = true;
                        break;
                    }
                }
            }
            if (newlyFailed) {
                continue;
            }

            // 2. Build ordering graph and run Kahn's algorithm with deterministic priority/id tie-breaking.
            Map<String, Set<String>> outgoing = new HashMap<String, Set<String>>();
            Map<String, Integer> indegree = new HashMap<String, Integer>();
            List<String> active = new ArrayList<String>();
            for (ModManifest m : candidates.values()) {
                if (!failed.contains(m.id)) {
                    active.add(m.id);
                    outgoing.put(m.id, new LinkedHashSet<String>());
                    indegree.put(m.id, 0);
                }
            }
            for (String id : active) {
                ModManifest m = candidates.get(id);
                for (String dep : m.dependencies.keySet()) {
                    if (outgoing.containsKey(dep)) {
                        addEdge(outgoing, indegree, dep, id);
                    }
                }
                for (String after : m.loadAfter) {
                    if (outgoing.containsKey(after) && !after.equals(id)) {
                        addEdge(outgoing, indegree, after, id);
                    }
                }
            }
            for (int i = 0; i < config.order.size(); i++) {
                String a = config.order.get(i);
                if (!outgoing.containsKey(a)) {
                    continue;
                }
                for (int j = i + 1; j < config.order.size(); j++) {
                    String b = config.order.get(j);
                    if (outgoing.containsKey(b) && !a.equals(b)) {
                        addEdge(outgoing, indegree, a, b);
                    }
                }
            }

            final Map<String, ModManifest> lookup = candidates;
            PriorityQueue<String> ready = new PriorityQueue<String>(11, new Comparator<String>() {
                @Override
                public int compare(String a, String b) {
                    ModManifest ma = lookup.get(a);
                    ModManifest mb = lookup.get(b);
                    int c = Integer.compare(ma.priority, mb.priority);
                    return c != 0 ? c : a.compareTo(b);
                }
            });
            for (String id : active) {
                if (indegree.get(id) == 0) {
                    ready.add(id);
                }
            }
            List<String> sorted = new ArrayList<String>();
            while (!ready.isEmpty()) {
                String id = ready.poll();
                sorted.add(id);
                for (String next : outgoing.get(id)) {
                    int d = indegree.get(next) - 1;
                    indegree.put(next, d);
                    if (d == 0) {
                        ready.add(next);
                    }
                }
            }
            if (sorted.size() != active.size()) {
                Set<String> remaining = new LinkedHashSet<String>(active);
                remaining.removeAll(sorted);
                for (String id : remaining) {
                    failed.add(id);
                    errors.put(id, "dependency/load order cycle (or depends on one)");
                }
                continue;
            }

            // 3. Validate code packages: class presence, API classes not bundled, duplicate FQCNs.
            claimedClasses.clear();
            boolean codeFailure = false;
            for (String id : sorted) {
                ModManifest m = candidates.get(id);
                if (!androidDex && !m.hasCode() && !m.hasEmbeddedCode()) {
                    continue;
                }
                String codeError = null;
                if (androidDex) {
                    if (m.hasCode()) {
                        codeError = validateAndroidCodeMod(m);
                    }
                    if (codeError == null && m.hasEmbeddedCode()) {
                        codeError = validateEmbeddedCode(m, androidDex);
                    }
                    if (codeError == null) {
                        codeError = AndroidPermissions.validate(m);
                    }
                } else {
                    if (m.hasCode()) {
                        codeError = validateCodeMod(m, claimedClasses);
                    }
                    if (codeError == null && m.hasEmbeddedCode()) {
                        codeError = validateEmbeddedCode(m, androidDex);
                    }
                }
                if (codeError != null) {
                    failed.add(id);
                    errors.put(id, codeError);
                    codeFailure = true;
                }
            }
            if (codeFailure) {
                continue;
            }
            ordered = new ArrayList<ModManifest>();
            for (String id : sorted) {
                ordered.add(candidates.get(id));
            }
            break;
        }

        // Discovery errors and resolution failures, logged once and included in diagnostics.
        Map<String, String> allErrors = new LinkedHashMap<String, String>(errors);
        for (Map.Entry<String, String> e : allErrors.entrySet()) {
            log.error("Mod problem [" + e.getKey() + "]: " + e.getValue());
        }
        return new ModResolution(ordered, errors, new ArrayList<String>(disabledByConfig));
    }

    private static void addEdge(Map<String, Set<String>> outgoing, Map<String, Integer> indegree, String from, String to) {
        if (outgoing.get(from).add(to)) {
            indegree.put(to, indegree.get(to) + 1);
        }
    }

    private static boolean gameMatches(ModManifest m, Adapter adapter) {
        if (m.gameVersions.isEmpty()) {
            return true;
        }
        for (String v : m.gameVersions) {
            if ("*".equals(v) || adapter.gameVersion.equals(v) || adapter.adapterId.equals(v)) {
                return true;
            }
            // Prefix wildcard, e.g. "aoh3-win32-*" matches every adapter of that game line.
            if (v.endsWith("*")) {
                String prefix = v.substring(0, v.length() - 1);
                if (!prefix.isEmpty() && (adapter.gameVersion.startsWith(prefix) || adapter.adapterId.startsWith(prefix))) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * True only for a regular file whose name ends with {@code .jar}. Files such
     * as {@code xxx.jar.bak}, {@code xxx.jar.disabled} or {@code xxx.jar.xxx}
     * are deliberately not recognized as jar mod packages.
     */
    public static boolean isJarModFileName(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.toLowerCase(java.util.Locale.ROOT);
        return lower.endsWith(".jar") && lower.lastIndexOf(".jar") == lower.length() - 4;
    }

    private static void discover(Path sheepHome, Map<String, ModManifest> candidates, Map<String, String> errors, SheepLog log) {
        if (!Files.isDirectory(sheepHome)) {
            return;
        }
        List<Path> children = new ArrayList<Path>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(sheepHome)) {
            for (Path child : stream) {
                children.add(child);
            }
        } catch (IOException e) {
            errors.put("sheep-mod", "unable to list mod directory: " + e.getMessage());
            return;
        }
        Collections.sort(children, new Comparator<Path>() {
            @Override
            public int compare(Path a, Path b) {
                return a.getFileName().toString().compareToIgnoreCase(b.getFileName().toString());
            }
        });
        for (Path child : children) {
            String fileName = child.getFileName().toString();
            if (fileName.startsWith(".")) {
                continue;
            }
            try {
                if (Files.isDirectory(child)) {
                    Path manifestFile = child.resolve("mod.json");
                    if (!Files.isRegularFile(manifestFile)) {
                        continue;
                    }
                    String text = new String(Files.readAllBytes(manifestFile), StandardCharsets.UTF_8);
                    ModManifest manifest = ModManifest.parse(child, false, text);
                    registerCandidate(manifest, fileName, candidateName(manifest), candidates, errors);
                } else if (Files.isRegularFile(child) && isJarModFileName(fileName)) {
                    String text = ModManifest.readModJsonFromJar(child);
                    if (text == null) {
                        log.warn("Ignoring jar without mod.json: " + fileName);
                        continue;
                    }
                    ModManifest manifest = ModManifest.parse(child, true, text);
                    registerCandidate(manifest, fileName, candidateName(manifest), candidates, errors);
                }
            } catch (Exception e) {
                errors.put(fileName, "invalid mod package: " + e.getMessage());
            }
        }
    }

    private static String candidateName(ModManifest manifest) {
        return manifest.id;
    }

    private static void registerCandidate(ModManifest manifest, String sourceName, String displayKey,
                                          Map<String, ModManifest> candidates, Map<String, String> errors) {
        ModManifest existing = candidates.get(manifest.id);
        if (existing != null) {
            errors.put(sourceName, "duplicate mod id '" + manifest.id + "' (already provided by " + existing.source.getFileName() + ")");
            return;
        }
        candidates.put(manifest.id, manifest);
    }

    /**
     * Validates one mod in isolation (no sibling mods/dependency graph). Used by
     * {@code check-mod}; returns null when valid or an error message.
     */
    public static String validateStandalone(ModManifest m, Adapter adapter) {
        if (adapter != null) {
            if (!SemVer.satisfies(Adapter.API_VERSION, m.loaderApi)) {
                return "requires loader API " + m.loaderApi + " but loader provides " + Adapter.API_VERSION;
            }
            if (!gameMatches(m, adapter)) {
                return "not compatible with game adapter " + adapter.adapterId + " (mod supports " + m.gameVersions + ")";
            }
        }
        if (m.hasCode()) {
            String codeError = validateCodeMod(m, new HashMap<String, Set<String>>());
            if (codeError != null) {
                return codeError;
            }
        }
        return validateEmbeddedCode(m, false);
    }

    /** Validates the explicit opt-in embeddedCode capability for the current platform. */
    private static String validateEmbeddedCode(ModManifest m, boolean androidDex) {
        if (!m.hasEmbeddedCode()) {
            return null;
        }
        if (androidDex) {
            if (m.embeddedDex == null) {
                return "embeddedCode.jar is JVM-only; Android requires embeddedCode.dex";
            }
            if (m.embeddedEntry == null) {
                return "embeddedCode.dex requires embeddedCode.entry in mod.json";
            }
            byte[] head = readEmbeddedPrefix(m, m.embeddedDex, 8);
            if (head == null) {
                return "embeddedCode.dex was not found in mod package: " + m.embeddedDex;
            }
            if (head.length < 8 || head[0] != 'd' || head[1] != 'e' || head[2] != 'x' || head[3] != '\n') {
                return "embeddedCode.dex is not a DEX file: " + m.embeddedDex;
            }
        } else {
            if (m.embeddedJar == null) {
                return "embeddedCode.dex is Android-only; PC requires embeddedCode.jar";
            }
            byte[] head = readEmbeddedPrefix(m, m.embeddedJar, 4);
            if (head == null) {
                return "embeddedCode.jar was not found in mod package: " + m.embeddedJar;
            }
            if (head.length < 4 || head[0] != 'P' || head[1] != 'K'
                    || (head[2] != 3 && head[2] != 5) || (head[3] != 4 && head[3] != 6)) {
                return "embeddedCode.jar is not a valid JAR/ZIP: " + m.embeddedJar;
            }
        }
        return null;
    }

    private static byte[] readEmbeddedPrefix(ModManifest m, String relativePath, int maxBytes) {
        try {
            if (m.archive) {
                if (m.source == null || !Files.isRegularFile(m.source)) {
                    return null;
                }
                try (ZipFile zip = new ZipFile(m.source.toFile())) {
                    ZipEntry entry = zip.getEntry(relativePath);
                    if (entry == null || entry.isDirectory()) {
                        return null;
                    }
                    try (InputStream in = zip.getInputStream(entry)) {
                        return readPrefix(in, maxBytes);
                    }
                }
            }
            if (m.source == null) {
                return null;
            }
            Path root = m.source.toAbsolutePath().normalize();
            Path file = root.resolve(relativePath).normalize();
            if (!file.startsWith(root) || !Files.isRegularFile(file)) {
                return null;
            }
            try (InputStream in = Files.newInputStream(file)) {
                return readPrefix(in, maxBytes);
            }
        } catch (IOException e) {
            return null;
        }
    }

    private static byte[] readPrefix(InputStream in, int maxBytes) throws IOException {
        byte[] buf = new byte[maxBytes];
        int off = 0;
        while (off < maxBytes) {
            int n = in.read(buf, off, maxBytes - off);
            if (n < 0) {
                break;
            }
            off += n;
        }
        if (off == maxBytes) {
            return buf;
        }
        byte[] trimmed = new byte[off];
        System.arraycopy(buf, 0, trimmed, 0, off);
        return trimmed;
    }

    /** Android validation: code mods must ship classes*.dex jars; Mixin/ASM is unavailable on ART. */
    private static String validateAndroidCodeMod(ModManifest m) {
        if (!m.mixins.isEmpty()) {
            return "Mixin configs are not supported on Android (ART); remove \"mixins\" from mod.json";
        }
        if (m.codeJars.isEmpty()) {
            return "code mod has no code jar";
        }
        boolean anyDex = false;
        for (Path jar : m.codeJars) {
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                boolean jarDex = false;
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory()) {
                        continue;
                    }
                    String name = entry.getName();
                    if (name.endsWith(".class")) {
                        return "contains JVM bytecode (" + name + "); build an Android DEX mod with 'sheep mobile pack-mod'";
                    }
                    if (name.equals("classes.dex") || (name.startsWith("classes") && name.endsWith(".dex") && name.length() > "classes.dex".length())) {
                        jarDex = true;
                    }
                }
                if (m.hasEntrypoint() && !jarDex) {
                    return "code jar " + jar.getFileName() + " has no classes.dex; build an Android DEX mod with 'sheep mobile pack-mod'";
                }
                anyDex |= jarDex;
            } catch (IOException e) {
                return "unable to read code jar " + jar.getFileName() + ": " + e.getMessage();
            }
        }
        if (m.hasEntrypoint() && !anyDex) {
            return "code mod has no classes.dex; build an Android DEX mod with 'sheep mobile pack-mod'";
        }
        return null;
    }

    private static String validateCodeMod(ModManifest m, Map<String, Set<String>> claimedClasses) {
        if (m.codeJars.isEmpty()) {
            return "code mod has no code jars (expected a jar mod or lib/*.jar for folder mods)";
        }
        Set<String> classes = new LinkedHashSet<String>();
        Set<String> entriesSeen = new HashSet<String>();
        boolean mainFound = false;
        String mainPath = m.mainClass == null ? null : m.mainClass.replace('.', '/') + ".class";
        if (m.mainClass != null && (m.mainClass.matches(".*[;\\[\\s].*") || m.mainClass.startsWith(".") || m.mainClass.endsWith("."))) {
            return "invalid entrypoint class name '" + m.mainClass + "'";
        }
        for (Path jar : m.codeJars) {
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry entry = entries.nextElement();
                    if (entry.isDirectory()) {
                        continue;
                    }
                    String name = entry.getName();
                    entriesSeen.add(name);
                    if (!name.endsWith(".class")) {
                        continue;
                    }
                    if (name.startsWith("META-INF/") || name.equals("module-info.class") || name.equals("package-info.class")) {
                        continue;
                    }
                    if (name.startsWith("sheep/loader/")) {
                        return "must not bundle loader classes (" + name + ")";
                    }
                    if (name.startsWith("sheep/api/") && !"sheep.api".equals(m.id)) {
                        return "must not bundle sheep-api classes (" + name + "); depend on mod 'sheep.api' instead";
                    }
                    String fqcn = name.substring(0, name.length() - ".class".length()).replace('/', '.');
                    if (mainPath != null && mainPath.equals(name)) {
                        mainFound = true;
                    }
                    if (!classes.add(fqcn)) {
                        return "duplicate class inside its own code jars: " + fqcn;
                    }
                    Set<String> owners = claimedClasses.get(fqcn);
                    if (owners != null && !owners.isEmpty()) {
                        return "duplicate class " + fqcn + " already provided by another mod";
                    }
                }
            } catch (IOException e) {
                return "unable to read code jar " + jar.getFileName() + ": " + e.getMessage();
            }
        }
        if (m.hasEntrypoint() && !mainFound) {
            return "entrypoint class " + m.mainClass + " was not found in its code jars";
        }
        for (String cfg : m.mixins) {
            if (!entriesSeen.contains(cfg)) {
                return "mixin config '" + cfg + "' was not found at the root of its code jars";
            }
        }
        for (String fqcn : classes) {
            Set<String> owners = claimedClasses.get(fqcn);
            if (owners == null) {
                owners = new HashSet<String>();
                claimedClasses.put(fqcn, owners);
            }
            owners.add(m.id);
        }
        return null;
    }
}
