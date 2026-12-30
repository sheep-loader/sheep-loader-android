package sheep.installer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UpdateCheckerTest {
    @Test
    void versionCodeIsAuthoritativeWhenPresent() {
        UpdateChecker.Result newer = new UpdateChecker.Result();
        UpdateChecker.fillResult(newer, "0.1.0", "", "", 907L);
        assertTrue(newer.available);
        assertEquals(907L, newer.latestCode);

        UpdateChecker.Result same = new UpdateChecker.Result();
        UpdateChecker.fillResult(same, "9.9.9", "", "", 906L);
        assertFalse(same.available);

        UpdateChecker.Result older = new UpdateChecker.Result();
        UpdateChecker.fillResult(older, "9.9.9", "", "", 904L);
        assertFalse(older.available);
    }

    @Test
    void fallsBackToNumericSemVerComparison() {
        UpdateChecker.Result hugePatch = new UpdateChecker.Result();
        UpdateChecker.fillResult(hugePatch, "0.9.114514", "", "", 0L);
        assertTrue(hugePatch.available);

        UpdateChecker.Result nextMinor = new UpdateChecker.Result();
        UpdateChecker.fillResult(nextMinor, "0.10.1", "", "", 0L);
        assertTrue(nextMinor.available);

        UpdateChecker.Result older = new UpdateChecker.Result();
        UpdateChecker.fillResult(older, "0.9.2", "", "", 0L);
        assertFalse(older.available);
    }
}
