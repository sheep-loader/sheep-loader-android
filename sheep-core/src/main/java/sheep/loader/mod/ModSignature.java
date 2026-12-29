package sheep.loader.mod;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Optional detached RSA/SHA-256 signature verification for Mod packages.
 * Format is compatible with {@code sheep-installer sign-mod}: a sidecar
 * {@code <mod-path>.sheep.sig} file containing manifest hash, signature and
 * public key. Unsigned Mods are reported as unsigned and remain loadable.
 */
public final class ModSignature {
    private ModSignature() {
    }

    public static final class Result {
        public final boolean signed;
        public final boolean valid;
        public final String reason;
        public final String fingerprint;
        public final String publicKey;

        private Result(boolean signed, boolean valid, String reason, String fingerprint, String publicKey) {
            this.signed = signed;
            this.valid = valid;
            this.reason = reason;
            this.fingerprint = fingerprint;
            this.publicKey = publicKey;
        }

        public static Result unsigned() {
            return new Result(false, false, "unsigned", null, null);
        }

        public static Result invalid(String reason) {
            return new Result(true, false, reason, null, null);
        }

        public static Result verified(String fingerprint, String publicKey) {
            return new Result(true, true, null, fingerprint, publicKey);
        }
    }

    public static Result verify(ModManifest manifest) {
        if (manifest == null || manifest.source == null) {
            return Result.unsigned();
        }
        Path sigPath = Paths.get(manifest.source.toString() + ".sheep.sig");
        if (!Files.isRegularFile(sigPath)) {
            return Result.unsigned();
        }
        try {
            Map<String, String> kv = new LinkedHashMap<String, String>();
            for (String line : Files.readAllLines(sigPath, StandardCharsets.UTF_8)) {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    kv.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
                }
            }
            String algorithm = kv.get("algorithm");
            if (!"SHA256withRSA".equals(algorithm)) {
                return Result.invalid("unsupported signature algorithm: " + algorithm);
            }
            String expectedSha = kv.get("sha256");
            String sigB64 = kv.get("signature");
            String pubB64 = kv.get("publicKey");
            if (expectedSha == null || sigB64 == null || pubB64 == null) {
                return Result.invalid("incomplete .sheep.sig file");
            }
            byte[] manifestBytes = manifestBytes(manifest.source);
            String actualSha = sha256Bytes(manifestBytes);
            if (!actualSha.equalsIgnoreCase(expectedSha)) {
                return Result.invalid("manifest hash mismatch (mod files changed)");
            }
            byte[] der = Base64.getDecoder().decode(pubB64.replaceAll("\\s+", ""));
            PublicKey publicKey = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
            Signature sig = Signature.getInstance("SHA256withRSA");
            sig.initVerify(publicKey);
            sig.update(manifestBytes);
            if (!sig.verify(Base64.getDecoder().decode(sigB64))) {
                return Result.invalid("signature verification failed");
            }
            return Result.verified(sha256Bytes(publicKey.getEncoded()), pubB64);
        } catch (Throwable t) {
            String message = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
            return Result.invalid(message);
        }
    }

    /** Same deterministic manifest bytes used by sheep-installer sign-mod/verify-mod. */
    public static byte[] manifestBytes(Path mod) throws Exception {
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
                    if (!attrs.isRegularFile()) {
                        return FileVisitResult.CONTINUE;
                    }
                    String rel = root.relativize(file).toString().replace('\\', '/');
                    if (rel.endsWith(".sheep.sig")) {
                        return FileVisitResult.CONTINUE;
                    }
                    lines.add(sha256Hex(Files.readAllBytes(file)) + "  " + rel);
                    return FileVisitResult.CONTINUE;
                }
            });
        } else {
            lines.add(sha256Hex(Files.readAllBytes(mod)) + "  <archive>");
            try (ZipFile zip = new ZipFile(mod.toFile())) {
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry e = entries.nextElement();
                    if (e.isDirectory() || e.getName().endsWith(".sheep.sig")) {
                        continue;
                    }
                    try (InputStream in = zip.getInputStream(e)) {
                        lines.add(sha256Hex(readAll(in)) + "  " + e.getName());
                    }
                }
            }
        }
        Collections.sort(lines);
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            sb.append(line).append('\n');
        }
        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static String sha256Hex(byte[] data) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String sha256Bytes(byte[] data) {
        return sha256Hex(data);
    }

    private static String hex(byte[] bytes) {
        char[] digits = "0123456789abcdef".toCharArray();
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = digits[v >>> 4];
            out[i * 2 + 1] = digits[v & 0x0F];
        }
        return new String(out);
    }
}
