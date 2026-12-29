package sheep.loader;

import org.junit.jupiter.api.Test;
import sheep.loader.adapter.Adapter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Verifies bundled adapter JSON resources shipped by the sheep-loader module. */
class AdapterResourceTest {
    @Test
    void loadsBundledAdapterForKnownExecutableHash() {
        Adapter a = Adapter.forExe(AdapterResourceTest.class.getClassLoader(),
                "df18d075d69daa917696dbc1c39152310cd87a961786251dd64d656149af6153");
        assertNotNull(a, "adapter resource should be packaged in the agent test classpath");
        assertEquals("aoh3-win32-20241021", a.adapterId);
        assertTrue(a.classHashes.containsKey("aoc/kingdoms/lukasz/jakowski/AA_Game"));
        assertFalse(a.requiredHookIds().isEmpty());
        assertNull(Adapter.forExe(AdapterResourceTest.class.getClassLoader(), "0000"));

        Adapter b = Adapter.forExe(AdapterResourceTest.class.getClassLoader(),
                "7621b2a7874c507d5e1bd86ef0ff3edf017222e94e33fcd0eb37b94bbec5fecc");
        assertNotNull(b, "adapter for the 2024-10-25 build should be packaged too");
        assertEquals("aoh3-win32-20241025", b.adapterId);
        assertEquals(28748676L, b.exeSize);
        assertTrue(b.gameVersion.startsWith("aoh3-win32-"));
    }
}
