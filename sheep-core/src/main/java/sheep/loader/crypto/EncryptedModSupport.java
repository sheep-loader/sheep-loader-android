package sheep.loader.crypto;

import sheep.loader.json.Json;
import sheep.loader.mod.ModManifest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Shared helpers for locating the decryptor mod and reading/validating archive entries. */
public final class EncryptedModSupport {
    public static final String DECRYPTOR_MOD_ID = "sheep.crypto";
    public static final String PROVIDER_CLASS = "sheep.crypto.runtime.CryptoProvider";

    private EncryptedModSupport() {
    }

    /** Finds the installed decryptor mod's package (jar or directory) under sheep-mod/. */
    public static Path findDecryptorSource(Path sheepHome) {
        if (sheepHome == null || !Files.isDirectory(sheepHome)) {
            return null;
        }
        List<Path> children = new ArrayList<Path>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(sheepHome)) {
            for (Path child : stream) {
                String name = child.getFileName().toString();
                if (name.startsWith(".")) {
                    continue;
                }
                if (Files.isDirectory(child) || (Files.isRegularFile(child) && ModResolverNames.isJar(name))) {
                    children.add(child);
                }
            }
        } catch (IOException e) {
            return null;
        }
        Collections.sort(children);
        for (Path child : children) {
            try {
                String text;
                boolean archive = Files.isRegularFile(child);
                if (archive) {
                    text = ModManifest.readModJsonFromJar(child);
                } else {
                    Path mf = child.resolve("mod.json");
                    text = Files.isRegularFile(mf)
                            ? new String(Files.readAllBytes(mf), StandardCharsets.UTF_8) : null;
                }
                if (text == null) {
                    continue;
                }
                Map<String, Object> root = Json.parseObject(text);
                if (DECRYPTOR_MOD_ID.equals(Json.asString(root.get("id"), null))) {
                    return child;
                }
            } catch (Throwable ignored) {
                // Ignore broken/unrelated packages; normal discovery reports them.
            }
        }
        return null;
    }

    /** Reads one relative file from a mod jar or directory; returns null when absent. */
    public static byte[] readEntry(Path source, boolean archive, String relativePath) throws IOException {
        if (source == null || relativePath == null) {
            return null;
        }
        String normalized = normalizePath(relativePath);
        if (normalized == null) {
            throw new IllegalArgumentException("invalid archive path: " + relativePath);
        }
        if (archive) {
            if (!Files.isRegularFile(source)) {
                return null;
            }
            try (ZipFile zip = new ZipFile(source.toFile())) {
                ZipEntry entry = zip.getEntry(normalized);
                if (entry == null || entry.isDirectory()) {
                    return null;
                }
                try (InputStream in = zip.getInputStream(entry)) {
                    return readAll(in);
                }
            }
        }
        Path root = source.toAbsolutePath().normalize();
        Path file = root.resolve(normalized).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            return null;
        }
        return Files.readAllBytes(file);
    }

    /** Validates and copies decrypted entries (logical relative paths only). */
    public static Map<String, byte[]> normalizeEntries(Map<String, byte[]> raw) {
        if (raw == null) {
            throw new IllegalArgumentException("decryptor returned no entries");
        }
        Map<String, byte[]> out = new LinkedHashMap<String, byte[]>();
        for (Map.Entry<String, byte[]> e : raw.entrySet()) {
            String path = normalizePath(e.getKey());
            if (path == null || path.endsWith("/")) {
                throw new IllegalArgumentException("decryptor returned invalid entry path: " + e.getKey());
            }
            if (e.getValue() == null) {
                throw new IllegalArgumentException("decryptor returned null bytes for " + path);
            }
            if (out.put(path, e.getValue()) != null) {
                throw new IllegalArgumentException("decryptor returned duplicate entry: " + path);
            }
        }
        if (out.isEmpty()) {
            throw new IllegalArgumentException("decryptor returned an empty archive");
        }
        return out;
    }

    /** Returns normalized relative path or null when unsafe/empty/absolute. */
    public static String normalizePath(String raw) {
        if (raw == null) {
            return null;
        }
        String p = raw.replace('\\', '/');
        while (p.startsWith("/")) {
            p = p.substring(1);
        }
        if (p.isEmpty() || p.indexOf('\0') >= 0 || p.indexOf(':') >= 0) {
            return null;
        }
        boolean trailing = p.endsWith("/");
        if (trailing) {
            p = p.substring(0, p.length() - 1);
        }
        if (p.isEmpty()) {
            return null;
        }
        StringBuilder sb = new StringBuilder();
        for (String part : p.split("/")) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                return null;
            }
            if (sb.length() > 0) {
                sb.append('/');
            }
            sb.append(part);
        }
        return trailing ? sb.toString() + "/" : sb.toString();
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

    /** Small indirection so core crypto helpers do not duplicate ModResolver's file-name rule. */
    private static final class ModResolverNames {
        static boolean isJar(String name) {
            String lower = name.toLowerCase(java.util.Locale.ROOT);
            return lower.endsWith(".jar") && lower.lastIndexOf(".jar") == lower.length() - 4;
        }
    }
}
