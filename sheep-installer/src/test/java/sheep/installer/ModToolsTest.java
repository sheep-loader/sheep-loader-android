package sheep.installer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModToolsTest {
    @TempDir
    Path tmp;

    private PrintStream out() {
        return new PrintStream(new ByteArrayOutputStream());
    }

    private static void write(Path file, String text) throws Exception {
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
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

    private Path modJar(String name, String id) throws Exception {
        Path jar = tmp.resolve(name);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("mod.json"));
            zip.write(("{\"schemaVersion\":3,\"id\":\"" + id + "\",\"version\":\"1.0.0\"}").getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("game/Test.txt"));
            zip.write("payload".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return jar;
    }

    @Test
    void keygenSignVerifyAndTamperDetection() throws Exception {
        Path keys = tmp.resolve("keys");
        PrintStream out = out();
        assertEquals(0, ModTools.keygen(keys, out));
        assertTrue(Files.isRegularFile(keys.resolve("sheep-private.key")));
        assertTrue(Files.isRegularFile(keys.resolve("sheep-public.key")));
        assertEquals(1, ModTools.keygen(keys, out), "existing keys must not be overwritten");

        Path mod = tmp.resolve("my-mod");
        Path modJson = mod.resolve("mod.json");
        write(modJson, "{\"schemaVersion\":3,\"id\":\"my.mod\",\"version\":\"1.0.0\"}");
        write(mod.resolve("game/Data.txt"), "data");

        String privateKey = keys.resolve("sheep-private.key").toString();
        String publicKey = keys.resolve("sheep-public.key").toString();
        assertEquals(0, ModTools.signMod(mod, privateKey, out));
        assertTrue(Files.isRegularFile(Paths.get(mod.toString() + ".sheep.sig")));
        assertEquals(0, ModTools.verifyMod(mod, publicKey, out));
        assertEquals(0, ModTools.verifyMod(mod, null, out), "verify-mod can use the public key embedded in the signature");

        write(mod.resolve("game/Data.txt"), "tampered");
        assertEquals(1, ModTools.verifyMod(mod, publicKey, out), "modified mod files must fail verification");
        assertEquals(1, ModTools.verifyMod(tmp.resolve("unsigned-mod"), publicKey, out));
        assertEquals(2, ModTools.signMod(mod, null, out));
    }

    @Test
    void installsLocalModWithSha256CheckAndScaffoldsNewMods() throws Exception {
        Path gameDir = tmp.resolve("game");
        Files.createDirectories(gameDir);
        Path jar = modJar("demo.jar", "demo.mod");
        String sha = sha256(jar);
        PrintStream out = out();

        assertEquals(1, ModTools.installMod(gameDir, jar.toString(), "0000", "demo.jar", false, out),
                "sha256 mismatch must be rejected");
        assertFalse(Files.exists(gameDir.resolve("sheep-mod/demo.jar")));
        assertEquals(0, ModTools.installMod(gameDir, jar.toString(), sha, "demo.jar", false, out));
        assertTrue(Files.isRegularFile(gameDir.resolve("sheep-mod/demo.jar")));
        assertEquals(1, ModTools.installMod(gameDir, jar.toString(), sha, "demo.jar", false, out),
                "existing mod requires --force");
        assertEquals(0, ModTools.installMod(gameDir, jar.toString(), sha, "demo.jar", true, out));

        Path scaffold = tmp.resolve("new-data-mod");
        assertEquals(0, ModTools.newMod(scaffold, "demo.data", "data", out));
        assertTrue(Files.isRegularFile(scaffold.resolve("mod.json")));
        assertTrue(Files.isDirectory(scaffold.resolve("patches")));
        assertTrue(Files.isDirectory(scaffold.resolve("lang")));
        assertEquals(2, ModTools.newMod(tmp.resolve("bad-type"), "demo.bad", "unknown", out));
    }
}
