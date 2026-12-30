package sheep.mobile.patcher;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Renames hooked methods to {@code sheep$orig$<name>} and appends a generated
 * smali wrapper with the original name that calls {@code sheep.mobile.MobileHooks}.
 * Operates on a baksmali output directory in place.
 */
final class SmaliPatcher {
    private static final String HOOKS = "Lsheep/mobile/MobileHooks;";
    private static final String ORIG_PREFIX = "sheep$orig$";
    private static final String NEW_GAME_CALL = "->initNewGame()V";

    static final class Result {
        final List<MobileHookSpec> applied = new ArrayList<MobileHookSpec>();
        final List<String> missingRequired = new ArrayList<String>();
        final List<String> missingOptional = new ArrayList<String>();
        final List<String> notes = new ArrayList<String>();
        final java.util.Set<Path> changedRoots = new java.util.LinkedHashSet<Path>();
        boolean changed;
    }

    Result patch(Path smaliRoot) throws IOException {
        List<Path> roots = new ArrayList<Path>();
        roots.add(smaliRoot);
        return patch(roots);
    }

    Result patch(List<Path> smaliRoots) throws IOException {
        Result result = new Result();
        Map<String, List<MobileHookSpec>> byOwner = new LinkedHashMap<String, List<MobileHookSpec>>();
        for (MobileHookSpec spec : MobileHookSpec.ALL) {
            List<MobileHookSpec> list = byOwner.get(spec.owner);
            if (list == null) {
                list = new ArrayList<MobileHookSpec>();
                byOwner.put(spec.owner, list);
            }
            list.add(spec);
        }
        for (Map.Entry<String, List<MobileHookSpec>> e : byOwner.entrySet()) {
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
                for (MobileHookSpec spec : e.getValue()) {
                    missing(result, spec, "class not found");
                }
                continue;
            }
            String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            List<String> lines = new ArrayList<String>();
            for (String l : text.split("\n", -1)) {
                lines.add(l);
            }
            boolean fileChanged = false;
            for (MobileHookSpec spec : e.getValue()) {
                String why = patchOne(lines, spec, result);
                if (why == null) {
                    result.applied.add(spec);
                    fileChanged = true;
                } else {
                    missing(result, spec, why);
                }
            }
            if (fileChanged) {
                for (Path root : smaliRoots) {
                    if (file.startsWith(root)) {
                        result.changedRoots.add(root);
                        break;
                    }
                }
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < lines.size(); i++) {
                    if (i > 0) {
                        sb.append('\n');
                    }
                    sb.append(lines.get(i));
                }
                Files.write(file, sb.toString().getBytes(StandardCharsets.UTF_8));
                result.changed = true;
            }
        }
        return result;
    }

    private static void missing(Result r, MobileHookSpec spec, String why) {
        String entry = spec.id + " (" + spec.key() + "): " + why;
        if (spec.required) {
            r.missingRequired.add(entry);
        } else {
            r.missingOptional.add(entry);
        }
    }

    /** Returns null when patched, or the reason it was skipped. */
    private String patchOne(List<String> lines, MobileHookSpec spec, Result result) {
        String sig = spec.method + spec.desc;
        int start = -1;
        for (int i = 0; i < lines.size(); i++) {
            String t = lines.get(i).trim();
            if (t.startsWith(".method ") && t.endsWith(" " + sig)) {
                start = i;
                break;
            }
        }
        if (start < 0) {
            return "method not found";
        }
        int end = -1;
        for (int i = start + 1; i < lines.size(); i++) {
            if (lines.get(i).trim().equals(".end method")) {
                end = i;
                break;
            }
        }
        if (end < 0) {
            return "malformed smali method block";
        }
        String header = lines.get(start);
        String trimmed = header.trim();
        String rest = trimmed.substring(".method ".length());
        int idx = rest.length() - sig.length();
        if (idx <= 0 || !rest.endsWith(sig) || rest.charAt(idx - 1) != ' ') {
            return "unable to parse method header";
        }
        String flags = rest.substring(0, idx - 1).trim();
        if (flags.contains("abstract") || flags.contains("native")) {
            return "method is abstract/native";
        }
        boolean isStatic = hasFlag(flags, "static");
        boolean needsInstance = spec.kind == MobileHookSpec.Kind.CREATE
                || spec.kind == MobileHookSpec.Kind.AFTER_THIS
                || spec.kind == MobileHookSpec.Kind.ENTRY_THIS_INT
                || spec.kind == MobileHookSpec.Kind.ENTRY_THIS_ARG0
                || spec.kind == MobileHookSpec.Kind.LOAD_ACTION
                || spec.kind == MobileHookSpec.Kind.BUILDING_QUEUED
                || spec.kind == MobileHookSpec.Kind.RECRUIT_QUEUED
                || spec.kind == MobileHookSpec.Kind.ARMY_MOVE
                || spec.kind == MobileHookSpec.Kind.LAUNCHER_CREATED;
        boolean needsStatic = spec.kind == MobileHookSpec.Kind.FILE_OVERLAY
                || spec.kind == MobileHookSpec.Kind.TURN
                || spec.kind == MobileHookSpec.Kind.SAVE
                || spec.kind == MobileHookSpec.Kind.WAR_RESULT
                || spec.kind == MobileHookSpec.Kind.PEACE_RESULT
                || spec.kind == MobileHookSpec.Kind.DIPLOMACY_VOID
                || spec.kind == MobileHookSpec.Kind.ACCESS_RESULT;
        if (needsInstance && isStatic) {
            return "expected an instance method but dex marks it static";
        }
        if (needsStatic && !isStatic) {
            return "expected a static method but dex marks it instance";
        }

        // Inject the save-load marker before NewGame.initNewGame() inside loadAction.
        if (spec.kind == MobileHookSpec.Kind.LOAD_ACTION) {
            int injected = 0;
            for (int i = start + 1; i < end; i++) {
                String l = lines.get(i);
                if (l.contains(NEW_GAME_CALL) && l.contains("invoke-static")) {
                    String indent = l.substring(0, l.length() - l.trim().length());
                    lines.add(i, indent + "invoke-static {}, " + HOOKS + "->onSaveLoadInitialize()V");
                    i++;
                    end++;
                    injected++;
                }
            }
            if (injected == 0) {
                result.notes.add("loadAction: NewGame.initNewGame() call not found; SAVE_LOADED may be reported as NEW_GAME_STARTED");
            }
        }

        // Rename original method declaration.
        String renamed = header.substring(0, header.length() - sig.length()) + ORIG_PREFIX + sig;
        lines.set(start, renamed);

        String wrapper = generateWrapper(spec, flags, isStatic);
        String[] wl = wrapper.split("\n");
        int insertAt = end + 1;
        for (int i = 0; i < wl.length; i++) {
            lines.add(insertAt + i, wl[i]);
        }
        return null;
    }

    private static boolean hasFlag(String flags, String flag) {
        for (String f : flags.split("\\s+")) {
            if (f.equals(flag)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Smali wrapper generation
    // ------------------------------------------------------------------

    private static String generateWrapper(MobileHookSpec spec, String flags, boolean isStatic) {
        List<String> params = paramRegs(spec.desc, isStatic);
        String ret = returnType(spec.desc);
        StringBuilder b = new StringBuilder();
        b.append(".method ").append(flags).append(' ').append(spec.method).append(spec.desc).append('\n');
        switch (spec.kind) {
            case CREATE: {
                b.append("    .locals 0\n");
                callStatic(b, "onGameCreate", "()V", regs());
                callOriginal(b, isStatic, spec, params);
                callStatic(b, "onGameReady", "()V", regs());
                b.append("    return-void\n");
                break;
            }
            case FILE_OVERLAY: {
                b.append("    .locals 1\n");
                callStatic(b, "resolveFile", "(Ljava/lang/String;)Lcom/badlogic/gdx/files/FileHandle;", regs("p0"));
                b.append("    move-result-object v0\n");
                b.append("    if-eqz v0, :cond_0\n");
                b.append("    return-object v0\n");
                b.append("    :cond_0\n");
                callOriginal(b, isStatic, spec, params);
                b.append("    move-result-object v0\n");
                b.append("    return-object v0\n");
                break;
            }
            case ENTRY_NOARG: {
                b.append("    .locals 0\n");
                callStatic(b, spec.handler, "()V", regs());
                callOriginal(b, isStatic, spec, params);
                b.append("    return-void\n");
                break;
            }
            case AFTER_NOARG: {
                b.append("    .locals 0\n");
                callOriginal(b, isStatic, spec, params);
                callStatic(b, spec.handler, "()V", regs());
                b.append("    return-void\n");
                break;
            }
            case AFTER_THIS: {
                b.append("    .locals 0\n");
                callOriginal(b, isStatic, spec, params);
                callStatic(b, spec.handler, "(Ljava/lang/Object;)V", regs("p0"));
                b.append("    return-void\n");
                break;
            }
            case ENTRY_THIS_INT: {
                b.append("    .locals 0\n");
                callStatic(b, spec.handler, "(Ljava/lang/Object;I)V", regs("p0", param(params, 0)));
                callOriginal(b, isStatic, spec, params);
                b.append("    return-void\n");
                break;
            }
            case ENTRY_THIS_ARG0: {
                b.append("    .locals 0\n");
                callStatic(b, spec.handler, "(Ljava/lang/Object;Ljava/lang/Object;)V", regs("p0", param(params, 0)));
                callOriginal(b, isStatic, spec, params);
                b.append("    return-void\n");
                break;
            }
            case TURN: {
                b.append("    .locals 0\n");
                callStatic(b, "onTurnBefore", "(I)V", regs(param(params, 0)));
                callOriginal(b, isStatic, spec, params);
                callStatic(b, "onTurnAfter", "(I)V", regs(param(params, 0)));
                b.append("    return-void\n");
                break;
            }
            case SAVE: {
                b.append("    .locals 1\n");
                callStatic(b, "onSaveBefore", "()V", regs());
                b.append("    :save_try_start\n");
                callOriginal(b, isStatic, spec, params);
                callStatic(b, "onSaveAfter", "()V", regs());
                b.append("    :save_try_end\n");
                b.append("    .catchall {:save_try_start .. :save_try_end} :save_catch\n");
                b.append("    return-void\n");
                b.append("    :save_catch\n");
                b.append("    move-exception v0\n");
                callStatic(b, "onSaveFailed", "(Ljava/lang/Throwable;)V", regs("v0"));
                b.append("    throw v0\n");
                break;
            }
            case LOAD_ACTION: {
                b.append("    .locals 0\n");
                callStatic(b, "onLoadBefore", "(Ljava/lang/Object;)V", regs("p0"));
                callOriginal(b, isStatic, spec, params);
                b.append("    return-void\n");
                break;
            }
            case LAUNCHER_CREATED: {
                b.append("    .locals 0\n");
                callOriginal(b, isStatic, spec, params);
                callStatic(b, spec.handler, "(Ljava/lang/Object;)V", regs("p0"));
                b.append("    return-void\n");
                break;
            }
            case WAR_RESULT: {
                b.append("    .locals 1\n");
                callOriginal(b, isStatic, spec, params);
                b.append("    move-result v0\n");
                callStatic(b, spec.handler, "(III)V", regs("v0", param(params, 0), param(params, 1)));
                b.append("    return v0\n");
                break;
            }
            case ACCESS_RESULT: {
                b.append("    .locals 1\n");
                callOriginal(b, isStatic, spec, params);
                b.append("    move-result v0\n");
                callStatic(b, spec.handler, "(III)V", regs("v0", param(params, 0), param(params, 1)));
                b.append("    return v0\n");
                break;
            }
            case PEACE_RESULT: {
                b.append("    .locals 1\n");
                callOriginal(b, isStatic, spec, params);
                b.append("    move-result v0\n");
                callStatic(b, spec.handler, "(ILjava/lang/String;)V", regs("v0", param(params, 0)));
                b.append("    return v0\n");
                break;
            }
            case DIPLOMACY_VOID: {
                b.append("    .locals 1\n");
                callOriginal(b, isStatic, spec, params);
                b.append("    const-string v0, \"").append(spec.action).append("\"\n");
                callStatic(b, spec.handler, "(Ljava/lang/String;II)V", regs("v0", param(params, 0), param(params, 1)));
                b.append("    return-void\n");
                break;
            }
            case BUILDING_QUEUED: {
                b.append("    .locals 1\n");
                callOriginal(b, isStatic, spec, params);
                b.append("    move-result v0\n");
                callStatic(b, spec.handler, "(ILjava/lang/Object;II)V",
                        regs("v0", "p0", param(params, 0), param(params, 1)));
                b.append("    return v0\n");
                break;
            }
            case RECRUIT_QUEUED: {
                b.append("    .locals 1\n");
                callOriginal(b, isStatic, spec, params);
                b.append("    move-result v0\n");
                callStatic(b, spec.handler, "(ILjava/lang/Object;Ljava/lang/Object;)V",
                        regs("v0", "p0", param(params, 0)));
                b.append("    return v0\n");
                break;
            }
            case ARMY_MOVE: {
                b.append("    .locals 1\n");
                callOriginal(b, isStatic, spec, params);
                b.append("    move-result v0\n");
                callStatic(b, spec.handler, "(ILjava/lang/Object;IILjava/lang/String;II)V",
                        regs("v0", "p0", param(params, 0), param(params, 1), param(params, 2), param(params, 3), param(params, 4)));
                b.append("    return v0\n");
                break;
            }
            default:
                throw new IllegalStateException("unsupported hook kind " + spec.kind);
        }
        b.append(".end method\n");
        return b.toString();
    }

    private static String owner(String internal) {
        return "L" + internal + ";";
    }

    private static String param(List<String> params, int i) {
        if (i < 0 || i >= params.size()) {
            throw new IllegalStateException("missing parameter register #" + i);
        }
        return params.get(i);
    }

    private static List<String> regs(String... r) {
        List<String> out = new ArrayList<String>();
        for (String s : r) {
            out.add(s);
        }
        return out;
    }

    private static void callStatic(StringBuilder b, String handler, String desc, List<String> regs) {
        emitInvoke(b, "invoke-static", HOOKS + "->" + handler + desc, regs);
    }

    private static void callOriginal(StringBuilder b, boolean isStatic, MobileHookSpec spec, List<String> params) {
        List<String> regs = new ArrayList<String>();
        if (!isStatic) {
            regs.add("p0");
        }
        regs.addAll(params);
        String target = "L" + spec.owner + ";->" + ORIG_PREFIX + spec.method + spec.desc;
        emitInvoke(b, isStatic ? "invoke-static" : "invoke-virtual", target, regs);
    }

    private static void emitInvoke(StringBuilder b, String op, String target, List<String> regs) {
        b.append("    ").append(op);
        if (regs.isEmpty()) {
            b.append(" {}, ").append(target).append('\n');
            return;
        }
        if (regs.size() <= 5) {
            b.append(" {");
            for (int i = 0; i < regs.size(); i++) {
                if (i > 0) {
                    b.append(", ");
                }
                b.append(regs.get(i));
            }
            b.append("}, ").append(target).append('\n');
        } else {
            b.append("/range {").append(regs.get(0)).append(" .. ").append(regs.get(regs.size() - 1))
                    .append("}, ").append(target).append('\n');
        }
    }

    static List<String> paramRegs(String desc, boolean isStatic) {
        List<String> out = new ArrayList<String>();
        int idx = 1;
        int reg = isStatic ? 0 : 1;
        while (idx < desc.length() && desc.charAt(idx) != ')') {
            char c = desc.charAt(idx);
            out.add("p" + reg);
            if (c == 'J' || c == 'D') {
                reg += 2;
                idx++;
            } else if (c == 'L') {
                int semi = desc.indexOf(';', idx);
                if (semi < 0) {
                    throw new IllegalArgumentException("bad descriptor " + desc);
                }
                idx = semi + 1;
                reg++;
            } else if (c == '[') {
                while (idx < desc.length() && desc.charAt(idx) == '[') {
                    idx++;
                }
                if (idx < desc.length() && desc.charAt(idx) == 'L') {
                    int semi = desc.indexOf(';', idx);
                    if (semi < 0) {
                        throw new IllegalArgumentException("bad descriptor " + desc);
                    }
                    idx = semi + 1;
                } else {
                    idx++;
                }
                reg++;
            } else {
                idx++;
                reg++;
            }
        }
        return out;
    }

    static String returnType(String desc) {
        int close = desc.indexOf(')');
        return desc.substring(close + 1);
    }
}
