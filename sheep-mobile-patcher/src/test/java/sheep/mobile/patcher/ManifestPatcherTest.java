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
        Boolean legacy;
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
                                    }
                                }
                                @Override public NodeVisitor child(String a, String b) { return this; }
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
}
