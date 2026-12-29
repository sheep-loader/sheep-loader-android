package sheep.installer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InstallerLifecycleTest {
    @TempDir
    Path tmp;

    private static void write(Path file, String text) throws Exception {
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(Path file) throws Exception {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(Files.readAllBytes(file));
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }

    private Path payload(Path gameDir, String tag) throws Exception {
        Path payload = tmp.resolve("payload-" + tag);
        write(payload.resolve("loader/sheep-agent.jar"), "agent-" + tag);
        write(payload.resolve("api/sheep-api.jar"), "api-" + tag);
        write(payload.resolve("lib/runtime.jar"), "lib-" + tag);
        String sha = sha256(gameDir.resolve("game.jar"));
        write(payload.resolve("adapters").resolve(sha + ".json"),
                "{\"adapterId\":\"test.adapter." + tag + "\",\"gameVersion\":\"test-game\","
                        + "\"exeSha256\":\"" + sha + "\",\"classHashes\":{\"test/Class\":\"1\"},\"hooks\":[]}");
        return payload;
    }

    @Test
    void installUpgradeRollbackAndUninstallPreserveUserDataAndGameFiles() throws Exception {
        Path gameDir = tmp.resolve("game");
        Files.createDirectories(gameDir);
        Path gameJar = gameDir.resolve("game.jar");
        write(gameJar, "original-game-bytes");
        byte[] originalGame = Files.readAllBytes(gameJar);

        Path sheepHome = gameDir.resolve("sheep-mod");
        Path dotSheep = sheepHome.resolve(".sheep");

        assertEquals(0, InstallerMain.install(gameDir, payload(gameDir, "v1")));
        assertEquals("agent-v1", read(dotSheep.resolve("loader/sheep-agent.jar")));
        assertEquals("api-v1", read(sheepHome.resolve("sheep-api.jar")));
        assertEquals("lib-v1", read(dotSheep.resolve("lib/runtime.jar")));
        String stateV1 = read(dotSheep.resolve("state.json"));
        assertTrue(stateV1.contains("test.adapter.v1"), stateV1);
        assertTrue(stateV1.contains("\"versionCode\""), stateV1);
        assertTrue(Files.isRegularFile(dotSheep.resolve("manifest.sha256")));

        write(sheepHome.resolve("config.json"), "{\"disabled\":[\"user.mod\"]}");
        write(sheepHome.resolve("user-mod/mod.json"), "{\"schemaVersion\":3,\"id\":\"user.mod\",\"version\":\"1.0.0\"}");
        write(sheepHome.resolve("user-mod/game/Test.txt"), "user-content");

        // Second install must back up the previous loader, preserve mods/config, and update state.
        assertEquals(0, InstallerMain.install(gameDir, payload(gameDir, "v2")));
        assertTrue(Files.isRegularFile(dotSheep.resolve("backup/state.json")));
        assertEquals("agent-v1", read(dotSheep.resolve("backup/loader/sheep-agent.jar")));
        assertEquals("api-v1", read(dotSheep.resolve("backup/sheep-api.jar")));
        assertTrue(read(dotSheep.resolve("backup/state.json")).contains("test.adapter.v1"));
        assertEquals("agent-v2", read(dotSheep.resolve("loader/sheep-agent.jar")));
        assertEquals("api-v2", read(sheepHome.resolve("sheep-api.jar")));
        assertTrue(read(dotSheep.resolve("state.json")).contains("test.adapter.v2"));
        assertEquals("{\"disabled\":[\"user.mod\"]}", read(sheepHome.resolve("config.json")));
        assertEquals("user-content", read(sheepHome.resolve("user-mod/game/Test.txt")));

        // Rollback restores loader/api/state while leaving mods/config and original game bytes untouched.
        assertEquals(0, InstallerMain.rollback(gameDir));
        assertEquals("agent-v1", read(dotSheep.resolve("loader/sheep-agent.jar")));
        assertEquals("api-v1", read(sheepHome.resolve("sheep-api.jar")));
        assertTrue(read(dotSheep.resolve("state.json")).contains("test.adapter.v1"));
        assertEquals("{\"disabled\":[\"user.mod\"]}", read(sheepHome.resolve("config.json")));
        assertEquals("user-content", read(sheepHome.resolve("user-mod/game/Test.txt")));
        assertArrayEquals(originalGame, Files.readAllBytes(gameJar));

        // Non-purge uninstall removes only .sheep; purge removes sheep-mod entirely.
        assertEquals(0, InstallerMain.uninstall(gameDir, false));
        assertFalse(Files.exists(dotSheep));
        assertTrue(Files.isRegularFile(sheepHome.resolve("sheep-api.jar")));
        assertTrue(Files.isRegularFile(sheepHome.resolve("config.json")));
        assertTrue(Files.isRegularFile(sheepHome.resolve("user-mod/mod.json")));
        assertArrayEquals(originalGame, Files.readAllBytes(gameJar));

        assertEquals(0, InstallerMain.install(gameDir, payload(gameDir, "v3")));
        assertEquals(0, InstallerMain.uninstall(gameDir, true));
        assertFalse(Files.exists(sheepHome));
        assertArrayEquals(originalGame, Files.readAllBytes(gameJar));
    }

    @Test
    void installRejectsMissingGameIncompletePayloadAndMissingRollbackBackup() throws Exception {
        Path emptyGame = tmp.resolve("empty-game");
        Files.createDirectories(emptyGame);
        assertEquals(2, InstallerMain.install(emptyGame, tmp.resolve("payload-v1")));
        assertFalse(Files.exists(emptyGame.resolve("sheep-mod")));

        Path gameDir = tmp.resolve("game-errors");
        Files.createDirectories(gameDir);
        write(gameDir.resolve("game.jar"), "game-bytes");
        Path incomplete = tmp.resolve("incomplete-payload");
        write(incomplete.resolve("loader/sheep-agent.jar"), "agent");
        assertEquals(2, InstallerMain.install(gameDir, incomplete));
        assertFalse(Files.exists(gameDir.resolve("sheep-mod")));
        assertEquals(1, InstallerMain.rollback(gameDir));
    }
}
