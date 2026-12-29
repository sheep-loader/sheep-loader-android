package sheep.loader.api;

import java.nio.file.Path;
import java.util.List;

/** Services exposed by the loader to one mod initializer. */
public interface LoaderContext {
    ModInfo mod();

    SheepLogger logger();

    /** Writable per-mod configuration directory under {@code sheep-mod/.sheep/config/<modId>}. */
    Path configDir();

    /**
     * True when called on the game main/render thread. Implementations may
     * conservatively return true when thread tracking is unavailable.
     */
    default boolean isMainThread() {
        return true;
    }

    /**
     * Reads a resource from this mod's own jar/directory, isolated from other
     * code mods that share the system classloader. Returns null when absent.
     * Relative paths only; path traversal is rejected.
     */
    default byte[] readResource(String relativePath) throws java.io.IOException {
        return null;
    }

    /** True when this mod contains the given resource. */
    default boolean hasResource(String relativePath) {
        try {
            return readResource(relativePath) != null;
        } catch (java.io.IOException e) {
            return false;
        }
    }

    /**
     * True when this mod declared {@code embeddedCode} for the current platform
     * in {@code mod.json} (PC: {@code jar}; Android: {@code dex}).
     */
    default boolean hasEmbeddedCode() {
        return false;
    }

    /**
     * Runs the embedded jar (PC) or dex (Android) explicitly declared in
     * {@code mod.json} on demand via {@code embeddedCode.entry}/{@code method}.
     * The loader never runs it automatically. Returns the invoked static
     * method's result (null for void) and throws when the capability was not
     * declared, the file is missing, or invocation fails. Must only be called by
     * the owning mod when it actually needs the payload.
     */
    default Object runEmbeddedCode(String... args) throws Exception {
        throw new UnsupportedOperationException("embeddedCode is not declared by this mod or is unavailable on this platform");
    }

    LoaderInfo loader();

    /**
     * Rebuilds the data/resource/language overlay from the current sheep-mod
     * contents (dev hot reload). Returns true when the runtime supports it.
     */
    default boolean reloadData() {
        return false;
    }

    /** True when dev mode is enabled ({@code -Dsheep.dev=true} / {@code SHEEP_DEV=1}). */
    default boolean isDevMode() {
        return false;
    }

    /** Runs a task on the game main/render thread; runs immediately if already on it. */
    void runOnMainThread(Runnable task);

    boolean isModLoaded(String id);

    /** Returns metadata for an enabled mod, or null. */
    ModInfo modInfo(String id);

    /** Metadata of all enabled mods in load order. */
    List<ModInfo> loadedMods();
}
