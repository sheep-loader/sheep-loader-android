package sheep.loader.fs;

import com.badlogic.gdx.Files.FileType;
import com.badlogic.gdx.files.FileHandle;
import sheep.loader.util.FileUtil;

import java.io.BufferedInputStream;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileFilter;
import java.io.FilenameFilter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.Writer;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * File handle for paths touched by the overlay. It presents the union of the
 * original libGDX directory and mod virtual directories, while reads resolve
 * to the overlay winner. Mutating methods delegate to the original handle so
 * overlay/mod files are never modified by game writes.
 */
final class SheepFileHandle extends FileHandle {
    private final SheepFiles owner;
    private final OverlayEngine overlay;
    private final FileHandle delegate;
    private final String rel;

    SheepFileHandle(SheepFiles owner, FileHandle delegate, String rel) {
        super(delegate.file(), delegate.type());
        this.owner = owner;
        this.overlay = owner.overlay();
        this.delegate = delegate;
        this.rel = rel;
    }

    private OverlayEngine.ResolvedFile resolved() {
        return overlay.resolve(rel);
    }

    private static String join(String baseRel, String name) {
        if (name == null) {
            return null;
        }
        String normalizedName = name.replace('\\', '/');
        String combined = baseRel == null || baseRel.isEmpty() ? normalizedName : baseRel + "/" + normalizedName;
        return FileUtil.normalizeRelative(combined);
    }

    private static String parentRel(String rel) {
        int idx = rel.lastIndexOf('/');
        return idx <= 0 ? "" : rel.substring(0, idx);
    }

    @Override
    public String path() {
        return delegate.path();
    }

    @Override
    public String name() {
        return delegate.name();
    }

    @Override
    public String extension() {
        return delegate.extension();
    }

    @Override
    public String nameWithoutExtension() {
        return delegate.nameWithoutExtension();
    }

    @Override
    public String pathWithoutExtension() {
        return delegate.pathWithoutExtension();
    }

    @Override
    public FileType type() {
        return delegate.type();
    }

    @Override
    public File file() {
        OverlayEngine.ResolvedFile r = resolved();
        if (r != null) {
            if (r.path != null) {
                return r.path.toFile();
            }
            throw new UnsupportedOperationException("Overlay resource is memory-backed and has no plaintext file path: " + rel);
        }
        return delegate.file();
    }

    @Override
    public InputStream read() {
        OverlayEngine.ResolvedFile r = resolved();
        if (r != null) {
            if (r.data != null) {
                return new ByteArrayInputStream(r.data);
            }
            try {
                return Files.newInputStream(r.path);
            } catch (IOException e) {
                throw new RuntimeException("Unable to read overlay file " + rel + " (" + r.path + ")", e);
            }
        }
        return delegate.read();
    }

    @Override
    public BufferedInputStream read(int bufferSize) {
        return new BufferedInputStream(read(), bufferSize);
    }

    @Override
    public byte[] readBytes() {
        OverlayEngine.ResolvedFile r = resolved();
        if (r != null) {
            if (r.data != null) {
                return r.data.clone();
            }
            try {
                return Files.readAllBytes(r.path);
            } catch (IOException e) {
                throw new RuntimeException("Unable to read overlay file " + rel + " (" + r.path + ")", e);
            }
        }
        return delegate.readBytes();
    }

    @Override
    public boolean exists() {
        if (resolved() != null) {
            return true;
        }
        if (overlay.isVirtualDirectory(rel)) {
            return true;
        }
        return delegate.exists();
    }

    @Override
    public boolean isDirectory() {
        if (resolved() != null) {
            return false;
        }
        if (overlay.isVirtualDirectory(rel)) {
            return true;
        }
        return delegate.isDirectory();
    }

    @Override
    public long length() {
        OverlayEngine.ResolvedFile r = resolved();
        if (r != null) {
            return r.length();
        }
        if (overlay.isVirtualDirectory(rel)) {
            return 0L;
        }
        return delegate.length();
    }

    @Override
    public long lastModified() {
        OverlayEngine.ResolvedFile r = resolved();
        if (r != null) {
            if (r.data != null) {
                return System.currentTimeMillis();
            }
            try {
                return Files.getLastModifiedTime(r.path).toMillis();
            } catch (IOException e) {
                return 0L;
            }
        }
        if (overlay.isVirtualDirectory(rel)) {
            return 0L;
        }
        return delegate.lastModified();
    }

    @Override
    public FileHandle child(String name) {
        String childRel = join(rel, name);
        FileHandle childDelegate = delegate.child(name);
        if (childRel == null || childRel.isEmpty()) {
            return childDelegate;
        }
        return owner.wrap(childDelegate, childRel);
    }

    @Override
    public FileHandle sibling(String name) {
        String siblingRel = join(parentRel(rel), name);
        FileHandle siblingDelegate = delegate.sibling(name);
        if (siblingRel == null || siblingRel.isEmpty()) {
            return siblingDelegate;
        }
        return owner.wrap(siblingDelegate, siblingRel);
    }

    @Override
    public FileHandle parent() {
        FileHandle parentDelegate = delegate.parent();
        String parent = parentRel(rel);
        if (parent.isEmpty()) {
            return parentDelegate;
        }
        return owner.wrap(parentDelegate, parent);
    }

    @Override
    public FileHandle[] list() {
        return mergedList(null, null, null);
    }

    @Override
    public FileHandle[] list(FileFilter filter) {
        return mergedList(filter, null, null);
    }

    @Override
    public FileHandle[] list(FilenameFilter filter) {
        return mergedList(null, filter, null);
    }

    @Override
    public FileHandle[] list(String suffix) {
        return mergedList(null, null, suffix);
    }

    private FileHandle[] mergedList(FileFilter fileFilter, FilenameFilter nameFilter, String suffix) {
        Map<String, FileHandle> byName = new LinkedHashMap<String, FileHandle>();
        FileHandle[] baseChildren = new FileHandle[0];
        try {
            if (delegate.exists() && delegate.isDirectory()) {
                baseChildren = delegate.list();
            }
        } catch (RuntimeException ignored) {
            // A partially materialized virtual directory may not exist on disk.
        }
        for (FileHandle child : baseChildren) {
            String childRel = join(rel, child.name());
            FileHandle wrapped = (childRel == null || childRel.isEmpty()) ? child : owner.wrap(child, childRel);
            byName.put(child.name(), wrapped);
        }
        for (String name : overlay.virtualChildren(rel)) {
            if (byName.containsKey(name)) {
                continue;
            }
            String childRel = join(rel, name);
            FileHandle child = delegate.child(name);
            FileHandle wrapped = (childRel == null || childRel.isEmpty()) ? child : owner.wrap(child, childRel);
            byName.put(name, wrapped);
        }
        List<FileHandle> result = new ArrayList<FileHandle>();
        for (FileHandle child : byName.values()) {
            if (fileFilter != null && !fileFilter.accept(child.file())) {
                continue;
            }
            if (nameFilter != null && !nameFilter.accept(new File(rel), child.name())) {
                continue;
            }
            if (suffix != null) {
                String n = child.name();
                if (suffix.startsWith(".")) {
                    if (!n.endsWith(suffix)) {
                        continue;
                    }
                } else if (!n.endsWith("." + suffix)) {
                    continue;
                }
            }
            result.add(child);
        }
        return result.toArray(new FileHandle[0]);
    }

    // Writes always go to the original game location, never into mod files or the cache.
    @Override
    public OutputStream write(boolean append) {
        return delegate.write(append);
    }

    @Override
    public OutputStream write(boolean append, int bufferSize) {
        return delegate.write(append, bufferSize);
    }

    @Override
    public Writer writer(boolean append) {
        return delegate.writer(append);
    }

    @Override
    public Writer writer(boolean append, String charset) {
        return delegate.writer(append, charset);
    }

    @Override
    public void mkdirs() {
        delegate.mkdirs();
    }

    @Override
    public boolean delete() {
        return delegate.delete();
    }

    @Override
    public boolean deleteDirectory() {
        return delegate.deleteDirectory();
    }

    @Override
    public void emptyDirectory(boolean preserveTree) {
        delegate.emptyDirectory(preserveTree);
    }

    @Override
    public void moveTo(FileHandle dest) {
        delegate.moveTo(dest);
    }
}
