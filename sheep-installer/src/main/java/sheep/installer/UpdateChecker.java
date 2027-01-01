package sheep.installer;

import sheep.loader.adapter.Adapter;
import sheep.loader.json.Json;
import sheep.loader.util.SemVer;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Update checker with a configurable update source and a 3-day cache.
 *
 * <p>Source priority: {@code -Dsheep.updateUrl=...}, env {@code SHEEP_UPDATE_URL},
 * or {@code sheep-mod/.sheep/update-source.txt}. The source may answer with
 * JSON {@code {"version":"1.0.0","versionCode":1000,"url":"...","notes":"..."}}
 * (also accepts {@code latestVersion}/{@code downloadUrl}). When a numeric
 * {@code versionCode} is present it is compared directly against
 * {@link Adapter#VERSION_CODE}; otherwise the version string is compared
 * numerically (SemVer), so e.g. {@code 0.9.114514 < 0.10.1}.</p>
 */
final class UpdateChecker {
    private static final long CACHE_TTL_MS = 3L * 24L * 60L * 60L * 1000L;

    static final class Result {
        boolean configured;
        boolean available;
        String current = Adapter.LOADER_VERSION;
        long currentCode = Adapter.VERSION_CODE;
        String latest = "";
        long latestCode = 0L;
        String url = "";
        String notes = "";
        String message = "";
    }

    private UpdateChecker() {
    }

    static String sourceUrl(Path gameDir) {
        String prop = System.getProperty("sheep.updateUrl", "");
        if (prop != null && !prop.trim().isEmpty()) {
            return prop.trim();
        }
        String env = System.getenv("SHEEP_UPDATE_URL");
        if (env != null && !env.trim().isEmpty()) {
            return env.trim();
        }
        if (gameDir != null) {
            Path file = gameDir.resolve("sheep-mod").resolve(".sheep").resolve("update-source.txt");
            if (Files.isRegularFile(file)) {
                try {
                    for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                        String t = line.trim();
                        if (!t.isEmpty() && !t.startsWith("#")) {
                            return t;
                        }
                    }
                } catch (IOException ignored) {
                }
            }
        }
        return null;
    }

    static Result check(Path gameDir, boolean force) {
        Result r = new Result();
        String source = sourceUrl(gameDir);
        if (source == null) {
            r.configured = false;
            r.message = "update source is not configured (set SHEEP_UPDATE_URL, -Dsheep.updateUrl or sheep-mod/.sheep/update-source.txt)";
            return r;
        }
        r.configured = true;
        Path cacheFile = gameDir == null ? null
                : gameDir.resolve("sheep-mod").resolve(".sheep").resolve("update-check.json");
        if (!force && cacheFile != null && Files.isRegularFile(cacheFile)) {
            try {
                Map<String, Object> cached = Json.parseObject(new String(Files.readAllBytes(cacheFile), StandardCharsets.UTF_8));
                long checkedAt = number(cached.get("checkedAt"), 0L);
                if (System.currentTimeMillis() - checkedAt < CACHE_TTL_MS) {
                    fillResult(r, Json.asString(cached.get("latest"), ""),
                            Json.asString(cached.get("url"), ""),
                            Json.asString(cached.get("notes"), ""),
                            number(cached.get("versionCode"), 0L));
                    r.message = "cached";
                    return r;
                }
            } catch (Exception ignored) {
            }
        }
        HttpURLConnection conn = null;
        try {
            URL url = new URL(source);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setRequestProperty("User-Agent", "sheep-loader/" + Adapter.LOADER_VERSION);
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }
            String text;
            try (InputStream in = conn.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
                text = new String(out.toByteArray(), StandardCharsets.UTF_8);
            }
            String latest = "";
            String download = "";
            String notes = "";
            long latestCode = 0L;
            String trimmed = text.trim();
            if (trimmed.startsWith("{")) {
                Map<String, Object> obj = Json.parseObject(trimmed);
                latest = firstString(obj, "version", "latestVersion", "latest");
                latestCode = number(obj.get("versionCode"), number(obj.get("version_code"), 0L));
                download = firstString(obj, "url", "downloadUrl", "page");
                notes = firstString(obj, "notes", "changelog", "message");
            } else {
                latest = trimmed;
            }
            if (latest.isEmpty() && latestCode <= 0L) {
                throw new IOException("update source returned no version");
            }
            if (latest.isEmpty()) {
                latest = "versionCode " + latestCode;
            }
            fillResult(r, latest, download, notes, latestCode);
            if (cacheFile != null) {
                try {
                    Map<String, Object> cache = new LinkedHashMap<String, Object>();
                    cache.put("checkedAt", Long.valueOf(System.currentTimeMillis()));
                    cache.put("latest", r.latest);
                    cache.put("versionCode", Long.valueOf(r.latestCode));
                    cache.put("url", r.url);
                    cache.put("notes", r.notes);
                    Files.createDirectories(cacheFile.getParent());
                    Files.write(cacheFile, Json.stringify(cache, true).getBytes(StandardCharsets.UTF_8));
                } catch (Exception ignored) {
                }
            }
            return r;
        } catch (Exception e) {
            r.message = "update check failed: " + e.getMessage();
            return r;
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    static int print(Path gameDir, boolean force, PrintStream out) {
        Result r = check(gameDir, force);
        if (!r.configured) {
            out.println(Messages.get("status.noUpdateSource"));
            out.println("  " + r.message);
            return 1;
        }
        if (!r.message.isEmpty() && r.message.startsWith("update check failed")) {
            out.println(Messages.get("status.updateError", r.message));
            return 1;
        }
        if (r.available) {
            out.println(Messages.get("status.updateAvailable", r.latest, r.current));
            if (!r.url.isEmpty()) {
                out.println("  " + r.url);
            }
            if (!r.notes.isEmpty()) {
                out.println("  " + r.notes);
            }
            return 0;
        }
        out.println(Messages.get("status.upToDate", r.current));
        return 0;
    }

    static void fillResult(Result r, String latest, String url, String notes, long latestCode) {
        r.latest = latest == null ? "" : latest.trim();
        r.latestCode = latestCode;
        r.url = url == null ? "" : url.trim();
        r.notes = notes == null ? "" : notes.trim();
        if (latestCode > 0L) {
            r.available = latestCode > r.currentCode;
            return;
        }
        try {
            SemVer.Version cur = SemVer.Version.parse(r.current);
            SemVer.Version lat = SemVer.Version.parse(r.latest);
            r.available = lat.compareTo(cur) > 0;
        } catch (Exception e) {
            r.available = false;
            r.message = "invalid version in update source: " + r.latest;
        }
    }

    private static String firstString(Map<String, Object> obj, String... keys) {
        for (String k : keys) {
            Object v = obj.get(k);
            if (v instanceof String && !((String) v).trim().isEmpty()) {
                return ((String) v).trim();
            }
        }
        return "";
    }

    private static long number(Object v, long fallback) {
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        if (v instanceof String) {
            try {
                return Long.parseLong(((String) v).trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return fallback;
    }
}
