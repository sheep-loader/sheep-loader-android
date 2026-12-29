package sheep.crypto.runtime;

import sheep.loader.crypto.EncryptedArchiveHandler;
import sheep.loader.crypto.EncryptedArchiveRequest;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Test stand-in for the real decryptor mod provider; returns deterministic decrypted entries. */
public final class CryptoProvider implements EncryptedArchiveHandler {
    public static volatile EncryptedArchiveRequest lastRequest;

    public CryptoProvider() {
    }

    @Override
    public Map<String, byte[]> decrypt(EncryptedArchiveRequest request) {
        lastRequest = request;
        Map<String, byte[]> entries = new LinkedHashMap<String, byte[]>();
        entries.put("mod.json", "{\"id\":\"demo.encrypted\"}".getBytes(StandardCharsets.UTF_8));
        entries.put("classes.dex", "dex-placeholder".getBytes(StandardCharsets.ISO_8859_1));
        entries.put("game/Encrypted.txt", "encrypted-overlay-resource".getBytes(StandardCharsets.UTF_8));
        entries.put("sheep-info.txt", "decrypted-extra-resource".getBytes(StandardCharsets.UTF_8));
        return entries;
    }
}
