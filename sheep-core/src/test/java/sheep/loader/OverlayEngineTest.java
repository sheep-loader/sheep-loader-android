package sheep.loader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.loader.fs.OverlayEngine;
import sheep.loader.log.SheepLog;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class OverlayEngineTest {
    @TempDir
    Path tmp;

    private SheepLog newLog() throws IOException {
        Path logs = tmp.resolve("logs-" + System.nanoTime());
        return new SheepLog(logs, "test", false);
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(Path file) throws IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    @Test
    void priorityFullOverridesPatchesAndDirectoryEnumeration() throws IOException {
        Path gameRoot = tmp.resolve("game-root");
        write(gameRoot.resolve("game/config.json"), "{A: 1, List: [1], Keep: true}");
        write(gameRoot.resolve("game/priority.txt"), "base");
        write(gameRoot.resolve("gfx/flags/base.png"), "base-flag");

        // low priority mod: full file + patch target + virtual directory
        Path low = tmp.resolve("mods/low");
        write(low.resolve("game/priority.txt"), "low");
        write(low.resolve("game/config.json"), "{A: 10, List: [10], Keep: true}");
        write(low.resolve("patches/game/config.json.patch.json"),
                "{target: 'game/config.json', ops: [{op: 'append', path: '$.List', value: 20}, {op: 'set', path: '$.Low', value: true}]}");
        write(low.resolve("gfx/flags/low.png"), "low-flag");

        // high priority mod: replaces priority.txt and patches config
        Path high = tmp.resolve("mods/high");
        write(high.resolve("game/priority.txt"), "high");
        write(high.resolve("patches/game/config.json.patch.json"),
                "{ops: [{op: 'append', path: '$.List', value: 30}, {op: 'set', path: '$.High', value: true}]}"); // target derived from path
        write(high.resolve("gfx/flags/sub/high.png"), "high-flag");

        List<OverlayEngine.Source> sources = new ArrayList<OverlayEngine.Source>();
        sources.add(new OverlayEngine.Source("low", 0, low, false));
        sources.add(new OverlayEngine.Source("high", 1, high, false));
        SheepLog log = newLog();
        OverlayEngine overlay = new OverlayEngine(gameRoot, tmp.resolve("cache"), sources, log);

        // highest full file wins for plain overrides
        assertEquals("high", read(overlay.resolve("game/priority.txt").path));

        // patch chain starts from the highest full-file replacement below it, in mod order
        OverlayEngine.ResolvedFile resolved = overlay.resolve("game/config.json");
        assertNotNull(resolved);
        assertTrue(resolved.merged);
        String merged = read(resolved.path);
        assertTrue(merged.contains("\"List\":[10,20,30]"), merged);
        assertTrue(merged.contains("\"Low\":true"), merged);
        assertTrue(merged.contains("\"High\":true"), merged);
        assertTrue(merged.contains("\"Keep\":true"), merged);

        assertEquals(new LinkedHashSet<String>(Arrays.asList("low.png", "sub")),
                overlay.virtualChildren("gfx/flags"));
        assertEquals(new LinkedHashSet<String>(Arrays.asList("high.png")), overlay.virtualChildren("gfx/flags/sub"));
        assertTrue(overlay.isVirtualDirectory("gfx/flags/sub"));
        assertTrue(overlay.affects("gfx"));
        assertFalse(overlay.affects("audio"));
        assertNull(overlay.resolve("audio/missing.ogg"));
        assertNull(overlay.resolveForLoad("../outside.txt"));
        assertNull(overlay.resolveForLoad("settings/Settings.txt"));
        log.close();
    }

    @Test
    void failedPatchIsSkippedAndPreviousContentKept() throws IOException {
        Path gameRoot = tmp.resolve("game-root2");
        write(gameRoot.resolve("game/data.json"), "{A: 1}");
        Path mod = tmp.resolve("mods/patchy");
        write(mod.resolve("patches/game/data.json.patch.json"),
                "{target: 'game/data.json', ops: [{op: 'set', path: '$.A', value: 2}, {op: 'set', path: '$.Missing.X', value: 3}]}");
        write(mod.resolve("patches/game/broken.patch.json"),
                "{target: 'game/broken.json', ops: [{op: 'set', path: '$.Nope', value: 1}]}");
        List<OverlayEngine.Source> sources = new ArrayList<OverlayEngine.Source>();
        sources.add(new OverlayEngine.Source("patchy", 0, mod, false));
        SheepLog log = newLog();
        OverlayEngine overlay = new OverlayEngine(gameRoot, tmp.resolve("cache"), sources, log);
        OverlayEngine.ResolvedFile resolved = overlay.resolve("game/data.json");
        assertNotNull(resolved);
        assertEquals("{A: 1}", read(resolved.path)); // whole patch file was rejected; first op did not leak
        assertNull(overlay.resolve("game/broken.json"));
        log.close();
    }

    @Test
    void scansJarModsWithoutExtractingCodeOrUnsafeEntries() throws IOException {
        Path gameRoot = tmp.resolve("game-root3");
        write(gameRoot.resolve("game/config.json"), "{Arr: [1]}");
        Path jar = tmp.resolve("mods/packed.jar");
        Files.createDirectories(jar.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            put(zip, "mod.json", "{\"id\":\"packed\",\"version\":\"1.0.0\"}");
            put(zip, "game/added.txt", "from-jar");
            put(zip, "patches/game/config.json.patch.json", "{target:'game/config.json', ops:[{op:'append', path:'$.Arr', value:2}]}");
            put(zip, "sheep/api/Evil.class", "not-a-real-class");
            put(zip, "com/example/Helper.class", "not-a-real-class");
            put(zip, "META-INF/MANIFEST.MF", "Manifest-Version: 1.0");
            put(zip, "../escape.txt", "bad");
            put(zip, "settings/Settings.txt", "from-settings");
            put(zip, "selectedProvinces.txt", "from-root-file");
            put(zip, "sheep-mod/evil.txt", "reserved");
        }
        List<OverlayEngine.Source> sources = new ArrayList<OverlayEngine.Source>();
        sources.add(new OverlayEngine.Source("packed", 0, jar, true));
        SheepLog log = newLog();
        OverlayEngine overlay = new OverlayEngine(gameRoot, tmp.resolve("cache"), sources, log);
        assertEquals("from-jar", read(overlay.resolve("game/added.txt").path));
        assertTrue(read(overlay.resolve("game/config.json").path).contains("\"Arr\":[1,2]"));
        assertEquals("from-settings", read(overlay.resolve("settings/Settings.txt").path));
        assertEquals("from-root-file", read(overlay.resolve("selectedProvinces.txt").path));
        assertNull(overlay.resolve("sheep-mod/evil.txt"));
        assertNull(overlay.resolve("mod.json"));
        assertNull(overlay.resolve("META-INF/MANIFEST.MF"));
        assertNull(overlay.resolve("com/example/Helper.class"));
        assertNull(overlay.resolve("patches/game/config.json.patch.json"));
        log.close();
    }

    @Test
    void overridesAndPatchesEveryGameFileIncludingRootSettingsAndSaves() throws IOException {
        Path gameRoot = tmp.resolve("game-root-all");
        write(gameRoot.resolve("settings/Settings.txt"), "base-settings");
        write(gameRoot.resolve("selectedProvinces.txt"), "base-root");
        write(gameRoot.resolve("saves/slot.json"), "{Turn: 1}");
        write(gameRoot.resolve("statistics/stats.json"), "{Wars: 0}");
        write(gameRoot.resolve("jre/release"), "base-jre-marker");
        write(gameRoot.resolve("modsExamples/readme.txt"), "base-example");

        Path dirMod = tmp.resolve("mods/all-dir");
        write(dirMod.resolve("mod.json"), "{\"id\":\"all.dir\",\"version\":\"1.0.0\"}");
        write(dirMod.resolve("android-permissions.json"), "{\"permissions\":[\"android.permission.INTERNET\"]}");
        write(dirMod.resolve("settings/Settings.txt"), "mod-settings");
        write(dirMod.resolve("selectedProvinces.txt"), "mod-root");
        write(dirMod.resolve("saves/added.txt"), "mod-save-file");
        write(dirMod.resolve("patches/saves/slot.json.patch.json"),
                "{ops:[{op:'set', path:'$.Turn', value:7}]}");
        write(dirMod.resolve("patches/statistics/stats.json.patch.json"),
                "{target:'statistics/stats.json', ops:[{op:'set', path:'$.Wars', value:3}]}");
        write(dirMod.resolve("jre/release"), "mod-jre-marker");
        write(dirMod.resolve("modsExamples/readme.txt"), "mod-example");
        write(dirMod.resolve("lib/code.class"), "not-a-real-class");
        write(dirMod.resolve("lang/default.properties"), "NewGame = X\n");
        write(dirMod.resolve("sheep-mod/evil.txt"), "reserved");
        write(dirMod.resolve(".hidden/evil.txt"), "hidden");

        Path jar = tmp.resolve("mods/all-jar.jar");
        Files.createDirectories(jar.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            put(zip, "mod.json", "{\"id\":\"all.jar\",\"version\":\"1.0.0\"}");
            put(zip, "android-permissions.json", "{\"permissions\":[\"android.permission.INTERNET\"]}");
            put(zip, "jre/release", "jar-jre-marker");
            put(zip, "patches/selectedProvinces.txt.patch.json", "not-json-patch-ignored-on-text");
            put(zip, "patches/settings/Settings.txt.patch.json",
                    "{target:'settings/Settings.txt', ops:[{op:'set', path:'$.bad', value:1}]}");
            put(zip, "patches/statistics/stats.json.patch.json",
                    "{target:'statistics/stats.json', ops:[{op:'append', path:'$.List', value:1}]}");
            put(zip, "patches/settings/settings.json.patch.json",
                    "{target:'settings/extra.json', ops:[{op:'set', path:'$.A', value:2}]}");
        }
        write(gameRoot.resolve("settings/extra.json"), "{A: 1, Keep: true}");

        List<OverlayEngine.Source> sources = new ArrayList<OverlayEngine.Source>();
        sources.add(new OverlayEngine.Source("all.dir", 0, dirMod, false));
        sources.add(new OverlayEngine.Source("all.jar", 1, jar, true));
        SheepLog log = newLog();
        OverlayEngine overlay = new OverlayEngine(gameRoot, tmp.resolve("cache-all"), sources, log);

        assertEquals("mod-settings", read(overlay.resolve("settings/Settings.txt").path));
        assertEquals("mod-root", read(overlay.resolve("selectedProvinces.txt").path));
        assertEquals("mod-save-file", read(overlay.resolve("saves/added.txt").path));
        assertTrue(read(overlay.resolve("saves/slot.json").path).contains("\"Turn\":7"));
        assertTrue(read(overlay.resolve("statistics/stats.json").path).contains("\"Wars\":3"));
        assertEquals("jar-jre-marker", read(overlay.resolve("jre/release").path));
        assertEquals("mod-example", read(overlay.resolve("modsExamples/readme.txt").path));
        assertTrue(read(overlay.resolve("settings/extra.json").path).contains("\"A\":2"));
        assertTrue(read(overlay.resolve("settings/extra.json").path).contains("\"Keep\":true"));

        // Directory-mod metadata stays private to the loader and is never overlaid.
        assertNull(overlay.resolve("mod.json"));
        assertNull(overlay.resolve("android-permissions.json"));
        assertNull(overlay.resolve("lib/code.class"));
        assertNull(overlay.resolve("patches/saves/slot.json.patch.json"));
        assertNull(overlay.resolve("lang/default.properties"));
        assertNull(overlay.resolve("sheep-mod/evil.txt"));
        assertNull(overlay.resolve(".hidden/evil.txt"));
        // Whole-file values win over a same-mod patch attempt on a non-JSON file.
        assertEquals("mod-settings", read(overlay.resolveForLoad("./settings/Settings.txt")));
        assertEquals("mod-root", read(overlay.resolveForLoad("selectedProvinces.txt")));
        log.close();
    }

    @Test
    void mergesPartialLanguageOverlaysAcrossDirectoryAndJarMods() throws IOException {
        Path gameRoot = tmp.resolve("game-root-lang");
        write(gameRoot.resolve("game/languages/Bundle.properties"), "LANGUAGENAME = English\nNewGame = New Game\nKeep = base\n");
        write(gameRoot.resolve("game/languages/Bundle_cn_sp.properties"), "LANGUAGENAME = 简体中文\nNewGame = 新的游戏\n");

        Path low = tmp.resolve("mods/lang-low");
        write(low.resolve("lang/default.properties"), "NewGame = Mod New Game\nAdded = hello from low\n");
        write(low.resolve("lang/cn_sp.properties"), "NewGame = 低优先级新游戏\n");
        write(low.resolve("lang/ignored/data.properties"), "A = b\n");

        Path highJar = tmp.resolve("mods/lang-high.jar");
        Files.createDirectories(highJar.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(highJar))) {
            put(zip, "mod.json", "{\"id\":\"lang.high\",\"version\":\"1.0.0\"}");
            put(zip, "lang/default.properties", "NewGame = High Priority New Game\nExtra = from jar\n");
            put(zip, "lang/Bundle_de.properties", "LANGUAGENAME = Deutsch (Sheep)\nNewGame = Neues Spiel\n");
        }

        List<OverlayEngine.Source> sources = new ArrayList<OverlayEngine.Source>();
        sources.add(new OverlayEngine.Source("lang.low", 0, low, false));
        sources.add(new OverlayEngine.Source("lang.high", 1, highJar, true));
        SheepLog log = newLog();
        OverlayEngine overlay = new OverlayEngine(gameRoot, tmp.resolve("cache-lang"), sources, log);

        OverlayEngine.ResolvedFile en = overlay.resolve("game/languages/Bundle.properties");
        assertNotNull(en);
        assertTrue(en.merged);
        String enText = read(en.path);
        assertTrue(enText.contains("LANGUAGENAME = English"));
        assertTrue(enText.contains("Keep = base"));
        assertTrue(enText.contains("NewGame = High Priority New Game"));
        assertTrue(enText.contains("Added = hello from low"));
        assertTrue(enText.contains("Extra = from jar"));
        assertFalse(enText.contains("NewGame = New Game"));

        OverlayEngine.ResolvedFile cn = overlay.resolve("game/languages/Bundle_cn_sp.properties");
        assertNotNull(cn);
        String cnText = read(cn.path);
        assertTrue(cnText.contains("LANGUAGENAME = 简体中文"));
        assertTrue(cnText.contains("NewGame = 低优先级新游戏"));

        // New locale file with no base content is still produced (new language bundles supported).
        OverlayEngine.ResolvedFile de = overlay.resolve("game/languages/Bundle_de.properties");
        assertNotNull(de);
        String deText = read(de.path);
        assertTrue(deText.contains("LANGUAGENAME = Deutsch (Sheep)"));
        assertTrue(deText.contains("NewGame = Neues Spiel"));

        // 'lang/' itself is not exposed as an overlay root.
        assertNull(overlay.resolve("lang/default.properties"));
        // libGDX I18NBundle asks an extension-less base handle (".../Bundle") for siblings such
        // as Bundle_cn_sp.properties; that base path must be wrapped when any locale sibling is overlaid.
        assertTrue(overlay.affects("game/languages/Bundle"));
        assertFalse(overlay.affects("game/languages/Other"));
        log.close();
    }

    @Test
    void rejectsUnsafeOrLoaderOwnedPathsAndAllowsEveryGameFile() throws IOException {
        assertFalse(OverlayEngine.isAllowedFile(null));
        assertFalse(OverlayEngine.isAllowedFile(""));
        assertFalse(OverlayEngine.isAllowedFile("game/"));
        assertFalse(OverlayEngine.isAllowedFile("game/../a.json"));
        assertFalse(OverlayEngine.isAllowedFile("/game/a.json"));
        assertFalse(OverlayEngine.isAllowedFile("C:/game/a.json"));
        assertFalse(OverlayEngine.isAllowedFile("game//a.json"));
        assertFalse(OverlayEngine.isAllowedFile("sheep-mod/a.json"));
        assertFalse(OverlayEngine.isAllowedFile("sheep-mod"));
        assertFalse(OverlayEngine.isAllowedFile(".sheep/cache/a.json"));
        assertTrue(OverlayEngine.isAllowedFile("game/a.json"));
        assertTrue(OverlayEngine.isAllowedFile("settings/Settings.txt"));
        assertTrue(OverlayEngine.isAllowedFile("saves/slot.json"));
        assertTrue(OverlayEngine.isAllowedFile("selectedProvinces.txt"));
        assertTrue(OverlayEngine.isAllowedFile("jre/release"));
        assertNull(OverlayEngine.normalizeRequestPath("../../etc/passwd"));
        assertNull(OverlayEngine.normalizeRequestPath("C:/Windows/win.ini"));
        assertEquals("gfx/a/b.png", OverlayEngine.normalizeRequestPath("./gfx\\a\\b.png"));
        assertEquals("selectedProvinces.txt", OverlayEngine.normalizeRequestPath("./selectedProvinces.txt"));
    }

    private static void put(ZipOutputStream zip, String name, String text) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(text.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
