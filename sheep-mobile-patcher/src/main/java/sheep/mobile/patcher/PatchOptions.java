package sheep.mobile.patcher;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Options for {@link ApkPatcher#patch}. */
public final class PatchOptions {
    public File output;
    public File keystore;
    public String storePass;
    public String keyAlias;
    public String modDir = "/storage/emulated/0/sheep-mod";
    /** Extra Android permissions to declare in the patched APK manifest (e.g. android.permission.CAMERA). */
    public final List<String> extraPermissions = new ArrayList<String>();
    public boolean dryRun;
    public boolean quiet;
}
