package sheep.loader.asm;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import sheep.loader.hook.MethodHookBridge;

import java.util.ArrayList;
import java.util.List;

/**
 * Wraps arbitrary methods that have registered generic method hooks. The
 * original implementation is renamed to a synthetic private method and a new
 * method with the original name/descriptor dispatches through
 * {@link MethodHookBridge}. Non-hookable methods and classes with no hooks are
 * left byte-for-byte untouched by the caller.
 */
public final class GenericMethodHookTransformer {
    private static final String BRIDGE = "sheep/loader/hook/MethodHookBridge";
    private static final String DECISION = BRIDGE + "$Decision";
    private static final String OBJECT = "java/lang/Object";
    private static final String OBJECT_ARRAY_DESC = "[Ljava/lang/Object;";

    /** Returns transformed class bytes, or null when this class has no hooked methods. */
    public byte[] transform(String className, byte[] bytes) {
        if (className == null || bytes == null || className.startsWith("sheep/") || className.startsWith("java/")
                || className.startsWith("javax/") || className.startsWith("sun/") || className.startsWith("jdk/")) {
            return null;
        }
        ClassNode cn = new ClassNode();
        new ClassReader(bytes).accept(cn, ClassReader.EXPAND_FRAMES);
        List<MethodNode> additions = new ArrayList<MethodNode>();
        boolean any = false;
        for (MethodNode m : new ArrayList<MethodNode>(cn.methods)) {
            if ("<init>".equals(m.name) || "<clinit>".equals(m.name)) {
                continue;
            }
            if ((m.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) {
                continue;
            }
            String key = className + "#" + m.name + m.desc;
            if (!MethodHookBridge.isHooked(key)) {
                continue;
            }
            any = true;
            String originalName = m.name;
            String renamed = uniqueOriginalName(cn, m.name, m.desc);
            m.name = renamed;
            MethodNode wrapper = buildWrapper(cn, m, originalName, renamed, key, className);
            additions.add(wrapper);
        }
        if (!any) {
            return null;
        }
        cn.methods.addAll(additions);
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cn.accept(cw);
        return cw.toByteArray();
    }

    private static String uniqueOriginalName(ClassNode cn, String name, String desc) {
        String base = "sheep$orig$" + name + "$" + Integer.toHexString(desc.hashCode());
        String candidate = base;
        int n = 0;
        while (hasMethod(cn, candidate, desc)) {
            candidate = base + "$" + (++n);
        }
        return candidate;
    }

    private static boolean hasMethod(ClassNode cn, String name, String desc) {
        for (MethodNode m : cn.methods) {
            if (m.name.equals(name) && m.desc.equals(desc)) {
                return true;
            }
        }
        return false;
    }

    private static MethodNode buildWrapper(ClassNode cn, MethodNode original, String name, String originalName,
                                           String key, String owner) {
        boolean isStatic = (original.access & Opcodes.ACC_STATIC) != 0;
        boolean isInterface = (cn.access & Opcodes.ACC_INTERFACE) != 0;
        boolean isPrivate = (original.access & Opcodes.ACC_PRIVATE) != 0;
        Type[] args = Type.getArgumentTypes(original.desc);
        Type ret = Type.getReturnType(original.desc);
        int[] paramSlots = new int[args.length];
        int nextLocal = isStatic ? 0 : 1;
        for (int i = 0; i < args.length; i++) {
            paramSlots[i] = nextLocal;
            nextLocal += args[i].getSize();
        }
        int argsSlot = nextLocal++;
        int decisionSlot = nextLocal++;
        int resultSlot = -1;
        if (ret.getSort() != Type.VOID) {
            resultSlot = nextLocal;
            nextLocal += ret.getSize();
        }

        int wrapperAccess = original.access & ~Opcodes.ACC_SYNCHRONIZED;
        String[] exceptions = original.exceptions == null ? null
                : original.exceptions.toArray(new String[original.exceptions.size()]);
        MethodNode w = new MethodNode(Opcodes.ASM9, wrapperAccess, name, original.desc, original.signature, exceptions);
        w.visitCode();

        Label lOriginal = new Label();
        Label lCopyArgs = new Label();
        Label lSkipDefault = new Label();

        // Initialize locals so all branch-merge frames have stable reference types.
        w.visitInsn(Opcodes.ACONST_NULL);
        w.visitVarInsn(Opcodes.ASTORE, argsSlot);
        w.visitInsn(Opcodes.ACONST_NULL);
        w.visitVarInsn(Opcodes.ASTORE, decisionSlot);

        w.visitLdcInsn(key);
        w.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "isHooked", "(Ljava/lang/String;)Z", false);
        w.visitJumpInsn(Opcodes.IFEQ, lOriginal);

        // Build boxed Object[] arguments.
        pushInt(w, args.length);
        w.visitTypeInsn(Opcodes.ANEWARRAY, OBJECT);
        w.visitVarInsn(Opcodes.ASTORE, argsSlot);
        for (int i = 0; i < args.length; i++) {
            w.visitVarInsn(Opcodes.ALOAD, argsSlot);
            pushInt(w, i);
            w.visitVarInsn(loadOpcode(args[i]), paramSlots[i]);
            box(w, args[i]);
            w.visitInsn(Opcodes.AASTORE);
        }

        // MethodHookBridge.Decision decision = before(key, self, args)
        w.visitLdcInsn(key);
        if (isStatic) {
            w.visitInsn(Opcodes.ACONST_NULL);
        } else {
            w.visitVarInsn(Opcodes.ALOAD, 0);
        }
        w.visitVarInsn(Opcodes.ALOAD, argsSlot);
        w.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "before",
                "(Ljava/lang/String;Ljava/lang/Object;[Ljava/lang/Object;)L" + DECISION + ";", false);
        w.visitVarInsn(Opcodes.ASTORE, decisionSlot);

        w.visitVarInsn(Opcodes.ALOAD, decisionSlot);
        w.visitJumpInsn(Opcodes.IFNULL, lOriginal);

        w.visitVarInsn(Opcodes.ALOAD, decisionSlot);
        w.visitFieldInsn(Opcodes.GETFIELD, DECISION, "skipOriginal", "Z");
        w.visitJumpInsn(Opcodes.IFEQ, lCopyArgs);

        // Skip original body: return overridden value or the JVM default value.
        w.visitVarInsn(Opcodes.ALOAD, decisionSlot);
        w.visitFieldInsn(Opcodes.GETFIELD, DECISION, "hasReturnValue", "Z");
        w.visitJumpInsn(Opcodes.IFEQ, lSkipDefault);
        if (ret.getSort() != Type.VOID) {
            w.visitVarInsn(Opcodes.ALOAD, decisionSlot);
            w.visitFieldInsn(Opcodes.GETFIELD, DECISION, "returnValue", "Ljava/lang/Object;");
            unbox(w, ret);
            w.visitInsn(returnOpcode(ret));
        } else {
            w.visitInsn(Opcodes.RETURN);
        }

        w.visitLabel(lSkipDefault);
        emitLocalsFrame(w, owner, isStatic, args, argsSlot, decisionSlot);
        if (ret.getSort() == Type.VOID) {
            w.visitInsn(Opcodes.RETURN);
        } else {
            emitDefault(w, ret);
            w.visitInsn(returnOpcode(ret));
        }

        // Copy possibly modified arguments back into argument locals.
        w.visitLabel(lCopyArgs);
        emitLocalsFrame(w, owner, isStatic, args, argsSlot, decisionSlot);
        for (int i = 0; i < args.length; i++) {
            w.visitVarInsn(Opcodes.ALOAD, argsSlot);
            pushInt(w, i);
            w.visitInsn(Opcodes.AALOAD);
            unbox(w, args[i]);
            w.visitVarInsn(storeOpcode(args[i]), paramSlots[i]);
        }

        // Original invocation path (also reached when no hooks are registered).
        w.visitLabel(lOriginal);
        emitLocalsFrame(w, owner, isStatic, args, argsSlot, decisionSlot);
        if (!isStatic) {
            w.visitVarInsn(Opcodes.ALOAD, 0);
        }
        for (int i = 0; i < args.length; i++) {
            w.visitVarInsn(loadOpcode(args[i]), paramSlots[i]);
        }
        int invokeOp;
        if (isStatic) {
            invokeOp = Opcodes.INVOKESTATIC;
        } else if (isPrivate) {
            invokeOp = Opcodes.INVOKESPECIAL;
        } else if (isInterface) {
            invokeOp = Opcodes.INVOKEINTERFACE;
        } else {
            invokeOp = Opcodes.INVOKEVIRTUAL;
        }
        w.visitMethodInsn(invokeOp, owner, originalName, original.desc, isInterface && !isStatic);

        if (ret.getSort() == Type.VOID) {
            w.visitLdcInsn(key);
            emitSelf(w, isStatic);
            w.visitVarInsn(Opcodes.ALOAD, argsSlot);
            w.visitInsn(Opcodes.ACONST_NULL);
            w.visitInsn(Opcodes.ICONST_0);
            w.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "after",
                    "(Ljava/lang/String;Ljava/lang/Object;[Ljava/lang/Object;Ljava/lang/Object;Z)Ljava/lang/Object;", false);
            w.visitInsn(Opcodes.POP);
            w.visitInsn(Opcodes.RETURN);
        } else {
            w.visitVarInsn(storeOpcode(ret), resultSlot);
            w.visitLdcInsn(key);
            emitSelf(w, isStatic);
            w.visitVarInsn(Opcodes.ALOAD, argsSlot);
            w.visitVarInsn(loadOpcode(ret), resultSlot);
            box(w, ret);
            w.visitInsn(Opcodes.ICONST_1);
            w.visitMethodInsn(Opcodes.INVOKESTATIC, BRIDGE, "after",
                    "(Ljava/lang/String;Ljava/lang/Object;[Ljava/lang/Object;Ljava/lang/Object;Z)Ljava/lang/Object;", false);
            unbox(w, ret);
            w.visitInsn(returnOpcode(ret));
        }
        w.visitMaxs(0, nextLocal);
        w.visitEnd();
        w.maxLocals = nextLocal;
        return w;
    }

    private static void emitSelf(MethodNode w, boolean isStatic) {
        if (isStatic) {
            w.visitInsn(Opcodes.ACONST_NULL);
        } else {
            w.visitVarInsn(Opcodes.ALOAD, 0);
        }
    }

    private static void emitLocalsFrame(MethodNode w, String owner, boolean isStatic, Type[] args,
                                        int argsSlot, int decisionSlot) {
        List<Object> locals = new ArrayList<Object>();
        if (!isStatic) {
            locals.add(owner);
        }
        for (Type arg : args) {
            switch (arg.getSort()) {
                case Type.BOOLEAN:
                case Type.BYTE:
                case Type.CHAR:
                case Type.SHORT:
                case Type.INT:
                    locals.add(Integer.valueOf(Opcodes.INTEGER));
                    break;
                case Type.FLOAT:
                    locals.add(Integer.valueOf(Opcodes.FLOAT));
                    break;
                case Type.LONG:
                    locals.add(Integer.valueOf(Opcodes.LONG));
                    break;
                case Type.DOUBLE:
                    locals.add(Integer.valueOf(Opcodes.DOUBLE));
                    break;
                case Type.ARRAY:
                    locals.add(arg.getDescriptor());
                    break;
                case Type.OBJECT:
                    locals.add(arg.getInternalName());
                    break;
                default:
                    throw new IllegalStateException("unsupported argument type " + arg);
            }
        }
        locals.add(OBJECT_ARRAY_DESC);
        locals.add(DECISION);
        w.visitFrame(Opcodes.F_NEW, locals.size(), locals.toArray(new Object[locals.size()]), 0, new Object[0]);
    }

    private static int loadOpcode(Type t) {
        switch (t.getSort()) {
            case Type.BOOLEAN:
            case Type.BYTE:
            case Type.CHAR:
            case Type.SHORT:
            case Type.INT:
                return Opcodes.ILOAD;
            case Type.FLOAT:
                return Opcodes.FLOAD;
            case Type.LONG:
                return Opcodes.LLOAD;
            case Type.DOUBLE:
                return Opcodes.DLOAD;
            default:
                return Opcodes.ALOAD;
        }
    }

    private static int storeOpcode(Type t) {
        switch (t.getSort()) {
            case Type.BOOLEAN:
            case Type.BYTE:
            case Type.CHAR:
            case Type.SHORT:
            case Type.INT:
                return Opcodes.ISTORE;
            case Type.FLOAT:
                return Opcodes.FSTORE;
            case Type.LONG:
                return Opcodes.LSTORE;
            case Type.DOUBLE:
                return Opcodes.DSTORE;
            default:
                return Opcodes.ASTORE;
        }
    }

    private static int returnOpcode(Type t) {
        if (t.getSort() == Type.VOID) return Opcodes.RETURN;
        return t.getOpcode(Opcodes.IRETURN);
    }

    private static void pushInt(MethodNode w, int value) {
        if (value >= -1 && value <= 5) {
            w.visitInsn(Opcodes.ICONST_0 + value);
        } else if (value >= Byte.MIN_VALUE && value <= Byte.MAX_VALUE) {
            w.visitIntInsn(Opcodes.BIPUSH, value);
        } else if (value >= Short.MIN_VALUE && value <= Short.MAX_VALUE) {
            w.visitIntInsn(Opcodes.SIPUSH, value);
        } else {
            w.visitLdcInsn(Integer.valueOf(value));
        }
    }

    private static void box(MethodNode w, Type t) {
        switch (t.getSort()) {
            case Type.BOOLEAN:
                w.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Boolean", "valueOf", "(Z)Ljava/lang/Boolean;", false);
                break;
            case Type.BYTE:
                w.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;", false);
                break;
            case Type.CHAR:
                w.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Character", "valueOf", "(C)Ljava/lang/Character;", false);
                break;
            case Type.SHORT:
            case Type.INT:
                w.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Integer", "valueOf", "(I)Ljava/lang/Integer;", false);
                break;
            case Type.LONG:
                w.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Long", "valueOf", "(J)Ljava/lang/Long;", false);
                break;
            case Type.FLOAT:
                w.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Float", "valueOf", "(F)Ljava/lang/Float;", false);
                break;
            case Type.DOUBLE:
                w.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/Double", "valueOf", "(D)Ljava/lang/Double;", false);
                break;
            default:
                break;
        }
    }

    private static void unbox(MethodNode w, Type t) {
        switch (t.getSort()) {
            case Type.BOOLEAN:
                w.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Boolean");
                w.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Boolean", "booleanValue", "()Z", false);
                break;
            case Type.BYTE:
            case Type.SHORT:
            case Type.INT:
                w.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Integer");
                w.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Integer", "intValue", "()I", false);
                break;
            case Type.CHAR:
                w.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Character");
                w.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Character", "charValue", "()C", false);
                break;
            case Type.LONG:
                w.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Long");
                w.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Long", "longValue", "()J", false);
                break;
            case Type.FLOAT:
                w.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Float");
                w.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Float", "floatValue", "()F", false);
                break;
            case Type.DOUBLE:
                w.visitTypeInsn(Opcodes.CHECKCAST, "java/lang/Double");
                w.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/Double", "doubleValue", "()D", false);
                break;
            case Type.ARRAY:
                w.visitTypeInsn(Opcodes.CHECKCAST, t.getDescriptor());
                break;
            case Type.OBJECT:
                if (!OBJECT.equals(t.getInternalName())) {
                    w.visitTypeInsn(Opcodes.CHECKCAST, t.getInternalName());
                }
                break;
            default:
                throw new IllegalStateException("unsupported type " + t);
        }
    }

    private static void emitDefault(MethodNode w, Type t) {
        switch (t.getSort()) {
            case Type.BOOLEAN:
            case Type.BYTE:
            case Type.CHAR:
            case Type.SHORT:
            case Type.INT:
                w.visitInsn(Opcodes.ICONST_0);
                break;
            case Type.LONG:
                w.visitInsn(Opcodes.LCONST_0);
                break;
            case Type.FLOAT:
                w.visitInsn(Opcodes.FCONST_0);
                break;
            case Type.DOUBLE:
                w.visitInsn(Opcodes.DCONST_0);
                break;
            default:
                w.visitInsn(Opcodes.ACONST_NULL);
                break;
        }
    }
}
