package sheep.loader.api;

import java.nio.file.Path;

/** Immutable metadata of an enabled mod. */
public final class ModInfo {
    private final String id;
    private final String name;
    private final String version;
    private final Path source;
    private final boolean archive;
    private final boolean rainfall;

    public ModInfo(String id, String name, String version, Path source, boolean archive) {
        this(id, name, version, source, archive, false);
    }

    public ModInfo(String id, String name, String version, Path source, boolean archive, boolean rainfall) {
        this.id = id;
        this.name = name;
        this.version = version;
        this.source = source;
        this.archive = archive;
        this.rainfall = rainfall;
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public String version() {
        return version;
    }

    /** Mod jar file, or the mod directory for folder mods. */
    public Path source() {
        return source;
    }

    public boolean archive() {
        return archive;
    }

    /** Optional metadata flag used by the hidden 8218 easter egg; normally false. */
    public boolean rainfall() {
        return rainfall;
    }
}
