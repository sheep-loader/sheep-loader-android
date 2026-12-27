package sheep.loader;

import org.junit.jupiter.api.Test;
import sheep.loader.util.SemVer;

import static org.junit.jupiter.api.Assertions.*;

class SemVerTest {
    @Test
    void comparesVersions() {
        assertTrue(SemVer.satisfies("0.1.0", "^0.1.0"));
        assertFalse(SemVer.satisfies("0.2.0", "^0.1.0"));
        assertTrue(SemVer.satisfies("1.9.9", "^1.2.0"));
        assertFalse(SemVer.satisfies("2.0.0", "^1.2.0"));
        assertTrue(SemVer.satisfies("1.2.9", "~1.2.0"));
        assertFalse(SemVer.satisfies("1.3.0", "~1.2.0"));
        assertTrue(SemVer.satisfies("1.5.0", ">=1.0.0, <2.0.0"));
        assertFalse(SemVer.satisfies("2.0.0", ">=1.0.0, <2.0.0"));
        assertTrue(SemVer.satisfies("3.0.0", "*"));
        assertTrue(SemVer.satisfies("1.2.3", "1.2.3"));
        assertFalse(SemVer.satisfies("1.2.4", "1.2.3"));
    }

    @Test
    void comparesVersionComponentsNumerically() {
        SemVer.Version v093 = SemVer.Version.parse("0.9.3");
        SemVer.Version v099114514 = SemVer.Version.parse("0.9.114514");
        SemVer.Version v0101 = SemVer.Version.parse("0.10.1");
        assertTrue(v093.compareTo(v099114514) < 0);
        assertTrue(v099114514.compareTo(v093) > 0);
        assertTrue(v099114514.compareTo(v0101) < 0);
        assertTrue(v0101.compareTo(v099114514) > 0);
        assertTrue(SemVer.satisfies("0.9.114514", "^0.9.3"));
        assertFalse(SemVer.satisfies("0.10.1", "^0.9.3"));
    }

    @Test
    void rejectsInvalidVersions() {
        assertFalse(SemVer.satisfies("abc", "*"));
    }
}
