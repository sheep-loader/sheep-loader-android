package sheep.mobile.patcher;

import sheep.loader.json.Json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/** Compares two schema-1 method/field index JSON documents and reports added/removed/changed entries. */
final class IndexDiff {
    private IndexDiff() {
    }

    static String diffJson(String oldJson, String newJson) {
        Map<String, Map<String, Object>> oldMethods = methods(Json.parseObject(oldJson));
        Map<String, Map<String, Object>> newMethods = methods(Json.parseObject(newJson));
        Map<String, Map<String, Object>> oldFields = fields(Json.parseObject(oldJson));
        Map<String, Map<String, Object>> newFields = fields(Json.parseObject(newJson));
        StringBuilder sb = new StringBuilder();
        sb.append("Index diff\n");
        sb.append("  methods: old=").append(oldMethods.size()).append(" new=").append(newMethods.size());
        appendSection(sb, "METHOD", oldMethods, newMethods);
        sb.append("  fields : old=").append(oldFields.size()).append(" new=").append(newFields.size());
        appendSection(sb, "FIELD", oldFields, newFields);
        return sb.toString();
    }

    private static void appendSection(StringBuilder sb, String kind,
                                      Map<String, Map<String, Object>> oldMap,
                                      Map<String, Map<String, Object>> newMap) {
        TreeSet<String> added = new TreeSet<String>(newMap.keySet());
        added.removeAll(oldMap.keySet());
        TreeSet<String> removed = new TreeSet<String>(oldMap.keySet());
        removed.removeAll(newMap.keySet());
        List<String> changed = new ArrayList<String>();
        for (String key : new TreeSet<String>(oldMap.keySet())) {
            Map<String, Object> next = newMap.get(key);
            if (next == null) continue;
            if (!fingerprint(oldMap.get(key)).equals(fingerprint(next))) changed.add(key);
        }
        sb.append(" added=").append(added.size()).append(" removed=").append(removed.size())
                .append(" changed=").append(changed.size()).append('\n');
        for (String key : added) sb.append("  [ADDED ").append(kind).append("] ").append(key).append('\n');
        for (String key : removed) sb.append("  [REMOVED ").append(kind).append("] ").append(key).append('\n');
        for (String key : changed) {
            sb.append("  [CHANGED ").append(kind).append("] ").append(key)
                    .append(" old=").append(fingerprint(oldMap.get(key)))
                    .append(" new=").append(fingerprint(newMap.get(key))).append('\n');
        }
    }

    private static String fingerprint(Map<String, Object> entry) {
        if (entry == null) return "";
        Map<String, Object> clean = new LinkedHashMap<String, Object>();
        clean.put("hookable", entry.get("hookable"));
        clean.put("static", entry.get("static"));
        clean.put("abstract", entry.get("abstract"));
        clean.put("native", entry.get("native"));
        clean.put("constructor", entry.get("constructor"));
        clean.put("capabilities", entry.get("capabilities"));
        clean.put("access", entry.get("access"));
        return Json.stringify(clean, false);
    }

    private static Map<String, Map<String, Object>> methods(Map<String, Object> root) {
        Map<String, Map<String, Object>> out = new TreeMap<String, Map<String, Object>>();
        if (root == null) return out;
        List<Object> classes = Json.asArray(root.get("classes"));
        if (classes != null) {
            for (Object c : classes) {
                Map<String, Object> co = Json.asObject(c);
                if (co == null) continue;
                String owner = Json.asString(co.get("name"), "");
                List<Object> list = Json.asArray(co.get("methods"));
                if (list == null) continue;
                for (Object item : list) {
                    Map<String, Object> m = Json.asObject(item);
                    if (m == null) continue;
                    String name = Json.asString(m.get("name"), Json.asString(m.get("method"), ""));
                    String desc = Json.asString(m.get("desc"), Json.asString(m.get("descriptor"), ""));
                    out.put(owner + "#" + name + desc, m);
                }
            }
        }
        List<Object> flat = Json.asArray(root.get("methods"));
        if (flat != null) {
            for (Object item : flat) {
                Map<String, Object> m = Json.asObject(item);
                if (m == null) continue;
                String owner = Json.asString(m.get("owner"), "");
                String name = Json.asString(m.get("name"), Json.asString(m.get("method"), ""));
                String desc = Json.asString(m.get("desc"), Json.asString(m.get("descriptor"), ""));
                out.put(owner + "#" + name + desc, m);
            }
        }
        return out;
    }

    private static Map<String, Map<String, Object>> fields(Map<String, Object> root) {
        Map<String, Map<String, Object>> out = new TreeMap<String, Map<String, Object>>();
        if (root == null) return out;
        List<Object> classes = Json.asArray(root.get("classes"));
        if (classes != null) {
            for (Object c : classes) {
                Map<String, Object> co = Json.asObject(c);
                if (co == null) continue;
                String owner = Json.asString(co.get("name"), "");
                List<Object> list = Json.asArray(co.get("fields"));
                if (list == null) continue;
                for (Object item : list) {
                    Map<String, Object> f = Json.asObject(item);
                    if (f == null) continue;
                    String name = Json.asString(f.get("name"), "");
                    String desc = Json.asString(f.get("desc"), Json.asString(f.get("type"), ""));
                    out.put(owner + "#" + name + ":" + desc, f);
                }
            }
        }
        return out;
    }
}
