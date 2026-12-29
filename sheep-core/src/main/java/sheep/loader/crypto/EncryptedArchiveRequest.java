package sheep.loader.crypto;

/** Request passed by the loader to the content decryptor mod for one encrypted mod archive. */
public final class EncryptedArchiveRequest {
    public final String modId;
    public final String version;
    public final String format;
    public final String archivePath;
    public final byte[] archiveBytes;
    public final String keyId;
    public final String serverUrl;
    public final String clientToken;
    public final String expectedServerToken;

    public EncryptedArchiveRequest(String modId, String version, String format, String archivePath,
                                   byte[] archiveBytes, String keyId, String serverUrl,
                                   String clientToken, String expectedServerToken) {
        this.modId = modId;
        this.version = version;
        this.format = format;
        this.archivePath = archivePath;
        this.archiveBytes = archiveBytes;
        this.keyId = keyId;
        this.serverUrl = serverUrl;
        this.clientToken = clientToken;
        this.expectedServerToken = expectedServerToken;
    }
}
