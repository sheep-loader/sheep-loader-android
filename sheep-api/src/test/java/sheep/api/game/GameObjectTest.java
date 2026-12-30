package sheep.api.game;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GameObjectTest {
    static final class Sample {
        public int value;
        public String name;

        Sample(int value, String name) {
            this.value = value;
            this.name = name;
        }

        public int doubled() {
            return value * 2;
        }

        public String label(String prefix) {
            return prefix + name;
        }
    }

    @Test
    void readsWritesCallsAndChecksNativeObjects() {
        Sample raw = new Sample(3, "alpha");
        GameObject obj = GameObjects.of(raw);
        assertNotNull(obj);
        assertTrue(obj.isValid());
        assertSame(raw, obj.raw());
        assertEquals("sheep.api.game.GameObjectTest$Sample", obj.typeName());
        assertEquals(3, ((Number) obj.get("value")).intValue());
        assertEquals("alpha", obj.get("name"));
        assertTrue(obj.trySet("value", 7.0));
        assertEquals(7, ((Number) obj.get("value")).intValue());
        assertFalse(obj.trySet("missing", 1));
        assertEquals(14, ((Number) obj.call("doubled")).intValue());
        assertEquals("hi alpha", obj.call("label", "hi "));
        assertEquals("fallback", obj.callSafe("missing", "fallback"));
        assertTrue(obj.fieldNames().contains("value"));
        assertTrue(obj.fieldNames().contains("name"));
        assertTrue(obj.methodNames().contains("doubled"));
        assertTrue(obj.methodNames().contains("label"));
        assertNull(GameObject.of(null));
    }

    @Test
    void traversalQueryAndFindWork() {
        List<GameObject> objects = GameObjects.wrapAll(Arrays.asList(
                new Sample(1, "a"), null, new Sample(2, "b"), new Sample(3, "c")));
        assertEquals(3, objects.size());
        List<GameObject> filtered = GameObjects.query(objects,
                o -> ((Number) o.get("value")).intValue() >= 2);
        assertEquals(2, filtered.size());
        GameObject found = GameObjects.find(objects, "value", 2);
        assertNotNull(found);
        assertEquals("b", found.get("name"));
        assertNull(GameObjects.find(objects, "value", 99));
        assertTrue(GameObjects.listStatic("no.such.Class", "list").isEmpty());
    }
}
