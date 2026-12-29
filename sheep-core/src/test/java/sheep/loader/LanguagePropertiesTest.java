package sheep.loader;

import org.junit.jupiter.api.Test;
import sheep.loader.fs.LanguageProperties;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class LanguagePropertiesTest {
    @Test
    void mapsLanguagePathsToGameBundleTargets() {
        assertEquals("game/languages/Bundle.properties", LanguageProperties.mapTarget("default.properties"));
        assertEquals("game/languages/Bundle.properties", LanguageProperties.mapTarget("en.properties"));
        assertEquals("game/languages/Bundle.properties", LanguageProperties.mapTarget("Bundle.properties"));
        assertEquals("game/languages/Bundle_cn_sp.properties", LanguageProperties.mapTarget("cn_sp.properties"));
        assertEquals("game/languages/Bundle_de.properties", LanguageProperties.mapTarget("Bundle_de.properties"));
        assertEquals("game/languages/civilizations/Bundle_de.properties", LanguageProperties.mapTarget("civilizations/de.properties"));
        assertEquals("game/languages/loading/Bundle_ja.properties", LanguageProperties.mapTarget("loading/Bundle_ja.properties"));
        assertNull(LanguageProperties.mapTarget("../evil.properties"));
        assertNull(LanguageProperties.mapTarget("other/foo.properties"));
        assertNull(LanguageProperties.mapTarget("notproperties.txt"));
        assertNull(LanguageProperties.mapTarget("bad-name.properties"));
        assertNull(LanguageProperties.mapTarget("/abs.properties"));
    }

    @Test
    void mergesPartialOverridesPreservingCommentsFormattingAndMultilineBase() {
        String base = "# header\r\n"
                + "LANGUAGENAME = English\r\n"
                + "\r\n"
                + "Multi = line1\r\n"
                + "line2\r\n"
                + "\r\n"
                + "NewGame = New Game\r\n"
                + "Dup = first\r\n"
                + "Dup = second\r\n";
        String override = "# mod language\r\n"
                + "NewGame = 新的游戏\r\n"
                + "Added = 新增 {1}\r\n"
                + "Multi = merged1\r\n"
                + "merged2\r\n"
                + "Dup = overridden\r\n";
        String merged = LanguageProperties.merge(base, override);

        assertTrue(merged.contains("# header\r\n"));
        assertTrue(merged.contains("LANGUAGENAME = English\r\n"));
        assertTrue(merged.contains("NewGame = 新的游戏\r\n"));
        assertTrue(merged.contains("Added = 新增 {1}\r\n"));
        assertTrue(merged.contains("Multi = merged1\r\nmerged2\r\n"));
        assertFalse(merged.contains("line1"));
        assertFalse(merged.contains("Dup = first"));
        assertFalse(merged.contains("Dup = second"));
        assertEquals(2, count(merged, "Dup = overridden"));
        assertTrue(merged.contains("# Language overrides (Sheep loader)\r\n"));
        // Base CRLF style preserved, no lone LF introduced by appended entries.
        assertFalse(merged.replace("\r\n", "").contains("\n"));

        Map<String, String> parsed = LanguageProperties.parseOverrides(merged);
        assertEquals("English", parsed.get("LANGUAGENAME"));
        assertEquals("新的游戏", parsed.get("NewGame"));
        assertEquals("新增 {1}", parsed.get("Added"));
        assertEquals("merged1\nmerged2", parsed.get("Multi"));
        assertEquals("overridden", parsed.get("Dup"));
    }

    @Test
    void sequentialModsApplyInOrderAndKeepUnrelatedKeys() {
        String base = "A = base\nB = base\nC = base\n";
        String m1 = "A = mod1\nB = mod1\nNew1 = one\n";
        String m2 = "B = mod2\nNew2 = two\n";
        String merged = LanguageProperties.merge(LanguageProperties.merge(base, m1), m2);
        Map<String, String> parsed = LanguageProperties.parseOverrides(merged);
        assertEquals("mod1", parsed.get("A"));
        assertEquals("mod2", parsed.get("B"));
        assertEquals("base", parsed.get("C"));
        assertEquals("one", parsed.get("New1"));
        assertEquals("two", parsed.get("New2"));
    }

    @Test
    void worksWhenBaseIsMissingAndSupportsBlankLineTerminatedContinuations() {
        String merged = LanguageProperties.merge(null, "Key = value\nNext = other\n");
        Map<String, String> parsed = LanguageProperties.parseOverrides(merged);
        assertEquals("value", parsed.get("Key"));
        assertEquals("other", parsed.get("Next"));
        String parsed2 = LanguageProperties.merge("K = keep\n", "New = a\nb\n\nK = changed\n");
        Map<String, String> map2 = LanguageProperties.parseOverrides(parsed2);
        assertEquals("a\nb", map2.get("New"));
        assertEquals("changed", map2.get("K"));
    }

    private static int count(String text, String needle) {
        int n = 0;
        int idx = 0;
        while ((idx = text.indexOf(needle, idx)) >= 0) {
            n++;
            idx += needle.length();
        }
        return n;
    }
}
