package sheep.loader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.loader.adapter.Adapter;
import sheep.loader.crypto.EncryptedArchiveHandler;
import sheep.loader.crypto.EncryptedArchiveRequest;
import sheep.loader.fs.OverlayEngine;
import sheep.loader.log.SheepLog;
import sheep.loader.mod.ModConfig;
import sheep.loader.mod.ModResolution;
import sheep.loader.mod.ModResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class EncryptedArchiveTest {
    @TempDir
    Path tmp;

    private static Adapter adapter() {
        return Adapter.fromJson("{adapterId:'test-adapter', gameVersion:'test-game', exeSha256:'deadbeef', "
                + "loaderApi:'0.9.5', classHashes:{'a/b/C':'abc'}, hooks:[]}");
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private Path modHome(String name) throws IOException {
        Path home = tmp.resolve(name).resolve("sheep-mod");
        write(home.resolve("sheep.crypto/mod.json"),
                "{schemaVersion:3,id:'sheep.crypto', version:'0.1.0', environment:'*'}");
        return home;
    }

    private byte[] outerJar(Path home, String fileName, String id, String extraJson) throws IOException {
        Path jar = home.resolve(fileName);
        Files.createDirectories(jar.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new ZipEntry("mod.json"));
            String json = "{schemaVersion:3,id:'" + id + "', version:'1.0.0', environment:'*',"
                    + "entrypoints:{main:['com.example.Main']},"
                    + "depends:{'sheep.crypto':'>=0.1.0'},"
                    + "custom:{sheep:{encryptedArchive:{archive:'sheep.cipher/payload.zip', format:'sheep-crypt-v1', "
                    + "keyId:'key-1', serverUrl:'http://127.0.0.1:8099', "
                    + "clientToken:'client-token', expectedServerToken:'server-token'}}}"
                    + (extraJson == null || extraJson.isEmpty() ? "" : "," + extraJson)
                    + "}";
            zip.write(json.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("sheep.cipher/payload.zip"));
            byte[] archive = "fake-encrypted-archive-bytes".getBytes(StandardCharsets.UTF_8);
            zip.write(archive);
            zip.closeEntry();
        }
        return "fake-encrypted-archive-bytes".getBytes(StandardCharsets.UTF_8);
    }

    private static Map<String, byte[]> decryptedEntries() {
        Map<String, byte[]> entries = new LinkedHashMap<String, byte[]>();
        entries.put("mod.json", "{id:'mod.enc', version:'1.0.0'}".getBytes(StandardCharsets.UTF_8));
        entries.put("com/example/Main.class", new byte[]{(byte) 0xCA, (byte) 0xFE, (byte) 0xBA, (byte) 0xBE});
        entries.put("game/Encrypted.txt", "decrypted-resource".getBytes(StandardCharsets.UTF_8));
        entries.put("patches/game/Data.json.patch.json",
                "{ops:[{op:'set', path:'$.B', value:2}]}".getBytes(StandardCharsets.UTF_8));
        entries.put("lang/default.properties", "NewGame = Encrypted New Game\n".getBytes(StandardCharsets.UTF_8));
        return entries;
    }

    @Test
    void decryptsBeforeResolutionAndFeedsCodeAndVirtualOverlay() throws Exception {
        Path home = modHome("ok");
        byte[] archive = outerJar(home, "encrypted.jar", "mod.enc", "");
        final AtomicReference<EncryptedArchiveRequest> seen = new AtomicReference<EncryptedArchiveRequest>();
        EncryptedArchiveHandler handler = new EncryptedArchiveHandler() {
            @Override
            public Map<String, byte[]> decrypt(EncryptedArchiveRequest request) {
                seen.set(request);
                return decryptedEntries();
            }
        };
        SheepLog log = new SheepLog(tmp.resolve("logs-ok"), "test", false);
        ModResolution resolution = ModResolver.resolve(home, adapter(), ModConfig.defaults(), log, handler);
        assertTrue(resolution.errors.isEmpty(), resolution.errors.toString());
        List<String> ids = new ArrayList<String>();
        for (int i = 0; i < resolution.ordered.size(); i++) {
            ids.add(resolution.ordered.get(i).id);
        }
        assertEquals(Arrays.asList("sheep.crypto", "mod.enc"), ids);
        Map<String, byte[]> entries = resolution.entriesFor("mod.enc");
        assertNotNull(entries);
        assertEquals(5, entries.size());
        assertNull(resolution.entriesFor("sheep.crypto"));
        assertNotNull(seen.get());
        assertEquals("mod.enc", seen.get().modId);
        assertEquals("1.0.0", seen.get().version);
        assertEquals("sheep-crypt-v1", seen.get().format);
        assertEquals("sheep.cipher/payload.zip", seen.get().archivePath);
        assertArrayEquals(archive, seen.get().archiveBytes);
        assertEquals("http://127.0.0.1:8099", seen.get().serverUrl);
        assertEquals("client-token", seen.get().clientToken);
        assertEquals("server-token", seen.get().expectedServerToken);
        assertEquals("server", seen.get().keyMode);

        Path gameRoot = tmp.resolve("game-root");
        write(gameRoot.resolve("game/Data.json"), "{A: 1, Keep: true}");
        write(gameRoot.resolve("game/languages/Bundle.properties"),
                "LANGUAGENAME = English\nNewGame = Base\nKeep = base\n");
        List<OverlayEngine.Source> sources = new ArrayList<OverlayEngine.Source>();
        sources.add(new OverlayEngine.Source("mod.enc", 0, entries));
        Path cacheDir = tmp.resolve("overlay-cache");
        OverlayEngine overlay = new OverlayEngine(gameRoot, cacheDir, sources, log);
        OverlayEngine.ResolvedFile secret = overlay.resolve("game/Encrypted.txt");
        assertTrue(secret.isInMemory());
        assertNull(secret.path, "protected resources must not be materialized to a plaintext path");
        assertEquals("decrypted-resource", new String(secret.readBytes(), StandardCharsets.UTF_8));
        OverlayEngine.ResolvedFile dataResolved = overlay.resolve("game/Data.json");
        assertTrue(dataResolved.isInMemory());
        String data = new String(dataResolved.readBytes(), StandardCharsets.UTF_8);
        assertTrue(data.contains("\"B\":2"), data);
        assertTrue(data.contains("\"Keep\":true"), data);
        OverlayEngine.ResolvedFile langResolved = overlay.resolve("game/languages/Bundle.properties");
        assertTrue(langResolved.isInMemory());
        String lang = new String(langResolved.readBytes(), StandardCharsets.UTF_8);
        assertTrue(lang.contains("Encrypted New Game"), lang);
        assertTrue(lang.contains("Keep = base"), lang);
        // The overlay cache directory must not contain any decrypted protected content.
        if (Files.isDirectory(cacheDir)) {
            java.util.stream.Stream<Path> walk = Files.walk(cacheDir);
            try {
                java.util.Iterator<Path> it = walk.iterator();
                while (it.hasNext()) {
                    Path file = it.next();
                    if (Files.isRegularFile(file)) {
                        String text = new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1);
                        assertFalse(text.contains("decrypted-resource"), "plaintext protected resource leaked to " + file);
                        assertFalse(text.contains("Encrypted New Game"), "plaintext protected language leaked to " + file);
                    }
                }
            } finally {
                walk.close();
            }
        }
        assertNull(overlay.resolve("mod.json"));
        assertNull(overlay.resolve("com/example/Main.class"));
        log.close();
    }

    @Test
    void failsClearlyWithoutDecryptorOnDecryptorErrorAndForEncryptedMixins() throws Exception {
        Path home = modHome("errors");
        outerJar(home, "encrypted.jar", "mod.enc", "");

        SheepLog log = new SheepLog(tmp.resolve("logs-no-handler"), "test", false);
        ModResolution noHandler = ModResolver.resolve(home, adapter(), ModConfig.defaults(), log);
        assertTrue(noHandler.ordered.isEmpty() || noHandler.errors.containsKey("mod.enc"));
        assertTrue(noHandler.errors.get("mod.enc").contains("requires installed decryptor mod 'sheep.crypto'"),
                noHandler.errors.toString());
        log.close();

        SheepLog log2 = new SheepLog(tmp.resolve("logs-error"), "test", false);
        EncryptedArchiveHandler failing = new EncryptedArchiveHandler() {
            @Override
            public Map<String, byte[]> decrypt(EncryptedArchiveRequest request) throws Exception {
                throw new Exception("client token rejected");
            }
        };
        ModResolution failed = ModResolver.resolve(home, adapter(), ModConfig.defaults(), log2, failing);
        assertTrue(failed.errors.get("mod.enc").contains("encrypted archive failed: client token rejected"),
                failed.errors.toString());
        log2.close();

        Path mixinHome = modHome("mixin");
        outerJar(mixinHome, "encrypted-mixin.jar", "mod.encmixin", "mixins:[{config:'x.mixins.json'}]");
        SheepLog log3 = new SheepLog(tmp.resolve("logs-mixin"), "test", false);
        final boolean[] called = {false};
        EncryptedArchiveHandler shouldNotRun = new EncryptedArchiveHandler() {
            @Override
            public Map<String, byte[]> decrypt(EncryptedArchiveRequest request) {
                called[0] = true;
                return Collections.emptyMap();
            }
        };
        ModResolution mixin = ModResolver.resolve(mixinHome, adapter(), ModConfig.defaults(), log3, shouldNotRun);
        assertFalse(called[0], "encrypted mixins must be rejected before decryption");
        assertTrue(mixin.errors.get("mod.encmixin").contains("do not support mixins"), mixin.errors.toString());
        log3.close();
    }
}
