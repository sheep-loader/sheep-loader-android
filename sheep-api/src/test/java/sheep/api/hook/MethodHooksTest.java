package sheep.api.hook;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import sheep.loader.hook.MethodHookBridge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class MethodHooksTest {
    private static final String KEY = "aoc/demo/Counter#add(I)I";

    @AfterEach
    void reset() {
        MethodHooks.clearForTests();
    }

    @Test
    void beforeCanModifyArgsAndSkipOriginalReturn() {
        MethodHooks hooks = MethodHooks.INSTANCE;
        assertTrue(hooks.isHookable(KEY));
        assertEquals(EnumSet.allOf(HookOperation.class), hooks.capabilities(KEY));

        hooks.before(KEY, ctx -> {
            assertEquals(MethodHookContext.Phase.BEFORE, ctx.phase());
            assertEquals("self", ctx.self());
            assertEquals(1, ((Number) ctx.arg(0)).intValue());
            ctx.setArg(0, 7);
        });
        hooks.before(KEY, 10, ctx -> ctx.skipWith(42));

        Object[] args = new Object[]{Integer.valueOf(1)};
        MethodHookBridge.Decision decision = MethodHookBridge.before(KEY, "self", args);
        assertNotNull(decision);
        assertTrue(decision.skipOriginal);
        assertTrue(decision.hasReturnValue);
        assertEquals(42, ((Number) decision.returnValue).intValue());
        assertEquals(7, ((Number) args[0]).intValue(), "arg mutation must be visible in the bridge array");
    }

    @Test
    void afterHooksRunInPriorityOrderAndCanReplaceReturn() {
        List<String> order = new ArrayList<String>();
        MethodHooks hooks = MethodHooks.INSTANCE;
        hooks.after(KEY, ctx -> {
            order.add("low");
            ctx.setReturnValue(((Number) ctx.returnValue()).intValue() * 2);
        });
        hooks.after(KEY, 5, ctx -> {
            order.add("high");
            assertEquals(5, ((Number) ctx.arg(0)).intValue());
            ctx.setReturnValue(((Number) ctx.returnValue()).intValue() + 1);
        });
        Object[] args = new Object[]{Integer.valueOf(5)};
        Object out = MethodHookBridge.after(KEY, null, args, Integer.valueOf(10), true);
        assertEquals(Integer.valueOf(22), out);
        assertEquals(Arrays.asList("high", "low"), order);
    }

    @Test
    void closeUnregistersAndExceptionsAreIsolated() {
        MethodHooks hooks = MethodHooks.INSTANCE;
        AtomicBoolean second = new AtomicBoolean();
        hooks.before(KEY, 100, ctx -> { throw new IllegalStateException("boom"); });
        HookRegistration registration = hooks.before(KEY, ctx -> second.set(true));
        Object[] args = new Object[]{Integer.valueOf(1)};
        MethodHookBridge.Decision decision = MethodHookBridge.before(KEY, null, args);
        assertNotNull(decision);
        assertFalse(decision.skipOriginal);
        assertTrue(second.get());
        assertEquals(1, MethodHooks.errorCount());
        assertTrue(MethodHooks.lastError().contains("boom"));
        assertTrue(MethodHooks.diagnostics().contains("runtimeErrors=1"));

        registration.close();
        assertTrue(MethodHooks.isHookedKey(KEY), "the throwing hook is still registered");
        HookRegistration only = hooks.after(KEY, ctx -> {});
        assertEquals(1, MethodHooks.errorCount());
        MethodHooks.clearForTests();
        assertFalse(MethodHooks.isHookedKey(KEY));
        assertNotNull(only);
    }

    @Test
    void stableIdResolutionAndValidation() {
        MethodHooks hooks = MethodHooks.INSTANCE;
        MethodInfo info = new MethodInfo("demo.counter.add", "aoc.demo.Counter", "add", "(I)I",
                false, false, false, false, true, null);
        hooks.registerMethod(info);
        assertNotNull(hooks.methodInfo("demo.counter.add"));
        assertEquals(KEY, hooks.methodInfo("demo.counter.add").key());
        assertTrue(hooks.isHookable("demo.counter.add"));
        assertTrue(hooks.supports("demo.counter.add", HookOperation.SKIP_ORIGINAL));

        HookRegistration reg = hooks.before("demo.counter.add", ctx -> ctx.setArg(0, 9));
        Object[] args = new Object[]{Integer.valueOf(2)};
        assertNotNull(MethodHookBridge.before(KEY, null, args));
        assertEquals(9, ((Number) args[0]).intValue());
        reg.close();

        MethodInfo abstractMethod = new MethodInfo("demo.abstract", "aoc.demo.Counter", "x", "()V",
                false, true, false, false, true, null);
        assertTrue(abstractMethod.capabilities().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> hooks.on("demo.abstract", new MethodHook() {}));
        assertThrows(IllegalArgumentException.class, () -> hooks.on("no.such.id", new MethodHook() {}));
        hooks.before(KEY, ctx -> ctx.setArg(0, "bad"));
        Object[] badArgs = new Object[]{Integer.valueOf(1)};
        assertNotNull(MethodHookBridge.before(KEY, null, badArgs));
        assertEquals(1, MethodHooks.errorCount());
        assertTrue(MethodHooks.lastError().contains("must be an integer"));
    }

    @Test
    void loadsIndexJsonAndResolvesStableIds() {
        String index = "{\"schema\":1,\"classes\":[{\"name\":\"aoc/demo/Counter\",\"methods\":["
                + "{\"id\":\"demo.counter.add\",\"name\":\"add\",\"desc\":\"(I)I\",\"hookable\":true},"
                + "{\"id\":\"demo.counter.abstract\",\"name\":\"abs\",\"desc\":\"()V\",\"abstract\":true,\"hookable\":false},"
                + "{\"id\":\"demo.counter.ctor\",\"name\":\"<init>\",\"desc\":\"()V\",\"constructor\":true,\"hookable\":false}]}]}";
        assertEquals(3, MethodHooks.loadIndexJson(index));
        MethodInfo info = MethodHooks.methodInfo("demo.counter.add");
        assertNotNull(info);
        assertEquals(KEY, info.key());
        assertTrue(info.isHookable());
        assertFalse(MethodHooks.isHookable("demo.counter.abstract"));
        assertFalse(MethodHooks.isHookable("demo.counter.ctor"));
        MethodHooks.INSTANCE.before("demo.counter.add", ctx -> ctx.setArg(0, 5));
        Object[] args = new Object[]{Integer.valueOf(1)};
        assertNotNull(MethodHookBridge.before(KEY, null, args));
        assertEquals(5, ((Number) args[0]).intValue());
        assertNull(MethodHooks.INSTANCE.onIfAvailable("demo.counter.abstract", new MethodHook() {}));
        assertNull(MethodHooks.INSTANCE.onIfAvailable("missing.method", new MethodHook() {}));
        HookRegistration optional = MethodHooks.INSTANCE.onIfAvailable("demo.counter.add", new MethodHook() {});
        assertNotNull(optional);
        optional.close();
    }
}
