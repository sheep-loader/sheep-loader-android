package sheep.mobile.patcher;

import pxb.android.axml.AxmlReader;
import pxb.android.axml.AxmlVisitor;
import pxb.android.axml.AxmlWriter;
import pxb.android.axml.NodeVisitor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Binary AndroidManifest editor: adds the public mod-folder storage and network
 * permissions, optional extra mod permissions and {@code requestLegacyExternalStorage="true"}.
 * Uses pxb.android axml.
 */
final class ManifestPatcher {
    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    private static final int ATTR_NAME = 0x01010003;
    private static final int ATTR_MAX_SDK = 0x01010271;
    private static final int ATTR_REQUEST_LEGACY = 0x01010603;
    private static final Pattern PERMISSION_PATTERN = Pattern.compile("android\\.permission\\.[A-Z0-9_]+");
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

        Result(byte[] bytes, List<String> addedPermissions) {
            this.bytes = bytes;
            this.addedPermissions = addedPermissions;
        }
    }

    static Result patch(byte[] input) throws IOException {
        return patch(input, null);
    }

    static Result patch(byte[] input, List<String> extraPermissions) throws IOException {
        final Set<String> requested = new LinkedHashSet<String>(DEFAULT_PERMISSIONS);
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
        final Set<String> existing = new HashSet<String>();
        final boolean[] hasLegacy = {false};
        new AxmlReader(input).accept(new AxmlVisitor() {
            @Override public NodeVisitor child(String ns, String name) {
                if (!"manifest".equals(name)) {
                    return traversal();
                }
                return new NodeVisitor() {
                    @Override public NodeVisitor child(String ns2, String name2) {
                        if ("uses-permission".equals(name2)) {
                            return new NodeVisitor() {
                                @Override public void attr(String ns3, String n3, int res, int type, Object value) {
                                    if ("name".equals(n3) && value instanceof String) {
                                        existing.add((String) value);
                                    }
                                }
                                @Override public NodeVisitor child(String a, String b) {
                                    return this;
                                }
                            };
                        }
                        if ("application".equals(name2)) {
                            return new NodeVisitor() {
                                @Override public void attr(String ns3, String n3, int res, int type, Object value) {
                                    if ("requestLegacyExternalStorage".equals(n3)) {
                                        if (value instanceof Boolean) {
                                            hasLegacy[0] = (Boolean) value;
                                        } else if (value instanceof Number) {
                                            hasLegacy[0] = ((Number) value).intValue() != 0;
                                        }
                                    }
                                }
                                @Override public NodeVisitor child(String a, String b) {
                                    return this;
                                }
                            };
                        }
                        return traversal();
                    }
                };
            }
        });
        final List<String> toAdd = new ArrayList<String>();
        for (String permission : requested) {
            if (!existing.contains(permission)) {
                toAdd.add(permission);
            }
        }
        final List<String> added = new ArrayList<String>();
        final AxmlWriter writer = new AxmlWriter();
        final boolean[] hasLegacyFinal = hasLegacy;
        new AxmlReader(input).accept(new AxmlVisitor() {
            @Override public NodeVisitor child(String ns, String name) {
                final NodeVisitor rootOut = writer.child(ns, name);
                if (!"manifest".equals(name)) {
                    return new NodeVisitor(rootOut) {};
                }
                final boolean[] emitted = {false};
                return new NodeVisitor(rootOut) {
                    void emitPermissions() {
                        if (emitted[0]) {
                            return;
                        }
                        emitted[0] = true;
                        for (String perm : toAdd) {
                            NodeVisitor pv = rootOut.child(null, "uses-permission");
                            pv.attr(ANDROID_NS, "name", ATTR_NAME, NodeVisitor.TYPE_STRING, perm);
                            if (perm.endsWith("READ_EXTERNAL_STORAGE")) {
                                pv.attr(ANDROID_NS, "maxSdkVersion", ATTR_MAX_SDK, NodeVisitor.TYPE_FIRST_INT, Integer.valueOf(32));
                            } else if (perm.endsWith("WRITE_EXTERNAL_STORAGE")) {
                                pv.attr(ANDROID_NS, "maxSdkVersion", ATTR_MAX_SDK, NodeVisitor.TYPE_FIRST_INT, Integer.valueOf(29));
                            }
                            pv.end();
                            added.add(perm);
                        }
                    }

                    @Override public NodeVisitor child(String ns2, String name2) {
                        if ("application".equals(name2)) {
                            emitPermissions();
                            final NodeVisitor appOut = super.child(ns2, name2);
                            return new NodeVisitor(appOut) {
                                private boolean legacyAdded = false;
                                private void addLegacy() {
                                    if (hasLegacyFinal[0] || legacyAdded) {
                                        return;
                                    }
                                    legacyAdded = true;
                                    super.attr(ANDROID_NS, "requestLegacyExternalStorage", ATTR_REQUEST_LEGACY,
                                            NodeVisitor.TYPE_INT_BOOLEAN, Boolean.TRUE);
                                }
                                @Override public void attr(String ns3, String n3, int res, int type, Object value) {
                                    super.attr(ns3, n3, res, type, value);
                                    addLegacy();
                                }
                                @Override public NodeVisitor child(String ns3, String name3) {
                                    addLegacy();
                                    return new NodeVisitor(super.child(ns3, name3)) {};
                                }
                                @Override public void end() {
                                    addLegacy();
                                    super.end();
                                }
                            };
                        }
                        return new NodeVisitor(super.child(ns2, name2)) {};
                    }

                    @Override public void end() {
                        emitPermissions();
                        super.end();
                    }
                };
            }
        });
        return new Result(writer.toByteArray(), added);
    }

    private static NodeVisitor traversal() {
        return new NodeVisitor() {
            @Override public NodeVisitor child(String ns, String name) {
                return traversal();
            }
        };
    }
}
