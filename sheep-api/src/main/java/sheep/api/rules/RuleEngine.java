package sheep.api.rules;

import sheep.api.SheepApi;
import sheep.api.action.ActionResult;
import sheep.api.action.Actions;
import sheep.api.core.GameReflect;
import sheep.api.event.Cancellable;
import sheep.api.event.EventBus;
import sheep.api.event.Subscription;
import sheep.api.script.ScriptFacade;
import sheep.api.ui.Ui;
import sheep.loader.api.LoaderContext;
import sheep.loader.api.ModInfo;
import sheep.loader.api.SheepLogger;
import sheep.loader.json.Json;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Declarative JSON rules: mod.json {@code "rules": ["rules/main.json"]}.
 * Rules subscribe to typed events, evaluate simple field conditions and run a
 * list of built-in Actions; no JavaScript required.
 */
public final class RuleEngine {
    private static final List<Subscription> ACTIVE = new CopyOnWriteArrayList<Subscription>();
    private static final Random RANDOM = new Random();
    private static final List<String> LOADED = new CopyOnWriteArrayList<String>();

    private RuleEngine() {
    }

    public static List<String> loadedRules() {
        return Collections.unmodifiableList(new ArrayList<String>(LOADED));
    }

    public static synchronized void disposeAll() {
        for (Subscription s : ACTIVE) {
            try { s.close(); } catch (Throwable ignored) {}
        }
        ACTIVE.clear();
        LOADED.clear();
    }

    public static void loadAll(LoaderContext context) {
        if (context == null) return;
        disposeAll();
        for (ModInfo mod : context.loadedMods()) {
            if ("sheep.api".equals(mod.id())) continue;
            List<String> files = manifestRules(mod);
            for (String file : files) {
                loadRuleFile(context, mod, file);
            }
        }
    }

    public static void reloadAll(LoaderContext context) {
        loadAll(context);
    }

    static List<String> manifestRules(ModInfo mod) {
        List<String> out = new ArrayList<String>();
        try {
            String json = readResourceText(mod, "mod.json");
            if (json == null) return out;
            Map<String, Object> root = Json.parseObject(json);
            Map<String, Object> custom = Json.asObject(root.get("custom"));
            Map<String, Object> sheep = custom == null ? null : Json.asObject(custom.get("sheep"));
            Object raw = sheep == null ? null : sheep.get("rules");
            if (raw instanceof String) {
                if (!((String) raw).trim().isEmpty()) out.add(((String) raw).trim());
            } else if (raw instanceof List) {
                for (Object item : (List<?>) raw) {
                    if (item instanceof String && !((String) item).trim().isEmpty()) out.add(((String) item).trim());
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static void loadRuleFile(LoaderContext context, ModInfo mod, String file) {
        final SheepLogger log = context.logger();
        final String prefix = "[rules:" + mod.id() + ":" + file + "] ";
        String source;
        try {
            source = readResourceText(mod, file);
        } catch (Throwable t) {
            log.error(prefix + "could not read rules: " + t.getMessage());
            return;
        }
        if (source == null) {
            log.error(prefix + "not found in mod " + mod.id());
            return;
        }
        final List<Map<String, Object>> rules;
        try {
            Map<String, Object> root = Json.parseObject(source);
            Object rawRules = root.get("rules");
            List<Object> list = Json.asArray(rawRules);
            if (list == null) throw new IllegalArgumentException("'rules' must be an array");
            rules = new ArrayList<Map<String, Object>>();
            for (Object item : list) {
                Map<String, Object> r = Json.asObject(item);
                if (r == null) throw new IllegalArgumentException("rule entries must be objects");
                rules.add(r);
            }
        } catch (Throwable t) {
            log.error(prefix + "invalid rule file: " + t.getMessage());
            return;
        }
        int count = 0;
        for (final Map<String, Object> rule : rules) {
            final String ruleId = Json.asString(rule.get("id"), "rule#" + (count + 1));
            final String on = Json.asString(rule.get("on"), null);
            if (on == null || on.trim().isEmpty()) {
                log.error(prefix + ruleId + ": missing 'on' event name");
                continue;
            }
            final Class<?> type;
            try {
                type = ScriptFacade.eventTypeFor(on);
            } catch (Throwable t) {
                log.error(prefix + ruleId + ": " + t.getMessage());
                continue;
            }
            final Map<String, Object> when = rule.get("when") instanceof Map
                    ? castMap(rule.get("when")) : null;
            final List<Object> actions = rule.get("do") == null ? Collections.emptyList()
                    : (Json.asArray(rule.get("do")) == null ? Collections.emptyList() : Json.asArray(rule.get("do")));
            final double chance = rule.get("chance") instanceof Number
                    ? ((Number) rule.get("chance")).doubleValue() : 1.0d;
            final boolean cancel = Boolean.TRUE.equals(rule.get("cancel"))
                    || "true".equalsIgnoreCase(String.valueOf(rule.get("cancel")));
            @SuppressWarnings({"unchecked", "rawtypes"})
            Subscription sub = SheepApi.events().on((Class) type, (Consumer) new Consumer<Object>() {
                @Override
                public void accept(Object event) {
                    try {
                        if (chance < 1.0d && RANDOM.nextDouble() > Math.max(0.0d, chance)) return;
                        if (when != null && !matches(when, event)) return;
                        for (Object a : actions) {
                            Map<String, Object> action = Json.asObject(a);
                            if (action == null) continue;
                            executeAction(action, event, prefix + ruleId, log);
                        }
                        if (cancel && event instanceof Cancellable) {
                            ((Cancellable) event).cancel();
                        }
                    } catch (Throwable t) {
                        log.error(prefix + ruleId + " failed on " + on + ": " + t.getMessage(), t);
                    }
                }
            });
            ACTIVE.add(sub);
            count++;
        }
        LOADED.add(mod.id() + ":" + file);
        log.info(prefix + "loaded " + count + " rule(s)");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object o) {
        return (Map<String, Object>) o;
    }

    /** Evaluates all field conditions against an event object. */
    public static boolean matches(Map<String, Object> when, Object event) {
        if (when == null || when.isEmpty()) return true;
        for (Map.Entry<String, Object> e : when.entrySet()) {
            Object actual;
            try {
                actual = property(event, e.getKey());
            } catch (Throwable t) {
                return false;
            }
            if (!matchesValue(actual, e.getValue())) return false;
        }
        return true;
    }

    private static Object property(Object target, String name) throws Exception {
        if (target == null || name == null || name.isEmpty()) return null;
        try {
            Method m = target.getClass().getMethod(name);
            m.setAccessible(true);
            return m.invoke(target);
        } catch (NoSuchMethodException e) {
            return GameReflect.instanceField(target, name);
        }
    }

    private static boolean matchesValue(Object actual, Object expected) {
        if (expected instanceof Map) {
            Map<String, Object> ops = castMap(expected);
            for (Map.Entry<String, Object> op : ops.entrySet()) {
                if (!matchOperator(actual, op.getKey(), op.getValue())) return false;
            }
            return true;
        }
        if (expected instanceof List) {
            for (Object item : (List<?>) expected) {
                if (valuesEqual(actual, item)) return true;
            }
            return false;
        }
        return valuesEqual(actual, expected);
    }

    private static boolean matchOperator(Object actual, String op, Object expected) {
        String key = op == null ? "" : op.toLowerCase(Locale.ROOT);
        if ("eq".equals(key)) return valuesEqual(actual, expected);
        if ("ne".equals(key)) return !valuesEqual(actual, expected);
        if ("truthy".equals(key)) return truthy(actual) == truthy(expected);
        if ("in".equals(key)) {
            if (expected instanceof List) {
                for (Object item : (List<?>) expected) if (valuesEqual(actual, item)) return true;
            }
            return false;
        }
        if ("contains".equals(key)) {
            if (actual instanceof String) return ((String) actual).contains(String.valueOf(expected));
            if (actual instanceof List) {
                for (Object item : (List<?>) actual) if (valuesEqual(item, expected)) return true;
            }
            return false;
        }
        if (actual instanceof Number && expected instanceof Number) {
            double a = ((Number) actual).doubleValue();
            double b = ((Number) expected).doubleValue();
            if ("gt".equals(key)) return a > b;
            if ("gte".equals(key)) return a >= b;
            if ("lt".equals(key)) return a < b;
            if ("lte".equals(key)) return a <= b;
        }
        return false;
    }

    private static boolean truthy(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).doubleValue() != 0d;
        if (v instanceof String) return !((String) v).isEmpty();
        return true;
    }

    private static boolean valuesEqual(Object a, Object b) {
        if (a == null || b == null) return a == b;
        if (a instanceof Number && b instanceof Number) {
            return ((Number) a).doubleValue() == ((Number) b).doubleValue();
        }
        if (a instanceof Boolean || b instanceof Boolean) {
            return String.valueOf(a).equalsIgnoreCase(String.valueOf(b));
        }
        return String.valueOf(a).equals(String.valueOf(b));
    }

    private static Object resolve(Object value, Object event) throws Exception {
        if (!(value instanceof String)) return value;
        String s = (String) value;
        if ("$player".equals(s)) return Integer.valueOf(SheepApi.game().playerCivId());
        if (s.startsWith("$event.")) {
            return property(event, s.substring("$event.".length()));
        }
        return value;
    }

    private static int intArg(Map<String, Object> action, String key, Object event, int fallback) throws Exception {
        Object v = resolve(action.get(key), event);
        if (v instanceof Number) return ((Number) v).intValue();
        if (v == null) return fallback;
        try { return Integer.parseInt(String.valueOf(v).trim()); } catch (Exception e) { return fallback; }
    }

    private static float floatArg(Map<String, Object> action, String key, Object event, float fallback) throws Exception {
        Object v = resolve(action.get(key), event);
        if (v instanceof Number) return ((Number) v).floatValue();
        if (v == null) return fallback;
        try { return Float.parseFloat(String.valueOf(v).trim()); } catch (Exception e) { return fallback; }
    }

    private static String stringArg(Map<String, Object> action, String key, Object event, String fallback) throws Exception {
        Object v = resolve(action.get(key), event);
        if (v == null) return fallback;
        String s = String.valueOf(v);
        if (event != null) {
            int from = 0;
            while (true) {
                int start = s.indexOf("{event.", from);
                if (start < 0) break;
                int end = s.indexOf('}', start);
                if (end < 0) break;
                String prop = s.substring(start + "{event.".length(), end);
                Object pv = property(event, prop);
                s = s.substring(0, start) + (pv == null ? "" : String.valueOf(pv)) + s.substring(end + 1);
                from = start;
            }
        }
        return s;
    }

    private static void executeAction(Map<String, Object> action, Object event, String prefix, SheepLogger log) throws Exception {
        String name = Json.asString(action.get("action"), "");
        Actions a = SheepApi.actions();
        ActionResult r = null;
        if ("log".equals(name)) {
            log.info(prefix + " " + stringArg(action, "message", event, ""));
            return;
        }
        if ("warn".equals(name)) {
            log.warn(prefix + " " + stringArg(action, "message", event, ""));
            return;
        }
        if ("toast".equals(name)) {
            SheepApi.ui().toast(stringArg(action, "message", event, ""));
            return;
        }
        switch (name) {
            case "addGold": r = a.addGold(intArg(action, "civ", event, -1), floatArg(action, "amount", event, 0f)); break;
            case "setGold": r = a.setGold(intArg(action, "civ", event, -1), floatArg(action, "amount", event, 0f)); break;
            case "addManpower": r = a.addManpower(intArg(action, "civ", event, -1), floatArg(action, "amount", event, 0f)); break;
            case "setTaxEfficiency": r = a.setTaxEfficiency(intArg(action, "province", event, -1), floatArg(action, "value", event, 0f)); break;
            case "setDevastation": r = a.setDevastation(intArg(action, "province", event, -1), floatArg(action, "value", event, 0f)); break;
            case "setLoot": r = a.setLoot(intArg(action, "province", event, -1), floatArg(action, "value", event, 0f)); break;
            case "addBuildingConstruction": r = a.addBuildingConstruction(intArg(action, "province", event, -1), intArg(action, "building", event, -1), intArg(action, "buildingId", event, -1)); break;
            case "declareWar": r = a.declareWar(intArg(action, "attacker", event, -1), intArg(action, "defender", event, -1)); break;
            case "makePeace": r = a.makePeace(stringArg(action, "warKey", event, "")); break;
            case "addAlliance": r = a.addAlliance(intArg(action, "civA", event, -1), intArg(action, "civB", event, -1)); break;
            case "removeAlliance": r = a.removeAlliance(intArg(action, "civA", event, -1), intArg(action, "civB", event, -1)); break;
            case "addTruce": r = a.addTruce(intArg(action, "civA", event, -1), intArg(action, "civB", event, -1)); break;
            case "removeTruce": r = a.removeTruce(intArg(action, "civA", event, -1), intArg(action, "civB", event, -1)); break;
            case "addNonAggressionPact": r = a.addNonAggressionPact(intArg(action, "civA", event, -1), intArg(action, "civB", event, -1)); break;
            case "addMilitaryAccess": r = a.addMilitaryAccess(intArg(action, "civA", event, -1), intArg(action, "civB", event, -1)); break;
            case "addGuarantee": r = a.addGuarantee(intArg(action, "civA", event, -1), intArg(action, "civB", event, -1)); break;
            case "addVassal": r = a.addVassal(intArg(action, "lord", event, -1), intArg(action, "vassal", event, -1)); break;
            case "setRelation": r = a.setRelation(intArg(action, "civA", event, -1), intArg(action, "civB", event, -1), floatArg(action, "value", event, 0f)); break;
            case "setActiveResearch": r = a.setActiveResearch(intArg(action, "civ", event, -1), intArg(action, "tech", event, -1)); break;
            case "takeLoan": r = a.takeLoan(intArg(action, "civ", event, -1)); break;
            case "repayLoan": r = a.repayLoan(intArg(action, "civ", event, -1), intArg(action, "index", event, -1)); break;
            case "setWarWeariness": r = a.setWarWeariness(intArg(action, "civ", event, -1), floatArg(action, "value", event, 0f)); break;
            case "setGameSpeed": r = a.setGameSpeed(floatArg(action, "value", event, 1f)); break;
            case "advanceDays": r = a.advanceDays(intArg(action, "days", event, 1)); break;
            case "pauseGame": r = a.pauseGame(); break;
            case "resumeGame": r = a.resumeGame(); break;
            default:
                log.warn(prefix + " unknown rule action: " + name);
                return;
        }
        if (r != null && !r.ok()) {
            log.warn(prefix + " action " + name + " failed: " + r.reason());
        }
    }

    private static String readResourceText(ModInfo mod, String relativePath) throws IOException {
        if (mod == null || relativePath == null) return null;
        String path = relativePath.replace('\\', '/');
        while (path.startsWith("/")) path = path.substring(1);
        if (path.isEmpty()) return null;
        for (String part : path.split("/")) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                throw new IOException("invalid rules path: " + relativePath);
            }
        }
        Path source = mod.source();
        if (source == null) return null;
        byte[] bytes;
        if (mod.archive()) {
            if (!Files.isRegularFile(source)) return null;
            try (ZipFile zip = new ZipFile(source.toFile())) {
                ZipEntry entry = zip.getEntry(path);
                if (entry == null || entry.isDirectory()) return null;
                try (InputStream in = zip.getInputStream(entry)) {
                    bytes = readAll(in);
                }
            }
        } else {
            if (!Files.isDirectory(source)) return null;
            Path root = source.toAbsolutePath().normalize();
            Path file = root.resolve(path).normalize();
            if (!file.startsWith(root) || !Files.isRegularFile(file)) return null;
            bytes = Files.readAllBytes(file);
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }
}
