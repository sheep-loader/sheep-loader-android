package sheep.mobile.patcher;

import org.jf.dexlib2.Opcode;
import org.jf.dexlib2.Opcodes;
import org.jf.dexlib2.dexbacked.DexBackedDexFile;
import org.jf.dexlib2.iface.ClassDef;
import org.jf.dexlib2.iface.Method;
import org.jf.dexlib2.iface.MethodImplementation;
import org.jf.dexlib2.iface.instruction.Instruction;
import org.jf.dexlib2.iface.instruction.ReferenceInstruction;
import org.jf.dexlib2.iface.reference.FieldReference;
import org.jf.dexlib2.iface.reference.MethodReference;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * PairIP neutralizer for Age of History 3 APKs (the 2024-2026 PairIP layout used by
 * {@code age.of.history3.lukasz.jakowski} and its known repackages).
 *
 * <p><b>免责声明 / DISCLAIMER</b><br>
 * 本程序仅用于学习、研究，以及让已经购买正版《Age of History 3》的玩家在
 * 自己合法持有的副本上使用 Mod / Mod 加载器。使用本程序即表示你确认自己
 * 拥有从 Google Play 等正规渠道购买的正版游戏。严禁用于盗版、破解付费内容、
 * 规避许可校验或任何侵犯著作权的行为；请勿分发修改后的 APK 或游戏资源。
 * PairIP neutralization exists only so that owners of a legitimate copy can run
 * mods on their own device. You must own a legitimate copy of the game. Do not
 * use it for pirated copies, paid-content cracking, licence evasion or
 * redistribution of modified APKs/game files. You are solely responsible for
 * how you use it.
 *
 * <p>What it does (only the integrity / licence / VM gates, never the app's own
 * code or the PairIP string vault):
 * <ul>
 *   <li>{@code com.pairip.VMRunner.<clinit>} is reduced to {@code return-void}
 *       so {@code libpairipcore.so} is never loaded;</li>
 *   <li>{@code VMRunner.invoke(String, Object[])} returns {@code null}, so the
 *       native startup program, licence check and virtualized helper methods
 *       never execute;</li>
 *   <li>{@code SignatureCheck.verifyIntegrity(Context)} becomes a no-op and
 *       {@code verifySignatureMatches(String)} returns {@code true};</li>
 *   <li>{@code StartupLauncher.launch()} becomes a no-op;</li>
 *   <li>any {@code com.pairip.*} manifest components and the
 *       {@code com.android.vending.CHECK_LICENSE} permission are removed by
 *       {@link ManifestPatcher}.</li>
 * </ul>
 *
 * <p>Important: AoH3's {@code com.pairip.application.Application} shell is kept as
 * the manifest Application when its {@code <init>/<clinit>} carries PairIP's string
 * vault (thousands of {@code sput-object} writes into app classes). Deleting that
 * shell without restoring every string constant breaks the game; keeping it is
 * safe because all PairIP calls inside it are short-circuited by the stubs above.
 */
public final class PairipPatcher {
    /** Required user acknowledgement: the operator must own a legitimate copy of the game. */
    public static final String DISCLAIMER =
            "免责声明 / DISCLAIMER:\n"
            + "  本工具仅用于学习、研究，以及让已购买正版《Age of History 3》的玩家在自己合法持有的副本上使用 Mod / Mod 加载器。\n"
            + "  使用本工具即表示你确认：你拥有从 Google Play 等正规渠道购买的正版游戏。\n"
            + "  严禁将本工具用于盗版、破解付费内容、规避许可校验或任何侵犯著作权的行为；请勿分发修改后的 APK、游戏资源或绕过校验的产物。\n"
            + "  PairIP neutralization exists only so that owners of a legitimate copy can run mods on their own device.\n"
            + "  You must own a legitimate copy of Age of History 3. Do not use it for pirated copies, paid-content cracking,\n"
            + "  licence evasion, or redistribution of modified APKs/game files. You are solely responsible for how you use it.";

    public static final String GATE_VERIFY = "SignatureCheck.verifyIntegrity";
    public static final String GATE_SIGNATURE_MATCHES = "SignatureCheck.verifySignatureMatches";
    public static final String GATE_INVOKE = "VMRunner.invoke";
    public static final String GATE_VMRUNNER_CLINIT = "VMRunner.<clinit>";
    public static final String GATE_LAUNCH = "StartupLauncher.launch";

    private static final String PAIRIP_PREFIX = "Lcom/pairip/";
    private static final String APPLICATION_SMALI = "com/pairip/application/Application.smali";
    private static final String VMRUNNER_SMALI = "com/pairip/VMRunner.smali";
    private static final String SIGNATURECHECK_SMALI = "com/pairip/SignatureCheck.smali";
    private static final String STARTUP_LAUNCHER_SMALI = "com/pairip/StartupLauncher.smali";

    private static final String BODY_VOID = "    .locals 0\n\n    return-void\n.end method\n";
    private static final String BODY_NULL_OBJECT = "    .locals 1\n\n    const/4 v0, 0x0\n\n    return-object v0\n.end method\n";
    private static final String BODY_TRUE = "    .locals 1\n\n    const/4 v0, 0x1\n\n    return v0\n.end method\n";

    private static final Pattern SUPER_PATTERN = Pattern.compile("(?m)^\\.super\\s+L([^;]+);\\s*$");
    private static final Pattern SPUT_PATTERN = Pattern.compile("sput-object\\s+[^,]+,\\s*L([^;]+);->");

    private PairipPatcher() {
    }

    /** Result of analysing one or more APK dex files. */
    public static final class Inspection {
        public boolean present;
        /** "absent", "active" or "neutralized". */
        public String state = "absent";
        /** true when the classic AoH3 PairIP gates (SignatureCheck/VMRunner) were found. */
        public boolean recognized;
        public boolean hasVerifyGate;
        public boolean verifyStubbed;
        public boolean hasInvokeGate;
        public boolean invokeStubbed;
        public boolean hasLaunchGate;
        public boolean launchStubbed;
        public boolean loadsNativeLibrary;
        public boolean hasApplicationShell;
        public boolean applicationHasStringVault;
        /** Gate identifiers that are still live and must be patched for "neutralized". */
        public final List<String> activeGates = new ArrayList<String>();
        public final List<String> notes = new ArrayList<String>();

        public boolean active() {
            return "active".equals(state);
        }
    }

    /** Result of patching baksmali output directories in place. */
    public static final class Result {
        public final List<String> applied = new ArrayList<String>();
        public final List<String> missing = new ArrayList<String>();
        public final Set<Path> changedRoots = new LinkedHashSet<Path>();
        public final List<String> notes = new ArrayList<String>();
        /** Non-null when the manifest application should be switched away from the PairIP shell. */
        public String applicationClassReplacement;
        /** true when the PairIP Application shell was kept because it carries the string vault. */
        public boolean applicationShellKept;
        public boolean foundPairip;
        public boolean changed;
    }

    private static final class Stub {
        final String name;
        final String desc;
        final String gate;
        final String body;

        Stub(String name, String desc, String gate, String body) {
            this.name = name;
            this.desc = desc;
            this.gate = gate;
            this.body = body;
        }
    }

    // ------------------------------------------------------------------
    // Dex-level inspection (used by ApkPatcher.inspect / index-apk)
    // ------------------------------------------------------------------

    public static Inspection inspect(Map<String, byte[]> dexes) {
        final Inspection out = new Inspection();
        final List<String> otherNativeLoads = new ArrayList<String>();
        boolean vmRunnerClinitLoads = false;
        for (byte[] bytes : dexes.values()) {
            DexBackedDexFile dex = new DexBackedDexFile(Opcodes.forApi(26), bytes);
            for (ClassDef c : dex.getClasses()) {
                String owner = internalName(c.getType());
                if (!owner.startsWith("com/pairip/")) {
                    continue;
                }
                out.present = true;
                if ("com/pairip/application/Application".equals(owner)) {
                    out.hasApplicationShell = true;
                    if (hasStringVault(c)) {
                        out.applicationHasStringVault = true;
                    }
                }
                for (Method m : c.getMethods()) {
                    String name = m.getName();
                    String desc = descriptor(m);
                    if ("com/pairip/SignatureCheck".equals(owner)
                            && "verifyIntegrity".equals(name) && "(Landroid/content/Context;)V".equals(desc)) {
                        out.hasVerifyGate = true;
                        out.verifyStubbed = isImmediateReturnVoid(m);
                    } else if ("com/pairip/VMRunner".equals(owner)
                            && "invoke".equals(name) && "(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/Object;".equals(desc)) {
                        out.hasInvokeGate = true;
                        out.invokeStubbed = isNullReturnObject(m);
                    } else if ("com/pairip/StartupLauncher".equals(owner)
                            && "launch".equals(name) && "()V".equals(desc)) {
                        out.hasLaunchGate = true;
                        out.launchStubbed = isImmediateReturnVoid(m);
                    }
                    if (loadsNativeLibrary(m)) {
                        if ("com/pairip/VMRunner".equals(owner) && "<clinit>".equals(name)) {
                            vmRunnerClinitLoads = true;
                        } else {
                            otherNativeLoads.add(owner + "." + name);
                        }
                    }
                }
            }
        }
        out.loadsNativeLibrary = vmRunnerClinitLoads || !otherNativeLoads.isEmpty();
        out.recognized = out.hasVerifyGate || out.hasInvokeGate;
        if (out.hasVerifyGate && !out.verifyStubbed) {
            out.activeGates.add(GATE_VERIFY);
        }
        if (out.hasInvokeGate && !out.invokeStubbed) {
            out.activeGates.add(GATE_INVOKE);
        }
        if (out.hasLaunchGate && !out.launchStubbed) {
            out.activeGates.add(GATE_LAUNCH);
        }
        if (vmRunnerClinitLoads) {
            out.activeGates.add(GATE_VMRUNNER_CLINIT);
        }
        for (String where : otherNativeLoads) {
            out.activeGates.add("nativeLoad@" + where);
        }
        if (!out.present) {
            out.state = "absent";
        } else if (out.recognized && out.activeGates.isEmpty()) {
            out.state = "neutralized";
        } else {
            out.state = "active";
        }
        return out;
    }

    private static boolean hasStringVault(ClassDef c) {
        for (Method m : c.getMethods()) {
            String name = m.getName();
            if (!"<init>".equals(name) && !"<clinit>".equals(name)) {
                continue;
            }
            MethodImplementation impl = m.getImplementation();
            if (impl == null) {
                continue;
            }
            for (Instruction insn : impl.getInstructions()) {
                if (insn.getOpcode() != Opcode.SPUT_OBJECT || !(insn instanceof ReferenceInstruction)) {
                    continue;
                }
                Object ref = ((ReferenceInstruction) insn).getReference();
                if (ref instanceof FieldReference
                        && !((FieldReference) ref).getDefiningClass().startsWith(PAIRIP_PREFIX)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean loadsNativeLibrary(Method m) {
        MethodImplementation impl = m.getImplementation();
        if (impl == null) {
            return false;
        }
        for (Instruction insn : impl.getInstructions()) {
            if (!(insn instanceof ReferenceInstruction)) {
                continue;
            }
            Object ref = ((ReferenceInstruction) insn).getReference();
            if (ref instanceof MethodReference) {
                MethodReference mr = (MethodReference) ref;
                if ("Ljava/lang/System;".equals(mr.getDefiningClass())
                        && ("loadLibrary".equals(mr.getName()) || "load".equals(mr.getName()))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isImmediateReturnVoid(Method m) {
        MethodImplementation impl = m.getImplementation();
        if (impl == null) {
            return false;
        }
        Iterator<? extends Instruction> it = impl.getInstructions().iterator();
        return it.hasNext() && it.next().getOpcode() == Opcode.RETURN_VOID;
    }

    private static boolean isNullReturnObject(Method m) {
        MethodImplementation impl = m.getImplementation();
        if (impl == null) {
            return false;
        }
        Iterator<? extends Instruction> it = impl.getInstructions().iterator();
        boolean first = false;
        while (it.hasNext()) {
            Opcode op = it.next().getOpcode();
            if (!first) {
                first = true;
                if (op != Opcode.CONST_4 && op != Opcode.CONST_16 && op != Opcode.CONST) {
                    return false;
                }
            } else {
                return op == Opcode.RETURN_OBJECT;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Smali-level neutralization
    // ------------------------------------------------------------------

    /**
     * Neutralizes PairIP entry points in baksmali output directories. Only the
     * integrity / VM / licence gates are rewritten; the Application string vault
     * and all game code are left untouched.
     */
    public static Result patchSmali(List<Path> smaliRoots) throws IOException {
        Result r = new Result();

        patchClass(smaliRoots, VMRUNNER_SMALI, r, new Stub[]{
                new Stub("<clinit>", "()V", GATE_VMRUNNER_CLINIT, BODY_VOID),
                new Stub("invoke", "(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/Object;", GATE_INVOKE, BODY_NULL_OBJECT)
        });
        patchClass(smaliRoots, SIGNATURECHECK_SMALI, r, new Stub[]{
                new Stub("verifyIntegrity", "(Landroid/content/Context;)V", GATE_VERIFY, BODY_VOID),
                new Stub("verifySignatureMatches", "(Ljava/lang/String;)Z", GATE_SIGNATURE_MATCHES, BODY_TRUE)
        });
        patchClass(smaliRoots, STARTUP_LAUNCHER_SMALI, r, new Stub[]{
                new Stub("launch", "()V", GATE_LAUNCH, BODY_VOID)
        });

        for (Path root : smaliRoots) {
            Path app = root.resolve(APPLICATION_SMALI);
            if (!Files.isRegularFile(app)) {
                continue;
            }
            r.foundPairip = true;
            String text = new String(Files.readAllBytes(app), StandardCharsets.UTF_8);
            Matcher sm = SUPER_PATTERN.matcher(text);
            String superClass = sm.find() ? sm.group(1).replace('/', '.') : null;
            if (hasVaultSmali(text)) {
                r.applicationShellKept = true;
                r.notes.add("PairIP Application shell kept: its string-vault initialization is required by the app; "
                        + "all PairIP checks/VM entry points are neutralized by the stub methods.");
            } else if (superClass != null && !"com.pairip.application.Application".equals(superClass)) {
                r.applicationClassReplacement = superClass;
                r.notes.add("PairIP Application shell has no string vault; AndroidManifest application will be restored to "
                        + superClass + ".");
            }
            break;
        }
        return r;
    }

    private static void patchClass(List<Path> smaliRoots, String relative, Result r, Stub[] stubs) throws IOException {
        Path file = null;
        Path ownerRoot = null;
        for (Path root : smaliRoots) {
            Path candidate = root.resolve(relative);
            if (Files.isRegularFile(candidate)) {
                file = candidate;
                ownerRoot = root;
                break;
            }
        }
        if (file == null) {
            return;
        }
        r.foundPairip = true;
        String original = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        String text = original;
        for (Stub stub : stubs) {
            String patched = replaceMethod(text, stub.name, stub.desc, stub.body);
            if (patched == null) {
                r.missing.add(relative + " -> " + stub.name + stub.desc);
            } else {
                text = patched;
                r.applied.add(stub.gate);
            }
        }
        if (!text.equals(original)) {
            Files.write(file, text.getBytes(StandardCharsets.UTF_8));
            r.changedRoots.add(ownerRoot);
            r.changed = true;
        }
    }

    /**
     * Replaces one smali method body (keeping the original {@code .method} header
     * with its access flags) with {@code body}, which must end with {@code .end method\n}.
     * Returns null when the method is not present.
     */
    private static String replaceMethod(String text, String name, String desc, String body) {
        String[] lines = text.split("\n", -1);
        String sig = name + desc;
        int start = -1;
        int end = -1;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (start < 0) {
                if (t.startsWith(".method ") && t.endsWith(" " + sig)) {
                    start = i;
                }
            } else if (t.equals(".end method")) {
                end = i;
                break;
            }
        }
        if (start < 0 || end < 0) {
            return null;
        }
        StringBuilder sb = new StringBuilder(text.length());
        for (int i = 0; i < start; i++) {
            sb.append(lines[i]).append('\n');
        }
        sb.append(lines[start]).append('\n');
        sb.append(body);
        for (int i = end + 1; i < lines.length; i++) {
            if (i > end + 1) {
                sb.append('\n');
            }
            sb.append(lines[i]);
        }
        return sb.toString();
    }

    private static boolean hasVaultSmali(String text) {
        Matcher m = SPUT_PATTERN.matcher(text);
        while (m.find()) {
            if (!m.group(1).startsWith("com/pairip/")) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------
    // Dex helpers
    // ------------------------------------------------------------------

    static String internalName(String type) {
        if (type.length() >= 2 && type.charAt(0) == 'L' && type.endsWith(";")) {
            return type.substring(1, type.length() - 1);
        }
        return type;
    }

    static String descriptor(Method m) {
        StringBuilder sb = new StringBuilder("(");
        for (CharSequence p : m.getParameterTypes()) {
            sb.append(p);
        }
        sb.append(')').append(m.getReturnType());
        return sb.toString();
    }
}
