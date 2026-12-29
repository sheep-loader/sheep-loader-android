package sheep.loader.crypto;

/** Request passed by the loader to the content decryptor mod for one encrypted mod archive. */
public final class EncryptedArchiveRequest {
    public final String modId;
    public final String version;
    public final String format;
    public final String archivePath;
    public final byte[] archiveBytes;
    public final String keyId;
    public final String keyMode;
    public final String wrappedKey;
    public final String ephemeralPublicKey;
    public final String keySalt;
    public final String serverUrl;
    public final String clientToken;
    public final String expectedServerToken;

    public EncryptedArchiveRequest(String modId, String version, String format, String archivePath,
                                   byte[] archiveBytes, String keyId, String serverUrl,
                                   String clientToken, String expectedServerToken) {
        this(modId, version, format, archivePath, archiveBytes, keyId, "server",
                null, null, null, serverUrl, clientToken, expectedServerToken);
    }

    public EncryptedArchiveRequest(String modId, String version, String format, String archivePath,
                                   byte[] archiveBytes, String keyId, String keyMode,
                                   String wrappedKey, String ephemeralPublicKey, String keySalt,
                                   String serverUrl, String clientToken, String expectedServerToken) {
        this.modId = modId;
        this.version = version;
        this.format = format;
        this.archivePath = archivePath;
        this.archiveBytes = archiveBytes;
        this.keyId = keyId;
        this.keyMode = keyMode;
        this.wrappedKey = wrappedKey;
        this.ephemeralPublicKey = ephemeralPublicKey;
        this.keySalt = keySalt;
        this.serverUrl = serverUrl;
        this.clientToken = clientToken;
        this.expectedServerToken = expectedServerToken;
    }
}
