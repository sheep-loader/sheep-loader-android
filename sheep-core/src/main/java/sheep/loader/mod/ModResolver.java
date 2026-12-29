package sheep.loader.mod;

import sheep.loader.adapter.Adapter;
import sheep.loader.crypto.EncryptedArchiveHandler;
import sheep.loader.crypto.EncryptedArchiveRequest;
import sheep.loader.crypto.EncryptedModSupport;
import sheep.loader.log.SheepLog;
import sheep.loader.util.Hashes;
import sheep.loader.util.VersionRequirement;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Discovers mod packages directly under {@code sheep-mod/} and resolves
 * schemaVersion 3 metadata, dependencies, platform environment, load order and
 * code-package conflicts. Mod metadata no longer restricts the game build.
 */
public final class ModResolver {
    private static final String LOADER_ID = "sheeploader";
    private static final String API_ID = "sheep.api";

    private ModResolver() {
    }

    public static ModResolution resolve(Path sheepHome, Adapter adapter, ModConfig config, SheepLog log) {
        return resolve(sheepHome, adapter, config, log, null);
    }

    /** Resolves mods and decrypts encrypted archives through the supplied decryptor mod handler. */
    public static ModResolution resolve(Path sheepHome, Adapter adapter, ModConfig config, SheepLog log,
                                        EncryptedArchiveHandler decryptor) {
        return resolveInternal(sheepHome, adapter, config, log, false, decryptor);
    }

    /** Android variant: entrypoints use Android DEX, environment filters pc/android, mixins rejected on ART. */
    public static ModResolution resolveAndroid(Path sheepHome, Adapter adapter, ModConfig config, SheepLog log) {
        return resolveInternal(sheepHome, adapter, config, log, true, null);
    }

    public static ModResolution resolveAndroid(Path sheepHome, Adapter adapter, ModConfig config, SheepLog log,
                                               EncryptedArchiveHandler decryptor) {
        return resolveInternal(sheepHome, adapter, config, log, true, decryptor);
    }

    private static ModResolution resolveInternal(Path sheepHome, Adapter adapter, ModConfig config, SheepLog log,
                                                 boolean androidDex, EncryptedArchiveHandler decryptor) {
        Map<String, ModManifest> candidates = new TreeMap<String, ModManifest>();
        Map<String, String> errors = new LinkedHashMap<String, String>();
        discover(sheepHome, candidates, errors, log);

        Set<String> failed = new LinkedHashSet<String>();
        Set<String> disabledByConfig = new LinkedHashSet<String>();

        for (ModManifest m : new ArrayList<ModManifest>(candidates.values())) {
            for (String warning : m.warnings) {
                log.warn("Mod " + m.id + ": " + warning);
            }
            if (config.disabled.contains(m.id)) {
                failed.add(m.id);
                disabledByConfig.add(m.id);
                log.info("Mod disabled by config: " + m.id);
                continue;
            }
            if (!m.environmentMatches(androidDex)) {
                failed.add(m.id);
                log.info("Mod skipped on this platform: " + m.id + " (environment=" + m.environment + ")");
                continue;
            }
            String nestedError = prepareNestedJars(m, sheepHome, androidDex);
            if (nestedError != null) {
                failed.add(m.id);
                errors.put(m.id, nestedError);
            }
        }

        List<ModManifest> ordered = null;
        Map<String, Set<String>> claimedClasses = new HashMap<String, Set<String>>();
        Map<String, Map<String, byte[]>> decryptedEntries = new LinkedHashMap<String, Map<String, byte[]>>();
        Map<String, ModSignature.Result> signatureResults = new LinkedHashMap<String, ModSignature.Result>();
        Set<String> warnedRecommendations = new HashSet<String>();

        while (true) {
            boolean newlyFailed = false;

            // 1. Required dependencies: virtual loader/API mods plus candidates and provides aliases.
            Map<String, String> providedBy = buildProvidedBy(candidates, failed);
            for (ModManifest m : candidates.values()) {
                if (failed.contains(m.id)) {
                    continue;
                }
                for (Map.Entry<String, List<String>> dep : m.dependencies.entrySet()) {
                    Target target = findTarget(dep.getKey(), candidates, failed, providedBy, androidDex);
                    String reason = null;
                    if (target == null) {
                        reason = "missing dependency '" + dep.getKey() + "' (" + String.join(" || ", dep.getValue()) + ")";
                    } else if (target.failed) {
                        reason = "dependency '" + dep.getKey() + "' is disabled";
                    } else if (!VersionRequirement.matchesAny(target.version, dep.getValue())) {
                        reason = "dependency '" + dep.getKey() + "' version " + target.version
                                + " does not satisfy " + String.join(" || ", dep.getValue());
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

            // 1a. Optional dependencies: log only, never disable the declaring mod.
            for (ModManifest m : candidates.values()) {
                if (failed.contains(m.id)) {
                    continue;
                }
                logOptionalDependencies(m.id, "recommends", m.recommends, candidates, failed, providedBy, androidDex, log, warnedRecommendations, true);
                logOptionalDependencies(m.id, "suggests", m.suggests, candidates, failed, providedBy, androidDex, log, warnedRecommendations, false);
            }

            // 1b. Declarative conflicts/breaks: snapshot before failures so mutual declarations disable both sides.
            Map<String, String> conflictErrors = new LinkedHashMap<String, String>();
            for (ModManifest m : candidates.values()) {
                if (failed.contains(m.id)) {
                    continue;
                }
                checkConflicts(m.id, "breaks", m.breaks, candidates, failed, providedBy, androidDex, conflictErrors);
                if (!conflictErrors.containsKey(m.id)) {
                    checkConflicts(m.id, "conflicts", m.conflicts, candidates, failed, providedBy, androidDex, conflictErrors);
                }
            }
            if (!conflictErrors.isEmpty()) {
                for (Map.Entry<String, String> e : conflictErrors.entrySet()) {
                    failed.add(e.getKey());
                    errors.put(e.getKey(), e.getValue());
                }
                continue;
            }

            // 1c. Decrypt encrypted mod archives before ordering/code validation/overlay.
            Map<String, String> decryptErrors = new LinkedHashMap<String, String>();
            for (ModManifest m : candidates.values()) {
                if (failed.contains(m.id) || !m.hasEncryptedArchive() || decryptedEntries.containsKey(m.id)) {
                    continue;
                }
                if (!m.mixins.isEmpty()) {
                    decryptErrors.put(m.id, "encrypted mods do not support mixins (sheep-crypt-v1)");
                    continue;
                }
                if (!m.jars.isEmpty()) {
                    decryptErrors.put(m.id, "encrypted mods do not support nested jars (sheep-crypt-v1)");
                    continue;
                }
                if (decryptor == null) {
                    decryptErrors.put(m.id, "encrypted archive requires installed decryptor mod 'sheep.crypto'");
                    continue;
                }
                try {
                    byte[] archiveBytes = EncryptedModSupport.readEntry(m.source, m.archive, m.encryptedArchive.path);
                    if (archiveBytes == null) {
                        throw new IOException("encrypted archive not found: " + m.encryptedArchive.path);
                    }
                    EncryptedArchiveRequest request = new EncryptedArchiveRequest(
                            m.id, m.version, m.encryptedArchive.format, m.encryptedArchive.path, archiveBytes,
                            m.encryptedArchive.keyId, m.encryptedArchive.keyMode,
                            m.encryptedArchive.wrappedKey, m.encryptedArchive.ephemeralPublicKey,
                            m.encryptedArchive.keySalt, m.encryptedArchive.serverUrl,
                            m.encryptedArchive.clientToken, m.encryptedArchive.expectedServerToken);
                    Map<String, byte[]> entries = EncryptedModSupport.normalizeEntries(decryptor.decrypt(request));
                    decryptedEntries.put(m.id, entries);
                    log.info("Decrypted encrypted archive for mod " + m.id + " (" + entries.size() + " entries)");
                } catch (Throwable t) {
                    String message = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                    decryptErrors.put(m.id, "encrypted archive failed: " + message);
                }
            }
            if (!decryptErrors.isEmpty()) {
                for (Map.Entry<String, String> e : decryptErrors.entrySet()) {
                    failed.add(e.getKey());
                    errors.put(e.getKey(), e.getValue());
                }
                continue;
            }

            // 1d. Optional detached signature verification.
            Map<String, String> signatureErrors = new LinkedHashMap<String, String>();
            for (ModManifest m : candidates.values()) {
                if (failed.contains(m.id)) {
                    continue;
                }
                ModSignature.Result sig = signatureResults.get(m.id);
                if (sig == null) {
                    sig = ModSignature.verify(m);
                    signatureResults.put(m.id, sig);
                }
                if (sig.signed && !sig.valid) {
                    signatureErrors.put(m.id, "signature invalid: " + sig.reason);
                }
            }
            if (!signatureErrors.isEmpty()) {
                for (Map.Entry<String, String> e : signatureErrors.entrySet()) {
                    failed.add(e.getKey());
                    errors.put(e.getKey(), e.getValue());
                }
                continue;
            }

            // 2. Build ordering graph and run Kahn's algorithm with deterministic priority/id tie-breaking.
            Set<String> active = new LinkedHashSet<String>();
            Map<String, Set<String>> outgoing = new HashMap<String, Set<String>>();
            Map<String, Integer> indegree = new HashMap<String, Integer>();
            for (ModManifest m : candidates.values()) {
                if (!failed.contains(m.id)) {
                    active.add(m.id);
                    outgoing.put(m.id, new LinkedHashSet<String>());
                    indegree.put(m.id, Integer.valueOf(0));
                }
            }
            for (String id : active) {
                ModManifest m = candidates.get(id);
                for (String dep : m.dependencies.keySet()) {
                    String providerId = resolveProviderId(dep, candidates, providedBy, androidDex);
                    if (providerId != null && active.contains(providerId) && !providerId.equals(id)) {
                        addEdge(outgoing, indegree, providerId, id);
                    }
                }
                addOptionalEdges(m.recommends, id, candidates, active, providedBy, androidDex, outgoing, indegree);
                addOptionalEdges(m.suggests, id, candidates, active, providedBy, androidDex, outgoing, indegree);
                for (String after : m.loadAfter) {
                    if (active.contains(after) && !after.equals(id)) {
                        addEdge(outgoing, indegree, after, id);
                    }
                }
            }
            for (int i = 0; i < config.order.size(); i++) {
                String a = config.order.get(i);
                if (!active.contains(a)) {
                    continue;
                }
                for (int j = i + 1; j < config.order.size(); j++) {
                    String b = config.order.get(j);
                    if (!active.contains(b) || a.equals(b)) {
                        continue;
                    }
                    addEdge(outgoing, indegree, a, b);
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
                    indegree.put(next, Integer.valueOf(d));
                    if (d == 0) {
                        ready.add(next);
                    }
                }
            }
            if (sorted.size() != active.size()) {
                List<String> remaining = new ArrayList<String>();
                for (String id : active) {
                    if (!sorted.contains(id)) {
                        remaining.add(id);
                    }
                }
                for (String id : remaining) {
                    failed.add(id);
                    errors.put(id, "dependency cycle or blocked by disabled dependency");
                }
                continue;
            }

            // 3. Validate code packages, entrypoints, mixins, embedded code and Android constraints.
            claimedClasses.clear();
            boolean codeFailure = false;
            for (String id : sorted) {
                ModManifest m = candidates.get(id);
                if (!androidDex && !m.hasCode(false) && !m.hasEmbeddedCode()) {
                    continue;
                }
                String codeError = null;
                if (androidDex) {
                    if (m.hasCode(true)) {
                        codeError = validateAndroidCodeMod(m, decryptedEntries.get(m.id));
                    }
                    if (codeError == null && m.hasEmbeddedCode()) {
                        codeError = validateEmbeddedCode(m, true);
                    }
                    if (codeError == null) {
                        codeError = validateAndroidPermissions(m);
                    }
                } else {
                    if (m.hasCode(false)) {
                        codeError = validateCodeMod(m, claimedClasses, decryptedEntries.get(m.id));
                    }
                    if (codeError == null && m.hasEmbeddedCode()) {
                        codeError = validateEmbeddedCode(m, false);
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

        for (Map.Entry<String, String> err : errors.entrySet()) {
            log.error("Mod '" + err.getKey() + "' disabled: " + err.getValue());
        }
        if (ordered != null) {
            for (ModManifest m : ordered) {
                ModSignature.Result sig = signatureResults.get(m.id);
                String author = m.author == null ? "(unspecified)" : m.author;
                if (sig != null && sig.signed && sig.valid) {
                    log.info("Mod signature OK [" + m.id + "] author=" + author + " key=" + sig.fingerprint);
                } else {
                    log.info("Mod unsigned [" + m.id + "] author=" + author + " (optional signing)");
                }
            }
        }
        return new ModResolution(ordered, errors, new ArrayList<String>(disabledByConfig),
                decryptedEntries, signatureResults);
    }

    private static void logOptionalDependencies(String ownerId, String kind, Map<String, List<String>> optional,
                                                Map<String, ModManifest> candidates, Set<String> failed,
                                                Map<String, String> providedBy, boolean androidDex, SheepLog log,
                                                Set<String> warned, boolean warning) {
        for (Map.Entry<String, List<String>> dep : optional.entrySet()) {
            Target target = findTarget(dep.getKey(), candidates, failed, providedBy, androidDex);
            if (target == null) {
                continue;
            }
            if (target.failed) {
                if (warned.add(ownerId + "|" + kind + "|" + dep.getKey())) {
                    log.warn("Optional dependency '" + dep.getKey() + "' for " + ownerId + " is disabled");
                }
                continue;
            }
            if (!VersionRequirement.matchesAny(target.version, dep.getValue()) && warned.add(ownerId + "|" + kind + "|" + dep.getKey())) {
                String message = "Optional dependency '" + dep.getKey() + "' version " + target.version
                        + " does not satisfy " + String.join(" || ", dep.getValue()) + " for " + ownerId;
                if (warning) {
                    log.warn(message);
                } else {
                    log.info(message);
                }
            }
        }
    }

    private static void checkConflicts(String ownerId, String kind, Map<String, List<String>> declared,
                                       Map<String, ModManifest> candidates, Set<String> failed,
                                       Map<String, String> providedBy, boolean androidDex,
                                       Map<String, String> conflictErrors) {
        for (Map.Entry<String, List<String>> conflict : declared.entrySet()) {
            Target target = findTarget(conflict.getKey(), candidates, failed, providedBy, androidDex);
            if (target == null || target.failed) {
                continue;
            }
            if (VersionRequirement.matchesAny(target.version, conflict.getValue())) {
                conflictErrors.put(ownerId, kind + " with '" + conflict.getKey() + "' version " + target.version
                        + " (declared " + String.join(" || ", conflict.getValue()) + ")");
                return;
            }
        }
    }

    private static void addOptionalEdges(Map<String, List<String>> optional, String ownerId,
                                         Map<String, ModManifest> candidates, Set<String> active,
                                         Map<String, String> providedBy, boolean androidDex,
                                         Map<String, Set<String>> outgoing, Map<String, Integer> indegree) {
        for (Map.Entry<String, List<String>> dep : optional.entrySet()) {
            String providerId = resolveProviderId(dep.getKey(), candidates, providedBy, androidDex);
            if (providerId != null && active.contains(providerId) && !providerId.equals(ownerId)) {
                addEdge(outgoing, indegree, providerId, ownerId);
            }
        }
    }

    private static Map<String, String> buildProvidedBy(Map<String, ModManifest> candidates, Set<String> failed) {
        Map<String, String> providedBy = new LinkedHashMap<String, String>();
        for (ModManifest m : candidates.values()) {
            if (failed.contains(m.id)) {
                continue;
            }
            for (String alias : m.provides) {
                if (!providedBy.containsKey(alias)) {
                    providedBy.put(alias, m.id);
                }
            }
        }
        return providedBy;
    }

    private static String resolveProviderId(String id, Map<String, ModManifest> candidates,
                                            Map<String, String> providedBy, boolean androidDex) {
        if (LOADER_ID.equals(id)) {
            return LOADER_ID;
        }
        if (API_ID.equals(id) && androidDex) {
            return API_ID;
        }
        if (candidates.containsKey(id)) {
            return id;
        }
        return providedBy.get(id);
    }

    private static Target findTarget(String id, Map<String, ModManifest> candidates, Set<String> failed,
                                     Map<String, String> providedBy, boolean androidDex) {
        if (LOADER_ID.equals(id)) {
            return new Target(LOADER_ID, Adapter.API_VERSION, false, false);
        }
        if (API_ID.equals(id) && androidDex) {
            return new Target(API_ID, Adapter.API_VERSION, false, false);
        }
        String providerId = resolveProviderId(id, candidates, providedBy, androidDex);
        if (providerId == null) {
            return null;
        }
        ModManifest target = candidates.get(providerId);
        if (target == null) {
            return null;
        }
        return new Target(providerId, target.version, failed.contains(providerId), true);
    }

    private static final class Target {
        final String id;
        final String version;
        final boolean failed;
        final boolean mod;

        Target(String id, String version, boolean failed, boolean mod) {
            this.id = id;
            this.version = version;
            this.failed = failed;
            this.mod = mod;
        }
    }

    private static void addEdge(Map<String, Set<String>> outgoing, Map<String, Integer> indegree, String from, String to) {
        if (outgoing.get(from).add(to)) {
            indegree.put(to, Integer.valueOf(indegree.get(to).intValue() + 1));
        }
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
        String lower = fileName.toLowerCase(Locale.ROOT);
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
                    registerCandidate(manifest, fileName, candidates, errors);
                } else if (Files.isRegularFile(child) && isJarModFileName(fileName)) {
                    String text = ModManifest.readModJsonFromJar(child);
                    if (text == null) {
                        log.warn("Ignoring jar without mod.json: " + fileName);
                        continue;
                    }
                    ModManifest manifest = ModManifest.parse(child, true, text);
                    registerCandidate(manifest, fileName, candidates, errors);
                }
            } catch (Exception e) {
                errors.put(fileName, "invalid mod package: " + e.getMessage());
            }
        }
    }

    private static void registerCandidate(ModManifest manifest, String sourceName,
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
        if (m == null) {
            return "missing manifest";
        }
        if (adapter != null) {
            List<String> loaderRange = m.dependencies.get(LOADER_ID);
            if (loaderRange != null && !VersionRequirement.matchesAny(Adapter.API_VERSION, loaderRange)) {
                return "requires loader " + String.join(" || ", loaderRange) + " but loader provides " + Adapter.API_VERSION;
            }
        }
        if (m.hasCode(false)) {
            String codeError = validateCodeMod(m, new HashMap<String, Set<String>>(), null, false);
            if (codeError != null) {
                return codeError;
            }
        }
        return validateEmbeddedCode(m, false);
    }

    private static String prepareNestedJars(ModManifest m, Path sheepHome, boolean androidDex) {
        if (m.jars.isEmpty()) {
            return null;
        }
        if (androidDex) {
            return "nested jars are not supported on Android (ART requires DEX); merge them with pack-mod";
        }
        if (m.hasEncryptedArchive()) {
            return "encrypted mods do not support nested jars (sheep-crypt-v1)";
        }
        for (String rel : m.jars) {
            try {
                if (!m.archive) {
                    Path root = m.source.toAbsolutePath().normalize();
                    Path jar = root.resolve(rel).normalize();
                    if (!jar.startsWith(root) || !Files.isRegularFile(jar)) {
                        return "nested jar not found: " + rel;
                    }
                    m.addCodeJar(jar);
                } else {
                    try (ZipFile zip = new ZipFile(m.source.toFile())) {
                        ZipEntry entry = zip.getEntry(rel);
                        if (entry == null || entry.isDirectory()) {
                            return "nested jar not found in package: " + rel;
                        }
                        byte[] bytes;
                        try (InputStream in = zip.getInputStream(entry)) {
                            bytes = readAll(in);
                        }
                        Path cacheDir = sheepHome.resolve(".sheep").resolve("cache").resolve("nested").resolve(m.id);
                        Files.createDirectories(cacheDir);
                        String base = new File(rel).getName();
                        Path target = cacheDir.resolve(Hashes.sha256Hex(bytes).substring(0, 16) + "-" + base);
                        if (!Files.isRegularFile(target)) {
                            Path temp = target.resolveSibling(target.getFileName().toString() + ".tmp");
                            Files.write(temp, bytes);
                            try {
                                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                            } catch (IOException e) {
                                Files.deleteIfExists(temp);
                                throw e;
                            }
                        }
                        m.addCodeJar(target);
                    }
                }
            } catch (IOException e) {
                return "unable to read nested jar " + rel + ": " + e.getMessage();
            }
        }
        return null;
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

    private static String validateCodeMod(ModManifest m, Map<String, Set<String>> claimedClasses) {
        return validateCodeMod(m, claimedClasses, null, false);
    }

    private static String validateCodeMod(ModManifest m, Map<String, Set<String>> claimedClasses,
                                          Map<String, byte[]> decryptedEntries) {
        return validateCodeMod(m, claimedClasses, decryptedEntries, false);
    }

    private static String validateCodeMod(ModManifest m, Map<String, Set<String>> claimedClasses,
                                          Map<String, byte[]> decryptedEntries, boolean androidDex) {
        if (decryptedEntries == null && m.codeJars.isEmpty()) {
            return "code mod has no code jars (expected a jar mod, lib/*.jar, or jars[] for folder mods)";
        }
        Set<String> classes = new LinkedHashSet<String>();
        Set<String> entriesSeen = new HashSet<String>();
        List<String> entryClasses = m.entrypointClasses(androidDex);
        Set<String> foundEntrypoints = new HashSet<String>();
        for (String cls : entryClasses) {
            if (cls == null || cls.matches(".*[;\\[\\s].*") || cls.startsWith(".") || cls.endsWith(".")) {
                return "invalid entrypoint class name '" + cls + "'";
            }
        }
        if (decryptedEntries != null) {
            for (String name : decryptedEntries.keySet()) {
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
                if (entryClasses.contains(fqcn)) {
                    foundEntrypoints.add(fqcn);
                }
                if (!classes.add(fqcn)) {
                    return "duplicate class inside its own code jars: " + fqcn;
                }
                Set<String> owners = claimedClasses.get(fqcn);
                if (owners != null && !owners.isEmpty()) {
                    return "duplicate class " + fqcn + " already provided by another mod";
                }
            }
        } else {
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
                        if (entryClasses.contains(fqcn)) {
                            foundEntrypoints.add(fqcn);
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
        }
        for (String cls : entryClasses) {
            if (!foundEntrypoints.contains(cls)) {
                return "entrypoint class " + cls + " was not found in its "
                        + (decryptedEntries != null ? "decrypted archive" : "code jars");
            }
        }
        for (String cfg : m.activeMixins(androidDex)) {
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

    /** Android validation: code mods must ship classes*.dex jars; Mixin/ASM is unavailable on ART. */
    private static String validateAndroidCodeMod(ModManifest m, Map<String, byte[]> decryptedEntries) {
        if (!m.activeMixins(true).isEmpty()) {
            return "Mixin configs are not supported on Android (ART); remove \"mixins\" from mod.json";
        }
        List<String> entryClasses = m.entrypointClasses(true);
        if (decryptedEntries != null) {
            boolean anyDex = false;
            String firstClass = null;
            for (String name : decryptedEntries.keySet()) {
                if (name.endsWith(".class") && !name.startsWith("META-INF/")) {
                    if (firstClass == null) {
                        firstClass = name;
                    }
                }
                if (name.equals("classes.dex") || (name.startsWith("classes") && name.endsWith(".dex") && name.length() > "classes.dex".length())) {
                    anyDex = true;
                }
            }
            if (!entryClasses.isEmpty() && !anyDex) {
                return firstClass != null
                        ? "contains JVM bytecode (" + firstClass + "); build an Android DEX mod with 'sheep mobile pack-mod'"
                        : "decrypted archive has no classes.dex; build an Android DEX mod with 'sheep mobile pack-mod'";
            }
            return null;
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
                if (!entryClasses.isEmpty() && !jarDex) {
                    return "code jar " + jar.getFileName() + " has no classes.dex; build an Android DEX mod with 'sheep mobile pack-mod'";
                }
                anyDex |= jarDex;
            } catch (IOException e) {
                return "unable to read code jar " + jar.getFileName() + ": " + e.getMessage();
            }
        }
        if (!entryClasses.isEmpty() && !anyDex) {
            return "code mod has no classes.dex; build an Android DEX mod with 'sheep mobile pack-mod'";
        }
        return null;
    }

    private static String validateAndroidPermissions(ModManifest m) {
        try {
            Class<?> cls = Class.forName("sheep.loader.mod.AndroidPermissions");
            java.lang.reflect.Method method = cls.getMethod("validate", ModManifest.class);
            Object result = method.invoke(null, m);
            return result instanceof String ? (String) result : null;
        } catch (ClassNotFoundException e) {
            return null;
        } catch (Throwable t) {
            return "unable to validate Android permissions: " + t.getMessage();
        }
    }

    private static byte[] readAll(InputStream in) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }
}
