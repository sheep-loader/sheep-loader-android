package sheep.api.game;

import sheep.api.core.GameReflect;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Generic access, traversal and batch queries over native game objects. */
public final class GameObjects {
    public static final String GAME = "aoc.kingdoms.lukasz.jakowski.Game";

    private GameObjects() {
    }

    public static GameObject of(Object raw) {
        return GameObject.of(raw);
    }

    public static List<GameObject> wrapAll(Collection<?> rawObjects) {
        if (rawObjects == null || rawObjects.isEmpty()) return Collections.emptyList();
        List<GameObject> out = new ArrayList<GameObject>();
        for (Object raw : rawObjects) {
            if (raw != null) out.add(GameObject.of(raw));
        }
        return out;
    }

    public static List<GameObject> listStatic(String ownerClass, String staticListField) {
        List<?> raw = GameReflect.staticList(GameReflect.cls(ownerClass), staticListField);
        return raw == null ? Collections.<GameObject>emptyList() : wrapAll(raw);
    }

    public static List<GameObject> listField(GameObject owner, String listField) {
        if (owner == null || !owner.isValid()) return Collections.emptyList();
        Object v = GameReflect.instanceField(owner.raw(), listField);
        return v instanceof List ? wrapAll((List<?>) v) : Collections.<GameObject>emptyList();
    }

    public static List<GameObject> mapValues(GameObject owner, String mapField) {
        if (owner == null || !owner.isValid()) return Collections.emptyList();
        Object v = GameReflect.instanceField(owner.raw(), mapField);
        return v instanceof Map ? wrapAll(((Map<?, ?>) v).values()) : Collections.<GameObject>emptyList();
    }

    public static List<GameObject> query(String ownerClass, String staticListField, Predicate<GameObject> filter) {
        List<GameObject> out = new ArrayList<GameObject>();
        for (GameObject object : listStatic(ownerClass, staticListField)) {
            try {
                if (filter == null || filter.test(object)) out.add(object);
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    public static List<GameObject> query(List<GameObject> objects, Predicate<GameObject> filter) {
        if (objects == null) return Collections.emptyList();
        List<GameObject> out = new ArrayList<GameObject>();
        for (GameObject object : objects) {
            try {
                if (filter == null || filter.test(object)) out.add(object);
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    /** Finds the first object whose member field/method value equals {@code expected}. */
    public static GameObject find(List<GameObject> objects, String member, Object expected) {
        if (objects == null) return null;
        for (GameObject object : objects) {
            try {
                Object actual = object.get(member);
                if (expected == null ? actual == null : expected.equals(actual)
                        || String.valueOf(expected).equals(String.valueOf(actual))) {
                    return object;
                }
            } catch (Throwable ignored) {
                try {
                    Object actual = object.call(member);
                    if (expected == null ? actual == null : expected.equals(actual)
                            || String.valueOf(expected).equals(String.valueOf(actual))) {
                        return object;
                    }
                } catch (Throwable ignoredAgain) {
                }
            }
        }
        return null;
    }

    public static GameObject find(String ownerClass, String staticListField, String member, Object expected) {
        return find(listStatic(ownerClass, staticListField), member, expected);
    }

    public static List<GameObject> civilizations() {
        return listStatic(GAME, "lCivs");
    }

    public static List<GameObject> provinces() {
        return listStatic(GAME, "lProvinces");
    }

    public static List<GameObject> armies() {
        List<GameObject> out = new ArrayList<GameObject>();
        for (Army army : Army.all()) {
            if (army != null && army.unwrap() != null) out.add(GameObject.of(army.unwrap()));
        }
        return out;
    }

    /** Invalidates the per-frame world snapshot cache after bulk modifications. */
    public static void refreshWorld() {
        WorldCache.invalidate();
    }
}
