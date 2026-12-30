package sheep.mobile.patcher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * Generates generic method wrappers for explicitly selected methods. Unlike
 * MobileHookSpec's hand-written templates, each wrapper is generated from the
 * method descriptor and forwards boxed arguments/return values through
 * MobileHooks to the shared MethodHookBridge dispatcher.
 */
final class GenericSmaliPatcher {
    private static final String HOOKS = "Lsheep/mobile/MobileHooks;";
    private static final String DECISION = "Lsheep/loader/hook/MethodHookBridge$Decision;";
    private static final String ORIG_PREFIX = "sheep$gen$";
    private static final int LOCALS = 7;

    static final class Result {
        final List<GenericHookSpec> applied = new ArrayList<GenericHookSpec>();
        final List<String> missingRequired = new ArrayList<String>();
        final List<String> missingOptional = new ArrayList<String>();
        final List<String> notes = new ArrayList<String>();
        final java.util.Set<Path> changedRoots = new LinkedHashSet<Path>();
        boolean changed;
    }

    private final List<GenericHookSpec> hooks;

    GenericSmaliPatcher(List<GenericHookSpec> hooks) {
        this.hooks = hooks == null ? new ArrayList<GenericHookSpec>() : hooks;
    }

    Result patch(List<Path> smaliRoots) throws IOException {
        Result result = new Result();
        if (hooks.isEmpty()) return result;
        Map<String, List<GenericHookSpec>> byOwner = new LinkedHashMap<String, List<GenericHookSpec>>();
        for (GenericHookSpec spec : hooks) {
            List<GenericHookSpec> list = byOwner.get(spec.owner);
            if (list == null) {
                list = new ArrayList<GenericHookSpec>();
                byOwner.put(spec.owner, list);
            }
            list.add(spec);
        }
        for (Map.Entry<String, List<GenericHookSpec>> e : byOwner.entrySet()) {
            String owner = e.getKey();
            Path file = null;
            for (Path root : smaliRoots) {
                Path candidate = root.resolve(owner + ".smali");
                if (Files.isRegularFile(candidate)) {
                    file = candidate;
                    break;
                }
            }
            if (file == null) {
                for (GenericHookSpec spec : e.getValue()) {
                    addMissing(result, spec, "class not found");
                }
                continue;
            }
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            List<String> lines = new ArrayList<String>();
            for (String l : text.split("\n", -1)) lines.add(l);
            boolean changed = false;
            for (GenericHookSpec spec : e.getValue()) {
                String why = patchOne(lines, spec, result);
                if (why == null) {
                    result.applied.add(spec);
                    changed = true;
                } else {
                    addMissing(result, spec, why);
                }
            }
            if (changed) {
                for (Path root : smaliRoots) {
                    if (file.startsWith(root)) {
                        result.changedRoots.add(root);
                        break;
                    }
                }
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < lines.size(); i++) {
                    if (i > 0) sb.append('\n');
                    sb.append(lines.get(i));
                }
                Files.write(file, sb.toString().getBytes(StandardCharsets.UTF_8));
                result.changed = true;
            }
        }
        return result;
    }

    private static void addMissing(Result result, GenericHookSpec spec, String why) {
        String msg = "generic hook " + spec.signature() + ": " + why;
        if (spec.optional) {
            result.missingOptional.add(msg);
            result.notes.add("optional generic hook skipped: " + msg);
        } else {
            result.missingRequired.add(msg);
        }
    }

    /** Returns null when patched, or the reason it was skipped. */
    private static String patchOne(List<String> lines, GenericHookSpec spec, Result result) {
        String sig = spec.method + spec.desc;
        int start = -1;
        for (int i = 0; i < lines.size(); i++) {
            String t = lines.get(i).trim();
            if (t.startsWith(".method ") && t.endsWith(" " + sig)) {
                start = i;
                break;
            }
        }
        if (start < 0) return "method not found";
        int end = -1;
        for (int i = start + 1; i < lines.size(); i++) {
            if (lines.get(i).trim().equals(".end method")) {
                end = i;
                break;
            }
        }
        if (end < 0) return "malformed smali method block";
        String header = lines.get(start);
        String trimmed = header.trim();
        String rest = trimmed.substring(".method ".length());
        int idx = rest.length() - sig.length();
        if (idx <= 0 || !rest.endsWith(sig) || rest.charAt(idx - 1) != ' ') {
            return "unable to parse method header";
        }
        String flags = rest.substring(0, idx - 1).trim();
        if (hasFlag(flags, "abstract") || hasFlag(flags, "native")) {
            return "method is abstract/native";
        }
        if (hasFlag(flags, "constructor")) {
            return "constructors are not hookable";
        }
        boolean isStatic = hasFlag(flags, "static");
        boolean isPrivate = hasFlag(flags, "private");
        String renamed = ORIG_PREFIX + sig;
        if (containsMethod(lines, renamed)) {
            return "method already has a generic hook wrapper";
        }
        int hash = spec.key.hashCode();
        String suffix = Integer.toHexString(hash);
        String labelOrig = "gen_orig_" + suffix;
        String labelCopy = "gen_copy_" + suffix;
        String labelSkipDefault = "gen_skip_default_" + suffix;

        // Rename original declaration while keeping its flags/body intact.
        String renamedHeader = header.substring(0, header.length() - sig.length()) + renamed;
        lines.set(start, renamedHeader);

        String wrapper = generateWrapper(spec, flags, isStatic, isPrivate, suffix, labelOrig, labelCopy, labelSkipDefault);
        String[] wl = wrapper.split("\n");
        int insertAt = end + 1;
        for (int i = 0; i < wl.length; i++) {
            lines.add(insertAt + i, wl[i]);
        }
        return null;
    }

    private static boolean containsMethod(List<String> lines, String nameAndDesc) {
        for (String line : lines) {
            String t = line.trim();
            if (t.startsWith(".method ") && t.endsWith(" " + nameAndDesc)) return true;
        }
        return false;
    }

    private static String generateWrapper(GenericHookSpec spec, String flags, boolean isStatic, boolean isPrivate,
                                          String suffix, String labelOrig, String labelCopy, String labelSkipDefault) {
        List<String> params = paramDescriptors(spec.desc);
        String ret = returnDesc(spec.desc);
        List<String> starts = paramStartRegs(spec.desc, isStatic);
        List<String> flat = paramRegsWithWide(spec.desc, isStatic);
        StringBuilder b = new StringBuilder();
        b.append(".method ").append(flags).append(' ').append(spec.method).append(spec.desc).append('\n');
        b.append("    .locals ").append(LOCALS).append('\n');
        b.append("    const/4 v0, 0x0\n");
        if (isStatic) {
            b.append("    const/4 v1, 0x0\n");
        } else {
            b.append("    move-object v1, p0\n");
        }
        b.append("    const-string v5, \"").append(escape(spec.key)).append("\"\n");
        b.append("    invoke-static {v5}, ").append(HOOKS)
                .append("->isMethodHooked(Ljava/lang/String;)Z\n");
        b.append("    move-result v4\n");
        b.append("    if-eqz v4, :").append(labelOrig).append('\n');

        // Build boxed Object[] args.
        b.append("    const/16 v6, 0x").append(Integer.toHexString(params.size())).append('\n');
        b.append("    new-array v0, v6, [Ljava/lang/Object;\n");
        for (int i = 0; i < params.size(); i++) {
            String d = params.get(i);
            String p = starts.get(i);
            b.append("    const/16 v6, 0x").append(Integer.toHexString(i)).append('\n');
            emitBoxParam(b, d, p, isStatic);
            b.append("    aput-object v5, v0, v6\n");
        }

        // Decision decision = MobileHooks.beforeMethod(key, self, args)
        b.append("    const-string v5, \"").append(escape(spec.key)).append("\"\n");
        b.append("    invoke-static {v5, v1, v0}, ").append(HOOKS)
                .append("->beforeMethod(Ljava/lang/String;Ljava/lang/Object;[Ljava/lang/Object;)")
                .append(DECISION).append('\n');
        b.append("    move-result-object v2\n");
        b.append("    if-eqz v2, :").append(labelOrig).append('\n');
        b.append("    iget-boolean v4, v2, ").append(DECISION).append("->skipOriginal:Z\n");
        b.append("    if-eqz v4, :").append(labelCopy).append('\n');

        // Skip original body: return override or default.
        b.append("    iget-boolean v4, v2, ").append(DECISION).append("->hasReturnValue:Z\n");
        b.append("    if-eqz v4, :").append(labelSkipDefault).append('\n');
        if ("V".equals(ret)) {
            b.append("    return-void\n");
        } else {
            b.append("    iget-object v5, v2, ").append(DECISION).append("->returnValue:Ljava/lang/Object;\n");
            emitUnboxFromV5(b, ret);
            emitReturn(b, ret);
        }
        b.append("    :").append(labelSkipDefault).append('\n');
        emitDefaultAndReturn(b, ret);

        // Copy possibly mutated args back into parameter registers.
        b.append("    :").append(labelCopy).append('\n');
        for (int i = 0; i < params.size(); i++) {
            String d = params.get(i);
            String p = starts.get(i);
            b.append("    const/16 v6, 0x").append(Integer.toHexString(i)).append('\n');
            b.append("    aget-object v5, v0, v6\n");
            emitUnboxFromV5(b, d);
            if ("J".equals(d) || "D".equals(d)) {
                b.append("    move-wide ").append(p).append(", v3\n");
            } else if (d.startsWith("L") || d.startsWith("[")) {
                b.append("    move-object ").append(p).append(", v3\n");
            } else {
                b.append("    move ").append(p).append(", v3\n");
            }
        }

        // Original invocation path.
        b.append("    :").append(labelOrig).append('\n');
        List<String> callRegs = new ArrayList<String>();
        if (!isStatic) callRegs.add("p0");
        callRegs.addAll(flat);
        b.append("    ");
        emitInvoke(b, isStatic ? "invoke-static" : (isPrivate ? "invoke-direct" : "invoke-virtual"),
                "L" + spec.owner + ";->" + renamedName(spec) + spec.desc, callRegs);

        if ("V".equals(ret)) {
            b.append("    const-string v5, \"").append(escape(spec.key)).append("\"\n");
            b.append("    const/4 v2, 0x0\n");
            b.append("    const/4 v4, 0x0\n");
            b.append("    invoke-static {v5, v1, v0, v2, v4}, ").append(HOOKS)
                    .append("->afterMethod(Ljava/lang/String;Ljava/lang/Object;[Ljava/lang/Object;Ljava/lang/Object;Z)Ljava/lang/Object;\n");
            b.append("    move-result-object v2\n");
            b.append("    return-void\n");
        } else {
            b.append("    ").append(resultMoveOpcode(ret)).append(" v3\n");
            // Box original result into v2 for afterMethod.
            emitBoxResult(b, ret);
            b.append("    const-string v5, \"").append(escape(spec.key)).append("\"\n");
            b.append("    const/4 v4, 0x1\n");
            b.append("    invoke-static {v5, v1, v0, v2, v4}, ").append(HOOKS)
                    .append("->afterMethod(Ljava/lang/String;Ljava/lang/Object;[Ljava/lang/Object;Ljava/lang/Object;Z)Ljava/lang/Object;\n");
            b.append("    move-result-object v2\n");
            b.append("    move-object v5, v2\n");
            emitUnboxFromV5(b, ret);
            emitReturn(b, ret);
        }
        b.append(".end method\n");
        return b.toString();
    }

    private static String renamedName(GenericHookSpec spec) {
        return ORIG_PREFIX + spec.method;
    }

    private static void emitBoxParam(StringBuilder b, String desc, String pReg, boolean isStatic) {
        char c = desc.charAt(0);
        if (c == 'L' || c == '[') {
            b.append("    move-object v5, ").append(pReg).append('\n');
            return;
        }
        String target;
        String boxDesc;
        boolean wide = false;
        switch (c) {
            case 'Z':
                target = "Ljava/lang/Boolean;->valueOf(Z)Ljava/lang/Boolean;";
                boxDesc = "(Z)Ljava/lang/Boolean;";
                break;
            case 'B':
            case 'S':
            case 'I':
                target = "Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;";
                boxDesc = "(I)Ljava/lang/Integer;";
                break;
            case 'C':
                target = "Ljava/lang/Character;->valueOf(C)Ljava/lang/Character;";
                boxDesc = "(C)Ljava/lang/Character;";
                break;
            case 'F':
                target = "Ljava/lang/Float;->valueOf(F)Ljava/lang/Float;";
                boxDesc = "(F)Ljava/lang/Float;";
                break;
            case 'J':
                target = "Ljava/lang/Long;->valueOf(J)Ljava/lang/Long;";
                boxDesc = "(J)Ljava/lang/Long;";
                wide = true;
                break;
            case 'D':
                target = "Ljava/lang/Double;->valueOf(D)Ljava/lang/Double;";
                boxDesc = "(D)Ljava/lang/Double;";
                wide = true;
                break;
            default:
                throw new IllegalStateException("unsupported descriptor " + desc);
        }
        List<String> regs = new ArrayList<String>();
        regs.add(pReg);
        if (wide) regs.add(nextP(pReg));
        emitInvokeStaticString(b, target, regs);
        b.append("    move-result-object v5\n");
    }

    private static void emitBoxResult(StringBuilder b, String desc) {
        char c = desc.charAt(0);
        if (c == 'L' || c == '[') {
            b.append("    move-object v2, v3\n");
            return;
        }
        String target;
        switch (c) {
            case 'Z': target = "Ljava/lang/Boolean;->valueOf(Z)Ljava/lang/Boolean;"; break;
            case 'B':
            case 'S':
            case 'I': target = "Ljava/lang/Integer;->valueOf(I)Ljava/lang/Integer;"; break;
            case 'C': target = "Ljava/lang/Character;->valueOf(C)Ljava/lang/Character;"; break;
            case 'F': target = "Ljava/lang/Float;->valueOf(F)Ljava/lang/Float;"; break;
            case 'J': target = "Ljava/lang/Long;->valueOf(J)Ljava/lang/Long;"; break;
            case 'D': target = "Ljava/lang/Double;->valueOf(D)Ljava/lang/Double;"; break;
            default: throw new IllegalStateException("unsupported return " + desc);
        }
        if (c == 'J' || c == 'D') {
            b.append("    invoke-static {v3, v4}, ").append(target).append('\n');
        } else {
            b.append("    invoke-static {v3}, ").append(target).append('\n');
        }
        b.append("    move-result-object v2\n");
    }

    private static void emitUnboxFromV5(StringBuilder b, String desc) {
        char c = desc.charAt(0);
        switch (c) {
            case 'Z':
                b.append("    check-cast v5, Ljava/lang/Boolean;\n");
                b.append("    invoke-virtual {v5}, Ljava/lang/Boolean;->booleanValue()Z\n");
                b.append("    move-result v3\n");
                break;
            case 'B':
            case 'S':
            case 'I':
                b.append("    check-cast v5, Ljava/lang/Integer;\n");
                b.append("    invoke-virtual {v5}, Ljava/lang/Integer;->intValue()I\n");
                b.append("    move-result v3\n");
                break;
            case 'C':
                b.append("    check-cast v5, Ljava/lang/Character;\n");
                b.append("    invoke-virtual {v5}, Ljava/lang/Character;->charValue()C\n");
                b.append("    move-result v3\n");
                break;
            case 'F':
                b.append("    check-cast v5, Ljava/lang/Float;\n");
                b.append("    invoke-virtual {v5}, Ljava/lang/Float;->floatValue()F\n");
                b.append("    move-result v3\n");
                break;
            case 'J':
                b.append("    check-cast v5, Ljava/lang/Long;\n");
                b.append("    invoke-virtual {v5}, Ljava/lang/Long;->longValue()J\n");
                b.append("    move-result-wide v3\n");
                break;
            case 'D':
                b.append("    check-cast v5, Ljava/lang/Double;\n");
                b.append("    invoke-virtual {v5}, Ljava/lang/Double;->doubleValue()D\n");
                b.append("    move-result-wide v3\n");
                break;
            default:
                b.append("    check-cast v5, ").append(desc).append('\n');
                b.append("    move-object v3, v5\n");
                break;
        }
    }

    private static void emitReturn(StringBuilder b, String desc) {
        char c = desc.charAt(0);
        if (c == 'V') {
            b.append("    return-void\n");
        } else if (c == 'J' || c == 'D') {
            b.append("    return-wide v3\n");
        } else if (c == 'L' || c == '[') {
            b.append("    return-object v3\n");
        } else {
            b.append("    return v3\n");
        }
    }

    private static void emitDefaultAndReturn(StringBuilder b, String desc) {
        char c = desc.charAt(0);
        if (c == 'V') {
            b.append("    return-void\n");
        } else if (c == 'J' || c == 'D') {
            b.append("    const-wide/16 v3, 0x0\n");
            b.append("    return-wide v3\n");
        } else if (c == 'L' || c == '[') {
            b.append("    const/4 v3, 0x0\n");
            b.append("    return-object v3\n");
        } else {
            b.append("    const/4 v3, 0x0\n");
            b.append("    return v3\n");
        }
    }

    private static String resultMoveOpcode(String ret) {
        char c = ret.charAt(0);
        if (c == 'J' || c == 'D') return "move-result-wide";
        if (c == 'L' || c == '[') return "move-result-object";
        return "move-result";
    }

    private static void emitInvokeStaticString(StringBuilder b, String target, List<String> regs) {
        emitInvoke(b, "invoke-static", target, regs);
    }

    private static void emitInvoke(StringBuilder b, String op, String target, List<String> regs) {
        // Use /range when >5 registers or any register number exceeds the 4-bit
        // encoding of the normal invoke format.
        boolean range = regs.size() > 5;
        int max = -1;
        for (String r : regs) {
            int actual = actualReg(r);
            if (actual > 15) range = true;
            if (actual > max) max = actual;
        }
        if (range && regs.size() >= 1) {
            b.append(op).append("/range {").append(regs.get(0)).append(" .. ")
                    .append(regs.get(regs.size() - 1)).append("}, ").append(target).append('\n');
            return;
        }
        b.append(op).append(" {");
        for (int i = 0; i < regs.size(); i++) {
            if (i > 0) b.append(", ");
            b.append(regs.get(i));
        }
        b.append("}, ").append(target).append('\n');
    }

    private static int actualReg(String r) {
        if (r.startsWith("v")) return Integer.parseInt(r.substring(1));
        if (r.startsWith("p")) return LOCALS + Integer.parseInt(r.substring(1));
        return 0;
    }

    private static String nextP(String p) {
        return "p" + (Integer.parseInt(p.substring(1)) + 1);
    }

    private static String escape(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r");
    }

    private static boolean hasFlag(String flags, String flag) {
        for (String f : flags.split("\\s+")) {
            if (f.equals(flag)) return true;
        }
        return false;
    }

    static List<String> paramDescriptors(String desc) {
        List<String> out = new ArrayList<String>();
        int i = 1;
        while (i < desc.length() && desc.charAt(i) != ')') {
            int start = i;
            char c = desc.charAt(i);
            if (c == 'L') {
                int semi = desc.indexOf(';', i);
                if (semi < 0) throw new IllegalArgumentException("bad descriptor " + desc);
                i = semi + 1;
            } else if (c == '[') {
                int j = i;
                while (j < desc.length() && desc.charAt(j) == '[') j++;
                if (j < desc.length() && desc.charAt(j) == 'L') {
                    int semi = desc.indexOf(';', j);
                    if (semi < 0) throw new IllegalArgumentException("bad descriptor " + desc);
                    i = semi + 1;
                } else {
                    i = j + 1;
                }
            } else {
                i++;
            }
            out.add(desc.substring(start, i));
        }
        return out;
    }

    static String returnDesc(String desc) {
        int close = desc.indexOf(')');
        if (close < 0 || close + 1 >= desc.length()) throw new IllegalArgumentException("bad descriptor " + desc);
        return desc.substring(close + 1);
    }

    static List<String> paramStartRegs(String desc, boolean isStatic) {
        List<String> out = new ArrayList<String>();
        List<String> params = paramDescriptors(desc);
        int reg = isStatic ? 0 : 1;
        for (String d : params) {
            out.add("p" + reg);
            if ("J".equals(d) || "D".equals(d)) reg += 2;
            else reg++;
        }
        return out;
    }

    static List<String> paramRegsWithWide(String desc, boolean isStatic) {
        List<String> out = new ArrayList<String>();
        List<String> params = paramDescriptors(desc);
        int reg = isStatic ? 0 : 1;
        for (String d : params) {
            out.add("p" + reg);
            if ("J".equals(d) || "D".equals(d)) {
                out.add("p" + (reg + 1));
                reg += 2;
            } else {
                reg++;
            }
        }
        return out;
    }
}
