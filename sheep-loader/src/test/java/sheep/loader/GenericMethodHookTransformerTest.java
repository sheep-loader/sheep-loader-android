package sheep.loader;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import sheep.loader.asm.GenericMethodHookTransformer;
import sheep.loader.hook.MethodHookBridge;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class GenericMethodHookTransformerTest {
    private static final String OWNER = "sample/HookTarget";

    @BeforeEach
    void setup() {
        MethodHookBridge.resetForTests();
    }

    @AfterEach
    void cleanup() {
        MethodHookBridge.resetForTests();
    }

    @Test
    void beforeAfterArgsReturnSkipAndPrimitiveTypesWork() throws Exception {
        final Set<String> hooked = new HashSet<String>();
        hooked.add(OWNER + "#add(II)I");
        hooked.add(OWNER + "#skipMe(I)I");
        hooked.add(OWNER + "#skipDefault(I)I");
        hooked.add(OWNER + "#mix(JI)J");
        hooked.add(OWNER + "#join(Ljava/lang/String;Z)Ljava/lang/String;");
        hooked.add(OWNER + "#notify(Ljava/lang/String;)V");
        final List<String> events = new ArrayList<String>();
        final AtomicInteger errors = new AtomicInteger();
        MethodHookBridge.setDispatcher(new MethodHookBridge.Dispatcher() {
            @Override
            public boolean isHooked(String methodKey) {
                return hooked.contains(methodKey);
            }

            @Override
            public MethodHookBridge.Decision before(String methodKey, Object self, Object[] args) {
                events.add("before:" + methodKey + ":" + (self == null ? "static" : "instance")
                        + ":" + args.length);
                if (methodKey.endsWith("#add(II)I")) {
                    if (((Number) args[0]).intValue() == 1) errors.incrementAndGet();
                    args[0] = 10;
                    if (args[1] instanceof String) throw new IllegalStateException("bad");
                    return new MethodHookBridge.Decision(false, false, null);
                }
                if (methodKey.endsWith("#skipMe(I)I")) {
                    return new MethodHookBridge.Decision(true, true, -7);
                }
                if (methodKey.endsWith("#skipDefault(I)I")) {
                    return new MethodHookBridge.Decision(true, false, null);
                }
                if (methodKey.endsWith("#mix(JI)J")) {
                    args[0] = 5L;
                    return new MethodHookBridge.Decision(false, false, null);
                }
                if (methodKey.endsWith("#join(Ljava/lang/String;Z)Ljava/lang/String;")) {
                    args[0] = "X";
                    return new MethodHookBridge.Decision(false, false, null);
                }
                return new MethodHookBridge.Decision(false, false, null);
            }

            @Override
            public Object after(String methodKey, Object self, Object[] args, Object returnValue, boolean hasReturnValue) {
                events.add("after:" + methodKey + ":" + (hasReturnValue ? "ret" : "void"));
                if (methodKey.endsWith("#add(II)I")) {
                    return Integer.valueOf(((Number) returnValue).intValue() * 2);
                }
                if (methodKey.endsWith("#mix(JI)J")) {
                    return Long.valueOf(((Number) returnValue).longValue() * 3L);
                }
                if (methodKey.endsWith("#join(Ljava/lang/String;Z)Ljava/lang/String;")) {
                    return returnValue + "?";
                }
                return returnValue;
            }
        });

        byte[] transformed = new GenericMethodHookTransformer().transform(OWNER, fixtureBytes());
        assertNotNull(transformed);
        Class<?> cls = load(transformed);
        Method add = cls.getMethod("add", int.class, int.class);
        assertEquals(30, ((Integer) add.invoke(null, 1, 5)).intValue());
        assertEquals(1, errors.get());
        assertTrue(events.contains("before:" + OWNER + "#add(II)I:static:2"), events.toString());
        assertTrue(events.contains("after:" + OWNER + "#add(II)I:ret"), events.toString());

        assertEquals(-7, ((Integer) cls.getMethod("skipMe", int.class).invoke(null, 3)).intValue());
        assertEquals(0, ((Integer) cls.getMethod("skipDefault", int.class).invoke(null, 3)).intValue());

        assertEquals(21L, ((Long) cls.getMethod("mix", long.class, int.class).invoke(null, 1L, 2)).longValue());
        Object instance = cls.getConstructor().newInstance();
        assertEquals("X!?", cls.getMethod("join", String.class, boolean.class).invoke(instance, "a", true));
        assertTrue(events.contains("before:" + OWNER + "#join(Ljava/lang/String;Z)Ljava/lang/String;:instance:2"), events.toString());
        cls.getMethod("notify", String.class).invoke(null, "hello");
        assertTrue(events.contains("after:" + OWNER + "#notify(Ljava/lang/String;)V:void"), events.toString());
    }

    @Test
    void unhookedMethodsAndClassesAreUntouched() throws Exception {
        final Set<String> hooked = new HashSet<String>();
        hooked.add(OWNER + "#add(II)I");
        MethodHookBridge.setDispatcher(new MethodHookBridge.Dispatcher() {
            @Override public boolean isHooked(String methodKey) { return hooked.contains(methodKey); }
            @Override public MethodHookBridge.Decision before(String key, Object self, Object[] args) {
                return new MethodHookBridge.Decision(false, false, null);
            }
            @Override public Object after(String key, Object self, Object[] args, Object ret, boolean hasRet) { return ret; }
        });
        GenericMethodHookTransformer transformer = new GenericMethodHookTransformer();
        assertNull(transformer.transform("sample/Other", fixtureBytes()));
        byte[] bytes = transformer.transform(OWNER, fixtureBytes());
        assertNotNull(bytes);
        Class<?> cls = load(bytes);
        assertEquals(6, ((Integer) cls.getMethod("add", int.class, int.class).invoke(null, 1, 5)).intValue());
        assertEquals(30, ((Integer) cls.getMethod("skipMe", int.class).invoke(null, 3)).intValue());
        assertEquals(10L, ((Long) cls.getMethod("mix", long.class, int.class).invoke(null, 4L, 6)).longValue());
        Object instance = cls.getConstructor().newInstance();
        assertEquals("a!", cls.getMethod("join", String.class, boolean.class).invoke(instance, "a", true));
    }

    private static Class<?> load(byte[] bytes) throws Exception {
        final byte[][] holder = {bytes};
        ClassLoader loader = new ClassLoader(GenericMethodHookTransformerTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if ("sample.HookTarget".equals(name)) {
                    Class<?> c = findLoadedClass(name);
                    if (c == null) {
                        c = defineClass(name, holder[0], 0, holder[0].length);
                    }
                    if (resolve) resolveClass(c);
                    return c;
                }
                return super.loadClass(name, resolve);
            }
        };
        return Class.forName("sample.HookTarget", true, loader);
    }

    private static byte[] fixtureBytes() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, OWNER, null, "java/lang/Object", null);
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();

        MethodVisitor add = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "add", "(II)I", null, null);
        add.visitCode();
        add.visitVarInsn(Opcodes.ILOAD, 0);
        add.visitVarInsn(Opcodes.ILOAD, 1);
        add.visitInsn(Opcodes.IADD);
        add.visitInsn(Opcodes.IRETURN);
        add.visitMaxs(2, 2);
        add.visitEnd();

        MethodVisitor skipMe = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "skipMe", "(I)I", null, null);
        skipMe.visitCode();
        skipMe.visitVarInsn(Opcodes.ILOAD, 0);
        skipMe.visitIntInsn(Opcodes.BIPUSH, 10);
        skipMe.visitInsn(Opcodes.IMUL);
        skipMe.visitInsn(Opcodes.IRETURN);
        skipMe.visitMaxs(2, 1);
        skipMe.visitEnd();

        MethodVisitor skipDefault = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "skipDefault", "(I)I", null, null);
        skipDefault.visitCode();
        skipDefault.visitVarInsn(Opcodes.ILOAD, 0);
        skipDefault.visitInsn(Opcodes.IRETURN);
        skipDefault.visitMaxs(1, 1);
        skipDefault.visitEnd();

        MethodVisitor mix = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "mix", "(JI)J", null, null);
        mix.visitCode();
        mix.visitVarInsn(Opcodes.LLOAD, 0);
        mix.visitVarInsn(Opcodes.ILOAD, 2);
        mix.visitInsn(Opcodes.I2L);
        mix.visitInsn(Opcodes.LADD);
        mix.visitInsn(Opcodes.LRETURN);
        mix.visitMaxs(4, 3);
        mix.visitEnd();

        MethodVisitor join = cw.visitMethod(Opcodes.ACC_PUBLIC, "join", "(Ljava/lang/String;Z)Ljava/lang/String;", null, null);
        join.visitCode();
        join.visitVarInsn(Opcodes.ILOAD, 2);
        Label noBang = new Label();
        join.visitJumpInsn(Opcodes.IFEQ, noBang);
        join.visitVarInsn(Opcodes.ALOAD, 1);
        join.visitLdcInsn("!");
        join.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "concat", "(Ljava/lang/String;)Ljava/lang/String;", false);
        join.visitInsn(Opcodes.ARETURN);
        join.visitLabel(noBang);
        join.visitVarInsn(Opcodes.ALOAD, 1);
        join.visitInsn(Opcodes.ARETURN);
        join.visitMaxs(2, 3);
        join.visitEnd();

        MethodVisitor notify = cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "notify", "(Ljava/lang/String;)V", null, null);
        notify.visitCode();
        notify.visitInsn(Opcodes.RETURN);
        notify.visitMaxs(0, 1);
        notify.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }
}
