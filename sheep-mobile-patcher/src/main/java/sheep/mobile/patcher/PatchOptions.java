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
    /** Additional generic method hook selectors (owner#method(descriptor)), repeatable via --hook. */
    public final List<String> genericHookSelectors = new ArrayList<String>();
    /** Optional JSON hook file (selector list or index with hook flags). */
    public File hookFile;
    /** When using an index hook file, select every method marked hookable. */
    public boolean hookAllHookable;
    /**
     * User acknowledgement that they own a legitimate copy of Age of History 3.
     * Required whenever the input APK still contains PairIP (before PairIP gates
     * are disabled or kept disabled); see {@link PairipPatcher#DISCLAIMER}.
     */
    public boolean ownLegitCopy;
    /** PairIP-only mode: disable PairIP and re-sign, without injecting the sheep runtime. */
    public boolean pairipOnly;
    public boolean dryRun;
    public boolean quiet;
}
