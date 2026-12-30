package sheep.mobile.patcher;

import pxb.android.axml.AxmlReader;
import pxb.android.axml.AxmlVisitor;
import pxb.android.axml.AxmlWriter;
import pxb.android.axml.NodeVisitor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Binary AndroidManifest editor built on a small in-memory node tree (pxb.android axml).
 *
 * <p>For normal patching it adds the public mod-folder storage and network permissions,
 * optional extra mod permissions and {@code requestLegacyExternalStorage="true"}.
 * For every APK it removes PairIP manifest gates ({@code com.android.vending.CHECK_LICENSE},
 * any {@code com.pairip.*} components/meta-data) and, when requested, replaces the
 * {@code com.pairip.application.Application} shell with the given class. Setting
 * {@code addModPermissions=false} performs only the PairIP cleanup and leaves the
 * rest of the manifest (permissions, application class) untouched.
 */
final class ManifestPatcher {
    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    private static final int ATTR_NAME = 0x01010003;
    private static final int ATTR_MAX_SDK = 0x01010271;
    private static final int ATTR_REQUEST_LEGACY = 0x01010603;
    private static final Pattern PERMISSION_PATTERN = Pattern.compile("android\\.permission\\.[A-Z0-9_]+");
    private static final String PAIRIP_APPLICATION = "com.pairip.application.Application";
    private static final String PAIRIP_PREFIX = "com.pairip.";
    private static final String CHECK_LICENSE = "com.android.vending.CHECK_LICENSE";
    private static final Set<String> PAIRIP_COMPONENT_TAGS = new HashSet<String>(Arrays.asList(
            "activity", "activity-alias", "service", "receiver", "provider", "meta-data", "uses-library"));
    /** Normal permissions granted at install time that embedded-code mods commonly declare. */
    private static final List<String> DEFAULT_PERMISSIONS = Arrays.asList(
            "android.permission.MANAGE_EXTERNAL_STORAGE",
            "android.permission.READ_EXTERNAL_STORAGE",
            "android.permission.WRITE_EXTERNAL_STORAGE",
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE");

    private ManifestPatcher() {
    }

    static final class Result {
        final byte[] bytes;
        final List<String> addedPermissions;
        /** Manifest entries removed while cleaning up PairIP, e.g. {@code uses-permission:com.android.vending.CHECK_LICENSE}. */
        final List<String> removedPairip;

        Result(byte[] bytes, List<String> addedPermissions, List<String> removedPairip) {
            this.bytes = bytes;
            this.addedPermissions = addedPermissions;
            this.removedPairip = removedPairip;
        }
    }

    private static final class Attr {
        final String ns;
        final String name;
        final int res;
        final int type;
        Object value;

        Attr(String ns, String name, int res, int type, Object value) {
            this.ns = ns;
            this.name = name;
            this.res = res;
            this.type = type;
            this.value = value;
        }
    }

    private static final class Node {
        final String ns;
        final String name;
        final List<Attr> attrs = new ArrayList<Attr>();
        final List<Node> children = new ArrayList<Node>();

        Node(String ns, String name) {
            this.ns = ns;
            this.name = name;
        }
    }

    static Result patch(byte[] input) throws IOException {
        return patch(input, null, null, true);
    }

    static Result patch(byte[] input, List<String> extraPermissions) throws IOException {
        return patch(input, extraPermissions, null, true);
    }

    static Result patch(byte[] input, List<String> extraPermissions, String pairipApplicationReplacement) throws IOException {
        return patch(input, extraPermissions, pairipApplicationReplacement, true);
    }

    /**
     * @param extraPermissions                optional extra {@code android.permission.*} entries (normal mode)
     * @param pairipApplicationReplacement    replacement for {@code application@android:name} when it equals
     *                                        {@code com.pairip.application.Application}; null keeps it
     * @param addModPermissions               when false, only PairIP cleanup is performed
     */
    static Result patch(byte[] input, List<String> extraPermissions, String pairipApplicationReplacement,
                        boolean addModPermissions) throws IOException {
        final Set<String> requested = new LinkedHashSet<String>();
        if (addModPermissions) {
            requested.addAll(DEFAULT_PERMISSIONS);
            if (extraPermissions != null) {
                for (String raw : extraPermissions) {
                    if (raw == null) {
                        continue;
                    }
                    String permission = raw.trim();
                    if (!PERMISSION_PATTERN.matcher(permission).matches()) {
                        throw new IllegalArgumentException("invalid Android permission '" + raw
                                + "' (expected android.permission.NAME)");
                    }
                    requested.add(permission);
                }
            }
        }

        Node manifest = parse(input);
        if (manifest == null) {
            throw new IOException("AndroidManifest.xml has no root element");
        }
        List<String> removed = new ArrayList<String>();

        // Existing permissions (collected before PairIP entries are stripped).
        Set<String> existing = new HashSet<String>();
        for (Node child : manifest.children) {
            if ("uses-permission".equals(child.name)) {
                String perm = androidName(child);
                if (perm != null) {
                    existing.add(perm);
                }
            }
        }
        // Strip PairIP licence permission entries from <manifest>.
        Iterator<Node> rootIt = manifest.children.iterator();
        while (rootIt.hasNext()) {
            Node child = rootIt.next();
            if (!"uses-permission".equals(child.name)) {
                continue;
            }
            String perm = androidName(child);
            if (perm != null && (CHECK_LICENSE.equals(perm) || perm.startsWith(PAIRIP_PREFIX))) {
                rootIt.remove();
                removed.add("uses-permission:" + perm);
            }
        }

        Node application = null;
        for (Node child : manifest.children) {
            if ("application".equals(child.name)) {
                application = child;
                break;
            }
        }
        if (application != null) {
            Attr appName = findAndroidAttr(application, "name");
            if (appName != null && appName.value instanceof String
                    && PAIRIP_APPLICATION.equals(appName.value)
                    && pairipApplicationReplacement != null) {
                appName.value = pairipApplicationReplacement;
            }
            // Strip PairIP components/providers/activities/meta-data.
            Iterator<Node> appIt = application.children.iterator();
            while (appIt.hasNext()) {
                Node child = appIt.next();
                if (!PAIRIP_COMPONENT_TAGS.contains(child.name)) {
                    continue;
                }
                String name = androidName(child);
                if (name != null && name.startsWith(PAIRIP_PREFIX)) {
                    appIt.remove();
                    removed.add(child.name + ":" + name);
                }
            }
        }

        List<String> added = new ArrayList<String>();
        if (addModPermissions) {
            int insertAt = application == null ? -1 : manifest.children.indexOf(application);
            for (String perm : requested) {
                if (existing.contains(perm)) {
                    continue;
                }
                Node node = new Node(null, "uses-permission");
                node.attrs.add(new Attr(ANDROID_NS, "name", ATTR_NAME, NodeVisitor.TYPE_STRING, perm));
                if (perm.endsWith("READ_EXTERNAL_STORAGE")) {
                    node.attrs.add(new Attr(ANDROID_NS, "maxSdkVersion", ATTR_MAX_SDK,
                            NodeVisitor.TYPE_FIRST_INT, Integer.valueOf(32)));
                } else if (perm.endsWith("WRITE_EXTERNAL_STORAGE")) {
                    node.attrs.add(new Attr(ANDROID_NS, "maxSdkVersion", ATTR_MAX_SDK,
                            NodeVisitor.TYPE_FIRST_INT, Integer.valueOf(29)));
                }
                if (insertAt >= 0) {
                    manifest.children.add(insertAt++, node);
                } else {
                    manifest.children.add(node);
                }
                added.add(perm);
            }
            if (application != null && findAndroidAttr(application, "requestLegacyExternalStorage") == null) {
                application.attrs.add(new Attr(ANDROID_NS, "requestLegacyExternalStorage", ATTR_REQUEST_LEGACY,
                        NodeVisitor.TYPE_INT_BOOLEAN, Boolean.TRUE));
            }
        }

        AxmlWriter writer = new AxmlWriter();
        writeNode(manifest, writer, true);
        return new Result(writer.toByteArray(), added, removed);
    }

    // ------------------------------------------------------------------
    // AXML tree <-> nodes
    // ------------------------------------------------------------------

    private static Node parse(byte[] input) throws IOException {
        final List<Node> roots = new ArrayList<Node>();
        new AxmlReader(input).accept(new AxmlVisitor() {
            @Override public NodeVisitor child(String ns, String name) {
                Node node = new Node(ns, name);
                roots.add(node);
                return nodeVisitor(node);
            }
        });
        return roots.isEmpty() ? null : roots.get(0);
    }

    private static NodeVisitor nodeVisitor(final Node node) {
        return new NodeVisitor() {
            @Override public void attr(String ns, String name, int res, int type, Object value) {
                node.attrs.add(new Attr(ns, name, res, type, value));
            }

            @Override public NodeVisitor child(String ns, String name) {
                Node child = new Node(ns, name);
                node.children.add(child);
                return nodeVisitor(child);
            }
        };
    }

    private static void writeNode(Node node, NodeVisitor parent, boolean root) {
        NodeVisitor out = root ? ((AxmlWriter) parent).child(node.ns, node.name) : parent.child(node.ns, node.name);
        for (Attr a : node.attrs) {
            out.attr(a.ns, a.name, a.res, a.type, a.value);
        }
        for (Node child : node.children) {
            writeNode(child, out, false);
        }
        out.end();
    }

    private static Attr findAndroidAttr(Node node, String name) {
        for (Attr a : node.attrs) {
            if (name.equals(a.name) && (ANDROID_NS.equals(a.ns) || a.ns == null)) {
                return a;
            }
        }
        return null;
    }

    private static String androidName(Node node) {
        Attr a = findAndroidAttr(node, "name");
        return a != null && a.value instanceof String ? (String) a.value : null;
    }
}
