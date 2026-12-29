package sheep.loader.mod;

import sheep.loader.json.Json;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Optional per-mod {@code android-permissions.json} declaration. Only Android
 * mods that opt into embedded DEX execution may request Android permissions;
 * the loader requests runtime permissions and checks manifest-declared ones.
 */
public final class AndroidPermissions {
    public static final String FILE_NAME = "android-permissions.json";
    private static final Pattern PERMISSION = Pattern.compile("android\\.permission\\.[A-Z0-9_]+");

    private AndroidPermissions() {
    }

    /**
     * Loads the mod's permission list. Returns null when the file is absent;
     * throws IllegalArgumentException when the file is malformed.
     */
    public static List<String> load(ModManifest m) throws IOException {
        String text = readText(m);
        if (text == null) {
            return null;
        }
        Map<String, Object> root;
        try {
            root = Json.parseObject(text);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("invalid " + FILE_NAME + ": " + e.getMessage());
        }
        Object raw = root.get("permissions");
        if (raw == null) {
            throw new IllegalArgumentException(FILE_NAME + " requires a 'permissions' array");
        }
        List<Object> arr = Json.asArray(raw);
        if (arr == null) {
            throw new IllegalArgumentException(FILE_NAME + " field 'permissions' must be an array of strings");
        }
        Set<String> out = new LinkedHashSet<String>();
        for (Object item : arr) {
            if (!(item instanceof String)) {
                throw new IllegalArgumentException(FILE_NAME + " field 'permissions' must contain strings");
            }
            String permission = ((String) item).trim();
            if (!PERMISSION.matcher(permission).matches()) {
                throw new IllegalArgumentException("invalid Android permission '" + item
                        + "' (expected android.permission.NAME)");
            }
            out.add(permission);
        }
        return new ArrayList<String>(out);
    }

    /** Validates permission declaration rules for an Android mod; returns null when valid. */
    public static String validate(ModManifest m) {
        try {
            List<String> permissions = load(m);
            if (permissions == null) {
                return null;
            }
            if (m.embeddedDex == null) {
                return FILE_NAME + " requires embeddedCode.dex in mod.json";
            }
            return null;
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        } catch (IOException e) {
            return "unable to read " + FILE_NAME + ": " + e.getMessage();
        }
    }

    private static String readText(ModManifest m) throws IOException {
        if (m.source == null) {
            return null;
        }
        if (m.archive) {
            if (!Files.isRegularFile(m.source)) {
                return null;
            }
            try (ZipFile zip = new ZipFile(m.source.toFile())) {
                ZipEntry entry = zip.getEntry(FILE_NAME);
                if (entry == null || entry.isDirectory()) {
                    return null;
                }
                try (InputStream in = zip.getInputStream(entry)) {
                    return new String(readAll(in), StandardCharsets.UTF_8);
                }
            }
        }
        Path root = m.source.toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            return null;
        }
        Path file = root.resolve(FILE_NAME).normalize();
        if (!file.startsWith(root) || !Files.isRegularFile(file)) {
            return null;
        }
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
