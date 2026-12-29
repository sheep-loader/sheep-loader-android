package sheep.loader.crypto;

import java.util.Map;

/**
 * Runtime service implemented by the content decryptor mod ({@code sheep.crypto}).
 * The loader calls it before overlay construction and code validation so decrypted
 * entries behave like normal mod resources and classes.
 */
public interface EncryptedArchiveHandler {
    /**
     * Decrypts one encrypted mod archive and returns logical relative path -> plain bytes.
     * Throws on authentication, token, server, archive, or format errors.
     */
    Map<String, byte[]> decrypt(EncryptedArchiveRequest request) throws Exception;
}
