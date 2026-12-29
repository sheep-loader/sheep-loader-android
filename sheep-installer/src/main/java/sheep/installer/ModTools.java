package sheep.installer;

import sheep.loader.json.Json;
import sheep.loader.mod.ModManifest;
import sheep.loader.util.Hashes;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Mod scaffolding, registry install, signing and Steam Workshop import helpers. */
final class ModTools {
    private static final long MAX_DOWNLOAD = 256L * 1024 * 1024;

    private ModTools() {
    }

    // ------------------------------------------------------------------
    // new-mod scaffold
    // ------------------------------------------------------------------

    static int newMod(Path dir, String idOpt, String typeOpt, PrintStream out) throws IOException {
        String type = typeOpt == null || typeOpt.trim().isEmpty() ? "data" : typeOpt.trim().toLowerCase(Locale.ROOT);
        if (!Arrays.asList("data", "script", "code", "mixin").contains(type)) {
            out.println("new-mod: unknown type '" + type + "' (expected data, script, code or mixin)");
            return 2;
        }
        Path target = dir.toAbsolutePath().normalize();
        if (Files.exists(target)) {
            try (DirectoryStream<Path> s = Files.newDirectoryStream(target)) {
                if (s.iterator().hasNext()) {
                    out.println("new-mod: target directory is not empty: " + target);
                    return 2;
                }
            }
        }
        String id = idOpt;
        if (id == null || id.trim().isEmpty()) {
            id = target.getFileName().toString().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_.-]", "_");
            if (!Character.isLetterOrDigit(id.charAt(0))) id = "mod." + id;
        }
        if (!id.matches("[a-z0-9][a-z0-9_.-]{1,63}") || id.contains("..")) {
            out.println("new-mod: invalid mod id '" + id + "' (lowercase letters/digits/._-, 2-64 chars)");
            return 2;
        }
        Files.createDirectories(target);
        Map<String, Object> manifest = new LinkedHashMap<String, Object>();
        manifest.put("schemaVersion", Long.valueOf(3));
        manifest.put("id", id);
        manifest.put("name", id);
        manifest.put("version", "1.0.0");
        manifest.put("environment", "mixin".equals(type) ? "pc" : "*");
        Map<String, Object> deps = new LinkedHashMap<String, Object>();
        deps.put("sheeploader", ">=0.9.0, <2.0.0");
        if (!"mixin".equals(type)) {
            deps.put("sheep.api", ">=0.9.0, <2.0.0");
        }
        manifest.put("depends", deps);
        Map<String, Object> sheepCustom = new LinkedHashMap<String, Object>();
        String javaPackage = "sheepmod." + id.replace('.', '_').replace('-', '_');
        String simple = "Main" + type.substring(0, 1).toUpperCase(Locale.ROOT) + type.substring(1);
        if ("script".equals(type)) {
            sheepCustom.put("scripts", Arrays.asList("scripts/main.js"));
            manifest.put("custom", singletonMap("sheep", sheepCustom));
            Files.write(target.resolve("mod.json"), Json.stringify(manifest, true).getBytes(StandardCharsets.UTF_8));
            Files.createDirectories(target.resolve("scripts"));
            Files.write(target.resolve("scripts").resolve("main.js"),
                    ("// Sheep script mod\nSheep.log('loaded ' + Sheep.modId());\n"
                            + "Sheep.on('gameReady', function () { Sheep.ui().toast('Script mod loaded'); });\n")
                            .getBytes(StandardCharsets.UTF_8));
        } else if ("data".equals(type)) {
            Files.write(target.resolve("mod.json"), Json.stringify(manifest, true).getBytes(StandardCharsets.UTF_8));
            Files.createDirectories(target.resolve("lang"));
            Files.write(target.resolve("lang").resolve("default.properties"),
                    "# Optional language overlay keys (see docs/LANGUAGE_FORMAT.md)\n".getBytes(StandardCharsets.UTF_8));
            Files.createDirectories(target.resolve("patches"));
            Files.write(target.resolve("patches").resolve("README.txt"),
                    "Add JSON patches named patches/<game-relative-path>.patch.json (see docs/PATCH_FORMAT.md).\n"
                            .getBytes(StandardCharsets.UTF_8));
        } else if ("code".equals(type)) {
            manifest.put("entrypoints", singletonMap("main", Arrays.asList(javaPackage + "." + simple)));
            Files.write(target.resolve("mod.json"), Json.stringify(manifest, true).getBytes(StandardCharsets.UTF_8));
            writeJavaMod(target, javaPackage, simple, false, null);
            writePom(target, id, "sheep-api", false);
        } else { // mixin
            String mixinConfig = id.replace('.', '_') + ".mixins.json";
            Map<String, Object> mixinEntry = new LinkedHashMap<String, Object>();
            mixinEntry.put("config", mixinConfig);
            mixinEntry.put("environment", "pc");
            manifest.put("mixins", Arrays.asList(mixinEntry));
            Files.write(target.resolve("mod.json"), Json.stringify(manifest, true).getBytes(StandardCharsets.UTF_8));
            String mixinClass = simple + "Mixin";
            Map<String, Object> cfg = new LinkedHashMap<String, Object>();
            cfg.put("required", Boolean.TRUE);
            cfg.put("minVersion", "0.8");
            cfg.put("package", javaPackage);
            cfg.put("compatibilityLevel", "JAVA_8");
            cfg.put("mixins", Arrays.asList(mixinClass));
            Map<String, Object> inj = new LinkedHashMap<String, Object>();
            inj.put("defaultRequire", Long.valueOf(1));
            cfg.put("injectors", inj);
            Files.write(target.resolve(mixinConfig), Json.stringify(cfg, true).getBytes(StandardCharsets.UTF_8));
            writeJavaMod(target, javaPackage, mixinClass, true, mixinClass);
            writePom(target, id, "sponge-mixin", true);
        }
        out.println("Created " + type + " mod " + id + " in " + target);
        out.println("  See docs/API.md, docs/SCRIPTING.md, docs/RULES.md and docs/MOD_FORMAT.md.");
        return 0;
    }

    private static Map<String, Object> singletonMap(String k, Object v) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put(k, v);
        return m;
    }

    private static void writeJavaMod(Path target, String pkg, String simple, boolean mixin, String mixinClass) throws IOException {
        Path src = target.resolve("src/main/java").resolve(pkg.replace('.', '/'));
        Files.createDirectories(src);
        String body;
        if (mixin) {
            body = "package " + pkg + ";\n\n"
                    + "import org.spongepowered.asm.mixin.Mixin;\n"
                    + "import org.spongepowered.asm.mixin.injection.At;\n"
                    + "import org.spongepowered.asm.mixin.injection.Inject;\n"
                    + "import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;\n\n"
                    + "@Mixin(targets = \"aoc.kingdoms.lukasz.jakowski.AA_Game\")\n"
                    + "public abstract class " + mixinClass + " {\n"
                    + "    @Inject(method = \"create()V\", at = @At(\"RETURN\"))\n"
                    + "    private void sheep$afterCreate(CallbackInfo ci) {\n"
                    + "    }\n"
                    + "}\n";
        } else {
            body = "package " + pkg + ";\n\n"
                    + "import sheep.api.SheepApi;\n"
                    + "import sheep.loader.api.LoaderContext;\n"
                    + "import sheep.loader.api.ModInitializer;\n\n"
                    + "public final class " + simple + " implements ModInitializer {\n"
                    + "    @Override\n"
                    + "    public void onLoad(LoaderContext context) {\n"
                    + "        context.logger().info(\"loading \" + context.mod().id() + \" with sheep-api \" + SheepApi.API_VERSION);\n"
                    + "    }\n"
                    + "}\n";
        }
        Files.write(src.resolve(simple + ".java"), body.getBytes(StandardCharsets.UTF_8));
    }

    private static void writePom(Path target, String id, String dep, boolean mixin) throws IOException {
        String xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">\n"
                + "  <modelVersion>4.0.0</modelVersion>\n"
                + "  <groupId>sheepmod</groupId>\n"
                + "  <artifactId>" + id + "</artifactId>\n"
                + "  <version>1.0.0</version>\n"
                + "  <properties><maven.compiler.source>1.8</maven.compiler.source><maven.compiler.target>1.8</maven.compiler.target></properties>\n"
                + "  <dependencies>\n"
                + "    <dependency><groupId>sheep.mod</groupId><artifactId>sheep-loader</artifactId><version>" + InstallerMain.LOADER_VERSION + "</version><scope>provided</scope></dependency>\n"
                + (mixin
                    ? "    <dependency><groupId>net.fabricmc</groupId><artifactId>sponge-mixin</artifactId><version>0.15.5+mixin.0.8.7</version><scope>provided</scope></dependency>\n"
                    : "    <dependency><groupId>sheep.mod</groupId><artifactId>sheep-api</artifactId><version>" + InstallerMain.LOADER_VERSION + "</version><scope>provided</scope></dependency>\n")
                + "  </dependencies>\n</project>\n";
        Files.write(target.resolve("pom.xml"), xml.getBytes(StandardCharsets.UTF_8));
    }

    // ------------------------------------------------------------------
    // install-mod / registry
    // ------------------------------------------------------------------

    static int installMod(Path gameDir, String source, String shaOpt, String nameOpt, boolean force, PrintStream out) {
        Path sheepHome = gameDir.resolve("sheep-mod");
        Path downloaded = null;
        try {
            Files.createDirectories(sheepHome);
            Path sourcePath;
            String sourceName;
            if (source.startsWith("http://") || source.startsWith("https://")) {
                String urlName = source;
                int q = urlName.indexOf('?');
                if (q >= 0) urlName = urlName.substring(0, q);
                int slash = urlName.lastIndexOf('/');
                String base = slash >= 0 ? urlName.substring(slash + 1) : "download.jar";
                if (base.isEmpty()) base = "download.jar";
                downloaded = Files.createTempFile("sheep-mod-download-", ".tmp");
                download(source, downloaded, out);
                sourceName = nameOpt != null && !nameOpt.isEmpty() ? nameOpt : base;
                sourcePath = downloaded;
            } else {
                if (source.startsWith("file:")) {
                    sourcePath = Paths.get(java.net.URI.create(source)).toAbsolutePath().normalize();
                } else {
                    sourcePath = Paths.get(source).toAbsolutePath().normalize();
                }
                sourceName = nameOpt != null && !nameOpt.isEmpty() ? nameOpt : sourcePath.getFileName().toString();
                if (!Files.exists(sourcePath)) {
                    out.println("install-mod: source not found: " + sourcePath);
                    return 1;
                }
            }
            if (shaOpt != null && !shaOpt.trim().isEmpty()) {
                String actual = sha256(sourcePath);
                if (!actual.equalsIgnoreCase(shaOpt.trim())) {
                    out.println("install-mod: sha256 mismatch: expected " + shaOpt.trim() + ", got " + actual);
                    return 1;
                }
            }
            sourceName = Paths.get(sourceName).getFileName().toString();
            if (sourceName.contains("/") || sourceName.contains("\\") || sourceName.contains("..")) {
                out.println("install-mod: invalid target name: " + sourceName);
                return 2;
            }
            if (Files.isDirectory(sourcePath)) {
                Path mf = sourcePath.resolve("mod.json");
                if (!Files.isRegularFile(mf)) {
                    out.println("install-mod: mod folder has no mod.json");
                    return 1;
                }
                ModManifest manifest = ModManifest.parse(sourcePath, false,
                        new String(Files.readAllBytes(mf), StandardCharsets.UTF_8));
                Path target = sheepHome.resolve(sourceName);
                if (Files.exists(target)) {
                    if (!force) {
                        out.println("install-mod: " + target + " already exists (use --force to replace)");
                        return 1;
                    }
                    deleteRecursively(target);
                }
                copyDirectory(sourcePath, target);
                out.println("Installed " + manifest.id + " " + manifest.version + " -> " + target
                        + " (manifest sha256 " + sha256Bytes(manifestBytes(target)) + ")");
                return 0;
            }
            if (!sourceName.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                out.println("install-mod: mod must be a folder or .jar file");
                return 1;
            }
            String json = ModManifest.readModJsonFromJar(sourcePath);
            if (json == null) {
                out.println("install-mod: jar has no mod.json at its root");
                return 1;
            }
            ModManifest manifest = ModManifest.parse(sourcePath, true, json);
            Path target = sheepHome.resolve(sourceName);
            if (Files.exists(target)) {
                if (!force) {
                    out.println("install-mod: " + target + " already exists (use --force to replace)");
                    return 1;
                }
                Files.delete(target);
            }
            Files.copy(sourcePath, target, StandardCopyOption.REPLACE_EXISTING);
            out.println("Installed " + manifest.id + " " + manifest.version + " -> " + target
                    + " (sha256 " + sha256(sourcePath) + ")");
            return 0;
        } catch (Throwable t) {
            out.println("install-mod failed: " + t.getMessage());
            return 1;
        } finally {
            if (downloaded != null) {
                try { Files.deleteIfExists(downloaded); } catch (Exception ignored) {}
            }
        }
    }

    static int registryInstall(Path gameDir, String modId, String indexSource, boolean force, PrintStream out) {
        try {
            String indexText;
            if (indexSource == null || indexSource.trim().isEmpty()) {
                Path local = gameDir.resolve("sheep-mod").resolve("registry-index.json");
                if (!Files.isRegularFile(local)) {
                    out.println("registry-install: no --index given and " + local + " does not exist");
                    return 2;
                }
                indexText = new String(Files.readAllBytes(local), StandardCharsets.UTF_8);
            } else if (indexSource.startsWith("http://") || indexSource.startsWith("https://")) {
                Path tmp = Files.createTempFile("sheep-index-", ".json");
                try {
                    download(indexSource, tmp, out);
                    indexText = new String(Files.readAllBytes(tmp), StandardCharsets.UTF_8);
                } finally {
                    Files.deleteIfExists(tmp);
                }
            } else {
                indexText = new String(Files.readAllBytes(Paths.get(indexSource)), StandardCharsets.UTF_8);
            }
            Map<String, Object> root = Json.parseObject(indexText);
            List<Object> entries = Json.asArray(root.get("mods"));
            if (entries == null) {
                Object modsObj = root.get("mods");
                if (modsObj instanceof Map) {
                    Map<String, Object> map = (Map<String, Object>) modsObj;
                    Object entry = map.get(modId);
                    if (entry instanceof Map) {
                        entries = Collections.<Object>singletonList(entry);
                    }
                }
            }
            if (entries == null) {
                out.println("registry-install: index has no 'mods' array/map");
                return 1;
            }
            Map<String, Object> found = null;
            for (Object item : entries) {
                Map<String, Object> m = Json.asObject(item);
                if (m == null) continue;
                String id = Json.asString(m.get("id"), "");
                if (modId.equals(id)) {
                    found = m;
                    break;
                }
            }
            if (found == null) {
                out.println("registry-install: mod id not found in index: " + modId);
                return 1;
            }
            String url = Json.asString(found.get("url"), null);
            if (url == null) {
                out.println("registry-install: entry has no url");
                return 1;
            }
            String sha = Json.asString(found.get("sha256"), null);
            String file = Json.asString(found.get("file"), null);
            if (file == null) file = Json.asString(found.get("name"), null);
            return installMod(gameDir, url, sha, file, force, out);
        } catch (Throwable t) {
            out.println("registry-install failed: " + t.getMessage());
            return 1;
        }
    }

    static int importWorkshop(Path gameDir, boolean force, PrintStream out) {
        List<WorkshopBridge.Item> items = WorkshopBridge.items(gameDir);
        if (items.isEmpty()) {
            out.println("No Steam Workshop items found (looked under standard Steam paths; set SHEEP_WORKSHOP_DIR to override).");
            return 0;
        }
        int imported = 0;
        int nativeCount = 0;
        for (WorkshopBridge.Item item : items) {
            if (item.sheepMod) {
                out.println("Importing sheep-format Workshop item " + item.id + "...");
                int code = installMod(gameDir, item.path.toString(), null, item.id, force, out);
                if (code == 0) imported++;
            } else if (item.officialMod) {
                out.println("Workshop item " + item.id + " uses official mod.txt format; it is managed natively by the game/Steam.");
                nativeCount++;
            } else {
                out.println("Workshop item " + item.id + " has no recognized mod.json/mod.txt; skipped.");
            }
        }
        out.println("Workshop import complete: imported=" + imported + ", native official=" + nativeCount + ", total=" + items.size());
        return 0;
    }

    private static void download(String url, Path outFile, PrintStream out) throws IOException {
        out.println("Downloading " + url + " ...");
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        conn.setInstanceFollowRedirects(true);
        int code = conn.getResponseCode();
        if (code / 100 != 2) {
            throw new IOException("HTTP " + code + " for " + url);
        }
        long total = 0;
        try (InputStream in = conn.getInputStream(); java.io.OutputStream outStream = Files.newOutputStream(outFile)) {
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) != -1) {
                total += n;
                if (total > MAX_DOWNLOAD) throw new IOException("download exceeds size limit");
                outStream.write(buf, 0, n);
            }
        } finally {
            conn.disconnect();
        }
        out.println("Downloaded " + total + " bytes");
    }

    // ------------------------------------------------------------------
    // Signing / verification
    // ------------------------------------------------------------------

    static int keygen(Path dir, PrintStream out) {
        Path target = (dir == null ? Paths.get(System.getProperty("user.home", "."), ".sheep", "keys") : dir)
                .toAbsolutePath().normalize();
        try {
            Files.createDirectories(target);
            Path priv = target.resolve("sheep-private.key");
            Path pub = target.resolve("sheep-public.key");
            if (Files.exists(priv) || Files.exists(pub)) {
                out.println("keygen: keys already exist in " + target + " (refusing to overwrite)");
                return 1;
            }
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            KeyPair pair = gen.generateKeyPair();
            Files.write(priv, Base64.getEncoder().encode(pair.getPrivate().getEncoded()));
            Files.write(pub, Base64.getEncoder().encode(pair.getPublic().getEncoded()));
            out.println("Generated RSA-2048 signing key pair:");
            out.println("  private: " + priv + " (keep secret)");
            out.println("  public : " + pub);
            out.println("  key id : " + sha256(pub));
            return 0;
        } catch (Throwable t) {
            out.println("keygen failed: " + t.getMessage());
            return 1;
        }
    }

    static int signMod(Path mod, String keyOpt, PrintStream out) {
        if (keyOpt == null || keyOpt.trim().isEmpty()) {
            out.println("sign-mod: --key <private.key> is required (create one with keygen)");
            return 2;
        }
        try {
            Path modPath = mod.toAbsolutePath().normalize();
            if (!Files.exists(modPath)) {
                out.println("sign-mod: mod not found: " + modPath);
                return 1;
            }
            PrivateKey privateKey = readPrivateKey(Paths.get(keyOpt));
            byte[] manifest = manifestBytes(modPath);
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initSign(privateKey);
            sig.update(manifest);
            byte[] signature = sig.sign();
            PublicKey derivedPublic = publicFromPrivate(privateKey);
            String pubB64 = Base64.getEncoder().encodeToString(derivedPublic.getEncoded());
            String sigPath = modPath.toString() + ".sheep.sig";
            StringBuilder sb = new StringBuilder();
            sb.append("sheep-mod-signature v1\n");
            sb.append("algorithm=SHA256withRSA\n");
            sb.append("sha256=").append(sha256Bytes(manifest)).append('\n');
            sb.append("signature=").append(Base64.getEncoder().encodeToString(signature)).append('\n');
            sb.append("publicKey=").append(pubB64).append('\n');
            Files.write(Paths.get(sigPath), sb.toString().getBytes(StandardCharsets.UTF_8));
            out.println("Signed " + modPath + "\n  sha256=" + sha256Bytes(manifest) + "\n  signature file=" + sigPath);
            return 0;
        } catch (Throwable t) {
            out.println("sign-mod failed: " + t.getMessage());
            return 1;
        }
    }

    static int verifyMod(Path mod, String keyOpt, PrintStream out) {
        try {
            Path modPath = mod.toAbsolutePath().normalize();
            Path sigPath = Paths.get(modPath.toString() + ".sheep.sig");
            if (!Files.isRegularFile(sigPath)) {
                out.println("verify-mod: signature file not found: " + sigPath);
                return 1;
            }
            Map<String, String> kv = new LinkedHashMap<String, String>();
            for (String line : Files.readAllLines(sigPath, StandardCharsets.UTF_8)) {
                int eq = line.indexOf('=');
                if (eq > 0) kv.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
            byte[] manifest = manifestBytes(modPath);
            String actualSha = sha256Bytes(manifest);
            if (!actualSha.equalsIgnoreCase(kv.get("sha256"))) {
                out.println("verify-mod: manifest hash mismatch (mod files changed); expected " + kv.get("sha256") + ", got " + actualSha);
                return 1;
            }
            String pubB64 = keyOpt != null && !keyOpt.trim().isEmpty()
                    ? new String(Files.readAllBytes(Paths.get(keyOpt)), StandardCharsets.UTF_8).replaceAll("\\s+", "")
                    : kv.get("publicKey");
            if (pubB64 == null || pubB64.isEmpty()) {
                out.println("verify-mod: no public key available (pass --public-key)");
                return 1;
            }
            PublicKey pub = readPublicKey(pubB64);
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initVerify(pub);
            sig.update(manifest);
            boolean ok = sig.verify(Base64.getDecoder().decode(kv.get("signature")));
            if (!ok) {
                out.println("verify-mod: SIGNATURE INVALID for " + modPath);
                return 1;
            }
            out.println("Signature OK: " + modPath);
            out.println("  sha256=" + actualSha);
            out.println("  key fingerprint=" + sha256Bytes(pub.getEncoded()));
            return 0;
        } catch (Throwable t) {
            out.println("verify-mod failed: " + t.getMessage());
            return 1;
        }
    }

    private static byte[] manifestBytes(Path mod) throws Exception {
        List<String> lines = new ArrayList<String>();
        if (Files.isDirectory(mod)) {
            final Path root = mod.toAbsolutePath().normalize();
            Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (!dir.equals(root)) {
                        Path rel = root.relativize(dir);
                        if (rel.getNameCount() == 1 && ".sheep".equals(rel.getFileName().toString())) {
                            return FileVisitResult.SKIP_SUBTREE;
                        }
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    if (!attrs.isRegularFile()) return FileVisitResult.CONTINUE;
                    String rel = root.relativize(file).toString().replace('\\', '/');
                    if (rel.endsWith(".sheep.sig")) return FileVisitResult.CONTINUE;
                    lines.add(sha256(file) + "  " + rel);
                    return FileVisitResult.CONTINUE;
                }
            });
        } else {
            lines.add(sha256(mod) + "  <archive>");
            try (ZipFile zip = new ZipFile(mod.toFile())) {
                java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry e = entries.nextElement();
                    if (e.isDirectory() || e.getName().endsWith(".sheep.sig")) continue;
                    try (InputStream in = zip.getInputStream(e)) {
                        byte[] bytes = readAll(in);
                        lines.add(sha256Bytes(bytes) + "  " + e.getName());
                    }
                }
            }
        }
        Collections.sort(lines);
        StringBuilder sb = new StringBuilder();
        for (String line : lines) sb.append(line).append('\n');
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static PrivateKey readPrivateKey(Path keyFile) throws Exception {
        byte[] der = Base64.getDecoder().decode(new String(Files.readAllBytes(keyFile), StandardCharsets.UTF_8).replaceAll("\\s+", ""));
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    private static PublicKey readPublicKey(String b64) throws Exception {
        byte[] der = Base64.getDecoder().decode(b64.replaceAll("\\s+", ""));
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
    }

    private static PublicKey publicFromPrivate(PrivateKey privateKey) throws Exception {
        if (!(privateKey instanceof RSAPrivateCrtKey)) {
            throw new IllegalArgumentException("key is not an RSA CRT private key generated by keygen");
        }
        RSAPrivateCrtKey rsa = (RSAPrivateCrtKey) privateKey;
        return KeyFactory.getInstance("RSA").generatePublic(new RSAPublicKeySpec(rsa.getModulus(), rsa.getPublicExponent()));
    }

    // ------------------------------------------------------------------
    // helpers
    // ------------------------------------------------------------------

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static void copyDirectory(final Path src, final Path dst) throws IOException {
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

    private static void deleteRecursively(Path path) throws IOException {
        if (path == null || !Files.exists(path)) return;
        Files.walkFileTree(path, new SimpleFileVisitor<Path>() {
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static String sha256(Path file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
            }
            return hex(md.digest());
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException(e.getMessage(), e);
        }
    }

    private static String sha256Bytes(byte[] bytes) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return hex(md.digest(bytes));
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }
}
