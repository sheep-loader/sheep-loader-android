package sheep.installer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UpdateCheckerTest {
    @Test
    void versionCodeIsAuthoritativeWhenPresent() {
        UpdateChecker.Result newer = new UpdateChecker.Result();
        UpdateChecker.fillResult(newer, "0.1.0", "", "", 1001L);
        assertTrue(newer.available);
        assertEquals(1001L, newer.latestCode);

        UpdateChecker.Result same = new UpdateChecker.Result();
        UpdateChecker.fillResult(same, "9.9.9", "", "", 1000L);
        assertFalse(same.available);

        UpdateChecker.Result older = new UpdateChecker.Result();
        UpdateChecker.fillResult(older, "9.9.9", "", "", 998L);
        assertFalse(older.available);
    }

    @Test
    void fallsBackToNumericSemVerComparison() {
        UpdateChecker.Result hugePatch = new UpdateChecker.Result();
        UpdateChecker.fillResult(hugePatch, "1.0.114514", "", "", 0L);
        assertTrue(hugePatch.available);

        UpdateChecker.Result nextMinor = new UpdateChecker.Result();
        UpdateChecker.fillResult(nextMinor, "1.1.1", "", "", 0L);
        assertTrue(nextMinor.available);

        UpdateChecker.Result older = new UpdateChecker.Result();
        UpdateChecker.fillResult(older, "0.9.114514", "", "", 0L);
        assertFalse(older.available);
    }
}
