package sheep.mobile.patcher;

import org.junit.jupiter.api.Test;
import pxb.android.axml.AxmlReader;
import pxb.android.axml.AxmlVisitor;
import pxb.android.axml.AxmlWriter;
import pxb.android.axml.NodeVisitor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ManifestPatcherTest {
    private static byte[] minimalManifest() throws Exception {
        AxmlWriter w = new AxmlWriter();
        NodeVisitor manifest = w.child(null, "manifest");
        manifest.attr(null, "package", -1, NodeVisitor.TYPE_STRING, "test.pkg");
        NodeVisitor app = manifest.child(null, "application");
        app.attr("http://schemas.android.com/apk/res/android", "allowBackup", 0x01010280, NodeVisitor.TYPE_INT_BOOLEAN, Boolean.TRUE);
        app.end();
        manifest.end();
        return w.toByteArray();
    }

    private static final class Parsed {
        final List<String> permissions = new ArrayList<String>();
        final Map<String, String> maxSdk = new HashMap<String, String>();
        final List<String> components = new ArrayList<String>();
        Boolean legacy;
        String applicationName;
    }

    private static Parsed parse(byte[] axml) throws Exception {
        final Parsed p = new Parsed();
        new AxmlReader(axml).accept(new AxmlVisitor() {
            @Override public NodeVisitor child(String ns, String name) {
                return new NodeVisitor() {
                    @Override public NodeVisitor child(String ns2, String name2) {
                        if ("uses-permission".equals(name2)) {
                            return new NodeVisitor() {
                                String perm;
                                @Override public void attr(String ns3, String n3, int res, int type, Object value) {
                                    if ("name".equals(n3)) {
                                        perm = String.valueOf(value);
                                        p.permissions.add(perm);
                                    } else if ("maxSdkVersion".equals(n3) && perm != null) {
                                        p.maxSdk.put(perm, String.valueOf(value));
                                    }
                                }
                                @Override public NodeVisitor child(String a, String b) { return this; }
                            };
                        }
                        if ("application".equals(name2)) {
                            return new NodeVisitor() {
                                @Override public void attr(String ns3, String n3, int res, int type, Object value) {
                                    if ("requestLegacyExternalStorage".equals(n3)) {
                                        p.legacy = Boolean.TRUE.equals(value);
                                    } else if ("name".equals(n3)) {
                                        p.applicationName = String.valueOf(value);
                                    }
                                }
                                @Override public NodeVisitor child(String a, final String b) {
                                    return new NodeVisitor() {
                                        @Override public void attr(String ns4, String n4, int res, int type, Object value) {
                                            if ("name".equals(n4)) {
                                                p.components.add(b + ":" + value);
                                            }
                                        }
                                        @Override public NodeVisitor child(String c, String d) { return new NodeVisitor() {}; }
                                    };
                                }
                            };
                        }
                        return new NodeVisitor() {
                            @Override public NodeVisitor child(String a, String b) { return this; }
                        };
                    }
                };
            }
        });
        return p;
    }

    @Test
    void addsStorageNetworkPermissionsAndLegacyFlagIdempotently() throws Exception {
        byte[] in = minimalManifest();
        ManifestPatcher.Result r1 = ManifestPatcher.patch(in);
        assertEquals(5, r1.addedPermissions.size());
        assertTrue(r1.addedPermissions.contains("android.permission.MANAGE_EXTERNAL_STORAGE"));
        assertTrue(r1.addedPermissions.contains("android.permission.INTERNET"));
        assertTrue(r1.addedPermissions.contains("android.permission.ACCESS_NETWORK_STATE"));
        Parsed p = parse(r1.bytes);
        assertTrue(p.permissions.contains("android.permission.MANAGE_EXTERNAL_STORAGE"), p.permissions.toString());
        assertTrue(p.permissions.contains("android.permission.INTERNET"), p.permissions.toString());
        assertEquals("32", p.maxSdk.get("android.permission.READ_EXTERNAL_STORAGE"));
        assertEquals("29", p.maxSdk.get("android.permission.WRITE_EXTERNAL_STORAGE"));
        assertEquals(Boolean.TRUE, p.legacy);

        ManifestPatcher.Result r2 = ManifestPatcher.patch(r1.bytes);
        assertTrue(r2.addedPermissions.isEmpty(), "second pass must not duplicate permissions");
        Parsed p2 = parse(r2.bytes);
        assertEquals(5, p2.permissions.size(), p2.permissions.toString());
        assertEquals(Boolean.TRUE, p2.legacy);
    }

    @Test
    void addsExtraPermissionsOnceAndRejectsInvalidNames() throws Exception {
        byte[] in = minimalManifest();
        ManifestPatcher.Result r = ManifestPatcher.patch(in,
                Arrays.asList("android.permission.CAMERA", "android.permission.INTERNET", "android.permission.CAMERA"));
        assertTrue(r.addedPermissions.contains("android.permission.CAMERA"));
        Parsed p = parse(r.bytes);
        long cameraCount = 0;
        for (String permission : p.permissions) {
            if ("android.permission.CAMERA".equals(permission)) {
                cameraCount++;
            }
        }
        assertEquals(1, cameraCount, p.permissions.toString());
        assertEquals(6, p.permissions.size(), p.permissions.toString());
        assertThrows(IllegalArgumentException.class,
                () -> ManifestPatcher.patch(in, Arrays.asList("not.an.android.permission")));
    }

    @Test
    void keepsExistingPermissions() throws Exception {
        AxmlWriter w = new AxmlWriter();
        NodeVisitor manifest = w.child(null, "manifest");
        NodeVisitor perm = manifest.child(null, "uses-permission");
        perm.attr("http://schemas.android.com/apk/res/android", "name", 0x01010003, NodeVisitor.TYPE_STRING,
                "android.permission.MANAGE_EXTERNAL_STORAGE");
        perm.end();
        NodeVisitor app = manifest.child(null, "application");
        app.attr("http://schemas.android.com/apk/res/android", "requestLegacyExternalStorage", 0x01010603,
                NodeVisitor.TYPE_INT_BOOLEAN, Boolean.TRUE);
        app.end();
        manifest.end();
        byte[] in = w.toByteArray();
        ManifestPatcher.Result r = ManifestPatcher.patch(in);
        assertFalse(r.addedPermissions.contains("android.permission.MANAGE_EXTERNAL_STORAGE"));
        assertEquals(4, r.addedPermissions.size());
        Parsed p = parse(r.bytes);
        long manageCount = 0;
        for (String s : p.permissions) {
            if ("android.permission.MANAGE_EXTERNAL_STORAGE".equals(s)) {
                manageCount++;
            }
        }
        assertEquals(1, manageCount);
        assertEquals(Boolean.TRUE, p.legacy);
    }

    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    private static byte[] pairipManifest() throws Exception {
        AxmlWriter w = new AxmlWriter();
        NodeVisitor manifest = w.child(null, "manifest");
        manifest.attr(null, "package", -1, NodeVisitor.TYPE_STRING, "age.of.history3.lukasz.jakowski");
        NodeVisitor check = manifest.child(null, "uses-permission");
        check.attr(ANDROID_NS, "name", 0x01010003, NodeVisitor.TYPE_STRING, "com.android.vending.CHECK_LICENSE");
        check.end();
        NodeVisitor camera = manifest.child(null, "uses-permission");
        camera.attr(ANDROID_NS, "name", 0x01010003, NodeVisitor.TYPE_STRING, "android.permission.CAMERA");
        camera.end();
        NodeVisitor app = manifest.child(null, "application");
        app.attr(ANDROID_NS, "name", 0x01010003, NodeVisitor.TYPE_STRING, "com.pairip.application.Application");
        app.attr(ANDROID_NS, "allowBackup", 0x01010280, NodeVisitor.TYPE_INT_BOOLEAN, Boolean.TRUE);
        NodeVisitor licenseActivity = app.child(null, "activity");
        licenseActivity.attr(ANDROID_NS, "name", 0x01010003, NodeVisitor.TYPE_STRING, "com.pairip.licensecheck.LicenseActivity");
        licenseActivity.end();
        NodeVisitor licenseProvider = app.child(null, "provider");
        licenseProvider.attr(ANDROID_NS, "name", 0x01010003, NodeVisitor.TYPE_STRING, "com.pairip.licensecheck.LicenseContentProvider");
        licenseProvider.attr(ANDROID_NS, "authorities", 0x01010018, NodeVisitor.TYPE_STRING, "age.of.history3.lukasz.jakowski.pairip");
        licenseProvider.end();
        NodeVisitor meta = app.child(null, "meta-data");
        meta.attr(ANDROID_NS, "name", 0x01010003, NodeVisitor.TYPE_STRING, "com.pairip.flag");
        meta.attr(ANDROID_NS, "value", 0x01010024, NodeVisitor.TYPE_STRING, "true");
        meta.end();
        NodeVisitor realActivity = app.child(null, "activity");
        realActivity.attr(ANDROID_NS, "name", 0x01010003, NodeVisitor.TYPE_STRING, "aoc.kingdoms.lukasz.jakowski.AndroidLauncher");
        realActivity.attr(ANDROID_NS, "exported", 0x01010010, NodeVisitor.TYPE_INT_BOOLEAN, Boolean.TRUE);
        realActivity.end();
        app.end();
        manifest.end();
        return w.toByteArray();
    }

    @Test
    void stripsPairipManifestGatesAndKeepsShellOrReplacesIt() throws Exception {
        byte[] in = pairipManifest();

        // Normal patch mode, keeping the PairIP shell (it carries the string vault).
        ManifestPatcher.Result keep = ManifestPatcher.patch(in);
        Parsed kp = parse(keep.bytes);
        assertFalse(kp.permissions.contains("com.android.vending.CHECK_LICENSE"), kp.permissions.toString());
        assertTrue(kp.permissions.contains("android.permission.CAMERA"), kp.permissions.toString());
        assertTrue(kp.permissions.contains("android.permission.MANAGE_EXTERNAL_STORAGE"), kp.permissions.toString());
        assertEquals("com.pairip.application.Application", kp.applicationName);
        assertEquals(java.util.Arrays.asList("activity:aoc.kingdoms.lukasz.jakowski.AndroidLauncher"), kp.components);
        assertEquals(Boolean.TRUE, kp.legacy);
        assertTrue(keep.removedPairip.contains("uses-permission:com.android.vending.CHECK_LICENSE"), keep.removedPairip.toString());
        assertTrue(keep.removedPairip.contains("activity:com.pairip.licensecheck.LicenseActivity"), keep.removedPairip.toString());
        assertTrue(keep.removedPairip.contains("provider:com.pairip.licensecheck.LicenseContentProvider"), keep.removedPairip.toString());
        assertTrue(keep.removedPairip.contains("meta-data:com.pairip.flag"), keep.removedPairip.toString());

        // Shell replacement mode (thin shell without string vault).
        ManifestPatcher.Result replaced = ManifestPatcher.patch(in, null, "android.app.Application");
        Parsed rp = parse(replaced.bytes);
        assertEquals("android.app.Application", rp.applicationName);
        assertEquals(java.util.Arrays.asList("activity:aoc.kingdoms.lukasz.jakowski.AndroidLauncher"), rp.components);
        assertFalse(rp.permissions.contains("com.android.vending.CHECK_LICENSE"));
        assertTrue(rp.permissions.contains("android.permission.MANAGE_EXTERNAL_STORAGE"));

        // PairIP-only mode: cleanup without adding mod permissions or legacy storage flag.
        ManifestPatcher.Result only = ManifestPatcher.patch(in, null, null, false);
        Parsed op = parse(only.bytes);
        assertTrue(only.addedPermissions.isEmpty());
        assertEquals(java.util.Arrays.asList("android.permission.CAMERA"), op.permissions);
        assertNull(op.legacy);
        assertEquals("com.pairip.application.Application", op.applicationName);
        assertEquals(4, only.removedPairip.size(), only.removedPairip.toString());
    }
}
