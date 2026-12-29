package sheep.loader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.loader.log.SheepLog;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LoggingTest {
    @TempDir
    Path tmp;

    @Test
    void keepsBoundedRecentRingBufferAndWritesLogFile() throws Exception {
        SheepLog log = new SheepLog(tmp.resolve("logs"), "test", false);
        for (int i = 0; i < 650; i++) {
            log.info("line-" + i);
        }
        List<String> recent = log.recentLines(10);
        assertEquals(10, recent.size());
        assertTrue(recent.get(0).contains("line-640"), recent.get(0));
        assertTrue(recent.get(9).contains("line-649"), recent.get(9));
        assertTrue(log.recentLines(1000).size() <= 500);
        log.close();
        assertTrue(new String(Files.readAllBytes(tmp.resolve("logs/latest.log")), "UTF-8").contains("line-649"));

        // silent log never rotates/writes game log files
        SheepLog silent = SheepLog.silent();
        silent.info("ignored");
        assertTrue(silent.recentLines(5).isEmpty());
        silent.close();
    }
}
