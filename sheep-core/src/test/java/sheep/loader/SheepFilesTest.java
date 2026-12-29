package sheep.loader;

import com.badlogic.gdx.Files;
import com.badlogic.gdx.files.FileHandle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.loader.fs.OverlayEngine;
import sheep.loader.fs.SheepFiles;
import sheep.loader.json.Json;
import sheep.loader.log.SheepLog;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SheepFilesTest {
    @TempDir
    Path tmp;

    private static void write(Path file, String text) throws IOException {
        java.nio.file.Files.createDirectories(file.getParent());
        java.nio.file.Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(Path file) throws IOException {
        return new String(java.nio.file.Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    @Test
    void overlayReadsMergedDirectoriesAndKeepsWritesOnBase() throws IOException {
        Path gameRoot = tmp.resolve("root");
        write(gameRoot.resolve("game/msg.txt"), "base");
        write(gameRoot.resolve("game/config.json"), "{A: 1, Arr: [1]}");
        write(gameRoot.resolve("gfx/other.txt"), "other");
        write(gameRoot.resolve("gfx/flags/a.png"), "base-a");
        write(gameRoot.resolve("settings/Settings.txt"), "base-settings");
        write(gameRoot.resolve("selectedProvinces.txt"), "base-root");

        Path mod = tmp.resolve("mod");
        write(mod.resolve("game/msg.txt"), "from-mod");
        write(mod.resolve("patches/game/config.json.patch.json"),
                "{target:'game/config.json', ops:[{op:'append', path:'$.Arr', value:2}, {op:'set', path:'$.B', value:'x'}]}");
        write(mod.resolve("gfx/flags/b.png"), "mod-b");
        write(mod.resolve("gfx/flags/sub/c.png"), "mod-c");
        write(mod.resolve("game/newdir/hello.txt"), "hello");
        write(mod.resolve("settings/Settings.txt"), "mod-settings");
        write(mod.resolve("selectedProvinces.txt"), "mod-root");

        List<OverlayEngine.Source> sources = new ArrayList<OverlayEngine.Source>();
        sources.add(new OverlayEngine.Source("mod", 0, mod, false));
        SheepLog log = new SheepLog(tmp.resolve("logs"), "test", false);
        OverlayEngine overlay = new OverlayEngine(gameRoot, tmp.resolve("cache"), sources, log);
        Files fake = new FakeFiles(gameRoot);
        SheepFiles files = new SheepFiles(fake, overlay, gameRoot);

        // file override
        FileHandle msg = files.internal("game/msg.txt");
        assertEquals("from-mod", msg.readString());
        assertTrue(msg.exists());
        assertFalse(msg.isDirectory());
        assertEquals("from-mod".length(), msg.length());

        // merged JSON read
        Map<String, Object> merged = Json.parseObject(files.internal("game/config.json").readString());
        assertEquals(1L, merged.get("A"));
        assertEquals("x", merged.get("B"));
        assertEquals(Arrays.<Object>asList(1L, 2L), merged.get("Arr"));

        // merged directory listing
        Set<String> gfx = names(files.internal("gfx").list());
        assertEquals(new HashSet<String>(Arrays.asList("other.txt", "flags")), gfx);
        Set<String> flags = names(files.internal("gfx/flags").list());
        assertEquals(new HashSet<String>(Arrays.asList("a.png", "b.png", "sub")), flags);
        assertTrue(files.internal("gfx/flags/sub").isDirectory());
        assertEquals("mod-b", files.internal("gfx/flags").child("b.png").readString());
        assertEquals("mod-c", files.internal("gfx/flags").child("sub").child("c.png").readString());
        assertEquals("base-a", files.internal("gfx/flags/a.png").readString());
        assertEquals("flags", files.internal("gfx/flags/b.png").parent().name());
        assertEquals("gfx", files.internal("gfx/flags/b.png").parent().parent().name());
        assertEquals(new HashSet<String>(Arrays.asList("c.png")), names(files.internal("gfx/flags/sub").list("png")));

        // virtual-only directory and file
        FileHandle vdir = files.internal("game/newdir");
        assertTrue(vdir.exists());
        assertTrue(vdir.isDirectory());
        assertEquals("hello", vdir.child("hello.txt").readString());
        assertEquals("hello", files.internal("game/newdir/hello.txt").readString());

        // untouched path delegates to the original handle
        FileHandle untouched = files.internal("gfx/other.txt");
        assertEquals("other", untouched.readString());

        // every game file path is overlay-capable, including settings/ and root-level files
        assertEquals("mod-settings", files.internal("settings/Settings.txt").readString());
        assertEquals("mod-root", files.internal("selectedProvinces.txt").readString());
        assertEquals("mod-root", files.absolute(gameRoot.resolve("selectedProvinces.txt").toString()).readString());

        // absolute path inside game root is overlaid; outside is not
        assertEquals("from-mod", files.absolute(gameRoot.resolve("game/msg.txt").toString()).readString());

        // writes always target the base game tree, never the mod directory
        files.internal("game/msg.txt").writeString("written-by-game", false);
        assertEquals("written-by-game", read(gameRoot.resolve("game/msg.txt")));
        assertEquals("from-mod", read(mod.resolve("game/msg.txt")));
        files.internal("game/newdir/hello.txt").writeString("base-write", false);
        assertEquals("base-write", read(gameRoot.resolve("game/newdir/hello.txt")));
        assertEquals("mod-root", read(mod.resolve("selectedProvinces.txt")));
        log.close();
    }

    private static Set<String> names(FileHandle[] handles) {
        Set<String> out = new HashSet<String>();
        for (FileHandle h : handles) {
            out.add(h.name());
        }
        return out;
    }

    /** Minimal Files implementation used to test SheepFiles without starting libGDX. */
    private static final class FakeFiles implements Files {
        private final Path root;

        FakeFiles(Path root) {
            this.root = root;
        }

        @Override
        public FileHandle getFileHandle(String path, FileType type) {
            return new FileHandle(new File(root.toFile(), path));
        }

        @Override
        public FileHandle classpath(String path) {
            return new FileHandle(new File(root.toFile(), path));
        }

        @Override
        public FileHandle internal(String path) {
            return new FileHandle(new File(root.toFile(), path));
        }

        @Override
        public FileHandle external(String path) {
            return new FileHandle(new File(root.toFile(), "external/" + path));
        }

        @Override
        public FileHandle absolute(String path) {
            return new FileHandle(new File(path));
        }

        @Override
        public FileHandle local(String path) {
            return new FileHandle(new File(root.toFile(), path));
        }

        @Override
        public String getExternalStoragePath() {
            return root.resolve("external").toString();
        }

        @Override
        public boolean isExternalStorageAvailable() {
            return true;
        }

        @Override
        public String getLocalStoragePath() {
            return root.toString();
        }

        @Override
        public boolean isLocalStorageAvailable() {
            return true;
        }
    }
}
