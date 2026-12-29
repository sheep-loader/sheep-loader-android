package sheep.installer;

import sheep.loader.cli.SheepCli;
import sheep.loader.json.Json;
import sheep.loader.util.GameTarget;
import sheep.loader.util.Hashes;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Writes a self-contained diagnostic bundle (zip) for bug reports: environment,
 * status, doctor output, overlay diagnostics, mod inventory and log tails.
 * Contains no game files and no signing keys.
 */
final class DiagnosticReport {
    private static final int MAX_LOG_BYTES = 512 * 1024;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneOffset.UTC);

    private DiagnosticReport() {
    }

    static Path write(Path gameDir, Path output) throws IOException {
        Path game = gameDir.toAbsolutePath().normalize();
        String stamp = STAMP.format(Instant.now());
        Path out = output;
        if (out == null) {
            out = game.resolve("sheep-mod").resolve(".sheep").resolve("reports")
                    .resolve("sheep-report-" + stamp + ".zip");
        } else if (Files.isDirectory(out) || out.toString().endsWith(File.separator)) {
            out = out.resolve("sheep-report-" + stamp + ".zip");
        }
        out = out.toAbsolutePath().normalize();
        if (out.getParent() != null) {
            Files.createDirectories(out.getParent());
        }
        Path tmp = out.resolveSibling(out.getFileName().toString() + ".tmp");
        Path sheepHome = game.resolve("sheep-mod");
        Path dotSheep = sheepHome.resolve(".sheep");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tmp), StandardCharsets.UTF_8)) {
            put(zip, "report.txt", buildReport(game));
            put(zip, "env.txt", buildEnvironment());
            put(zip, "status.txt", captureStatus(game));
            put(zip, "doctor.txt", captureDoctor(game));
            put(zip, "overlay.txt", captureOverlay(game));
            put(zip, "mods.txt", buildMods(game, sheepHome));
            put(zip, "workshop.txt", WorkshopBridge.describe(game));
            addIfExists(zip, dotSheep.resolve("state.json"), "state/state.json");
            addIfExists(zip, dotSheep.resolve("last-run.json"), "state/last-run.json");
            addIfExists(zip, dotSheep.resolve("last-failure.json"), "state/last-failure.json");
            addIfExists(zip, dotSheep.resolve("recovery.json"), "state/recovery.json");
            addIfExists(zip, dotSheep.resolve("recovery-needed"), "state/recovery-needed");
            addIfExists(zip, dotSheep.resolve("reports").resolve("selftest-report.json"), "reports/selftest-report.json");
            addIfExists(zip, dotSheep.resolve("backup").resolve("state.json"), "state/backup-state.json");
            addIfExists(zip, dotSheep.resolve("manifest.sha256"), "state/manifest.sha256");
            addIfExists(zip, sheepHome.resolve("config.json"), "state/config.json");
            addIfExists(zip, dotSheep.resolve("logs").resolve("latest.log"), "logs/latest.log");
            addIfExists(zip, dotSheep.resolve("logs").resolve("game-output.log"), "logs/game-output.log");
            addAdapters(zip, dotSheep.resolve("adapters"));
        }
        Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
        return out;
    }

    private static String buildReport(Path game) throws IOException {
        StringBuilder sb = new StringBuilder();
        sb.append("Sheep Loader diagnostic report\n");
        sb.append("Generated : ").append(Instant.now().toString()).append('\n');
        sb.append("Game dir  : ").append(game).append('\n');
        Path target = GameTarget.resolve(game);
        if (target == null) {
            sb.append("Game file : MISSING (aoh3.exe / game.jar)\n");
        } else {
            sb.append("Game file : ").append(GameTarget.name(target)).append('\n');
            sb.append("Game size : ").append(Files.size(target)).append('\n');
            sb.append("Game sha  : ").append(Hashes.sha256Hex(target)).append('\n');
        }
        Path state = game.resolve("sheep-mod").resolve(".sheep").resolve("state.json");
        if (Files.isRegularFile(state)) {
            String text = new String(Files.readAllBytes(state), StandardCharsets.UTF_8);
            sb.append("Loader    : ").append(InstallerMain.jsonString(text, "loaderVersion", "?")).append('\n');
            sb.append("API       : ").append(InstallerMain.jsonString(text, "apiVersion", "?")).append('\n');
            sb.append("Adapter   : ").append(InstallerMain.jsonString(text, "adapterId", "?")).append('\n');
            sb.append("Installed : ").append(InstallerMain.jsonString(text, "installedAt", "?")).append('\n');
        } else {
            sb.append("Loader    : not installed\n");
        }
        sb.append("Installer : ").append(InstallerMain.LOADER_VERSION).append('\n');
        return sb.toString();
    }

    private static String buildEnvironment() {
        StringBuilder sb = new StringBuilder();
        String[] keys = {
                "java.version", "java.vendor", "java.home", "java.class.path",
                "os.name", "os.version", "os.arch", "user.language", "user.country",
                "file.encoding", "sheep.debug", "sheep.safeMode", "sheep.disableMods", "sheep.disableSteam"
        };
        for (String key : keys) {
            sb.append(key).append("=").append(System.getProperty(key, "")).append('\n');
        }
        sb.append("maxMemory=").append(Runtime.getRuntime().maxMemory()).append('\n');
        sb.append("availableProcessors=").append(Runtime.getRuntime().availableProcessors()).append('\n');
        return sb.toString();
    }

    private static String captureStatus(Path game) {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        PrintStream ps = stream(buf);
        try {
            int code = InstallerMain.status(game, ps);
            ps.println("[exit " + code + "]");
        } catch (Throwable t) {
            ps.println("[error] " + t);
        }
        ps.flush();
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String captureDoctor(Path game) {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        PrintStream ps = stream(buf);
        try {
            int code = InstallerMain.doctor(game, ps);
            ps.println("[exit " + code + "]");
        } catch (Throwable t) {
            ps.println("[error] " + t);
        }
        ps.flush();
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String captureOverlay(Path game) {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        PrintStream ps = stream(buf);
        try {
            int code = SheepCli.dumpOverlay(game, false, ps);
            ps.println("[exit " + code + "]");
        } catch (Throwable t) {
            ps.println("[error] " + t);
        }
        ps.flush();
        return new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String buildMods(Path game, Path sheepHome) {
        StringBuilder sb = new StringBuilder();
        sb.append("sheepHome: ").append(sheepHome).append('\n');
        if (!Files.isDirectory(sheepHome)) {
            sb.append("(sheep-mod directory not present)\n");
            return sb.toString();
        }
        List<String> names = new ArrayList<String>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(sheepHome)) {
            for (Path child : stream) {
                String name = child.getFileName().toString();
                if (name.startsWith(".")) continue;
                if (Files.isRegularFile(child) && !name.endsWith(".jar")) continue;
                names.add(name);
            }
        } catch (IOException e) {
            sb.append("(unable to list sheep-mod: ").append(e.getMessage()).append(")\n");
            return sb.toString();
        }
        Collections.sort(names);
        for (String name : names) {
            Path child = sheepHome.resolve(name);
            if (Files.isDirectory(child)) {
                sb.append("[dir] ").append(name).append('\n');
                describeManifest(sb, "  ", readModJson(child.resolve("mod.json")));
            } else if (Files.isRegularFile(child)) {
                sb.append("[jar] ").append(name).append(" (").append(fileSize(child)).append(" bytes)\n");
                describeManifest(sb, "  ", readModJsonFromJar(child));
            }
        }
        return sb.toString();
    }

    private static String readModJson(Path file) {
        if (!Files.isRegularFile(file)) return null;
        try {
            return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    private static String readModJsonFromJar(Path jar) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry("mod.json");
            if (entry == null || entry.isDirectory()) return null;
            try (java.io.InputStream in = zip.getInputStream(entry)) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static void describeManifest(StringBuilder sb, String indent, String json) {
        if (json == null) {
            sb.append(indent).append("(no mod.json)\n");
            return;
        }
        try {
            Map<String, Object> root = Json.parseObject(json);
            Object schema = root.get("schemaVersion");
            sb.append(indent).append("id=").append(Json.asString(root.get("id"), "?"))
                    .append(" name=").append(Json.asString(root.get("name"), "?"))
                    .append(" version=").append(Json.asString(root.get("version"), "?"))
                    .append(" schema=").append(schema == null ? "?" : String.valueOf(schema))
                    .append(" environment=").append(Json.asString(root.get("environment"), "*"));
            Object deps = root.get("depends");
            if (deps instanceof Map && !((Map<?, ?>) deps).isEmpty()) {
                sb.append(" depends=").append(deps);
            }
            sb.append('\n');
        } catch (Exception e) {
            sb.append(indent).append("(invalid mod.json: ").append(e.getMessage()).append(")\n");
        }
    }

    private static void addAdapters(ZipOutputStream zip, Path adapterDir) throws IOException {
        if (!Files.isDirectory(adapterDir)) return;
        List<Path> files = new ArrayList<Path>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(adapterDir, "*.json")) {
            for (Path p : stream) {
                if (Files.isRegularFile(p)) files.add(p);
            }
        }
        Collections.sort(files);
        StringBuilder index = new StringBuilder();
        for (Path file : files) {
            index.append(file.getFileName()).append(" (").append(Files.size(file)).append(" bytes)\n");
            try {
                Map<String, Object> root = Json.parseObject(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
                index.append("  adapterId=").append(Json.asString(root.get("adapterId"), "?"))
                        .append(" loaderApi=").append(Json.asString(root.get("loaderApi"), "?"))
                        .append(" classes=").append(countKeys(root.get("classHashes")))
                        .append(" hooks=").append(countList(root.get("hooks"))).append('\n');
            } catch (Exception e) {
                index.append("  (unreadable: ").append(e.getMessage()).append(")\n");
            }
        }
        put(zip, "adapters/index.txt", index.toString());
    }

    private static int countKeys(Object o) {
        return o instanceof Map ? ((Map<?, ?>) o).size() : 0;
    }

    private static int countList(Object o) {
        return o instanceof List ? ((List<?>) o).size() : 0;
    }

    private static String fileSize(Path p) {
        try {
            return String.valueOf(Files.size(p));
        } catch (IOException e) {
            return "?";
        }
    }

    private static PrintStream stream(ByteArrayOutputStream buf) {
        try {
            return new PrintStream(buf, true, "UTF-8");
        } catch (Exception e) {
            return new PrintStream(buf, true);
        }
    }

    private static void addIfExists(ZipOutputStream zip, Path file, String entryName) throws IOException {
        if (!Files.isRegularFile(file)) return;
        byte[] bytes;
        long size = Files.size(file);
        if (size <= MAX_LOG_BYTES) {
            bytes = Files.readAllBytes(file);
        } else {
            bytes = readTail(file, MAX_LOG_BYTES);
            bytes = ("[... truncated to last " + MAX_LOG_BYTES + " bytes ...]\n")
                    .concat(new String(bytes, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8);
        }
        put(zip, entryName, bytes);
    }

    private static byte[] readTail(Path file, int maxBytes) {
        try (RandomAccessFile raf = new RandomAccessFile(file.toFile(), "r")) {
            long len = raf.length();
            long start = Math.max(0, len - maxBytes);
            raf.seek(start);
            byte[] buf = new byte[(int) (len - start)];
            raf.readFully(buf);
            if (start > 0) {
                int nl = 0;
                while (nl < buf.length && buf[nl] != '\n') nl++;
                if (nl + 1 < buf.length) {
                    byte[] trimmed = new byte[buf.length - nl - 1];
                    System.arraycopy(buf, nl + 1, trimmed, 0, trimmed.length);
                    return trimmed;
                }
            }
            return buf;
        } catch (IOException e) {
            return new byte[0];
        }
    }

    private static void put(ZipOutputStream zip, String name, String text) throws IOException {
        put(zip, name, text.getBytes(StandardCharsets.UTF_8));
    }

    private static void put(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        zip.putNextEntry(entry);
        zip.write(bytes);
        zip.closeEntry();
    }
}
