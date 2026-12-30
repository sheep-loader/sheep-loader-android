package sheep.mobile.patcher;

import sheep.loader.json.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Descriptor-selectable generic method hook target (owner#method(descriptor)). */
final class GenericHookSpec {
    final String owner; // internal name using '/'
    final String method;
    final String desc;
    final String key;
    final boolean optional;

    GenericHookSpec(String owner, String method, String desc) {
        this(owner, method, desc, false);
    }

    GenericHookSpec(String owner, String method, String desc, boolean optional) {
        if (owner == null || owner.trim().isEmpty()) throw new IllegalArgumentException("hook owner is required");
        if (method == null || method.trim().isEmpty()) throw new IllegalArgumentException("hook method is required");
        if (desc == null || !desc.startsWith("(") || desc.indexOf(')') < 0) {
            throw new IllegalArgumentException("invalid hook descriptor: " + desc);
        }
        String o = owner.trim().replace('.', '/').replace('\\', '/');
        while (o.startsWith("/")) o = o.substring(1);
        if (o.startsWith("L") && o.endsWith(";")) o = o.substring(1, o.length() - 1);
        this.owner = o;
        this.method = method.trim();
        this.desc = desc.trim();
        if ("<init>".equals(this.method) || "<clinit>".equals(this.method)) {
            throw new IllegalArgumentException("constructors and static initializers are not hookable: " + this.method);
        }
        this.key = this.owner + "#" + this.method + this.desc;
        this.optional = optional;
    }

    static GenericHookSpec parseSelector(String selector) {
        return parseSelector(selector, false);
    }

    static GenericHookSpec parseOptionalSelector(String selector) {
        return parseSelector(selector, true);
    }

    private static GenericHookSpec parseSelector(String selector, boolean optional) {
        if (selector == null) throw new IllegalArgumentException("hook selector is required");
        String s = selector.trim();
        int hash = s.indexOf('#');
        if (hash <= 0) throw new IllegalArgumentException("hook selector must be owner#method(descriptor): " + selector);
        String owner = s.substring(0, hash);
        String rest = s.substring(hash + 1);
        int paren = rest.indexOf('(');
        if (paren <= 0) throw new IllegalArgumentException("invalid hook selector: " + selector);
        return new GenericHookSpec(owner, rest.substring(0, paren), rest.substring(paren), optional);
    }

    String signature() {
        return owner.replace('/', '.') + "#" + method + desc;
    }

    /**
     * Collects selectors from explicit --hook options and an optional JSON hook/index file.
     * Supported JSON: ["selector"], {"hooks": ["selector"]}, or index JSON with
     * classes[].methods where entries have "hook": true (or all "hookable": true when
     * allHookable is set).
     */
    static List<GenericHookSpec> collect(PatchOptions options) throws PatchException {
        Map<String, GenericHookSpec> out = new LinkedHashMap<String, GenericHookSpec>();
        if (options == null) return new ArrayList<GenericHookSpec>();
        for (String selector : options.genericHookSelectors) {
            try {
                add(out, parseSelector(selector));
            } catch (IllegalArgumentException e) {
                throw new PatchException(e.getMessage(), e);
            }
        }
        if (options.hookFile != null) {
            Object parsed;
            try {
                String text = new String(Files.readAllBytes(options.hookFile.toPath()), StandardCharsets.UTF_8);
                parsed = Json.parse(text);
            } catch (IOException e) {
                throw new PatchException("unable to read hook file " + options.hookFile + ": " + e.getMessage(), e);
            } catch (RuntimeException e) {
                throw new PatchException("invalid hook file " + options.hookFile + ": " + e.getMessage(), e);
            }
            collectJson(out, parsed, options.hookAllHookable);
        }
        return new ArrayList<GenericHookSpec>(out.values());
    }

    private static void add(Map<String, GenericHookSpec> out, GenericHookSpec spec) {
        if (!out.containsKey(spec.key)) {
            out.put(spec.key, spec);
        }
    }

    private static void collectJson(Map<String, GenericHookSpec> out, Object node, boolean allHookable) {
        if (node == null) return;
        if (node instanceof String) {
            try {
                add(out, parseSelector((String) node));
            } catch (IllegalArgumentException ignored) {
            }
            return;
        }
        List<Object> list = Json.asArray(node);
        if (list != null) {
            for (Object item : list) collectJson(out, item, allHookable);
            return;
        }
        Map<String, Object> obj = Json.asObject(node);
        if (obj == null) return;
        Object hooks = obj.get("hooks");
        if (hooks != null) collectJson(out, hooks, allHookable);
        String classOwner = Json.asString(obj.get("name"), null);
        List<Object> methods = Json.asArray(obj.get("methods"));
        if (methods != null) {
            String owner = Json.asString(obj.get("owner"), classOwner);
            for (Object item : methods) {
                if (item instanceof String) {
                    collectJson(out, item, allHookable);
                } else {
                    collectMethod(out, Json.asObject(item), owner, allHookable);
                }
            }
        }
        List<Object> classes = Json.asArray(obj.get("classes"));
        if (classes != null) {
            for (Object c : classes) collectJson(out, c, allHookable);
        }
        // Top-level single method object (optional flattening support).
        if (obj.containsKey("desc") || obj.containsKey("descriptor")) {
            collectMethod(out, obj, Json.asString(obj.get("owner"), classOwner), allHookable);
        }
    }

    private static void collectMethod(Map<String, GenericHookSpec> out, Map<String, Object> m,
                                      String ownerFromParent, boolean allHookable) {
        if (m == null) return;
        String owner = Json.asString(m.get("owner"), ownerFromParent);
        String method = Json.asString(m.get("method"), Json.asString(m.get("name"), null));
        String desc = Json.asString(m.get("desc"), Json.asString(m.get("descriptor"), null));
        if (owner == null || method == null || desc == null) return;
        boolean selected = Json.asBoolean(m.get("hook"), false);
        boolean hookable = Json.asBoolean(m.get("hookable"), true);
        if (!selected && !(allHookable && hookable)) return;
        try {
            add(out, new GenericHookSpec(owner, method, desc));
        } catch (IllegalArgumentException ignored) {
            // constructors/abstract entries are skipped
        }
    }
}
