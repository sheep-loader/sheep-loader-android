package sheep.loader.fs;

import com.badlogic.gdx.Files.FileType;
import com.badlogic.gdx.files.FileHandle;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.Charset;

/** FileHandle backed by in-memory overlay bytes (never writes decrypted resources to plaintext disk). */
public final class OverlayFileHandle extends FileHandle {
    private final byte[] data;
    private final String logicalPath;

    private OverlayFileHandle(byte[] data, String logicalPath) {
        super(new File(logicalPath), FileType.Internal);
        this.data = data;
        this.logicalPath = logicalPath;
    }

    /** Wraps a resolved overlay entry; in-memory entries become memory-backed handles. */
    public static FileHandle wrap(OverlayEngine.ResolvedFile resolved, String logicalPath) {
        if (resolved == null) {
            return null;
        }
        if (resolved.data != null) {
            return new OverlayFileHandle(resolved.data.clone(), logicalPath);
        }
        return new FileHandle(resolved.path.toFile());
    }

    public boolean isInMemory() {
        return true;
    }

    @Override
    public String path() {
        return logicalPath;
    }

    @Override
    public String name() {
        int idx = Math.max(logicalPath.lastIndexOf('/'), logicalPath.lastIndexOf('\\'));
        return idx >= 0 ? logicalPath.substring(idx + 1) : logicalPath;
    }

    @Override
    public File file() {
        // Memory-backed resources deliberately have no plaintext file on disk.
        return new File(logicalPath);
    }

    @Override
    public InputStream read() {
        return new ByteArrayInputStream(data);
    }

    @Override
    public byte[] readBytes() {
        return data.clone();
    }

    @Override
    public Reader reader() {
        return new StringReader(new String(data, Charset.forName("UTF-8")));
    }

    @Override
    public Reader reader(String charset) {
        return new StringReader(new String(data, Charset.forName(charset)));
    }

    @Override
    public String readString() {
        return new String(data, Charset.forName("UTF-8"));
    }

    @Override
    public String readString(String charset) {
        return new String(data, Charset.forName(charset));
    }

    @Override
    public boolean exists() {
        return true;
    }

    @Override
    public boolean isDirectory() {
        return false;
    }

    @Override
    public long length() {
        return data.length;
    }

    @Override
    public long lastModified() {
        return System.currentTimeMillis();
    }
}
