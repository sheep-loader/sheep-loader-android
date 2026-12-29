package sheep.loader.fs;

import sheep.loader.json.Json;
import sheep.loader.json.JsonPatchEngine;
import sheep.loader.json.PatchRule;
import sheep.loader.log.SheepLog;
import sheep.loader.util.FileUtil;
import sheep.loader.util.Hashes;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Read-only virtual file overlay built from enabled mods.
 *
 * <p>Any game-relative file path can be overlaid (including {@code settings/},
 * {@code saves/}, {@code statistics/} and root-level files), except paths
 * under the loader-owned {@code sheep-mod/} and {@code .sheep} directories.
 * Source files are never copied into the game tree; JAR resources and merged
 * JSON documents are materialized under {@code .sheep/cache/overlay}. Nothing
 * in this class writes to the original game files or to mod packages.</p>
 */
public final class OverlayEngine {
    /** Top-level loader-owned directories that are never valid overlay targets. */
    public static final Set<String> RESERVED_ROOTS = Collections.unmodifiableSet(
            new LinkedHashSet<String>(Arrays.asList("sheep-mod", ".sheep")));

    /** Directory-mod metadata directories; they are consumed by the loader instead of being overlaid. */
    private static final Set<String> MOD_METADATA_DIRS = Collections.unmodifiableSet(
            new LinkedHashSet<String>(Arrays.asList("lib", "patches", "lang", "scripts", "rules")));

    /** Root-level mod metadata files consumed by the loader; never overlaid as game files. */
    private static final Set<String> MOD_METADATA_FILES = Collections.unmodifiableSet(
            new LinkedHashSet<String>(Arrays.asList("mod.json", "android-permissions.json")));

    private final SheepLog log;
    private final BaseFileSource baseFiles;
    private final Path cacheDir;
    private final List<Source> sources;

    private final Map<String, List<OverlayFile>> filesByPath = new HashMap<String, List<OverlayFile>>();
    private final Map<String, List<OrderedPatch>> patchesByTarget = new HashMap<String, List<OrderedPatch>>();
    private final Map<String, List<LanguageOverride>> languagesByTarget = new HashMap<String, List<LanguageOverride>>();
    private final Map<String, Set<String>> virtualChildren = new HashMap<String, Set<String>>();
    private final Set<String> virtualDirs = new HashSet<String>();

    private final Map<String, ResolvedFile> resolvedCache = new ConcurrentHashMap<String, ResolvedFile>();
    private final Set<String> diagnostics = Collections.synchronizedSet(new LinkedHashSet<String>());
    private final Object resolveLock = new Object();

    public static final class Source {
        public final String modId;
        public final int order;
        public final Path path;
        public final boolean archive;
        /** When non-null, overlay content comes from decrypted in-memory entries instead of path/archive. */
        public final Map<String, byte[]> virtualEntries;

        public Source(String modId, int order, Path path, boolean archive) {
            this.modId = modId;
            this.order = order;
            this.path = path;
            this.archive = archive;
            this.virtualEntries = null;
        }

        public Source(String modId, int order, Map<String, byte[]> virtualEntries) {
            this.modId = modId;
            this.order = order;
            this.path = null;
            this.archive = false;
            this.virtualEntries = virtualEntries;
        }
    }

    public static final class ResolvedFile {
        /** Materialized cache path for ordinary mods; null for in-memory decrypted/encrypted entries. */
        public final Path path;
        public final boolean merged;
        /** In-memory bytes when the winning/participating source is an encrypted virtual entry. */
        public final byte[] data;

        ResolvedFile(Path path, boolean merged) {
            this.path = path;
            this.merged = merged;
            this.data = null;
        }

        ResolvedFile(byte[] data, boolean merged) {
            this.path = null;
            this.data = data;
            this.merged = merged;
        }

        public boolean isInMemory() {
            return data != null;
        }

        public byte[] readBytes() throws IOException {
            return data != null ? data.clone() : Files.readAllBytes(path);
        }

        public long length() {
            if (data != null) {
                return data.length;
            }
            try {
                return Files.size(path);
            } catch (IOException e) {
                return 0L;
            }
        }
    }

    private static final class OverlayFile {
        final String modId;
        final int modIndex;
        final int seq;
        final Path origin;
        final String entryName;
        final byte[] data;

        OverlayFile(String modId, int modIndex, int seq, Path origin, String entryName, byte[] data) {
            this.modId = modId;
            this.modIndex = modIndex;
            this.seq = seq;
            this.origin = origin;
            this.entryName = entryName;
            this.data = data;
        }

        byte[] readBytes() throws IOException {
            if (data != null) {
                return data;
            }
            if (entryName == null) {
                return Files.readAllBytes(origin);
            }
            try (ZipFile zip = new ZipFile(origin.toFile())) {
                ZipEntry entry = zip.getEntry(entryName);
                if (entry == null) {
                    throw new IOException("missing jar entry " + entryName + " in " + origin);
                }
                try (InputStream in = zip.getInputStream(entry)) {
                    return readAll(in);
                }
            }
        }
    }

    private static final class OrderedPatch {
        final PatchRule rule;
        final int modIndex;
        final int seq;
        final boolean inMemory;

        OrderedPatch(PatchRule rule, int modIndex, int seq, boolean inMemory) {
            this.rule = rule;
            this.modIndex = modIndex;
            this.seq = seq;
            this.inMemory = inMemory;
        }
    }

    private static final class LanguageOverride {
        final String modId;
        final int modIndex;
        final int seq;
        final String text;
        final String originDesc;
        final boolean inMemory;

        LanguageOverride(String modId, int modIndex, int seq, String text, String originDesc, boolean inMemory) {
            this.modId = modId;
            this.modIndex = modIndex;
            this.seq = seq;
            this.text = text;
            this.originDesc = originDesc;
            this.inMemory = inMemory;
        }
    }

    public OverlayEngine(Path gameRoot, Path sheepHomeCacheDir, List<Source> sourcesLowToHigh, SheepLog log) {
        this(new FsBaseFileSource(gameRoot), sheepHomeCacheDir, sourcesLowToHigh, log);
    }

    public OverlayEngine(BaseFileSource baseFiles, Path sheepHomeCacheDir, List<Source> sourcesLowToHigh, SheepLog log) {
        long startedNanos = System.nanoTime();
        this.log = log;
        this.baseFiles = baseFiles;
        this.cacheDir = sheepHomeCacheDir.toAbsolutePath().normalize().resolve("overlay");
        this.sources = new ArrayList<Source>(sourcesLowToHigh);
        Collections.sort(this.sources, new Comparator<Source>() {
            @Override
            public int compare(Source a, Source b) {
                return Integer.compare(a.order, b.order);
            }
        });
        try {
            FileUtil.deleteChildren(this.cacheDir);
            Files.createDirectories(this.cacheDir);
        } catch (IOException e) {
            log.warn("Unable to clean overlay cache " + this.cacheDir + ": " + e);
        }
        for (Source source : this.sources) {
            if (source.virtualEntries != null) {
                scanVirtualEntries(source);
            } else if (source.archive) {
                scanArchive(source);
            } else {
                scanDirectory(source);
            }
        }
        long elapsedMs = (System.nanoTime() - startedNanos) / 1000000L;
        log.info("Overlay index: " + filesByPath.size() + " file path(s), " + patchesByTarget.size() + " patch target(s), " + languagesByTarget.size() + " language target(s) from " + sources.size() + " mod(s) in " + elapsedMs + " ms");
    }

    // ------------------------------------------------------------------
    // Scanning
    // ------------------------------------------------------------------

    private void scanDirectory(final Source source) {
        final Path base = source.path;
        try {
            Files.walkFileTree(base, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (Files.isSymbolicLink(dir)) {
                        log.warn("Ignoring symlinked mod directory " + dir);
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    if (!dir.equals(base)) {
                        Path relPath = base.relativize(dir);
                        String rel = normalizeFilesystemRel(relPath);
                        if (rel == null || rel.isEmpty()) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                        if (relPath.getNameCount() == 1) {
                            String top = relPath.getFileName().toString();
                            if (MOD_METADATA_FILES.contains(top) || top.startsWith(".")
                                    || MOD_METADATA_DIRS.contains(top) || RESERVED_ROOTS.contains(top)) {
                                return FileVisitResult.SKIP_SUBTREE;
                            }
                        } else if (isReservedPath(rel)) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                    if (Files.isSymbolicLink(file) || !Files.isRegularFile(file)) {
                        return FileVisitResult.CONTINUE;
                    }
                    Path relPath = base.relativize(file);
                    if (relPath.getNameCount() == 1) {
                        String top = relPath.getFileName().toString();
                        if (MOD_METADATA_FILES.contains(top) || top.startsWith(".")) {
                            return FileVisitResult.CONTINUE;
                        }
                    }
                    String rel = normalizeFilesystemRel(relPath);
                    if (rel != null && isAllowedFile(rel)) {
                        addOverlayFile(source, rel, file, null);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException e) {
            log.error("Failed scanning mod directory " + source.path + ": " + e);
        }

        final Path langDir = source.path.resolve("lang");
        if (Files.isDirectory(langDir) && !Files.isSymbolicLink(langDir)) {
            final List<Path> langFiles = new ArrayList<Path>();
            try {
                Files.walkFileTree(langDir, new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        return Files.isSymbolicLink(dir) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (!Files.isSymbolicLink(file) && Files.isRegularFile(file) && file.getFileName().toString().endsWith(".properties")) {
                            langFiles.add(file);
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                log.error("Failed scanning language directory of " + source.modId + ": " + e);
            }
            Collections.sort(langFiles, new Comparator<Path>() {
                @Override
                public int compare(Path a, Path b) {
                    return a.toString().replace('\\', '/').compareTo(b.toString().replace('\\', '/'));
                }
            });
            for (Path file : langFiles) {
                String rel = normalizeFilesystemRel(langDir.relativize(file));
                String target = LanguageProperties.mapTarget(rel);
                if (target == null) {
                    log.warn("Ignoring unsupported language overlay path 'lang/" + rel + "' in " + source.modId);
                    continue;
                }
                try {
                    registerLanguageFile(source, target, Files.readAllBytes(file), "lang/" + rel + " (" + file + ")");
                } catch (IOException e) {
                    log.error("Unable to read language overlay " + file + ": " + e);
                }
            }
        }

        final Path patchesDir = source.path.resolve("patches");
        if (Files.isDirectory(patchesDir) && !Files.isSymbolicLink(patchesDir)) {
            final List<Path> patchFiles = new ArrayList<Path>();
            try {
                Files.walkFileTree(patchesDir, new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        return Files.isSymbolicLink(dir) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        if (!Files.isSymbolicLink(file) && Files.isRegularFile(file)) {
                            String rel = normalizeFilesystemRel(source.path.relativize(file));
                            if (rel != null && rel.endsWith(".patch.json")) {
                                patchFiles.add(file);
                            }
                        }
                        return FileVisitResult.CONTINUE;
                    }
                });
            } catch (IOException e) {
                log.error("Failed scanning patches of " + source.modId + ": " + e);
            }
            // Deterministic patch order inside one mod: sort by relative path.
            Collections.sort(patchFiles, new Comparator<Path>() {
                @Override
                public int compare(Path a, Path b) {
                    return a.toString().replace('\\', '/').compareTo(b.toString().replace('\\', '/'));
                }
            });
            for (Path file : patchFiles) {
                String rel = normalizeFilesystemRel(source.path.relativize(file));
                try {
                    registerPatchFile(source, rel, Files.readAllBytes(file), file.toString());
                } catch (IOException e) {
                    log.error("Unable to read patch " + file + ": " + e);
                }
            }
        }
    }

    private void scanVirtualEntries(Source source) {
        Map<String, byte[]> sorted = new java.util.TreeMap<String, byte[]>();
        for (Map.Entry<String, byte[]> e : source.virtualEntries.entrySet()) {
            String rel = FileUtil.normalizeRelative(e.getKey());
            if (rel == null || rel.isEmpty()) {
                log.warn("Ignoring unsafe decrypted entry '" + e.getKey() + "' in " + source.modId);
                continue;
            }
            sorted.put(rel, e.getValue());
        }
        Map<String, byte[]> archivePatches = new java.util.TreeMap<String, byte[]>();
        Map<String, byte[]> archiveLang = new java.util.TreeMap<String, byte[]>();
        for (Map.Entry<String, byte[]> e : sorted.entrySet()) {
            String rel = e.getKey();
            byte[] bytes = e.getValue();
            if ("mod.json".equals(rel) || "android-permissions.json".equals(rel)
                    || rel.startsWith("META-INF/") || rel.startsWith("lib/") || rel.startsWith("sheep.cipher/")
                    || rel.endsWith(".class") || rel.endsWith(".mixins.json")) {
                continue;
            }
            if (rel.startsWith("patches/")) {
                if (rel.endsWith(".patch.json")) {
                    archivePatches.put(rel, bytes);
                }
                continue;
            }
            if (rel.startsWith("scripts/") || rel.startsWith("rules/")) {
                continue;
            }
            if (rel.startsWith("lang/")) {
                if (rel.endsWith(".properties")) {
                    archiveLang.put(rel.substring("lang/".length()), bytes);
                }
                continue;
            }
            if (isAllowedFile(rel)) {
                addOverlayFileBytes(source, rel, bytes);
            }
        }
        for (Map.Entry<String, byte[]> e : archivePatches.entrySet()) {
            registerPatchFile(source, e.getKey(), e.getValue(), source.modId + "!encrypted!" + e.getKey());
        }
        for (Map.Entry<String, byte[]> e : archiveLang.entrySet()) {
            String target = LanguageProperties.mapTarget(e.getKey());
            if (target == null) {
                log.warn("Ignoring unsupported language overlay path 'lang/" + e.getKey() + "' in " + source.modId);
                continue;
            }
            registerLanguageFile(source, target, e.getValue(), source.modId + "!encrypted!lang/" + e.getKey());
        }
    }

    private void scanArchive(Source source) {
        // TreeMap keeps deterministic patch order inside one archive regardless of zip entry order.
        Map<String, byte[]> archivePatches = new java.util.TreeMap<String, byte[]>();
        Map<String, byte[]> archiveLang = new java.util.TreeMap<String, byte[]>();
        try (ZipFile zip = new ZipFile(source.path.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String raw = entry.getName();
                String rel = FileUtil.normalizeRelative(raw);
                if (rel == null || rel.isEmpty()) {
                    log.warn("Ignoring unsafe archive entry '" + raw + "' in " + source.path.getFileName());
                    continue;
                }
                // Loader/code metadata is not game content and must never become an overlay target.
                if (MOD_METADATA_FILES.contains(rel) || rel.startsWith("META-INF/") || rel.startsWith("lib/")
                        || rel.endsWith(".class") || rel.endsWith(".mixins.json")) {
                    continue;
                }
                if (rel.startsWith("patches/")) {
                    if (rel.endsWith(".patch.json")) {
                        try (InputStream in = zip.getInputStream(entry)) {
                            archivePatches.put(rel, readAll(in));
                        } catch (IOException e) {
                            log.error("Unable to read patch " + source.path.getFileName() + "!" + rel + ": " + e);
                        }
                    }
                    continue;
                }
                if (rel.startsWith("scripts/") || rel.startsWith("rules/")) {
                    continue;
                }
                if (rel.startsWith("lang/")) {
                    if (rel.endsWith(".properties")) {
                        try (InputStream in = zip.getInputStream(entry)) {
                            archiveLang.put(rel.substring("lang/".length()), readAll(in));
                        } catch (IOException e) {
                            log.error("Unable to read language overlay " + source.path.getFileName() + "!" + rel + ": " + e);
                        }
                    }
                    continue;
                }
                if (isAllowedFile(rel)) {
                    addOverlayFile(source, rel, source.path, rel);
                }
            }
        } catch (IOException e) {
            log.error("Failed scanning mod archive " + source.path + ": " + e);
        }
        for (Map.Entry<String, byte[]> e : archivePatches.entrySet()) {
            registerPatchFile(source, e.getKey(), e.getValue(), source.path.getFileName() + "!" + e.getKey());
        }
        for (Map.Entry<String, byte[]> e : archiveLang.entrySet()) {
            String target = LanguageProperties.mapTarget(e.getKey());
            if (target == null) {
                log.warn("Ignoring unsupported language overlay path 'lang/" + e.getKey() + "' in " + source.modId);
                continue;
            }
            registerLanguageFile(source, target, e.getValue(), source.path.getFileName() + "!lang/" + e.getKey());
        }
    }

    private void registerLanguageFile(Source source, String target, byte[] bytes, String originDesc) {
        List<LanguageOverride> list = languagesByTarget.get(target);
        if (list == null) {
            list = new ArrayList<LanguageOverride>();
            languagesByTarget.put(target, list);
        }
        list.add(new LanguageOverride(source.modId, source.order, list.size(),
                new String(bytes, StandardCharsets.UTF_8), originDesc, source.virtualEntries != null));
        registerVirtualPath(target);
        log.info("Registered language overlay from " + source.modId + ": " + originDesc + " -> " + target);
    }

    private void addOverlayFile(Source source, String rel, Path origin, String entryName) {
        List<OverlayFile> list = filesByPath.get(rel);
        if (list == null) {
            list = new ArrayList<OverlayFile>();
            filesByPath.put(rel, list);
        }
        int seq = list.size();
        list.add(new OverlayFile(source.modId, source.order, seq, origin, entryName, null));
        registerVirtualPath(rel);
    }

    private void addOverlayFileBytes(Source source, String rel, byte[] data) {
        List<OverlayFile> list = filesByPath.get(rel);
        if (list == null) {
            list = new ArrayList<OverlayFile>();
            filesByPath.put(rel, list);
        }
        int seq = list.size();
        list.add(new OverlayFile(source.modId, source.order, seq, null, null, data));
        registerVirtualPath(rel);
    }

    private void registerPatchFile(Source source, String relPath, byte[] bytes, String originDesc) {
        try {
            Map<String, Object> obj = Json.parseObject(new String(bytes, StandardCharsets.UTF_8));
            String target = Json.asString(obj.get("target"), null);
            if (target == null) {
                target = relPath.substring("patches/".length());
                if (target.endsWith(".patch.json")) {
                    target = target.substring(0, target.length() - ".patch.json".length());
                }
            }
            target = FileUtil.normalizeRelative(target);
            if (target == null || !isAllowedFile(target)) {
                log.error("Patch " + originDesc + " targets an unsupported path: " + obj.get("target"));
                diagnostics.add("invalid patch " + originDesc + ": targets unsupported path " + obj.get("target"));
                return;
            }
            List<Object> rawOps = Json.asArray(obj.get("ops"));
            if (rawOps == null) {
                log.error("Patch " + originDesc + " has no 'ops' array");
                diagnostics.add("invalid patch " + originDesc + ": missing ops array");
                return;
            }
            List<PatchRule.Op> ops = new ArrayList<PatchRule.Op>();
            for (int i = 0; i < rawOps.size(); i++) {
                Map<String, Object> raw = Json.asObject(rawOps.get(i));
                if (raw == null) {
                    log.error("Patch " + originDesc + " operation #" + (i + 1) + " is not an object");
                    diagnostics.add("invalid patch " + originDesc + ": operation #" + (i + 1) + " is not an object");
                    return;
                }
                String op = Json.asString(raw.get("op"), null);
                String path = Json.asString(raw.get("path"), null);
                if (op == null || path == null) {
                    log.error("Patch " + originDesc + " operation #" + (i + 1) + " needs 'op' and 'path'");
                    diagnostics.add("invalid patch " + originDesc + ": operation #" + (i + 1) + " needs op and path");
                    return;
                }
                JsonPatchEngine.parsePath(path); // validate syntax before registering the patch
                ops.add(new PatchRule.Op(op, path, raw.get("value")));
            }
            PatchRule rule = new PatchRule(source.modId, target, ops, originDesc);
            List<OrderedPatch> list = patchesByTarget.get(target);
            if (list == null) {
                list = new ArrayList<OrderedPatch>();
                patchesByTarget.put(target, list);
            }
            list.add(new OrderedPatch(rule, source.order, list.size(), source.virtualEntries != null));
            registerVirtualPath(target);
            log.info("Registered patch from " + source.modId + ": " + originDesc + " -> " + target + " (" + ops.size() + " op(s))");
        } catch (Exception e) {
            log.error("Invalid patch " + originDesc + ": " + e.getMessage());
            diagnostics.add("invalid patch " + originDesc + ": " + e.getMessage());
        }
    }

    private void registerVirtualPath(String rel) {
        String[] parts = rel.split("/");
        StringBuilder prefix = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            String parent = prefix.toString();
            String child = parts[i];
            if (i > 0) {
                Set<String> children = virtualChildren.get(parent);
                if (children == null) {
                    children = new LinkedHashSet<String>();
                    virtualChildren.put(parent, children);
                }
                children.add(child);
                virtualDirs.add(parent);
            }
            if (prefix.length() > 0) {
                prefix.append('/');
            }
            prefix.append(parts[i]);
        }
        if (parts.length > 1) {
            virtualDirs.add(rel);
        }
    }

    private static String normalizeFilesystemRel(Path rel) {
        StringBuilder sb = new StringBuilder();
        for (Path part : rel) {
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(part.toString());
        }
        return FileUtil.normalizeRelative(sb.toString());
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    // ------------------------------------------------------------------
    // Query / resolution
    // ------------------------------------------------------------------

    public static boolean isAllowedRoot(String name) {
        return name != null && !name.isEmpty() && !name.contains("/") && !RESERVED_ROOTS.contains(name);
    }

    private static boolean isReservedPath(String rel) {
        int slash = rel.indexOf('/');
        String top = slash < 0 ? rel : rel.substring(0, slash);
        return RESERVED_ROOTS.contains(top);
    }

    /**
     * True for any normalized relative file path except loader-owned paths
     * ({@code sheep-mod/**} and {@code .sheep/**}). Root-level files are allowed.
     */
    public static boolean isAllowedFile(String rel) {
        if (rel == null || rel.isEmpty()) {
            return false;
        }
        // Only normalized paths are accepted; this rejects "..", ".", duplicate slashes and backslashes.
        if (!rel.equals(FileUtil.normalizeRelative(rel))) {
            return false;
        }
        return !isReservedPath(rel);
    }

    /** Converts a game-relative request path to a normalized virtual path, or null if unsafe. */
    public static String normalizeRequestPath(String raw) {
        if (raw == null) {
            return null;
        }
        String s = raw.replace('\\', '/').trim();
        while (s.startsWith("./")) {
            s = s.substring(2);
        }
        if (s.startsWith("/")) {
            s = s.substring(1);
        }
        return FileUtil.normalizeRelative(s);
    }

    /** All normalized overlay target paths (full overrides, patches and language overrides), sorted. */
    public Set<String> overlayPaths() {
        Set<String> out = new java.util.TreeSet<String>();
        out.addAll(filesByPath.keySet());
        out.addAll(patchesByTarget.keySet());
        out.addAll(languagesByTarget.keySet());
        return out;
    }

    public Set<String> patchTargets() {
        return new java.util.TreeSet<String>(patchesByTarget.keySet());
    }

    /** Non-fatal/error diagnostics collected while indexing and resolving overlays (mod/package + target). */
    public List<String> diagnostics() {
        synchronized (diagnostics) {
            return new ArrayList<String>(diagnostics);
        }
    }

    public Set<String> languageTargets() {
        return new java.util.TreeSet<String>(languagesByTarget.keySet());
    }

    public boolean hasBaseFile(String rel) {
        return rel != null && baseFiles != null && baseFiles.exists(rel);
    }

    /** Human-readable list of every contribution to {@code rel}, in application order (low to high priority). */
    public List<String> describeContributors(String rel) {
        List<String> out = new ArrayList<String>();
        if (rel == null || !isAllowedFile(rel)) {
            return out;
        }
        List<OverlayFile> files = filesByPath.get(rel);
        if (files != null) {
            List<OverlayFile> sorted = new ArrayList<OverlayFile>(files);
            Collections.sort(sorted, new Comparator<OverlayFile>() {
                @Override
                public int compare(OverlayFile a, OverlayFile b) {
                    int c = Integer.compare(a.modIndex, b.modIndex);
                    return c != 0 ? c : Integer.compare(a.seq, b.seq);
                }
            });
            for (OverlayFile f : sorted) {
                out.add("full-file override from " + f.modId + " (" + describeOrigin(f) + ")");
            }
        }
        List<OrderedPatch> patches = patchesByTarget.get(rel);
        if (patches != null) {
            List<OrderedPatch> sorted = new ArrayList<OrderedPatch>(patches);
            Collections.sort(sorted, new Comparator<OrderedPatch>() {
                @Override
                public int compare(OrderedPatch a, OrderedPatch b) {
                    int c = Integer.compare(a.modIndex, b.modIndex);
                    return c != 0 ? c : Integer.compare(a.seq, b.seq);
                }
            });
            for (OrderedPatch p : sorted) {
                out.add("JSON patch from " + p.rule.modId + " (" + p.rule.source + ", " + p.rule.ops.size() + " op(s))");
            }
        }
        List<LanguageOverride> langs = languagesByTarget.get(rel);
        if (langs != null) {
            List<LanguageOverride> sorted = new ArrayList<LanguageOverride>(langs);
            Collections.sort(sorted, new Comparator<LanguageOverride>() {
                @Override
                public int compare(LanguageOverride a, LanguageOverride b) {
                    int c = Integer.compare(a.modIndex, b.modIndex);
                    return c != 0 ? c : Integer.compare(a.seq, b.seq);
                }
            });
            for (LanguageOverride l : sorted) {
                out.add("language key overlay from " + l.modId + " (" + l.originDesc + ")");
            }
        }
        return out;
    }

    private static String describeOrigin(OverlayFile f) {
        if (f.entryName == null) {
            return String.valueOf(f.origin);
        }
        return f.origin.getFileName() + "!" + f.entryName;
    }

    /** True if the overlay has any file, patch, or directory content at or below {@code rel}. */
    public boolean affects(String rel) {
        if (rel == null || rel.isEmpty()) {
            return false;
        }
        if (filesByPath.containsKey(rel)
                || patchesByTarget.containsKey(rel)
                || languagesByTarget.containsKey(rel)
                || virtualChildren.containsKey(rel)
                || virtualDirs.contains(rel)) {
            return true;
        }
        // libGDX I18NBundle loads an extension-less base handle (e.g. "game/languages/Bundle")
        // and then asks it for siblings such as "Bundle_cn_sp.properties". Wrap that base handle
        // as soon as an overlay contributes any sibling so the locale file lookup sees our data.
        if (rel.indexOf('.') < 0) {
            String dotted = rel + ".";
            String underscored = rel + "_";
            if (hasOverlayPrefix(filesByPath, dotted, underscored)
                    || hasOverlayPrefix(languagesByTarget, dotted, underscored)
                    || hasOverlayPrefix(patchesByTarget, dotted, underscored)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasOverlayPrefix(Map<String, ?> map, String dotted, String underscored) {
        for (String key : map.keySet()) {
            if (key.startsWith(dotted) || key.startsWith(underscored)) {
                return true;
            }
        }
        return false;
    }

    public boolean isVirtualDirectory(String rel) {
        return rel != null && virtualChildren.containsKey(rel);
    }

    /** Immediate virtual child names of {@code dirRel}, sorted for deterministic directory listings. */
    public Set<String> virtualChildren(String dirRel) {
        Set<String> children = dirRel == null ? null : virtualChildren.get(dirRel);
        if (children == null || children.isEmpty()) {
            return Collections.emptySet();
        }
        List<String> sorted = new ArrayList<String>(children);
        Collections.sort(sorted);
        return new LinkedHashSet<String>(sorted);
    }

    /** Resolves a virtual file path. Returns null when no mod provides or patches it. */
    public ResolvedFile resolve(String rel) {
        if (!isAllowedFile(rel)) {
            return null;
        }
        ResolvedFile cached = resolvedCache.get(rel);
        if (cached != null) {
            return cached;
        }
        List<OverlayFile> files = filesByPath.get(rel);
        List<OrderedPatch> patches = patchesByTarget.get(rel);
        List<LanguageOverride> languages = languagesByTarget.get(rel);
        if ((files == null || files.isEmpty()) && (patches == null || patches.isEmpty())
                && (languages == null || languages.isEmpty())) {
            return null;
        }
        synchronized (resolveLock) {
            cached = resolvedCache.get(rel);
            if (cached != null) {
                return cached;
            }
            ResolvedFile computed = compute(rel, files, patches, languages);
            if (computed != null) {
                resolvedCache.put(rel, computed);
            }
            return computed;
        }
    }

    /** Returns the full resolved entry (path or in-memory bytes) for a game-relative request. */
    public ResolvedFile resolveEntry(String requestPath) {
        String rel = normalizeRequestPath(requestPath);
        if (rel == null || !isAllowedFile(rel)) {
            return null;
        }
        ResolvedFile resolved = resolve(rel);
        if (resolved != null) {
            log.debug("FileManager overlay hit: " + rel + " -> "
                    + (resolved.isInMemory() ? "memory(" + resolved.length() + " bytes)" : resolved.path));
        }
        return resolved;
    }

    /** Convenience for callers that only need a materialized real file path, or null when unavailable/in-memory. */
    public Path resolveForLoad(String requestPath) {
        ResolvedFile resolved = resolveEntry(requestPath);
        return resolved == null ? null : resolved.path;
    }

    private ResolvedFile compute(String rel, List<OverlayFile> files, List<OrderedPatch> patches, List<LanguageOverride> languages) {
        List<OverlayFile> sortedFiles = files == null ? Collections.<OverlayFile>emptyList() : new ArrayList<OverlayFile>(files);
        Collections.sort(sortedFiles, new Comparator<OverlayFile>() {
            @Override
            public int compare(OverlayFile a, OverlayFile b) {
                int c = Integer.compare(a.modIndex, b.modIndex);
                return c != 0 ? c : Integer.compare(a.seq, b.seq);
            }
        });
        List<OrderedPatch> sortedPatches = patches == null ? Collections.<OrderedPatch>emptyList() : new ArrayList<OrderedPatch>(patches);
        Collections.sort(sortedPatches, new Comparator<OrderedPatch>() {
            @Override
            public int compare(OrderedPatch a, OrderedPatch b) {
                int c = Integer.compare(a.modIndex, b.modIndex);
                return c != 0 ? c : Integer.compare(a.seq, b.seq);
            }
        });

        List<LanguageOverride> sortedLanguages = languages == null ? Collections.<LanguageOverride>emptyList() : new ArrayList<LanguageOverride>(languages);
        Collections.sort(sortedLanguages, new Comparator<LanguageOverride>() {
            @Override
            public int compare(LanguageOverride a, LanguageOverride b) {
                int c = Integer.compare(a.modIndex, b.modIndex);
                return c != 0 ? c : Integer.compare(a.seq, b.seq);
            }
        });

        boolean inMemory = false;
        for (OverlayFile f : sortedFiles) {
            if (f.data != null) {
                inMemory = true;
            }
        }
        for (OrderedPatch p : sortedPatches) {
            if (p.inMemory) {
                inMemory = true;
            }
        }
        for (LanguageOverride l : sortedLanguages) {
            if (l.inMemory) {
                inMemory = true;
            }
        }
        if (sortedPatches.isEmpty() && sortedLanguages.isEmpty()) {
            if (sortedFiles.isEmpty()) {
                return null;
            }
            OverlayFile winner = sortedFiles.get(sortedFiles.size() - 1);
            try {
                if (inMemory || winner.data != null) {
                    // Never materialize encrypted/virtual entries to plaintext disk cache.
                    return new ResolvedFile(winner.readBytes(), false);
                }
                return new ResolvedFile(materializeSingle(rel, winner), false);
            } catch (IOException e) {
                log.error("Unable to read overlay file " + rel + " from " + winner.modId + ": " + e.getMessage());
                return null;
            }
        }

        // Composite targets: base document -> full-file replacements, JSON patches and language key overrides in mod order.
        final class Event {
            final int modIndex;
            final int kind; // 0 = full file, 1 = patch, 2 = language properties override
            final int seq;
            final OverlayFile file;
            final OrderedPatch patch;
            final LanguageOverride language;

            Event(OverlayFile file) {
                this.modIndex = file.modIndex;
                this.kind = 0;
                this.seq = file.seq;
                this.file = file;
                this.patch = null;
                this.language = null;
            }

            Event(OrderedPatch patch) {
                this.modIndex = patch.modIndex;
                this.kind = 1;
                this.seq = patch.seq;
                this.file = null;
                this.patch = patch;
                this.language = null;
            }

            Event(LanguageOverride language) {
                this.modIndex = language.modIndex;
                this.kind = 2;
                this.seq = language.seq;
                this.file = null;
                this.patch = null;
                this.language = language;
            }
        }

        List<Event> events = new ArrayList<Event>();
        for (OverlayFile f : sortedFiles) {
            events.add(new Event(f));
        }
        for (OrderedPatch p : sortedPatches) {
            events.add(new Event(p));
        }
        for (LanguageOverride l : sortedLanguages) {
            events.add(new Event(l));
        }
        Collections.sort(events, new Comparator<Event>() {
            @Override
            public int compare(Event a, Event b) {
                int c = Integer.compare(a.modIndex, b.modIndex);
                if (c != 0) {
                    return c;
                }
                c = Integer.compare(a.kind, b.kind);
                return c != 0 ? c : Integer.compare(a.seq, b.seq);
            }
        });

        byte[] current = null;
        if (baseFiles != null && baseFiles.exists(rel)) {
            try {
                current = baseFiles.readAllBytes(rel);
            } catch (IOException e) {
                log.warn("Unable to read base file for patch target " + rel + ": " + e.getMessage());
            }
        }

        for (Event event : events) {
            if (event.file != null) {
                try {
                    current = event.file.readBytes();
                } catch (IOException e) {
                    log.error("Unable to read full-file override " + rel + " from " + event.file.modId + ": " + e.getMessage());
                }
                continue;
            }
            if (event.language != null) {
                try {
                    String baseText = current == null ? "" : new String(current, StandardCharsets.UTF_8);
                    String mergedText = LanguageProperties.merge(baseText, event.language.text);
                    current = mergedText.getBytes(StandardCharsets.UTF_8);
                    log.debug("Applied language overlay from " + event.language.modId + " to " + rel);
                } catch (Exception e) {
                    log.error("Language overlay from " + event.language.modId + " failed on " + rel + ": " + e.getMessage());
                }
                continue;
            }
            PatchRule rule = event.patch.rule;
            if (current == null) {
                log.error("Patch " + rule.source + " from " + rule.modId + " skipped: no base or full-file content for " + rel);
                diagnostics.add("patch " + rule.source + " from " + rule.modId + " skipped: no base content for " + rel);
                continue;
            }
            try {
                String text = new String(current, StandardCharsets.UTF_8);
                Object root = Json.parse(text);
                Object patched = JsonPatchEngine.apply(root, rule.ops);
                current = Json.stringify(patched).getBytes(StandardCharsets.UTF_8);
                log.debug("Applied patch " + rule.source + " from " + rule.modId + " to " + rel);
            } catch (Exception e) {
                log.error("Patch " + rule.source + " from " + rule.modId + " failed on " + rel + " (previous content kept): " + e.getMessage());
                diagnostics.add("patch " + rule.source + " from " + rule.modId + " failed on " + rel + ": " + e.getMessage());
            }
        }

        if (current == null) {
            log.error("No content available for patched overlay file " + rel);
            return null;
        }
        if (inMemory) {
            // Keep protected/virtual resolved content in memory only.
            return new ResolvedFile(current, true);
        }
        try {
            Path out = cacheDir.resolve("merged").resolve(rel).normalize();
            FileUtil.writeAtomic(out, current);
            return new ResolvedFile(out, true);
        } catch (IOException e) {
            log.error("Unable to write merged overlay file " + rel + ": " + e.getMessage());
            return null;
        }
    }

    private Path materializeSingle(String rel, OverlayFile source) throws IOException {
        if (source.data == null && source.entryName == null) {
            return source.origin;
        }
        Path out = cacheDir.resolve("resolved").resolve(rel).normalize();
        FileUtil.writeAtomic(out, source.readBytes());
        return out;
    }
}
