package sheep.mobile;

import java.io.File;
import java.util.List;

/** Platform services needed by the mobile runtime; AndroidPlatform is the on-device implementation. */
public interface MobilePlatform {
    File modDir();

    boolean hasStoragePermission(Object activity);

    void requestStoragePermission(Object activity);

    void toast(Object activity, String message);

    void logcat(String level, String message);

    /** True when the permission is currently granted to this app. */
    default boolean hasPermission(Object activity, String permission) {
        return false;
    }

    /** True when the patched APK manifest declares the permission. */
    default boolean isPermissionDeclared(Object activity, String permission) {
        return true;
    }

    /** Requests the given runtime permissions through the game Activity. */
    default void requestPermissions(Object activity, String[] permissions) {
    }

    /** Loads the given DEX byte arrays and returns a class loader whose parent is {@code parent}. */
    ClassLoader loadDex(String modId, List<byte[]> dexFiles, ClassLoader parent) throws Exception;
}
