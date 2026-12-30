package sheep.mobile.patcher;

import java.util.ArrayList;
import java.util.List;

/** Result of inspecting or patching an APK. */
public final class PatchReport {
    public String inputPath;
    public String outputPath;
    public String packageName = "";
    public String versionName = "";
    public String versionCode = "";
    public int dexCount;
    public int classCount;
    public boolean alreadyPatched;
    /** "absent", "active" (Patching can neutralize it) or "neutralized". */
    public String pairip = "unknown";
    /** True when the classic AoH3 PairIP gates (SignatureCheck/VMRunner) were recognized. */
    public boolean pairipRecognized;
    /** PairIP gates that are still live in the input APK. */
    public final List<String> pairipActiveGates = new ArrayList<String>();
    public final List<String> hooksFound = new ArrayList<String>();
    public final List<String> missingRequired = new ArrayList<String>();
    public final List<String> missingOptional = new ArrayList<String>();
    public final List<String> notes = new ArrayList<String>();
    public final List<String> addedPermissions = new ArrayList<String>();
    public String runtimeDexName = "";
    public String keystorePath = "";
    public String certificateSha256 = "";
    public long outputSize;
    public long elapsedMs;
    public boolean patched;

    public boolean compatible() {
        // Active PairIP is patchable: patch() neutralizes it once the user acknowledges
        // ownership of a legitimate copy (--i-own-the-game). Unrecognized PairIP layouts
        // cannot be neutralized safely and are therefore reported as incompatible.
        if ("active".equals(pairip) && !pairipRecognized) {
            return false;
        }
        return missingRequired.isEmpty() && !alreadyPatched;
    }

    public String toText() {
        StringBuilder sb = new StringBuilder();
        sb.append("Sheep Mobile Patcher report\n");
        sb.append("  input: ").append(inputPath).append('\n');
        if (outputPath != null) {
            sb.append("  output: ").append(outputPath).append('\n');
        }
        sb.append("  package: ").append(packageName).append('\n');
        sb.append("  version: ").append(versionName).append(" (code ").append(versionCode).append(")\n");
        sb.append("  dex files: ").append(dexCount).append(", classes: ").append(classCount).append('\n');
        sb.append("  PairIP: ").append(pairip);
        if ("active".equals(pairip) && !pairipActiveGates.isEmpty()) {
            sb.append(" (live gates: ").append(pairipActiveGates).append(')');
        }
        sb.append('\n');
        sb.append("  already patched: ").append(alreadyPatched).append('\n');
        sb.append("  hooks: ").append(hooksFound.size()).append('/')
                .append(hooksFound.size() + missingRequired.size() + missingOptional.size())
                .append(" found, ").append(missingRequired.size()).append(" required missing, ")
                .append(missingOptional.size()).append(" optional missing\n");
        for (String s : missingRequired) {
            sb.append("    [MISSING REQUIRED] ").append(s).append('\n');
        }
        for (String s : missingOptional) {
            sb.append("    [missing optional] ").append(s).append('\n');
        }
        for (String s : notes) {
            sb.append("    [note] ").append(s).append('\n');
        }
        if (!addedPermissions.isEmpty()) {
            sb.append("  added permissions: ").append(addedPermissions).append('\n');
        }
        if (runtimeDexName != null && !runtimeDexName.isEmpty()) {
            sb.append("  runtime dex: ").append(runtimeDexName).append('\n');
        }
        if (keystorePath != null && !keystorePath.isEmpty()) {
            sb.append("  keystore: ").append(keystorePath).append('\n');
        }
        if (certificateSha256 != null && !certificateSha256.isEmpty()) {
            sb.append("  certificate SHA-256: ").append(certificateSha256).append('\n');
        }
        if (patched) {
            sb.append("  output size: ").append(outputSize).append(" bytes; elapsed ").append(elapsedMs).append(" ms\n");
            sb.append("  compatible: ").append(compatible()).append('\n');
        }
        return sb.toString();
    }
}
