package sheep.loader;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.util.CheckClassAdapter;
import sheep.loader.asm.HookTransformer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Offline bytecode transformation smoke test using the locally installed game
 * executables when present (skipped on machines without them). It never
 * launches the game or loads game classes; only ASM structure/verifier checks
 * are performed.
 */
class HookTransformerTest {
    private static final String SHEEP_HOOKS_OWNER = "sheep/loader/hooks/SheepHooks";

    private static final String[] TARGET_CLASSES = {
            "aoc/kingdoms/lukasz/jakowski/AA_Game",
            "aoc/kingdoms/lukasz/jakowski/FileManager",
            "aoc/kingdoms/lukasz/jakowski/Game_Calendar",
            "aoc/kingdoms/lukasz/jakowski/GameThreads/GameThread",
            "aoc/kingdoms/lukasz/jakowski/SaveLoad/SaveGameManager",
            "aoc/kingdoms/lukasz/menus/LoadSave/Menu_LoadSavedGame",
            "aoc/kingdoms/lukasz/menu/MenuManager",
            "aoc/kingdoms/lukasz/menu/Menu",
            "aoc/kingdoms/lukasz/map/diplomacy/DiplomacyManager",
            "aoc/kingdoms/lukasz/map/province/Province",
            "aoc/kingdoms/lukasz/map/civilization/Civilization",
            "aoc/kingdoms/lukasz/map/map/MapScenarios",
            "aoc/kingdoms/lukasz/menus/NewGame/NewGame",
            "aoc/kingdoms/lukasz/map/province/data/ProvinceData4",
            "aoc/kingdoms/lukasz/map/LawsManager",
            "aoc/kingdoms/lukasz/events/EventsManager",
            "aoc/kingdoms/lukasz/jakowski/AI/AI_Manager",
            "aoc/kingdoms/lukasz/map/battles/BattleManager",
            "aoc/kingdoms/lukasz/map/battles/Battle",
            "aoc/kingdoms/lukasz/map/PeaceTreaty",
            "aoc/kingdoms/lukasz/events/Event",
            "aoc/kingdoms/lukasz/events/EventOption"
    };

    private static List<Path> fixtureBuilds() {
        List<Path> candidates = new ArrayList<Path>();
        String configured = System.getProperty("sheep.test.game.fixtures");
        if (configured == null || configured.trim().isEmpty()) {
            configured = System.getenv("SHEEP_TEST_GAME_FIXTURES");
        }
        boolean explicit = configured != null && !configured.trim().isEmpty();
        if (explicit) {
            for (String segment : configured.split(Pattern.quote(File.pathSeparator))) {
                for (String part : segment.split(",")) {
                    if (!part.trim().isEmpty()) {
                        candidates.add(Paths.get(part.trim()));
                    }
                }
            }
        } else {
            candidates.add(Paths.get("/home/sheep_mc/CWR历史时代3/aoh3.exe"));
            candidates.add(Paths.get("/home/sheep_mc/aoh3-system/aoh3.exe"));
            candidates.add(Paths.get("/home/sheep_mc/aoh3-system/Age_of_History_3_steam/game.jar"));
        }
        List<Path> found = new ArrayList<Path>();
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                found.add(candidate);
            }
        }
        if (explicit && found.isEmpty()) {
            fail("SHEEP_TEST_GAME_FIXTURES / -Dsheep.test.game.fixtures was set but no readable game files were found: " + candidates);
        }
        return found;
    }

    @Test
    void transformsBothSupportedBuildsAndPassesAsmVerification() throws Exception {
        int tested = 0;
        Set<String> availableHooks = sheepHookSignatures();
        for (Path target : fixtureBuilds()) {
            verifyBuild(target, availableHooks);
            tested++;
        }
        Assumptions.assumeTrue(tested > 0,
                "No game fixtures available; set SHEEP_TEST_GAME_FIXTURES or -Dsheep.test.game.fixtures to run offline transform tests");
        assertTrue(tested > 0);
    }

    /** Parses SheepHooks.class (no class loading) to collect "name+descriptor" keys. */
    private static Set<String> sheepHookSignatures() throws Exception {
        InputStream in = HookTransformerTest.class.getClassLoader().getResourceAsStream(SHEEP_HOOKS_OWNER + ".class");
        assertNotNull(in, "SheepHooks.class must be on the test classpath");
        final Set<String> signatures = new HashSet<String>();
        ClassReader reader = new ClassReader(readAll(in));
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                signatures.add(name + descriptor);
                return null;
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return signatures;
    }

    /** Every INVOKESTATIC emitted toward SheepHooks must match a real SheepHooks method signature. */
    private static void verifySheepHookCalls(byte[] transformed, Set<String> available, String cls, Path exe) {
        final List<String> missing = new ArrayList<String>();
        ClassReader reader = new ClassReader(transformed);
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override
                    public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
                        if (opcode == Opcodes.INVOKESTATIC && SHEEP_HOOKS_OWNER.equals(owner)) {
                            String sig = name + descriptor;
                            if (!available.contains(sig)) {
                                missing.add(sig);
                            }
                        }
                    }
                };
            }
        }, 0);
        assertTrue(missing.isEmpty(), "Transformed " + cls + " in " + exe + " calls missing SheepHooks methods: " + missing);
    }

    private void verifyBuild(Path exe, Set<String> availableHooks) throws Exception {
        HookTransformer transformer = new HookTransformer(null);
        Method transformTarget = HookTransformer.class.getDeclaredMethod("transformTarget", String.class, byte[].class);
        transformTarget.setAccessible(true);
        try (ZipFile zip = new ZipFile(exe.toFile())) {
            final ZipFile gamesZip = zip;
            ClassLoader gameLoader = new ClassLoader(HookTransformerTest.class.getClassLoader()) {
                @Override
                protected Class<?> findClass(String name) throws ClassNotFoundException {
                    ZipEntry e = gamesZip.getEntry(name.replace('.', '/') + ".class");
                    if (e == null) {
                        throw new ClassNotFoundException(name);
                    }
                    try {
                        byte[] bytes = readAll(gamesZip.getInputStream(e));
                        return defineClass(name, bytes, 0, bytes.length);
                    } catch (Exception ex) {
                        throw new ClassNotFoundException(name, ex);
                    }
                }
            };
            for (String cls : TARGET_CLASSES) {
                ZipEntry entry = zip.getEntry(cls + ".class");
                assertNotNull(entry, "missing class " + cls + " in " + exe);
                byte[] original = readAll(zip.getInputStream(entry));
                Object result = transformTarget.invoke(transformer, cls, original);
                assertNotNull(result, "no hooks were applied to " + cls + " in " + exe);
                Field bytesField = result.getClass().getDeclaredField("bytes");
                bytesField.setAccessible(true);
                byte[] transformed = (byte[]) bytesField.get(result);
                assertNotNull(transformed);
                assertTrue(transformed.length > original.length, "transformed class should grow: " + cls);

                // Structural ASM check (ClassReader + CheckClassAdapter without loading game classes).
                StringWriter sw = new StringWriter();
                ClassReader cr = new ClassReader(transformed);
                CheckClassAdapter.verify(cr, gameLoader, false, new PrintWriter(sw));
                String errors = sw.toString();
                assertTrue(errors.trim().isEmpty(), "ASM verify failed for " + cls + " in " + exe + ":\n" + errors);
                verifySheepHookCalls(transformed, availableHooks, cls, exe);
            }
        }
    }

    private static byte[] readAll(InputStream in) throws Exception {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } finally {
            in.close();
        }
    }
}
