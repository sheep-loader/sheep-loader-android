package sheep.loader;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.loader.adapter.Adapter;
import sheep.loader.adapter.AdapterGenerator;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class AdapterGeneratorTest {
    @TempDir
    Path tmp;

    private static List<Path> fixtureBuilds() {
        List<Path> candidates = new ArrayList<Path>();
        String configured = System.getProperty("sheep.test.game.fixtures");
        if (configured == null || configured.trim().isEmpty()) {
            configured = System.getenv("SHEEP_TEST_GAME_FIXTURES");
        }
        boolean explicit = configured != null && !configured.trim().isEmpty();
        if (explicit) {
            for (String segment : configured.split(Pattern.quote(File.pathSeparator))) {
                for (String part : segment.split(",")) {
                    if (!part.trim().isEmpty()) {
                        candidates.add(Paths.get(part.trim()));
                    }
                }
            }
        } else {
            candidates.add(Paths.get("/home/sheep_mc/CWR历史时代3/aoh3.exe"));
            candidates.add(Paths.get("/home/sheep_mc/aoh3-system/aoh3.exe"));
            candidates.add(Paths.get("/home/sheep_mc/aoh3-system/Age_of_History_3_steam/game.jar"));
        }
        List<Path> found = new ArrayList<Path>();
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                found.add(candidate);
            }
        }
        if (explicit && found.isEmpty()) {
            fail("SHEEP_TEST_GAME_FIXTURES / -Dsheep.test.game.fixtures was set but no readable game files were found: " + candidates);
        }
        return found;
    }

    @Test
    void generatesValidAdapterForBothLocalGameBuilds() throws Exception {
        int checked = 0;
        for (Path exe : fixtureBuilds()) {
            AdapterGenerator.Result r = AdapterGenerator.generate(exe);
            assertTrue(r.supported, "generator should support " + exe + " errors=" + r.errors + " missing=" + r.missingRequired);
            assertNotNull(r.json);
            assertTrue(r.adapterId.startsWith("aoh3-win32-"), r.adapterId);
            Adapter adapter = Adapter.fromJson(r.json);
            assertEquals(r.adapterId, adapter.adapterId);
            assertTrue(adapter.loaderApi.equals(Adapter.API_VERSION), adapter.loaderApi);
            assertEquals(22, adapter.classHashes.size());
            assertTrue(adapter.hooks.size() >= 67, "hooks=" + adapter.hooks.size());
            assertTrue(adapter.requiredHookIds().contains("core.files"));
            assertTrue(r.missingOptional.isEmpty(), "unexpected missing optional hooks: " + r.missingOptional);

            Path out = tmp.resolve("adapter-" + checked + ".json");
            AdapterGenerator.Result written = AdapterGenerator.generateToFile(exe, out);
            assertTrue(written.supported);
            assertTrue(Files.isRegularFile(out));
            assertEquals(adapter.adapterId, Adapter.fromJson(new String(Files.readAllBytes(out), StandardCharsets.UTF_8)).adapterId);
            checked++;
        }
        Assumptions.assumeTrue(checked > 0,
                "No game fixtures available; set SHEEP_TEST_GAME_FIXTURES or -Dsheep.test.game.fixtures to run adapter generator tests");
    }

    @Test
    void rejectsExecutableWithoutRequiredGameClasses() throws Exception {
        Path fake = tmp.resolve("fake-aoh3.exe");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(fake))) {
            zip.putNextEntry(new ZipEntry("not-a-game.txt"));
            zip.write("hello".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        AdapterGenerator.Result r = AdapterGenerator.generate(fake);
        assertFalse(r.supported);
        assertFalse(r.missingRequired.isEmpty());
        assertTrue(r.missingRequired.toString().contains("AA_Game"), r.missingRequired.toString());
        assertTrue(r.missingRequired.toString().contains("FileManager"), r.missingRequired.toString());
        assertFalse(Files.exists(tmp.resolve("out.json")));
        AdapterGenerator.Result w = AdapterGenerator.generateToFile(fake, tmp.resolve("out.json"));
        assertFalse(w.supported);
        assertFalse(Files.exists(tmp.resolve("out.json")));
    }

    @Test
    void rejectsMissingExecutable() {
        AdapterGenerator.Result r = AdapterGenerator.generate(tmp.resolve("nope.exe"));
        assertFalse(r.supported);
        assertFalse(r.errors.isEmpty());
    }
}
