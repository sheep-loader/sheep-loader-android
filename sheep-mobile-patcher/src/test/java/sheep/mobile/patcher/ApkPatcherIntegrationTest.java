package sheep.mobile.patcher;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Opt-in integration test against a real user-supplied APK:
 * {@code mvn -pl sheep-mobile-patcher -am test -Dsheep.test.apk=/path/to/inner.apk}
 */
class ApkPatcherIntegrationTest {
    @TempDir
    Path tmp;

    @Test
    void patchesRealApkAndSignsIt() throws Exception {
        String apkPath = System.getProperty("sheep.test.apk");
        Assumptions.assumeTrue(apkPath != null && new File(apkPath).isFile(),
                "set -Dsheep.test.apk=<path to a legitimate AoH3 1.035 APK you own> to run");
        File input = new File(apkPath);
        PatchReport info = ApkPatcher.inspect(input);
        assertTrue(info.compatible(), info.toText());
        assertTrue(info.missingRequired.isEmpty(), info.toText());

        Path ks = tmp.resolve("test-keystore.p12");
        KeystoreManager.generate(ks.toFile(), "test-pass-123", "sheep-test");
        PatchOptions o = new PatchOptions();
        o.output = tmp.resolve("patched.apk").toFile();
        o.keystore = ks.toFile();
        o.storePass = "test-pass-123";
        o.keyAlias = "sheep-test";
        // The integration fixture may carry PairIP (active or already neutralized); the
        // operator must acknowledge ownership of a legitimate copy before PairIP is touched.
        o.ownLegitCopy = true;
        PatchReport r = ApkPatcher.patch(input, o);
        assertTrue(r.patched, r.toText());
        assertTrue(o.output.isFile());
        assertTrue(o.output.length() > 100 * 1024 * 1024L);
        assertFalse(r.certificateSha256.isEmpty());
        try (ZipFile z = new ZipFile(o.output)) {
            assertNotNull(z.getEntry(ApkPatcher.MARKER_ENTRY));
            assertNotNull(z.getEntry("classes2.dex"));
            assertNotNull(z.getEntry("AndroidManifest.xml"));
        }
        PatchReport again = ApkPatcher.inspect(o.output);
        assertTrue(again.alreadyPatched);
        if (!"absent".equals(again.pairip)) {
            assertEquals("neutralized", again.pairip, again.toText());
        }

        // Input must never be modified: patching it again is refused as already? No: input still has no marker.
        assertFalse(ApkPatcher.inspect(input).alreadyPatched);
    }
}
