package sheep.mobile;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import sheep.api.hook.MethodHooks;
import sheep.loader.hook.MethodHookBridge;

import static org.junit.jupiter.api.Assertions.*;

class MobileMethodHookTest {
    private static final String KEY = "aoc/demo/Counter#add(I)I";

    @BeforeEach
    void setup() {
        MethodHooks.clearForTests();
        MethodHooks.bootstrap(null);
    }

    @AfterEach
    void cleanup() {
        MethodHooks.clearForTests();
        MethodHookBridge.resetForTests();
    }

    @Test
    void mobileHooksDispatchThroughSharedMethodHookBridge() {
        MethodHooks.INSTANCE.before(KEY, ctx -> ctx.setArg(0, 20));
        MethodHooks.INSTANCE.after(KEY, ctx -> ctx.setReturnValue(
                ((Number) ctx.returnValue()).intValue() * 2));
        assertTrue(MobileHooks.isMethodHooked(KEY));
        Object[] args = new Object[]{Integer.valueOf(1)};
        MethodHookBridge.Decision d = MobileHooks.beforeMethod(KEY, "self", args);
        assertNotNull(d);
        assertFalse(d.skipOriginal);
        assertEquals(20, ((Number) args[0]).intValue());
        Object out = MobileHooks.afterMethod(KEY, "self", args, Integer.valueOf(5), true);
        assertEquals(10, ((Number) out).intValue());
        assertFalse(MobileHooks.isMethodHooked("aoc/demo/Counter#missing()V"));
    }

    @Test
    void skipAndFailureAreSafeThroughMobileBridge() {
        MethodHooks.INSTANCE.before(KEY, ctx -> ctx.skipWith(99));
        MethodHookBridge.Decision d = MobileHooks.beforeMethod(KEY, null, new Object[0]);
        assertNotNull(d);
        assertTrue(d.skipOriginal);
        assertTrue(d.hasReturnValue);
        assertEquals(99, ((Number) d.returnValue).intValue());

        MethodHooks.clearForTests();
        MethodHooks.bootstrap(null);
        assertNull(MobileHooks.beforeMethod(KEY, null, new Object[0]));
        assertEquals("x", MobileHooks.afterMethod(KEY, null, new Object[0], "x", true));
    }
}
