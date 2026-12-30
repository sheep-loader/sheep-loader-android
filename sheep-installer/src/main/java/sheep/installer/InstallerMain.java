package sheep.installer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import sheep.loader.cli.SheepCli;
import sheep.loader.mod.ModResolver;
import sheep.loader.util.GameTarget;
import sheep.loader.adapter.Adapter;
import sheep.loader.adapter.AdapterGenerator;

/**
 * Sheep loader installer / doctor / uninstaller. It never writes to original
 * game files; all managed files live under {@code <game>/sheep-mod/.sheep}.
 */
public final class InstallerMain {
    static final String LOADER_VERSION = "0.9.7";
    private static final String API_VERSION = "0.9.7";
    private static final String[] TEMPLATES = {
            "sheep-play.bat", "sheep-play-debug.bat", "sheep-doctor.bat", "sheep-safe-mode.bat", "sheep-manager.bat",
            "sheep-play.sh", "sheep-play-debug.sh", "sheep-doctor.sh", "sheep-safe-mode.sh", "sheep-manager.sh"
    };

    private InstallerMain() {
    }

    public static void main(String[] args) {
        Integer relaunched = maybeRelaunchGuiForX11Workaround(args);
        if (relaunched != null) {
            System.exit(relaunched.intValue());
        }
        int code;
        try {
            code = run(args);
        } catch (UsageException e) {
            System.err.println("[sheep] " + e.getMessage());
            System.err.println();
            usage(System.err);
            code = 2;
        } catch (Throwable t) {
            System.err.println("[sheep] ERROR: " + t.getMessage());
            if (Boolean.parseBoolean(System.getProperty("sheep.debug", "false"))) {
                t.printStackTrace(System.err);
            }
            code = 1;
        }
        System.exit(code);
    }

    /**
     * Linux tiling/compositing WMs (e.g. Niri/XWayland) can show blank Java
     * Swing windows when AWT reparents them. Re-exec once with the standard
     * _JAVA_AWT_WM_NONREPARENTING=1 workaround for GUI launches.
     */
    private static Integer maybeRelaunchGuiForX11Workaround(String[] args) {
        boolean linux = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux");
        if (!linux) {
            return null;
        }
        boolean gui = args == null || args.length == 0 || "gui".equals(args[0]);
        if (!gui) {
            return null;
        }
        String existing = System.getenv("_JAVA_AWT_WM_NONREPARENTING");
        if (existing != null && !existing.trim().isEmpty()) {
            return null;
        }
        if ("1".equals(System.getenv("SHEEP_AWT_REEXEC"))) {
            return null;
        }
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            return null;
        }
        try {
            Path javaBin = Paths.get(System.getProperty("java.home", "."), "bin", "java");
            if (!Files.isRegularFile(javaBin)) {
                return null;
            }
            List<String> cmd = new ArrayList<String>();
            cmd.add(javaBin.toString());
            Path jar = selfJar();
            if (jar != null) {
                cmd.add("-jar");
                cmd.add(jar.toString());
            } else {
                cmd.add("-cp");
                cmd.add(System.getProperty("java.class.path", "."));
                cmd.add(InstallerMain.class.getName());
            }
            if (args != null) {
                for (String arg : args) {
                    cmd.add(arg);
                }
            }
            ProcessBuilder pb = new ProcessBuilder(cmd).inheritIO();
            pb.environment().put("_JAVA_AWT_WM_NONREPARENTING", "1");
            pb.environment().put("SHEEP_AWT_REEXEC", "1");
            Process child = pb.start();
            return Integer.valueOf(child.waitFor());
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static int run(String[] args) throws Exception {
        if (args.length == 0) {
            return SheepManagerGui.launch(null, null, null);
        }
        if ("-h".equals(args[0]) || "--help".equals(args[0]) || "help".equals(args[0])) {
            usage(System.out);
            return 0;
        }
        String command = args[0];
        Map<String, String> values = new LinkedHashMap<String, String>();
        List<String> flags = new ArrayList<String>();
        List<String> positional = new ArrayList<String>();
        List<String> disableMods = new ArrayList<String>();
        List<String> mobilePermissions = new ArrayList<String>();
        for (int i = 1; i < args.length; i++) {
            String a = args[i];
            if ("--purge".equals(a) || "--help".equals(a) || "-h".equals(a) || "--json".equals(a)
                    || "--verbose".equals(a) || "--debug".equals(a) || "--safe-mode".equals(a)
                    || "--disable-steam-api".equals(a) || "--no-update-check".equals(a)
                    || "--force".equals(a) || "--headless".equals(a) || "--dry-run".equals(a)
                    || "--quiet".equals(a) || "--i-own-the-game".equals(a)) {
                flags.add(a);
            } else if ("--game-dir".equals(a) || "--game-path".equals(a) || "--payload".equals(a)
                    || "--lang".equals(a) || "--disable-mod".equals(a) || "--exe".equals(a)
                    || "--output".equals(a) || "-o".equals(a) || "--sha256".equals(a) || "--name".equals(a)
                    || "--index".equals(a) || "--key".equals(a) || "--public-key".equals(a)
                    || "--type".equals(a) || "--id".equals(a) || "--output-dir".equals(a)
                    || "--ks".equals(a) || "--ks-pass".equals(a) || "--key-alias".equals(a)
                    || "--mod-dir".equals(a) || "--patcher".equals(a) || "--permission".equals(a)) {
                if (i + 1 >= args.length) {
                    throw new UsageException("missing value for " + a);
                }
                String key = "--game-path".equals(a) ? "--game-dir" : ("-o".equals(a) ? "--output" : a);
                String val = args[++i];
                if ("--disable-mod".equals(key)) {
                    for (String id : val.split(",")) {
                        if (!id.trim().isEmpty()) disableMods.add(id.trim());
                    }
                } else if ("--permission".equals(key)) {
                    if (!val.trim().isEmpty()) mobilePermissions.add(val.trim());
                } else {
                    values.put(key, val);
                }
            } else if (a.startsWith("--game-dir=")) {
                values.put("--game-dir", a.substring("--game-dir=".length()));
            } else if (a.startsWith("--game-path=")) {
                values.put("--game-dir", a.substring("--game-path=".length()));
            } else if (a.startsWith("--payload=")) {
                values.put("--payload", a.substring("--payload=".length()));
            } else if (a.startsWith("--exe=")) {
                values.put("--exe", a.substring("--exe=".length()));
            } else if (a.startsWith("--output=")) {
                values.put("--output", a.substring("--output=".length()));
            } else if (a.startsWith("-o=")) {
                values.put("--output", a.substring("-o=".length()));
            } else if (a.startsWith("--output-dir=")) {
                values.put("--output-dir", a.substring("--output-dir=".length()));
            } else if (a.startsWith("--sha256=")) {
                values.put("--sha256", a.substring("--sha256=".length()));
            } else if (a.startsWith("--name=")) {
                values.put("--name", a.substring("--name=".length()));
            } else if (a.startsWith("--index=")) {
                values.put("--index", a.substring("--index=".length()));
            } else if (a.startsWith("--key=")) {
                values.put("--key", a.substring("--key=".length()));
            } else if (a.startsWith("--public-key=")) {
                values.put("--public-key", a.substring("--public-key=".length()));
            } else if (a.startsWith("--type=")) {
                values.put("--type", a.substring("--type=".length()));
            } else if (a.startsWith("--id=")) {
                values.put("--id", a.substring("--id=".length()));
            } else if (a.startsWith("--ks=")) {
                values.put("--ks", a.substring("--ks=".length()));
            } else if (a.startsWith("--ks-pass=")) {
                values.put("--ks-pass", a.substring("--ks-pass=".length()));
            } else if (a.startsWith("--key-alias=")) {
                values.put("--key-alias", a.substring("--key-alias=".length()));
            } else if (a.startsWith("--mod-dir=")) {
                values.put("--mod-dir", a.substring("--mod-dir=".length()));
            } else if (a.startsWith("--permission=")) {
                String val = a.substring("--permission=".length()).trim();
                if (!val.isEmpty()) mobilePermissions.add(val);
            } else if (a.startsWith("--patcher=")) {
                values.put("--patcher", a.substring("--patcher=".length()));
            } else if (a.startsWith("--lang=")) {
                values.put("--lang", a.substring("--lang=".length()));
            } else if (a.startsWith("--disable-mod=")) {
                for (String id : a.substring("--disable-mod=".length()).split(",")) {
                    if (!id.trim().isEmpty()) disableMods.add(id.trim());
                }
            } else if (a.startsWith("-")) {
                throw new UsageException("unknown argument: " + a);
            } else {
                positional.add(a);
            }
        }
        if (values.containsKey("--lang")) {
            Messages.setLocale(values.get("--lang"));
        }
        if (flags.contains("--help") || flags.contains("-h")) {
            usage(System.out);
            return 0;
        }
        if ("gui".equals(command)) {
            String dir = values.get("--game-dir");
            return SheepManagerGui.launch(dir, values.get("--payload"), values.get("--lang"));
        }
        if ("check-mod".equals(command)) {
            if (positional.size() != 1) {
                throw new UsageException("check-mod expects exactly one mod path");
            }
            Path gameDir = values.containsKey("--game-dir") ? resolveGameDir(values.get("--game-dir")) : null;
            return SheepCli.checkMod(Paths.get(positional.get(0)), gameDir, System.out);
        }
        if ("preflight".equals(command)) {
            Path gameDir = resolveGameDir(values.get("--game-dir"));
            return SheepCli.preflight(gameDir, System.out);
        }
        if ("dump-overlay".equals(command)) {
            Path gameDir = resolveGameDir(values.get("--game-dir"));
            return SheepCli.dumpOverlay(gameDir, flags.contains("--json"), System.out);
        }
        if ("explain-path".equals(command)) {
            if (positional.size() != 1) {
                throw new UsageException("explain-path expects exactly one game-relative path");
            }
            Path gameDir = resolveGameDir(values.get("--game-dir"));
            return SheepCli.explainPath(gameDir, positional.get(0), System.out);
        }
        if ("gen-adapter".equals(command)) {
            String exeArg = values.get("--exe");
            if (exeArg == null && positional.size() == 1) {
                exeArg = positional.get(0);
            }
            if (exeArg == null || exeArg.trim().isEmpty()) {
                throw new UsageException("gen-adapter expects --exe <aoh3.exe|game.jar> or a positional path");
            }
            Path output = values.get("--output") == null ? null : Paths.get(values.get("--output"));
            return SheepCli.generateAdapter(Paths.get(exeArg), output, System.out);
        }
        if ("check-update".equals(command)) {
            Path gameDir = resolveGameDir(values.get("--game-dir"));
            return UpdateChecker.print(gameDir, flags.contains("--force"), System.out);
        }
        if ("new-mod".equals(command)) {
            if (positional.size() != 1) throw new UsageException("new-mod expects a target directory");
            return ModTools.newMod(Paths.get(positional.get(0)), values.get("--id"), values.get("--type"), System.out);
        }
        if ("keygen".equals(command)) {
            Path dir = values.get("--output-dir") == null ? null : Paths.get(values.get("--output-dir"));
            return ModTools.keygen(dir, System.out);
        }
        if ("sign-mod".equals(command)) {
            if (positional.size() != 1) throw new UsageException("sign-mod expects a mod jar or folder");
            return ModTools.signMod(Paths.get(positional.get(0)), values.get("--key"), System.out);
        }
        if ("verify-mod".equals(command)) {
            if (positional.size() != 1) throw new UsageException("verify-mod expects a mod jar or folder");
            return ModTools.verifyMod(Paths.get(positional.get(0)), values.get("--key") != null ? values.get("--key") : values.get("--public-key"), System.out);
        }
        if ("install-mod".equals(command)) {
            if (positional.size() != 1) throw new UsageException("install-mod expects a mod jar/folder path or http(s) URL");
            Path gameDir = resolveGameDir(values.get("--game-dir"));
            return ModTools.installMod(gameDir, positional.get(0), values.get("--sha256"), values.get("--name"), flags.contains("--force"), System.out);
        }
        if ("registry-install".equals(command)) {
            if (positional.size() != 1) throw new UsageException("registry-install expects a mod id");
            Path gameDir = resolveGameDir(values.get("--game-dir"));
            return ModTools.registryInstall(gameDir, positional.get(0), values.get("--index"), flags.contains("--force"), System.out);
        }
        if ("import-workshop".equals(command)) {
            Path gameDir = resolveGameDir(values.get("--game-dir"));
            return ModTools.importWorkshop(gameDir, flags.contains("--force"), System.out);
        }
        if ("mobile".equals(command)) {
            return runMobile(positional, values, flags, mobilePermissions);
        }
        if (!positional.isEmpty()) {
            throw new UsageException("unexpected positional argument: " + positional.get(0));
        }
        Path gameDir = resolveGameDir(values.get("--game-dir"));
        switch (command) {
            case "install":
                return install(gameDir, resolvePayload(values.get("--payload")));
            case "status":
                return status(gameDir);
            case "doctor":
                return doctor(gameDir);
            case "report":
            case "bugreport": {
                Path target = values.get("--output") == null ? null : Paths.get(values.get("--output"));
                Path written = DiagnosticReport.write(gameDir, target);
                System.out.println("[sheep] Report written: " + written);
                return 0;
            }
            case "launch":
                return launchGame(gameDir, flags, disableMods);
            case "portable":
                return portableLaunch(gameDir, resolvePayload(values.get("--payload")), flags, disableMods);
            case "rollback":
                return rollback(gameDir);
            case "uninstall":
                return uninstall(gameDir, flags.contains("--purge"));
            case "version":
                System.out.println("sheep-installer " + LOADER_VERSION + " (versionCode " + Adapter.VERSION_CODE + ", API " + API_VERSION + ")");
                return 0;
            default:
                throw new UsageException("unknown command: " + command);
        }
    }

    private static int launchGame(Path gameDir, List<String> flags, List<String> disableMods) throws Exception {
        boolean debug = flags.contains("--debug");
        boolean safe = flags.contains("--safe-mode");
        boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
        String scriptName;
        if (safe) {
            scriptName = windows ? "sheep-safe-mode.bat" : "sheep-safe-mode.sh";
        } else if (debug) {
            scriptName = windows ? "sheep-play-debug.bat" : "sheep-play-debug.sh";
        } else {
            scriptName = windows ? "sheep-play.bat" : "sheep-play.sh";
        }
        Path script = gameDir.resolve("sheep-mod").resolve(".sheep").resolve("bin").resolve(scriptName);
        if (!Files.isRegularFile(script)) {
            System.err.println("[sheep] launch script not found: " + script + " (install the loader first)");
            return 2;
        }
        ProcessBuilder pb = windows
                ? new ProcessBuilder("cmd.exe", "/c", script.toString())
                : new ProcessBuilder("bash", script.toString());
        pb.directory(gameDir.toFile());
        pb.inheritIO();
        Map<String, String> env = pb.environment();
        if (safe) {
            env.put("SHEEP_SAFE_MODE", "1");
        }
        if (!disableMods.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < disableMods.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(disableMods.get(i));
            }
            env.put("SHEEP_DISABLE_MODS", sb.toString());
        }
        if (flags.contains("--disable-steam-api")) {
            env.put("SHEEP_DISABLE_STEAM", "1");
        }
        Process p = pb.start();
        return p.waitFor();
    }

    private static void usage(java.io.PrintStream out) {
        out.println("Sheep mod loader installer " + LOADER_VERSION);
        out.println("Usage: java -jar sheep-installer.jar <command> [--game-dir <dir>] [options]");
        out.println();
        out.println("Commands:");
        out.println("  install      [--payload <dir>]   Install/update loader files under sheep-mod/.sheep");
        out.println("  status                           Show installed loader state and mod count");
        out.println("  doctor                           Verify installation, diagnostics, last failure and recent log errors");
        out.println("  preflight                        Dry-run mod/overlay validation and load-order conflict report");
        out.println("  report       [--output <zip>]    Write a diagnostic report bundle (status, doctor, logs, overlay, mods)");
        out.println("  check-mod    <path> [--game-dir] Validate one mod jar/folder (manifest, API, code, mixin, load order)");
        out.println("  dump-overlay [--json]            List all active overlay targets and their contributing mods");
        out.println("  explain-path <path>              Explain which mods override/patch a game-relative file");
        out.println("  launch       [--debug|--safe-mode] [--disable-mod <id>] [--disable-steam-api]");
        out.println("                                   Launch the game through the installed launcher scripts");
        out.println("  portable     [--dry-run] [--debug|--safe-mode] [--disable-mod <id>]");
        out.println("                                   Lightweight launch without installing into the game directory");
        out.println("  rollback                         Restore the previous installed loader backup");
        out.println("  new-mod      <dir> [--id <id>] [--type data|script|code|mixin]  Scaffold a new mod");
        out.println("  install-mod  <path|url> [--sha256 <hex>] [--name <file>] [--force]  Install a mod into sheep-mod/");
        out.println("  registry-install <id> [--index <file|url>] [--force]  Install a mod from a JSON registry index");
        out.println("  import-workshop [--game-dir <dir>] [--force]  Import sheep-format Steam Workshop mods");
        out.println("  keygen       [--output-dir <dir>]  Generate an RSA mod signing key pair");
        out.println("  sign-mod     <jar|dir> --key <private.key>  Write <mod>.sheep.sig sidecar signature");
        out.println("  verify-mod   <jar|dir> [--public-key <key>] Verify .sheep.sig signature and file manifest");
        out.println("  gui          [--lang en|zh_CN|zh_TW]  Open the graphical manager (also opens when run with no args)");
        out.println("  gen-adapter  <aoh3.exe|game.jar> [--output <file>]  Auto-generate an adapter for a newer game build (validates hook targets)");
        out.println("  check-update [--force]           Check configured update source (SHEEP_UPDATE_URL / update-source.txt)");
        out.println("  mobile info <apk>                Check an Android AoH3 APK (hooks, PairIP state, version)");
        out.println("  mobile patch <apk> [-o out.apk] [--dry-run]  Build a patched, signed APK with the sheep mobile runtime");
        out.println("                 [--ks <keystore> --ks-pass <pw> --key-alias <alias>] [--mod-dir <android path>]");
        out.println("                 [--permission android.permission.CAMERA]...  Declare extra permissions in the patched APK");
        out.println("                 [--i-own-the-game]  Required for PairIP-protected APKs; confirms you own a legitimate copy.");
        out.println("                 PairIP gates are neutralized automatically before the runtime is injected.");
        out.println("  mobile pairip <apk> --i-own-the-game [-o out.apk]  Disable PairIP only and re-sign (no sheep runtime).");
        out.println("                 Legitimate copies only; see the disclaimer printed by the command.");
        out.println("  mobile pack-mod <mod.jar> [-o out.jar]      Convert a JVM code-mod jar into an Android DEX mod jar");
        out.println("                 (uses sheep-mobile-patcher.jar next to this installer, or --patcher <file>)");
        out.println("  uninstall    [--purge]           Remove sheep-mod/.sheep (--purge removes all of sheep-mod)");
        out.println("  version                          Print installer version");
        out.println();
        out.println("Common options: --game-dir/--game-path <dir>, --lang <en|zh_CN|zh_TW>, --debug, --safe-mode,");
        out.println("                --disable-mod <id> (repeatable/comma separated), --disable-steam-api, --headless.");
        out.println();
        out.println("Safe mode: launch sheep-safe-mode (.bat/.sh), or set SHEEP_SAFE_MODE=1 / -Dsheep.safeMode=true.");
        out.println("Disable selected mods: SHEEP_DISABLE_MODS=mod.a,mod.b or -Dsheep.disableMods=mod.a,mod.b.");
        out.println();
        out.println("If --game-dir is omitted, the current directory is used (it must contain aoh3.exe or Steam game.jar).");
        out.println("The installer never modifies aoh3.exe, game.jar, jre/, game/, gfx/, ui/, audio/, map/ or mods/.");
    }

    static Path resolveGameDir(String arg) throws UsageException {
        Path dir;
        if (arg != null && !arg.trim().isEmpty()) {
            dir = Paths.get(arg).toAbsolutePath().normalize();
        } else {
            dir = Paths.get(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
        }
        if (!Files.isDirectory(dir)) {
            throw new UsageException("game directory does not exist: " + dir);
        }
        return dir;
    }

    static Path resolvePayload(String arg) throws Exception {
        if (arg != null && !arg.trim().isEmpty()) {
            Path p = Paths.get(arg).toAbsolutePath().normalize();
            if (!Files.isDirectory(p)) {
                throw new UsageException("payload directory does not exist: " + p);
            }
            return p;
        }
        Path self = selfJar();
        if (self != null) {
            Path candidate = self.getParent().resolve("payload");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        throw new UsageException("payload directory not found; pass --payload <release>/payload");
    }

    /** Forwards to the sibling sheep-mobile-patcher.jar (desktop tool; no game files are included). */
    private static int runMobile(List<String> positional, Map<String, String> values, List<String> flags,
                                 List<String> extraPermissions) throws Exception {
        if (positional.isEmpty()) {
            throw new UsageException("mobile expects: info <apk> | patch <apk> [options] | pairip <apk> --i-own-the-game [options] | pack-mod <jar> [-o out]");
        }
        String sub = positional.get(0);
        if (!"info".equals(sub) && !"patch".equals(sub) && !"pairip".equals(sub) && !"pack-mod".equals(sub)) {
            throw new UsageException("unknown mobile subcommand: " + sub + " (expected info, patch, pairip or pack-mod)");
        }
        Path patcher = locateMobilePatcher(values.get("--patcher"));
        boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
        Path javaBin = Paths.get(System.getProperty("java.home", "."), "bin", windows ? "java.exe" : "java");
        List<String> cmd = new ArrayList<String>();
        cmd.add(Files.isRegularFile(javaBin) ? javaBin.toString() : "java");
        String maxHeap = System.getProperty("sheep.mobile.heap", "1g");
        cmd.add("-Xmx" + maxHeap);
        cmd.add("-jar");
        cmd.add(patcher.toString());
        cmd.add(sub);
        for (int i = 1; i < positional.size(); i++) {
            cmd.add(positional.get(i));
        }
        if ("patch".equals(sub) || "pairip".equals(sub)) {
            if (values.containsKey("--output")) {
                cmd.add("-o");
                cmd.add(values.get("--output"));
            }
            if (values.containsKey("--ks")) {
                cmd.add("--ks");
                cmd.add(values.get("--ks"));
            }
            if (values.containsKey("--ks-pass")) {
                cmd.add("--ks-pass");
                cmd.add(values.get("--ks-pass"));
            }
            if (values.containsKey("--key-alias")) {
                cmd.add("--key-alias");
                cmd.add(values.get("--key-alias"));
            }
            if (flags.contains("--i-own-the-game")) {
                cmd.add("--i-own-the-game");
            }
            if (flags.contains("--dry-run")) {
                cmd.add("--dry-run");
            }
            if ("patch".equals(sub)) {
                if (values.containsKey("--mod-dir")) {
                    cmd.add("--mod-dir");
                    cmd.add(values.get("--mod-dir"));
                }
                if (extraPermissions != null) {
                    for (String permission : extraPermissions) {
                        cmd.add("--permission");
                        cmd.add(permission);
                    }
                }
            }
        } else if ("pack-mod".equals(sub) && values.containsKey("--output")) {
            cmd.add("-o");
            cmd.add(values.get("--output"));
        }
        ProcessBuilder pb = new ProcessBuilder(cmd).inheritIO();
        return pb.start().waitFor();
    }

    static Path locateMobilePatcher(String arg) throws UsageException {
        if (arg != null && !arg.trim().isEmpty()) {
            Path p = Paths.get(arg).toAbsolutePath().normalize();
            if (!Files.isRegularFile(p)) {
                throw new UsageException("mobile patcher jar not found: " + p);
            }
            return p;
        }
        List<Path> candidates = new ArrayList<Path>();
        Path self = selfJar();
        if (self != null && self.getParent() != null) {
            candidates.add(self.getParent().resolve("sheep-mobile-patcher.jar"));
        }
        candidates.add(Paths.get(System.getProperty("user.dir", ".")).toAbsolutePath().normalize().resolve("sheep-mobile-patcher.jar"));
        for (Path p : candidates) {
            if (Files.isRegularFile(p)) {
                return p;
            }
        }
        throw new UsageException("sheep-mobile-patcher.jar not found next to sheep-installer.jar; pass --patcher <file>");
    }

    private static Path selfJar() {
        try {
            URI uri = InstallerMain.class.getProtectionDomain().getCodeSource().getLocation().toURI();
            Path p = Paths.get(uri).toAbsolutePath().normalize();
            return Files.isRegularFile(p) && p.getFileName().toString().endsWith(".jar") ? p : null;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------
    // install
    // ------------------------------------------------------------------

    static int install(Path gameDir, Path payload) throws Exception {
        Path exe = GameTarget.resolve(gameDir);
        if (exe == null) {
            System.err.println("[sheep] aoh3.exe / game.jar not found in " + gameDir);
            System.err.println("[sheep] Point --game-dir at the Age of History 3 installation folder (legacy aoh3.exe or Steam game.jar layout).");
            return 2;
        }
        final String targetName = GameTarget.name(exe);
        String exeSha = sha256(exe);
        Path srcAgent = payload.resolve("loader").resolve("sheep-agent.jar");
        Path srcApiMod = payload.resolve("api").resolve("sheep-api.jar");
        Path srcLibDir = payload.resolve("lib");
        Path srcAdapter = payload.resolve("adapters").resolve(exeSha + ".json");
        if (!Files.isRegularFile(srcAgent) || !Files.isRegularFile(srcApiMod) || !Files.isDirectory(srcLibDir)) {
            System.err.println("[sheep] Incomplete release payload under " + payload);
            System.err.println("[sheep] Expected loader/sheep-agent.jar, api/sheep-api.jar and lib/*.jar.");
            return 2;
        }
        List<Path> srcLibs = new ArrayList<Path>();
        collectFiles(srcLibDir, srcLibs);
        if (srcLibs.isEmpty()) {
            System.err.println("[sheep] Incomplete release payload: " + srcLibDir + " has no runtime libraries.");
            return 2;
        }
        String adapterText = null;
        boolean generatedAdapter = false;
        AdapterGenerator.Result generated = null;
        if (Files.isRegularFile(srcAdapter)) {
            adapterText = new String(Files.readAllBytes(srcAdapter), StandardCharsets.UTF_8);
        } else {
            generated = AdapterGenerator.generate(exe);
            if (!generated.supported) {
                System.err.println("[sheep] Unsupported game version.");
                System.err.println("[sheep] No bundled adapter for " + targetName + " with sha256 " + exeSha);
                if (!generated.missingRequired.isEmpty()) {
                    System.err.println("[sheep] Missing required hook targets: " + generated.missingRequired);
                }
                if (!generated.errors.isEmpty()) {
                    System.err.println("[sheep] Errors: " + generated.errors);
                }
                System.err.println("[sheep] Nothing was changed. Auto-adaptation only works when the hooked classes/methods still match.");
                return 2;
            }
            adapterText = generated.json;
            generatedAdapter = true;
        }
        String adapterId = jsonString(adapterText, "adapterId", exeSha.substring(0, 12));
        String gameVersion = jsonString(adapterText, "gameVersion", adapterId);
        if (generatedAdapter) {
            System.out.println("[sheep] No bundled adapter; generated " + adapterId + " for this " + targetName);
            if (!generated.missingOptional.isEmpty()) {
                System.out.println("[sheep] WARNING: " + generated.missingOptional.size() + " optional hook target(s) not found; those events will be inactive:");
                for (int i = 0; i < generated.missingOptional.size(); i++) {
                    System.out.println("[sheep]   - " + generated.missingOptional.get(i));
                }
            }
        }

        Path sheepHome = gameDir.resolve("sheep-mod");
        Path dotSheep = sheepHome.resolve(".sheep");
        backupInstall(sheepHome, dotSheep);
        Path dirLoader = dotSheep.resolve("loader");
        Path dirLib = dotSheep.resolve("lib");
        Path dirApi = dotSheep.resolve("api");
        Path dirAdapters = dotSheep.resolve("adapters");
        Path dirBin = dotSheep.resolve("bin");
        Files.createDirectories(dirLoader);
        Files.createDirectories(dirLib);
        Files.createDirectories(dirAdapters);
        Files.createDirectories(dirBin);
        Files.createDirectories(dotSheep.resolve("logs"));
        Files.createDirectories(dotSheep.resolve("cache"));

        copy(srcAgent, dirLoader.resolve("sheep-agent.jar"));
        // Runtime libraries (Mixin + ASM) live under .sheep/lib and are appended by the agent.
        deleteChildren(dirLib);
        for (Path lib : srcLibs) {
            copy(lib, dirLib.resolve(lib.getFileName().toString()));
        }
        // sheep-api is a normal mod installed into sheep-mod/.
        copy(srcApiMod, sheepHome.resolve("sheep-api.jar"));
        // Remove the legacy .sheep/api directory from 0.1.x installations.
        if (Files.exists(dirApi)) {
            deleteRecursively(dirApi);
        }
        // Install only the adapter matching this executable; old adapters are removed to avoid stale state.
        deleteChildren(dirAdapters);
        if (generatedAdapter) {
            write(dirAdapters.resolve(exeSha + ".json"), adapterText.getBytes(StandardCharsets.UTF_8));
        } else {
            copy(srcAdapter, dirAdapters.resolve(exeSha + ".json"));
        }
        for (String template : TEMPLATES) {
            copyResource("/templates/" + template, dirBin.resolve(template));
        }
        Path cliJar = dirBin.resolve("sheep-cli.jar");
        Path self = selfJar();
        if (self != null && !self.toAbsolutePath().normalize().equals(cliJar.toAbsolutePath().normalize())) {
            copy(self, cliJar);
        }
        // The mobile patcher tool is copied next to the CLI so `sheep-cli.jar mobile ...` works from the install.
        if (self != null && self.getParent() != null) {
            Path srcPatcher = self.getParent().resolve("sheep-mobile-patcher.jar");
            if (Files.isRegularFile(srcPatcher)) {
                copy(srcPatcher, dirBin.resolve("sheep-mobile-patcher.jar"));
            }
        }
        Path state = dotSheep.resolve("state.json");
        String stateJson = "{\n"
                + "  \"schema\": 1,\n"
                + "  \"loaderVersion\": \"" + LOADER_VERSION + "\",\n"
                + "  \"versionCode\": " + Adapter.VERSION_CODE + ",\n"
                + "  \"apiVersion\": \"" + API_VERSION + "\",\n"
                + "  \"adapterId\": \"" + jsonEscape(adapterId) + "\",\n"
                + "  \"gameVersion\": \"" + jsonEscape(gameVersion) + "\",\n"
                + "  \"launchFile\": \"" + jsonEscape(targetName) + "\",\n"
                + "  \"exeSha256\": \"" + exeSha + "\",\n"
                + "  \"exeSize\": " + Files.size(exe) + ",\n"
                + "  \"installedAt\": \"" + Instant.now().toString() + "\",\n"
                + "  \"managedDir\": \"sheep-mod/.sheep\",\n"
                + "  \"apiMod\": \"sheep-mod/sheep-api.jar\"\n"
                + "}\n";
        write(state, stateJson.getBytes(StandardCharsets.UTF_8));
        writeManifest(dotSheep, state);
        System.out.println("[sheep] Installed loader " + LOADER_VERSION + " (adapter " + adapterId + ")");
        System.out.println("[sheep] Mod directory : " + sheepHome);
        System.out.println("[sheep] API mod       : " + sheepHome.resolve("sheep-api.jar") + " (id sheep.api)");
        System.out.println("[sheep] Launch with   : " + dirBin.resolve("sheep-play.bat"));
        System.out.println("[sheep] Original game files were not modified.");
        if (!Files.isRegularFile(gameDir.resolve("jre").resolve("bin").resolve("javaw.exe"))) {
            System.out.println("[sheep] WARNING: jre/bin/javaw.exe not found; sheep-play.bat expects the bundled JRE.");
        }
        return 0;
    }

    private static void backupInstall(Path sheepHome, Path dotSheep) {
        if (!Files.isRegularFile(dotSheep.resolve("state.json"))) {
            return;
        }
        Path tmp = dotSheep.resolve("backup.new");
        Path backup = dotSheep.resolve("backup");
        try {
            deleteRecursively(tmp);
            Files.createDirectories(tmp);
            for (String sub : new String[]{"loader", "lib", "adapters", "bin"}) {
                Path src = dotSheep.resolve(sub);
                if (Files.isDirectory(src)) {
                    copyDirectory(src, tmp.resolve(sub));
                }
            }
            for (String f : new String[]{"state.json", "manifest.sha256"}) {
                Path src = dotSheep.resolve(f);
                if (Files.isRegularFile(src)) {
                    Files.copy(src, tmp.resolve(f), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            Path api = sheepHome.resolve("sheep-api.jar");
            if (Files.isRegularFile(api)) {
                Files.copy(api, tmp.resolve("sheep-api.jar"), StandardCopyOption.REPLACE_EXISTING);
            }
            deleteRecursively(backup);
            Files.move(tmp, backup);
        } catch (Exception e) {
            System.err.println("[sheep] Warning: could not create install backup: " + e.getMessage());
            try { deleteRecursively(tmp); } catch (Exception ignored) {}
        }
    }

    static int rollback(Path gameDir) throws IOException {
        Path sheepHome = gameDir.resolve("sheep-mod");
        Path dotSheep = sheepHome.resolve(".sheep");
        Path backup = dotSheep.resolve("backup");
        if (!Files.isRegularFile(backup.resolve("state.json"))) {
            System.err.println("[sheep] No install backup found under " + backup);
            return 1;
        }
        for (String sub : new String[]{"loader", "lib", "adapters", "bin"}) {
            Path dst = dotSheep.resolve(sub);
            Path src = backup.resolve(sub);
            if (Files.isDirectory(src)) {
                deleteRecursively(dst);
                copyDirectory(src, dst);
            }
        }
        for (String f : new String[]{"state.json", "manifest.sha256"}) {
            Path src = backup.resolve(f);
            if (Files.isRegularFile(src)) {
                Files.copy(src, dotSheep.resolve(f), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        Path api = backup.resolve("sheep-api.jar");
        if (Files.isRegularFile(api)) {
            Files.copy(api, sheepHome.resolve("sheep-api.jar"), StandardCopyOption.REPLACE_EXISTING);
        }
        String stateText = new String(Files.readAllBytes(dotSheep.resolve("state.json")), StandardCharsets.UTF_8);
        System.out.println("[sheep] Rolled back to loader " + jsonString(stateText, "loaderVersion", "?")
                + " (adapter " + jsonString(stateText, "adapterId", "?") + ")");
        return 0;
    }

    private static void copyDirectory(Path src, Path dst) throws IOException {
        final Path from = src.toAbsolutePath().normalize();
        final Path to = dst.toAbsolutePath().normalize();
        Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Path out = to.resolve(from.relativize(file).toString());
                if (out.getParent() != null) Files.createDirectories(out.getParent());
                Files.copy(file, out, StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    // ------------------------------------------------------------------
    // Portable (lightweight, no-install) launch
    // ------------------------------------------------------------------

    static int portableLaunch(Path gameDir, Path payload, List<String> flags, List<String> disableMods) throws Exception {
        final Path game = gameDir.toAbsolutePath().normalize();
        Path target = GameTarget.resolve(game);
        if (target == null) {
            System.err.println("[sheep] aoh3.exe / game.jar not found in " + game);
            return 2;
        }
        Path srcAgent = payload.resolve("loader").resolve("sheep-agent.jar");
        Path srcApi = payload.resolve("api").resolve("sheep-api.jar");
        Path srcLib = payload.resolve("lib");
        if (!Files.isRegularFile(srcAgent) || !Files.isRegularFile(srcApi) || !Files.isDirectory(srcLib)) {
            System.err.println("[sheep] Incomplete release payload under " + payload);
            return 2;
        }
        String sha = sha256(target);
        Path portableRoot = Paths.get(System.getProperty("user.home", "."), ".sheep", "portable", sha.substring(0, 12))
                .toAbsolutePath().normalize();
        Path portableHome = portableRoot.resolve("sheep-mod");
        Path dotSheep = portableHome.resolve(".sheep");
        Files.createDirectories(dotSheep.resolve("loader"));
        Files.createDirectories(dotSheep.resolve("lib"));
        Files.createDirectories(dotSheep.resolve("adapters"));
        Files.createDirectories(dotSheep.resolve("logs"));
        Files.createDirectories(dotSheep.resolve("cache"));
        copy(srcAgent, dotSheep.resolve("loader").resolve("sheep-agent.jar"));
        deleteChildren(dotSheep.resolve("lib"));
        for (Path lib : listFiles(srcLib)) {
            copy(lib, dotSheep.resolve("lib").resolve(lib.getFileName().toString()));
        }
        copy(srcApi, portableHome.resolve("sheep-api.jar"));
        String adapterText;
        Path srcAdapter = payload.resolve("adapters").resolve(sha + ".json");
        if (Files.isRegularFile(srcAdapter)) {
            adapterText = new String(Files.readAllBytes(srcAdapter), StandardCharsets.UTF_8);
        } else {
            AdapterGenerator.Result gen = AdapterGenerator.generate(target);
            if (!gen.supported) {
                System.err.println("[sheep] Unsupported game version for portable launch: " + gen.missingRequired);
                return 2;
            }
            adapterText = gen.json;
        }
        deleteChildren(dotSheep.resolve("adapters"));
        write(dotSheep.resolve("adapters").resolve(sha + ".json"), adapterText.getBytes(StandardCharsets.UTF_8));
        // Sync user mods from <game>/sheep-mod (excluding loader state and sheep-api.jar).
        Path gameSheep = game.resolve("sheep-mod");
        if (Files.isDirectory(gameSheep)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(gameSheep)) {
                for (Path child : stream) {
                    String name = child.getFileName().toString();
                    if ("sheep-api.jar".equals(name) || "backup".equals(name)) continue;
                    if (Files.isDirectory(child)) {
                        if (!Files.isRegularFile(child.resolve("mod.json"))) continue;
                        Path dst = portableHome.resolve(name);
                        deleteRecursively(dst);
                        copyDirectory(child, dst);
                    } else if (Files.isRegularFile(child) && name.toLowerCase(java.util.Locale.ROOT).endsWith(".jar")) {
                        copy(child, portableHome.resolve(name));
                    } else if (Files.isRegularFile(child) && "config.json".equals(name)) {
                        Path dst = portableHome.resolve(name);
                        if (!Files.isRegularFile(dst) || Files.getLastModifiedTime(child).compareTo(Files.getLastModifiedTime(dst)) > 0) {
                            copy(child, dst);
                        }
                    }
                }
            }
        }

        boolean windows = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
        boolean debug = flags.contains("--debug");
        boolean safe = flags.contains("--safe-mode");
        List<String> jvm = new ArrayList<String>();
        if (safe) jvm.add("-Dsheep.safeMode=true");
        if (debug) jvm.add("-Dsheep.debug=true");
        if (flags.contains("--disable-steam-api")) jvm.add("-Dsheep.disableSteam=true");
        if (!disableMods.isEmpty()) {
            StringBuilder sb = new StringBuilder("-Dsheep.disableMods=");
            for (int i = 0; i < disableMods.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(disableMods.get(i));
            }
            jvm.add(sb.toString());
        }
        List<String> cmd = new ArrayList<String>();
        if (windows) {
            Path javaExe = game.resolve("jre").resolve("bin").resolve("javaw.exe");
            if (!Files.isRegularFile(javaExe)) javaExe = game.resolve("jre").resolve("bin").resolve("java.exe");
            if (!Files.isRegularFile(javaExe)) {
                System.err.println("[sheep] Bundled JRE not found under " + game.resolve("jre"));
                return 2;
            }
            cmd.add(javaExe.toString());
            cmd.addAll(jvm);
            cmd.add("-Dsheep.gameDir=" + game);
            cmd.add("-Dsheep.home=" + portableHome);
            cmd.add("-javaagent:" + dotSheep.resolve("loader").resolve("sheep-agent.jar"));
            cmd.add("-cp");
            cmd.add(target.toString());
            cmd.add("aoc.kingdoms.lukasz.jakowski.desktop.DesktopLauncher");
        } else {
            String wine = System.getenv("SHEEP_WINE") == null ? "wine" : System.getenv("SHEEP_WINE");
            String gameWin = winepath(game);
            String homeWin = winepath(portableHome);
            String dotWin = winepath(dotSheep);
            boolean canRun = commandExists(wine) && commandExists("winepath") && gameWin != null && homeWin != null && dotWin != null;
            if (flags.contains("--dry-run") && !canRun) {
                gameWin = game + " (winepath unavailable)";
                homeWin = portableHome + " (winepath unavailable)";
                dotWin = dotSheep + " (winepath unavailable)";
            } else if (!canRun) {
                System.err.println("[sheep] Wine/winepath not available for portable launch on Linux.");
                return 2;
            }
            cmd.add(wine);
            cmd.add(gameWin + "\\jre\\bin\\java.exe");
            cmd.addAll(jvm);
            cmd.add("-Dsheep.gameDir=" + gameWin);
            cmd.add("-Dsheep.home=" + homeWin);
            cmd.add("-javaagent:" + dotWin + "\\loader\\sheep-agent.jar");
            cmd.add("-cp");
            cmd.add(gameWin + "\\" + target.getFileName());
            cmd.add("aoc.kingdoms.lukasz.jakowski.desktop.DesktopLauncher");
        }
        System.out.println("[sheep] Portable sheep home: " + portableHome);
        if (flags.contains("--dry-run")) {
            StringBuilder sb = new StringBuilder("[dry-run] ");
            for (String c : cmd) {
                if (sb.length() > 10) sb.append(' ');
                sb.append(c.contains(" ") ? "\"" + c + "\"" : c);
            }
            System.out.println(sb);
            return 0;
        }
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(game.toFile());
        pb.inheritIO();
        if (!windows) pb.environment().put("WINEDEBUG", System.getenv("WINEDEBUG") == null ? "-all" : System.getenv("WINEDEBUG"));
        return pb.start().waitFor();
    }

    private static List<Path> listFiles(Path dir) throws IOException {
        List<Path> out = new ArrayList<Path>();
        if (!Files.isDirectory(dir)) return out;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir, "*.jar")) {
            for (Path p : stream) if (Files.isRegularFile(p)) out.add(p);
        }
        Collections.sort(out);
        return out;
    }

    private static String winepath(Path path) {
        Path errFile = null;
        try {
            errFile = Files.createTempFile("sheep-winepath-", ".err");
            Process p = new ProcessBuilder("winepath", "-w", path.toString())
                    .redirectError(ProcessBuilder.Redirect.to(errFile.toFile())).start();
            java.io.InputStream in = p.getInputStream();
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            byte[] b = new byte[1024];
            int n;
            while ((n = in.read(b)) != -1) buf.write(b, 0, n);
            int code = p.waitFor();
            if (code != 0) return null;
            String s = new String(buf.toByteArray(), StandardCharsets.UTF_8).trim();
            int nl = s.lastIndexOf('\n');
            if (nl >= 0) s = s.substring(nl + 1).trim();
            return s.isEmpty() ? null : s;
        } catch (Exception e) {
            return null;
        } finally {
            if (errFile != null) {
                try { Files.deleteIfExists(errFile); } catch (Exception ignored) {}
            }
        }
    }

    private static boolean commandExists(String cmd) {
        try {
            Process p = new ProcessBuilder(cmd, "--version").redirectErrorStream(true).start();
            p.getInputStream().close();
            p.waitFor();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static void writeManifest(Path dotSheep, Path state) throws IOException {
        List<Path> files = new ArrayList<Path>();
        collectFiles(dotSheep.resolve("loader"), files);
        collectFiles(dotSheep.resolve("lib"), files);
        collectFiles(dotSheep.resolve("adapters"), files);
        collectFiles(dotSheep.resolve("bin"), files);
        Collections.sort(files);
        StringBuilder sb = new StringBuilder();
        for (Path file : files) {
            String rel = dotSheep.relativize(file).toString().replace('\\', '/');
            sb.append(sha256(file)).append("  ").append(rel).append('\n');
        }
        write(dotSheep.resolve("manifest.sha256"), sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static void collectFiles(Path dir, List<Path> out) throws IOException {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path child : stream) {
                if (Files.isDirectory(child)) {
                    collectFiles(child, out);
                } else if (Files.isRegularFile(child)) {
                    out.add(child);
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // status / doctor
    // ------------------------------------------------------------------

    static int status(Path gameDir) throws IOException {
        return status(gameDir, System.out);
    }

    static int status(Path gameDir, java.io.PrintStream out) throws IOException {
        Path dotSheep = gameDir.resolve("sheep-mod").resolve(".sheep");
        Path state = dotSheep.resolve("state.json");
        if (!Files.isRegularFile(state)) {
            out.println("[sheep] Not installed under " + gameDir);
            return 1;
        }
        String stateText = new String(Files.readAllBytes(state), StandardCharsets.UTF_8);
        out.println("Game directory : " + gameDir);
        out.println("Loader version : " + jsonString(stateText, "loaderVersion", "?"));
        out.println("Version code   : " + jsonLong(stateText, "versionCode", -1L));
        out.println("API version    : " + jsonString(stateText, "apiVersion", "?"));
        out.println("Adapter        : " + jsonString(stateText, "adapterId", "?"));
        String expectedSha = jsonString(stateText, "exeSha256", "");
        Path target = GameTarget.resolve(gameDir);
        String actualSha = target == null ? "" : sha256(target);
        out.println("Launch file    : " + (target == null ? "MISSING (aoh3.exe / game.jar)" : GameTarget.name(target)));
        out.println((target == null ? "game" : GameTarget.name(target)) + " sha256: " + actualSha);
        out.println("Game matches   : " + (expectedSha.equalsIgnoreCase(actualSha) && target != null ? "yes" : "NO"));
        out.println("Mods           : " + countMods(gameDir.resolve("sheep-mod")));
        return expectedSha.equalsIgnoreCase(actualSha) && target != null ? 0 : 1;
    }

    static int doctor(Path gameDir) throws IOException {
        return doctor(gameDir, System.out);
    }

    static int doctor(Path gameDir, java.io.PrintStream out) throws IOException {
        List<String> problems = new ArrayList<String>();
        List<String> notes = new ArrayList<String>();
        Path sheepHome = gameDir.resolve("sheep-mod");
        Path dotSheep = sheepHome.resolve(".sheep");
        Path exe = GameTarget.resolve(gameDir);
        if (exe == null) {
            problems.add("aoh3.exe / game.jar is missing in " + gameDir);
        }
        Path jreJava = gameDir.resolve("jre").resolve("bin").resolve("java.exe");
        Path jreJavaw = gameDir.resolve("jre").resolve("bin").resolve("javaw.exe");
        if (!Files.isRegularFile(jreJava) || !Files.isRegularFile(jreJavaw)) {
            problems.add("bundled JRE not found under jre/bin (java.exe / javaw.exe)");
        }
        Path stateFile = dotSheep.resolve("state.json");
        if (!Files.isRegularFile(stateFile)) {
            problems.add("loader is not installed (" + stateFile + " missing)");
        } else {
            String stateText = new String(Files.readAllBytes(stateFile), StandardCharsets.UTF_8);
            String expected = jsonString(stateText, "exeSha256", "");
            String actual = Files.isRegularFile(exe) ? sha256(exe) : "";
            if (!expected.equalsIgnoreCase(actual)) {
                problems.add("game archive changed since installation: expected " + expected + ", got " + actual + " (re-run install)");
            }
            notes.add("loader " + jsonString(stateText, "loaderVersion", "?") + ", adapter " + jsonString(stateText, "adapterId", "?"));
        }
        Path manifest = dotSheep.resolve("manifest.sha256");
        if (!Files.isRegularFile(manifest)) {
            problems.add("manifest.sha256 is missing");
        } else {
            List<String> lines = Files.readAllLines(manifest, StandardCharsets.UTF_8);
            int checked = 0;
            for (String line : lines) {
                if (line.trim().isEmpty()) {
                    continue;
                }
                int sep = line.indexOf("  ");
                if (sep <= 0) {
                    problems.add("malformed manifest line: " + line);
                    continue;
                }
                String want = line.substring(0, sep);
                String rel = line.substring(sep + 2);
                if (rel.contains("..")) {
                    problems.add("unsafe manifest path: " + rel);
                    continue;
                }
                Path f = dotSheep.resolve(rel);
                if (!Files.isRegularFile(f)) {
                    problems.add("installed file is missing: " + rel);
                } else if (!sha256(f).equalsIgnoreCase(want)) {
                    problems.add("installed file is modified/corrupt: " + rel);
                }
                checked++;
            }
            notes.add("verified " + checked + " installed file(s)");
        }
        String[] required = {
                "loader/sheep-agent.jar", "lib/sponge-mixin-0.15.5.jar", "lib/asm-9.6.jar",
                "bin/sheep-play.bat", "bin/sheep-play-debug.bat", "bin/sheep-doctor.bat", "bin/sheep-safe-mode.bat", "bin/sheep-manager.bat",
                "bin/sheep-play.sh", "bin/sheep-play-debug.sh", "bin/sheep-doctor.sh", "bin/sheep-safe-mode.sh", "bin/sheep-manager.sh"
        };
        for (String rel : required) {
            if (!Files.isRegularFile(dotSheep.resolve(rel))) {
                problems.add("required file missing: " + rel);
            }
        }
        if (exe != null) {
            String sha = sha256(exe);
            if (!Files.isRegularFile(dotSheep.resolve("adapters").resolve(sha + ".json"))) {
                problems.add("no installed adapter for " + GameTarget.name(exe) + " sha256 " + sha);
            }
        }
        notes.add("mods discovered (direct children): " + countMods(sheepHome));
        if (!Files.isRegularFile(sheepHome.resolve("sheep-api.jar"))) {
            notes.add("sheep-api.jar mod is not present in sheep-mod (only mods depending on sheep.api will be disabled)");
        }

        if (Files.isRegularFile(dotSheep.resolve("recovery-needed"))) {
            notes.add("recovery-needed marker present: previous launches failed twice; next launch via sheep-play will start in safe mode");
        }
        Path latestLog = dotSheep.resolve("logs").resolve("latest.log");
        if (Files.isRegularFile(latestLog)) {
            List<String> logLines = Files.readAllLines(latestLog, StandardCharsets.UTF_8);
            List<String> errors = new ArrayList<String>();
            for (String line : logLines) {
                if (line.contains("[ERROR]")) {
                    errors.add(line);
                }
            }
            notes.add("latest.log lines=" + logLines.size() + ", error lines=" + errors.size());
            int from = Math.max(0, errors.size() - 8);
            for (int i = from; i < errors.size(); i++) {
                notes.add("log: " + errors.get(i));
            }
        } else {
            notes.add("latest.log not present yet (game has not been launched with the loader)");
        }

        try {
            SheepCli.doctorExtras(gameDir, out, notes, problems);
        } catch (Throwable ignored) {
            notes.add("advanced diagnostics unavailable: " + ignored.getMessage());
        }

        out.println("Sheep doctor for " + gameDir);
        for (String n : notes) {
            out.println("  [info] " + n);
        }
        if (problems.isEmpty()) {
            out.println("Result: OK");
            return 0;
        }
        for (String p : problems) {
            out.println("  [problem] " + p);
        }
        out.println("Result: " + problems.size() + " problem(s) found");
        return 1;
    }

    private static int countMods(Path sheepHome) {
        if (!Files.isDirectory(sheepHome)) {
            return 0;
        }
        int count = 0;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(sheepHome)) {
            for (Path child : stream) {
                String name = child.getFileName().toString();
                if (name.startsWith(".")) {
                    continue;
                }
                if (Files.isDirectory(child) && Files.isRegularFile(child.resolve("mod.json"))) {
                    count++;
                } else if (Files.isRegularFile(child) && ModResolver.isJarModFileName(name)) {
                    try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(child.toFile())) {
                        if (zip.getEntry("mod.json") != null) {
                            count++;
                        }
                    } catch (IOException ignored) {
                        // Doctor reports loader health; invalid jars are reported by the loader at runtime.
                    }
                }
            }
        } catch (IOException ignored) {
            return count;
        }
        return count;
    }

    // ------------------------------------------------------------------
    // uninstall
    // ------------------------------------------------------------------

    static int uninstall(Path gameDir, boolean purge) throws IOException {
        Path sheepHome = gameDir.resolve("sheep-mod");
        Path dotSheep = sheepHome.resolve(".sheep");
        if (!Files.exists(dotSheep)) {
            System.out.println("[sheep] Nothing to uninstall: " + dotSheep + " does not exist.");
            return 0;
        }
        try {
            deleteRecursively(dotSheep);
        } catch (IOException e) {
            System.err.println("[sheep] Could not remove " + dotSheep + ": " + e.getMessage());
            System.err.println("[sheep] Close the game and any debug console, then run uninstall from the release package again.");
            return 3;
        }
        if (purge) {
            deleteRecursively(sheepHome);
            System.out.println("[sheep] Removed sheep-mod completely.");
        } else {
            System.out.println("[sheep] Removed loader state (" + dotSheep + ").");
            if (Files.isDirectory(sheepHome)) {
                System.out.println("[sheep] Mods and config under " + sheepHome + " were kept.");
            }
        }
        System.out.println("[sheep] Original game files were not touched.");
        return 0;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static void copy(Path from, Path to) throws IOException {
        Path parent = to.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tmp = to.resolveSibling(to.getFileName().toString() + ".tmp");
        Files.copy(from, tmp, StandardCopyOption.REPLACE_EXISTING);
        try {
            Files.move(tmp, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(tmp, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void copyResource(String resource, Path to) throws IOException {
        try (InputStream in = InstallerMain.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("missing installer resource " + resource);
            }
            Files.createDirectories(to.getParent());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            write(to, out.toByteArray());
            if (to.getFileName().toString().endsWith(".sh")) {
                // Preserve the executable bit on POSIX filesystems; harmless on Windows.
                to.toFile().setExecutable(true, false);
            }
        }
    }

    private static void write(Path file, byte[] data) throws IOException {
        Path parent = file.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        try (OutputStream out = Files.newOutputStream(file)) {
            out.write(data);
        }
    }

    private static void deleteChildren(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path child : stream) {
                deleteRecursively(child);
            }
        }
    }

    private static void deleteRecursively(Path root) throws IOException {
        if (root == null || !Files.exists(root)) {
            return;
        }
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.deleteIfExists(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.deleteIfExists(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[65536];
            try (InputStream in = Files.newInputStream(file)) {
                int read;
                while ((read = in.read(buffer)) != -1) {
                    digest.update(buffer, 0, read);
                }
            }
            byte[] bytes = digest.digest();
            char[] digits = "0123456789abcdef".toCharArray();
            char[] out = new char[bytes.length * 2];
            for (int i = 0; i < bytes.length; i++) {
                int v = bytes[i] & 0xFF;
                out[i * 2] = digits[v >>> 4];
                out[i * 2 + 1] = digits[v & 0x0F];
            }
            return new String(out);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String jsonString(String json, String key, String fallback) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
        if (!m.find()) {
            return fallback;
        }
        return m.group(1).replace("\\\"", "\"").replace("\\\\", "\\");
    }

    static long jsonLong(String json, String key, long fallback) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:\\s*(-?\\d+)").matcher(json);
        if (!m.find()) {
            return fallback;
        }
        try {
            return Long.parseLong(m.group(1));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String jsonEscape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    static final class UsageException extends Exception {
        UsageException(String message) {
            super(message);
        }
    }
}
