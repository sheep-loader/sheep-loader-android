package sheep.loader.cli;

import sheep.loader.adapter.Adapter;
import sheep.loader.adapter.AdapterGenerator;
import sheep.loader.fs.OverlayEngine;
import sheep.loader.json.Json;
import sheep.loader.log.SheepLog;
import sheep.loader.mod.ModConfig;
import sheep.loader.mod.ModManifest;
import sheep.loader.mod.ModResolution;
import sheep.loader.mod.ModResolver;
import sheep.loader.util.GameTarget;
import sheep.loader.util.Hashes;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Read-only diagnostic CLI implemented in the loader jar. The installer calls
 * these methods in-process (the installer jar shades the loader diagnostics
 * classes) and the same commands can be run with the agent jar on the classpath.
 */
public final class SheepCli {
    private SheepCli() {
    }

    private static final class OverlayContext {
        final Adapter adapter;
        final Path sheepHome;
        final ModConfig config;
        final ModResolution resolution;
        final OverlayEngine overlay;

        OverlayContext(Adapter adapter, Path sheepHome, ModConfig config, ModResolution resolution, OverlayEngine overlay) {
            this.adapter = adapter;
            this.sheepHome = sheepHome;
            this.config = config;
            this.resolution = resolution;
            this.overlay = overlay;
        }
    }

    private static OverlayContext buildOverlayContext(Path gameDir) throws IOException {
        Path exe = GameTarget.resolve(gameDir);
        if (exe == null) {
            throw new IOException("aoh3.exe / game.jar not found in " + gameDir);
        }
        String sha = Hashes.sha256Hex(exe);
        Adapter adapter = AdapterGenerator.resolveAdapter(gameDir, exe, SheepCli.class.getClassLoader());
        if (adapter == null) {
            throw new IOException("no adapter for " + GameTarget.name(exe) + " sha256 " + sha + " and auto-adaptation failed");
        }
        Path sheepHome = gameDir.resolve("sheep-mod");
        SheepLog log = SheepLog.silent();
        ModConfig config = ModConfig.load(sheepHome, log);
        ModResolution resolution = ModResolver.resolve(sheepHome, adapter, config, log);
        List<OverlayEngine.Source> sources = new ArrayList<OverlayEngine.Source>();
        int order = 0;
        for (ModManifest m : resolution.ordered) {
            sources.add(new OverlayEngine.Source(m.id, order++, m.source, m.archive));
        }
        Path cacheDir = sheepHome.resolve(".sheep").resolve("cache");
        OverlayEngine overlay = new OverlayEngine(gameDir, cacheDir, sources, log);
        return new OverlayContext(adapter, sheepHome, config, resolution, overlay);
    }

    // ------------------------------------------------------------------
    // check-mod
    // ------------------------------------------------------------------

    public static int checkMod(Path modPath, Path gameDir, PrintStream out) {
        List<String> problems = new ArrayList<String>();
        Path nestedTempDir = null;
        try {
            if (!Files.exists(modPath)) {
                out.println("Mod path does not exist: " + modPath);
                return 1;
            }
            ModManifest manifest;
            boolean archive;
            String manifestText;
            if (Files.isDirectory(modPath)) {
                archive = false;
                Path mf = modPath.resolve("mod.json");
                if (!Files.isRegularFile(mf)) {
                    out.println("Directory mod has no mod.json: " + modPath);
                    return 1;
                }
                manifestText = new String(Files.readAllBytes(mf), StandardCharsets.UTF_8);
                manifest = ModManifest.parse(modPath, false, manifestText);
            } else {
                archive = true;
                if (!ModResolver.isJarModFileName(modPath.getFileName().toString())) {
                    out.println("Unsupported mod package extension (expected a folder or a .jar file): " + modPath.getFileName());
                    return 1;
                }
                String text = ModManifest.readModJsonFromJar(modPath);
                if (text == null) {
                    out.println("JAR has no mod.json at its root: " + modPath);
                    return 1;
                }
                manifestText = text;
                manifest = ModManifest.parse(modPath, true, text);
            }

            Adapter adapter = null;
            Path gameDirNorm = gameDir == null ? null : gameDir.toAbsolutePath().normalize();
            Path target = gameDirNorm == null ? null : GameTarget.resolve(gameDirNorm);
            if (target != null) {
                String sha = Hashes.sha256Hex(target);
                adapter = AdapterGenerator.resolveAdapter(gameDirNorm, target, SheepCli.class.getClassLoader());
                if (adapter == null) {
                    problems.add("no adapter for " + GameTarget.name(target) + " sha256 " + sha + " and auto-adaptation failed (game compatibility not checked)");
                }
            }

            nestedTempDir = prepareNestedJarsForCheck(manifest, modPath, archive, problems);
            String staticError = ModResolver.validateStandalone(manifest, adapter);
            if (staticError != null) {
                problems.add(staticError);
            }
            validateAuxiliaryFiles(manifestText, modPath, archive, problems);

            // If the game directory has a sheep-mod tree, validate in the real load order too.
            String contextResult = null;
            if (gameDirNorm != null && adapter != null && Files.isDirectory(gameDirNorm.resolve("sheep-mod"))) {
                try {
                    OverlayContext ctx = buildOverlayContext(gameDirNorm);
                    boolean ordered = false;
                    for (ModManifest m : ctx.resolution.ordered) {
                        if (m.id.equals(manifest.id)) {
                            ordered = true;
                            break;
                        }
                    }
                    String err = ctx.resolution.errors.get(manifest.id);
                    if (err != null) {
                        contextResult = "disabled in current sheep-mod: " + err;
                        problems.add(contextResult);
                    } else if (ordered) {
                        contextResult = "active in current sheep-mod load order";
                    } else if (!manifest.id.equals("sheep.api")) {
                        contextResult = "not found in the current sheep-mod directory (standalone check only)";
                    }
                } catch (Exception e) {
                    contextResult = "unable to resolve current sheep-mod: " + e.getMessage();
                }
            }

            int resourceCount = 0;
            if (!archive) {
                resourceCount = countDirectoryModFiles(modPath);
            } else {
                resourceCount = countJarModEntries(modPath);
            }

            out.println("Mod check: " + modPath);
            out.println("  id          : " + manifest.id + (manifest.name.equals(manifest.id) ? "" : " (" + manifest.name + ")"));
            out.println("  version     : " + manifest.version);
            out.println("  schema      : " + manifest.schemaVersion + " (environment=" + manifest.environment + ")");
            out.println("  package     : " + (archive ? "jar" : "directory") + ", code=" + manifest.hasCode() + ", mixins=" + manifest.mixins.size());
            if (!manifest.dependencies.isEmpty()) {
                out.println("  depends     : " + manifest.dependencies);
            }
            if (!manifest.recommends.isEmpty()) {
                out.println("  recommends  : " + manifest.recommends);
            }
            if (!manifest.suggests.isEmpty()) {
                out.println("  suggests    : " + manifest.suggests);
            }
            if (!manifest.breaks.isEmpty()) {
                out.println("  breaks      : " + manifest.breaks);
            }
            if (!manifest.conflicts.isEmpty()) {
                out.println("  conflicts   : " + manifest.conflicts);
            }
            if (!manifest.provides.isEmpty()) {
                out.println("  provides    : " + manifest.provides);
            }
            if (!manifest.loadAfter.isEmpty()) {
                out.println("  loadAfter   : " + manifest.loadAfter);
            }
            out.println("  resources   : " + resourceCount + " overlay candidate(s)");
            if (contextResult != null) {
                out.println("  context     : " + contextResult);
            }
            if (staticError == null && problems.isEmpty()) {
                out.println("Result: OK");
                return 0;
            }
            for (String p : problems) {
                out.println("  [problem] " + p);
            }
            out.println("Result: " + problems.size() + " problem(s) found");
            return 1;
        } catch (Exception e) {
            out.println("Mod check failed: " + e.getMessage());
            return 1;
        } finally {
            cleanupTempDir(nestedTempDir);
        }
    }

    private static Path prepareNestedJarsForCheck(ModManifest manifest, Path modPath, boolean archive,
                                                  List<String> problems) {
        if (manifest.jars.isEmpty()) {
            return null;
        }
        if (!archive) {
            Path root = modPath.toAbsolutePath().normalize();
            for (String rel : manifest.jars) {
                Path jar = root.resolve(rel).normalize();
                if (!jar.startsWith(root) || !Files.isRegularFile(jar)) {
                    problems.add("nested jar not found: " + rel);
                } else {
                    manifest.addCodeJar(jar);
                }
            }
            return null;
        }
        try {
            Path tempDir = Files.createTempDirectory("sheep-check-nested-");
            for (String rel : manifest.jars) {
                byte[] bytes = readPackageFile(modPath, true, rel);
                if (bytes == null) {
                    problems.add("nested jar not found in package: " + rel);
                    continue;
                }
                String base = Paths.get(rel).getFileName().toString();
                Path target = tempDir.resolve(Hashes.sha256Hex(bytes).substring(0, 16) + "-" + base);
                Files.write(target, bytes);
                manifest.addCodeJar(target);
            }
            return tempDir;
        } catch (Exception e) {
            problems.add("unable to read nested jars: " + e.getMessage());
            return null;
        }
    }

    private static void cleanupTempDir(Path dir) {
        if (dir == null) {
            return;
        }
        try (java.nio.file.DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path child : stream) {
                Files.deleteIfExists(child);
            }
        } catch (IOException ignored) {
        }
        try {
            Files.deleteIfExists(dir);
        } catch (IOException ignored) {
        }
    }

    private static void validateAuxiliaryFiles(String manifestText, Path modPath, boolean archive, List<String> problems) {
        Map<String, Object> root;
        try {
            root = Json.parseObject(manifestText);
        } catch (Exception e) {
            return;
        }
        Map<String, Object> custom = Json.asObject(root.get("custom"));
        Map<String, Object> sheep = custom == null ? null : Json.asObject(custom.get("sheep"));
        List<String> scripts = sheep == null ? new ArrayList<String>() : declaredPaths(sheep.get("scripts"));
        for (String script : scripts) {
            validateDeclaredFile("script", script, modPath, archive, problems, false);
        }
        List<String> rules = sheep == null ? new ArrayList<String>() : declaredPaths(sheep.get("rules"));
        for (String rule : rules) {
            validateDeclaredFile("rule", rule, modPath, archive, problems, true);
        }
    }

    private static List<String> declaredPaths(Object raw) {
        List<String> out = new ArrayList<String>();
        if (raw instanceof String) {
            String s = ((String) raw).trim();
            if (!s.isEmpty()) {
                out.add(s);
            }
        } else if (raw instanceof List) {
            for (Object item : (List<?>) raw) {
                if (item instanceof String && !((String) item).trim().isEmpty()) {
                    out.add(((String) item).trim());
                }
            }
        }
        return out;
    }

    private static void validateDeclaredFile(String kind, String rawPath, Path modPath, boolean archive,
                                             List<String> problems, boolean parseRules) {
        String rel = normalizePackagePath(kind, rawPath, problems);
        if (rel == null) {
            return;
        }
        byte[] bytes = readPackageFile(modPath, archive, rel);
        if (bytes == null) {
            problems.add(kind + " file not found in mod: " + rawPath
                    + " (paths are relative to mod root; for scripts use e.g. \"scripts\": [\"scripts/main.js\"])");
            return;
        }
        if (parseRules) {
            try {
                Map<String, Object> ruleRoot = Json.parseObject(new String(bytes, StandardCharsets.UTF_8));
                if (ruleRoot == null || Json.asArray(ruleRoot.get("rules")) == null) {
                    problems.add("rule file " + rawPath + ": missing 'rules' array");
                }
            } catch (Exception e) {
                problems.add("rule file " + rawPath + " is not valid JSON: " + e.getMessage());
            }
        }
    }

    private static String normalizePackagePath(String kind, String rawPath, List<String> problems) {
        if (rawPath == null) {
            return null;
        }
        String p = rawPath.trim().replace('\\', '/');
        if (p.isEmpty() || p.startsWith("/")) {
            problems.add("invalid " + kind + " path: " + rawPath);
            return null;
        }
        for (String part : p.split("/")) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                problems.add("invalid " + kind + " path: " + rawPath);
                return null;
            }
        }
        return p;
    }

    private static byte[] readPackageFile(Path modPath, boolean archive, String rel) {
        try {
            if (!archive) {
                Path root = modPath.toAbsolutePath().normalize();
                Path target = root.resolve(rel).normalize();
                if (!target.startsWith(root) || !Files.isRegularFile(target)) {
                    return null;
                }
                return Files.readAllBytes(target);
            }
            try (ZipFile zip = new ZipFile(modPath.toFile())) {
                ZipEntry entry = zip.getEntry(rel);
                if (entry == null || entry.isDirectory()) {
                    return null;
                }
                try (java.io.InputStream in = zip.getInputStream(entry)) {
                    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) != -1) {
                        out.write(buf, 0, n);
                    }
                    return out.toByteArray();
                }
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static int countDirectoryModFiles(Path modDir) throws IOException {
        final int[] count = {0};
        Files.walkFileTree(modDir, new java.nio.file.SimpleFileVisitor<Path>() {
            @Override
            public java.nio.file.FileVisitResult preVisitDirectory(Path dir, java.nio.file.attribute.BasicFileAttributes attrs) {
                if (!dir.equals(modDir)) {
                    Path rel = modDir.relativize(dir);
                    if (rel.getNameCount() == 1) {
                        String top = rel.getFileName().toString();
                        if (top.startsWith(".") || "lib".equals(top) || "patches".equals(top)
                                || "lang".equals(top) || "scripts".equals(top) || "rules".equals(top)) {
                            return java.nio.file.FileVisitResult.SKIP_SUBTREE;
                        }
                    }
                }
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult visitFile(Path file, java.nio.file.attribute.BasicFileAttributes attrs) {
                Path rel = modDir.relativize(file);
                if (rel.getNameCount() == 1 && ("mod.json".equals(rel.getFileName().toString()) || rel.getFileName().toString().startsWith("."))) {
                    return java.nio.file.FileVisitResult.CONTINUE;
                }
                count[0]++;
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });
        return count[0];
    }

    private static int countJarModEntries(Path jar) throws IOException {
        int count = 0;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (e.isDirectory()) {
                    continue;
                }
                String n = e.getName();
                if ("mod.json".equals(n) || n.startsWith("META-INF/") || n.startsWith("lib/")
                        || n.startsWith("patches/") || n.startsWith("lang/") || n.startsWith("scripts/") || n.startsWith("rules/")
                        || n.endsWith(".class") || n.endsWith(".mixins.json")) {
                    continue;
                }
                count++;
            }
        }
        return count;
    }

    // ------------------------------------------------------------------
    // gen-adapter
    // ------------------------------------------------------------------

    public static int generateAdapter(Path exe, Path output, PrintStream out) {
        Path exeAbs = exe.toAbsolutePath().normalize();
        String sha;
        try {
            sha = Hashes.sha256Hex(exeAbs);
        } catch (IOException e) {
            out.println("gen-adapter failed: unable to read " + exeAbs + ": " + e.getMessage());
            return 1;
        }
        Path outFile = output;
        if (outFile == null) {
            outFile = exeAbs.getParent().resolve("sheep-mod").resolve(".sheep").resolve("adapters").resolve(sha + ".json");
        }
        AdapterGenerator.Result r = AdapterGenerator.generateToFile(exeAbs, outFile);
        out.println("Adapter generation for " + exeAbs);
        out.println("  exe sha256: " + sha);
        out.println("  adapter id: " + r.adapterId);
        if (!r.errors.isEmpty()) {
            for (String e : r.errors) out.println("  [error] " + e);
        }
        if (!r.missingRequired.isEmpty()) {
            for (String m : r.missingRequired) out.println("  [missing required] " + m);
        }
        if (!r.missingOptional.isEmpty()) {
            out.println("  missing optional hooks: " + r.missingOptional.size());
            for (String m : r.missingOptional) out.println("    - " + m);
        }
        if (!r.supported) {
            out.println("Result: NOT SUPPORTED (this game build changed required classes/methods)");
            return 1;
        }
        out.println("  written: " + outFile.toAbsolutePath().normalize());
        out.println("Result: OK");
        return 0;
    }

    // ------------------------------------------------------------------
    // dump-overlay / explain-path
    // ------------------------------------------------------------------

    public static int dumpOverlay(Path gameDir, boolean json, PrintStream out) {
        try {
            OverlayContext ctx = buildOverlayContext(gameDir.toAbsolutePath().normalize());
            if (json) {
                Map<String, Object> root = new LinkedHashMap<String, Object>();
                root.put("gameDir", gameDir.toAbsolutePath().normalize().toString());
                root.put("adapterId", ctx.adapter.adapterId);
                List<Object> mods = new ArrayList<Object>();
                for (ModManifest m : ctx.resolution.ordered) {
                    Map<String, Object> mo = new LinkedHashMap<String, Object>();
                    mo.put("id", m.id);
                    mo.put("version", m.version);
                    mo.put("package", m.source.getFileName().toString());
                    mods.add(mo);
                }
                root.put("mods", mods);
                Map<String, Object> errors = new LinkedHashMap<String, Object>(ctx.resolution.errors);
                root.put("errors", errors);
                Map<String, Object> targets = new LinkedHashMap<String, Object>();
                for (String path : ctx.overlay.overlayPaths()) {
                    Map<String, Object> to = new LinkedHashMap<String, Object>();
                    to.put("baseExists", ctx.overlay.hasBaseFile(path));
                    to.put("contributors", ctx.overlay.describeContributors(path));
                    OverlayEngine.ResolvedFile resolved = ctx.overlay.resolve(path);
                    if (resolved != null) {
                        to.put("resolved", resolved.path.toString());
                        to.put("merged", resolved.merged);
                    }
                    targets.put(path, to);
                }
                root.put("targets", targets);
                out.println(Json.stringify(root, true));
                return ctx.resolution.errors.isEmpty() ? 0 : 1;
            }
            out.println("Overlay for " + gameDir.toAbsolutePath().normalize());
            out.println("Adapter: " + ctx.adapter.adapterId);
            out.println("Mods (" + ctx.resolution.ordered.size() + ", low -> high load order):");
            for (ModManifest m : ctx.resolution.ordered) {
                out.println("  " + m.id + " " + m.version + "  [" + m.source.getFileName() + "]");
            }
            if (!ctx.resolution.errors.isEmpty()) {
                out.println("Mod problems (" + ctx.resolution.errors.size() + "):");
                for (Map.Entry<String, String> e : ctx.resolution.errors.entrySet()) {
                    out.println("  " + e.getKey() + ": " + e.getValue());
                }
            }
            Set<String> paths = ctx.overlay.overlayPaths();
            out.println("Overlay targets (" + paths.size() + "):");
            for (String path : paths) {
                OverlayEngine.ResolvedFile resolved = ctx.overlay.resolve(path);
                String state;
                if (resolved == null) {
                    state = "UNRESOLVED";
                } else if (resolved.merged) {
                    state = "merged";
                } else {
                    state = "full";
                }
                out.println("  " + path + "  [" + state + ", base=" + (ctx.overlay.hasBaseFile(path) ? "yes" : "no") + "]");
                for (String line : ctx.overlay.describeContributors(path)) {
                    out.println("    - " + line);
                }
            }
            return ctx.resolution.errors.isEmpty() ? 0 : 1;
        } catch (Exception e) {
            out.println("dump-overlay failed: " + e.getMessage());
            return 1;
        }
    }

    /**
     * Dry-run overlay check: resolves every overlay/patch/language target,
     * reports mod resolution errors, unresolved targets and targets with
     * contributions from multiple mods (load-order conflicts).
     */
    public static int preflight(Path gameDir, PrintStream out) {
        try {
            Path root = gameDir.toAbsolutePath().normalize();
            OverlayContext ctx = buildOverlayContext(root);
            int problems = 0;
            java.util.List<String> conflicts = new ArrayList<String>();
            out.println("Sheep preflight for " + root);
            out.println("Adapter: " + ctx.adapter.adapterId);
            out.println("Mods enabled: " + ctx.resolution.ordered.size());
            if (!ctx.resolution.errors.isEmpty()) {
                out.println("Mod resolution problems (" + ctx.resolution.errors.size() + "):");
                for (Map.Entry<String, String> e : ctx.resolution.errors.entrySet()) {
                    out.println("  [problem] " + e.getKey() + ": " + e.getValue());
                    problems++;
                }
            }
            if (!ctx.overlay.diagnostics().isEmpty()) {
                out.println("Overlay diagnostics (" + ctx.overlay.diagnostics().size() + "):");
                for (String d : ctx.overlay.diagnostics()) {
                    out.println("  [problem] " + d);
                    problems++;
                }
            }
            Set<String> paths = ctx.overlay.overlayPaths();
            for (String path : paths) {
                OverlayEngine.ResolvedFile resolved = ctx.overlay.resolve(path);
                if (resolved == null) {
                    out.println("  [problem] unresolved overlay target: " + path);
                    problems++;
                } else if (path.toLowerCase(java.util.Locale.ROOT).endsWith(".json")) {
                    try {
                        byte[] bytes = Files.readAllBytes(resolved.path);
                        if (bytes.length > 0) {
                            Json.parse(new String(bytes, StandardCharsets.UTF_8));
                        }
                    } catch (Throwable t) {
                        out.println("  [problem] invalid JSON overlay result for " + path + ": " + t.getMessage());
                        problems++;
                    }
                }
                List<String> contributors = ctx.overlay.describeContributors(path);
                if (contributors.size() > 1) {
                    conflicts.add(path);
                }
            }
            out.println("Overlay targets: " + paths.size() + " (patch=" + ctx.overlay.patchTargets().size()
                    + ", language=" + ctx.overlay.languageTargets().size() + ")");
            if (!conflicts.isEmpty()) {
                out.println("Load-order conflicts (" + conflicts.size() + " target(s) with multiple mod contributions; later mod wins):");
                for (String path : conflicts) {
                    out.println("  [conflict] " + path);
                    for (String c : ctx.overlay.describeContributors(path)) {
                        out.println("    - " + c);
                    }
                }
            }
            if (problems == 0) {
                out.println("Result: OK" + (conflicts.isEmpty() ? "" : " (" + conflicts.size() + " load-order conflict(s) to review)"));
                return 0;
            }
            out.println("Result: " + problems + " problem(s) found");
            return 1;
        } catch (Exception e) {
            out.println("preflight failed: " + e.getMessage());
            return 1;
        }
    }

    public static int explainPath(Path gameDir, String rawPath, PrintStream out) {
        try {
            Path root = gameDir.toAbsolutePath().normalize();
            OverlayContext ctx = buildOverlayContext(root);
            String rel = OverlayEngine.normalizeRequestPath(rawPath);
            out.println("Path: " + rawPath);
            if (rel == null || rel.isEmpty()) {
                out.println("  invalid or empty path");
                return 1;
            }
            out.println("  normalized: " + rel);
            if (!OverlayEngine.isAllowedFile(rel)) {
                out.println("  NOT overridable (loader-owned or non-normalized path; reserved roots: sheep-mod/, .sheep/)");
                Path base = root.resolve(rel).normalize();
                out.println("  original: " + base + " (exists=" + Files.isRegularFile(base) + ")");
                return 1;
            }
            boolean baseExists = ctx.overlay.hasBaseFile(rel);
            boolean affected = ctx.overlay.affects(rel);
            Path base = root.resolve(rel);
            out.println("  original: " + base + " (exists=" + baseExists + ")");
            if (!affected) {
                out.println("  overlay : none (game reads the original file)");
                return 0;
            }
            List<String> contributors = ctx.overlay.describeContributors(rel);
            out.println("  overlay : " + (contributors.isEmpty() ? "virtual directory only" : contributors.size() + " contribution(s), in order:"));
            for (String c : contributors) {
                out.println("    - " + c);
            }
            OverlayEngine.ResolvedFile resolved = ctx.overlay.resolve(rel);
            if (resolved != null) {
                out.println("  resolved: " + resolved.path + " (merged=" + resolved.merged + ")");
            } else if (ctx.overlay.isVirtualDirectory(rel)) {
                out.println("  virtual directory with children: " + ctx.overlay.virtualChildren(rel));
            } else {
                out.println("  resolved: FAILED (no content; see loader log)");
                return 1;
            }
            return 0;
        } catch (Exception e) {
            out.println("explain-path failed: " + e.getMessage());
            return 1;
        }
    }

    // ------------------------------------------------------------------
    // doctor extras
    // ------------------------------------------------------------------

    public static void doctorExtras(Path gameDir, PrintStream out, List<String> notes, List<String> problems) {
        Path sheepHome = gameDir.resolve("sheep-mod");
        Path dotSheep = sheepHome.resolve(".sheep");
        Path failure = dotSheep.resolve("last-failure.json");
        if (Files.isRegularFile(failure)) {
            try {
                Map<String, Object> obj = Json.parseObject(new String(Files.readAllBytes(failure), StandardCharsets.UTF_8));
                String stage = Json.asString(obj.get("stage"), "?");
                String at = Json.asString(obj.get("startedAt"), "?");
                Object mods = obj.get("mods");
                problems.add("previous launch did not reach game ready (stage=" + stage + ", startedAt=" + at + ", mods=" + mods
                        + "); try sheep-safe-mode to launch without mods");
            } catch (Exception e) {
                problems.add("last-failure.json is unreadable: " + e.getMessage());
            }
        }
        if (!Files.isDirectory(sheepHome)) {
            return;
        }
        try {
            OverlayContext ctx = buildOverlayContext(gameDir);
            notes.add("mod resolver: " + ctx.resolution.ordered.size() + " enabled, " + ctx.resolution.errors.size() + " problem(s)");
            for (Map.Entry<String, String> e : ctx.resolution.errors.entrySet()) {
                notes.add("mod problem: " + e.getKey() + ": " + e.getValue());
            }
            int conflicts = 0;
            for (String path : ctx.overlay.overlayPaths()) {
                if (ctx.overlay.describeContributors(path).size() > 1) {
                    conflicts++;
                }
            }
            notes.add("overlay: " + ctx.overlay.overlayPaths().size() + " target(s), "
                    + ctx.overlay.patchTargets().size() + " patch target(s), "
                    + ctx.overlay.languageTargets().size() + " language target(s)"
                    + (conflicts > 0 ? ", " + conflicts + " load-order conflict(s); run preflight" : ""));
            if (ctx.resolution.errors.containsKey("sheep.api")) {
                notes.add("sheep-api is disabled: " + ctx.resolution.errors.get("sheep.api"));
            }
        } catch (Exception e) {
            notes.add("overlay diagnostics unavailable: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Standalone main
    // ------------------------------------------------------------------

    public static void main(String[] args) {
        if (args.length == 0 || "--help".equals(args[0]) || "-h".equals(args[0])) {
            System.out.println("Usage: java -cp sheep-agent.jar sheep.loader.cli.SheepCli <check-mod|dump-overlay|explain-path|gen-adapter> ...");
            System.exit(2);
        }
        String cmd = args[0];
        int code = 2;
        try {
            if ("check-mod".equals(cmd)) {
                if (args.length < 2) {
                    System.out.println("usage: check-mod <mod-path> [--game-dir <dir>]");
                } else {
                    Path gameDir = null;
                    for (int i = 2; i < args.length; i++) {
                        if ("--game-dir".equals(args[i]) && i + 1 < args.length) {
                            gameDir = Paths.get(args[++i]);
                        }
                    }
                    code = checkMod(Paths.get(args[1]), gameDir, System.out);
                }
            } else if ("dump-overlay".equals(cmd)) {
                Path gameDir = Paths.get(System.getProperty("user.dir", "."));
                boolean json = false;
                for (int i = 1; i < args.length; i++) {
                    if ("--game-dir".equals(args[i]) && i + 1 < args.length) {
                        gameDir = Paths.get(args[++i]);
                    } else if ("--json".equals(args[i])) {
                        json = true;
                    }
                }
                code = dumpOverlay(gameDir, json, System.out);
            } else if ("gen-adapter".equals(cmd)) {
                if (args.length < 2) {
                    System.out.println("usage: gen-adapter <aoh3.exe|game.jar> [--output <adapter.json>]");
                } else {
                    Path output = null;
                    for (int i = 2; i < args.length; i++) {
                        if ("--output".equals(args[i]) && i + 1 < args.length) {
                            output = Paths.get(args[++i]);
                        }
                    }
                    code = generateAdapter(Paths.get(args[1]), output, System.out);
                }
            } else if ("explain-path".equals(cmd)) {
                if (args.length < 2) {
                    System.out.println("usage: explain-path <game-relative-path> [--game-dir <dir>]");
                } else {
                    Path gameDir = Paths.get(System.getProperty("user.dir", "."));
                    for (int i = 2; i < args.length; i++) {
                        if ("--game-dir".equals(args[i]) && i + 1 < args.length) {
                            gameDir = Paths.get(args[++i]);
                        }
                    }
                    code = explainPath(gameDir, args[1], System.out);
                }
            } else {
                System.out.println("Unknown command: " + cmd);
            }
        } catch (Exception e) {
            System.out.println("Error: " + e.getMessage());
            code = 1;
        }
        System.exit(code);
    }
}
