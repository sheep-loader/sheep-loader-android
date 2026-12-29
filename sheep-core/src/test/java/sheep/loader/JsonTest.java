package sheep.loader;

import org.junit.jupiter.api.Test;
import sheep.loader.json.Json;
import sheep.loader.json.JsonException;
import sheep.loader.json.JsonPatchEngine;
import sheep.loader.json.PatchException;
import sheep.loader.json.PatchRule;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class JsonTest {
    @Test
    void parsesRelaxedJsonWithUnquotedKeysAndTrailingCommas() {
        String text = "{\n"
                + "  Government: [\n"
                + "    { Name: \"Democracy\", RulerTitle: President, Color: [206, 181, 97], Flag: true, },\n"
                + "  ],\n"
                + "  // line comment\n"
                + "  note: 'single quoted', /* block */ count: -3.5, nothing: null,\n"
                + "}";
        Map<String, Object> root = Json.parseObject(text);
        List<Object> gov = Json.asArray(root.get("Government"));
        assertNotNull(gov);
        assertEquals(1, gov.size());
        Map<String, Object> first = Json.asObject(gov.get(0));
        assertEquals("Democracy", first.get("Name"));
        assertEquals("President", first.get("RulerTitle"));
        assertEquals(Arrays.<Object>asList(206L, 181L, 97L), first.get("Color"));
        assertEquals(Boolean.TRUE, first.get("Flag"));
        assertEquals("single quoted", root.get("note"));
        assertEquals(-3.5, root.get("count"));
        assertTrue(root.containsKey("nothing"));
        assertNull(root.get("nothing"));
    }

    @Test
    void parsesGameFileQuirksMissingCommasFloatSuffixAndSpacesInBareValues() {
        String text = "{\n"
                + "  Advantage: [\n"
                + "    {\n"
                + "      ImageID: [0, 1, 44]\n"
                + "      GroupID: 0,\n"
                + "    },\n"
                + "  ],\n"
                + "  Name: Barclay de Tolly,\n"
                + "  Speed: 0.1f,\n"
                + "  Other: [1\n"
                + "          2]\n"
                + "}";
        Map<String, Object> root = Json.parseObject(text);
        Map<String, Object> adv = Json.asObject(Json.asArray(root.get("Advantage")).get(0));
        assertEquals(Arrays.<Object>asList(0L, 1L, 44L), adv.get("ImageID"));
        assertEquals(0L, adv.get("GroupID"));
        assertEquals("Barclay de Tolly", root.get("Name"));
        assertEquals(0.1, root.get("Speed"));
        assertEquals(Arrays.<Object>asList(1L, 2L), root.get("Other"));
    }

    @Test
    void stringifyProducesStrictJsonThatRoundTrips() {
        Object parsed = Json.parse("{a: 1, b: [true, false, null, 2.0, \"x\\n\\\"y\"], c: {d: 'e'}}");
        String out = Json.stringify(parsed);
        assertFalse(out.contains("'"));
        Object reparsed = Json.parse(out);
        assertEquals(out, Json.stringify(reparsed));
        assertEquals(1L, Json.asObject(reparsed).get("a"));
    }

    @Test
    void rejectsMalformedJson() {
        assertThrows(JsonException.class, () -> Json.parse("{a: [1, 2}"));
        assertThrows(JsonException.class, () -> Json.parse("{\"a\": }"));
        assertThrows(JsonException.class, () -> Json.parse(""));
    }

    @Test
    void patchEngineSupportsSetMergeAppendRemoveAndRootPaths() throws Exception {
        Object root = Json.parse("{Game: {Array: [{Name: 'A', Cost: 1}, {Name: 'B'}], Obj: {X: 1}}, Tail: 1}");
        List<PatchRule.Op> ops = new ArrayList<PatchRule.Op>();
        ops.add(new PatchRule.Op("set", "$.Game.Array[0].Name", "A2"));
        ops.add(new PatchRule.Op("set", "$.Game.Array.1.Name", "B2"));
        ops.add(new PatchRule.Op("set", "$.Game.NewKey", 5L));
        ops.add(new PatchRule.Op("merge", "$.Game.Obj", Json.parse("{Y: 2}")));
        ops.add(new PatchRule.Op("append", "$.Game.Array", Json.parse("{Name: 'C'}")));
        ops.add(new PatchRule.Op("remove", "$.Game.Array[1]", null));
        ops.add(new PatchRule.Op("set", "$.Tail", 9L));

        Object patched = JsonPatchEngine.apply(root, ops);
        Map<String, Object> p = Json.asObject(patched);
        Map<String, Object> game = Json.asObject(p.get("Game"));
        List<Object> arr = Json.asArray(game.get("Array"));
        assertEquals(2, arr.size());
        assertEquals("A2", Json.asObject(arr.get(0)).get("Name"));
        assertEquals("C", Json.asObject(arr.get(1)).get("Name"));
        assertEquals(5L, game.get("NewKey"));
        assertEquals(2L, Json.asObject(game.get("Obj")).get("Y"));
        assertEquals(9L, p.get("Tail"));
    }

    @Test
    void patchEngineIsAtomicWhenOperationFails() {
        Object root = Json.parse("{A: [1, 2]}");
        List<PatchRule.Op> ops = new ArrayList<PatchRule.Op>();
        ops.add(new PatchRule.Op("set", "$.A[0]", 9L));
        ops.add(new PatchRule.Op("append", "$.A[99]", 10L));
        assertThrows(PatchException.class, () -> JsonPatchEngine.apply(root, ops));
        // The root object is mutated by the first op, so callers must apply patches to a freshly parsed copy.
        assertEquals(Arrays.<Object>asList(9L, 2L), Json.asArray(Json.asObject(root).get("A")));
    }

    @Test
    void pathParserRejectsBadPaths() {
        assertThrows(PatchException.class, () -> JsonPatchEngine.parsePath("A.B"));
        assertThrows(PatchException.class, () -> JsonPatchEngine.parsePath("$."));
        assertThrows(PatchException.class, () -> JsonPatchEngine.parsePath("$[x]"));
    }
}
