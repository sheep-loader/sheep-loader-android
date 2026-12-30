package sheep.mobile.patcher;

import org.jf.smali.Smali;
import org.jf.smali.SmaliOptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import sheep.loader.hook.SettlementHookCatalog;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GenericSmaliPatcherTest {
    @TempDir
    Path tmp;

    private Path fixture() throws Exception {
        Path file = tmp.resolve("sample/Target.smali");
        Files.createDirectories(file.getParent());
        String smali = ".class public Lsample/Target;\n"
                + ".super Ljava/lang/Object;\n\n"
                + ".method public constructor <init>()V\n"
                + "    .locals 0\n"
                + "    invoke-direct {p0}, Ljava/lang/Object;-><init>()V\n"
                + "    return-void\n"
                + ".end method\n\n"
                + ".method public static add(II)I\n"
                + "    .locals 1\n"
                + "    add-int v0, p0, p1\n"
                + "    return v0\n"
                + ".end method\n\n"
                + ".method public static mix(JI)J\n"
                + "    .locals 0\n"
                + "    return-wide p0\n"
                + ".end method\n\n"
                + ".method public join(Ljava/lang/String;Z)Ljava/lang/String;\n"
                + "    .locals 1\n"
                + "    if-eqz p2, :cond_0\n"
                + "    return-object p1\n"
                + "    :cond_0\n"
                + "    return-object p1\n"
                + ".end method\n\n"
                + ".method private hide(I)I\n"
                + "    .locals 0\n"
                + "    return p1\n"
                + ".end method\n\n"
                + ".method public static note(Ljava/lang/String;)V\n"
                + "    .locals 0\n"
                + "    return-void\n"
                + ".end method\n\n"
                + ".method public static skipMe(I)I\n"
                + "    .locals 1\n"
                + "    mul-int/lit8 v0, p0, 0xa\n"
                + "    return v0\n"
                + ".end method\n";
        Files.write(file, smali.getBytes(StandardCharsets.UTF_8));
        return file;
    }

    @Test
    void wrapperTextSupportsAllCombinationsAndAssembles() throws Exception {
        Path file = fixture();
        List<GenericHookSpec> specs = new ArrayList<GenericHookSpec>();
        specs.add(new GenericHookSpec("sample/Target", "add", "(II)I"));
        specs.add(new GenericHookSpec("sample/Target", "mix", "(JI)J"));
        specs.add(new GenericHookSpec("sample/Target", "join", "(Ljava/lang/String;Z)Ljava/lang/String;"));
        specs.add(new GenericHookSpec("sample/Target", "hide", "(I)I"));
        specs.add(new GenericHookSpec("sample/Target", "note", "(Ljava/lang/String;)V"));
        specs.add(new GenericHookSpec("sample/Target", "skipMe", "(I)I"));
        GenericSmaliPatcher.Result result = new GenericSmaliPatcher(specs).patch(Arrays.asList(tmp));
        assertTrue(result.missingRequired.isEmpty(), result.missingRequired.toString());
        assertEquals(6, result.applied.size(), result.applied.size() + " " + result.missingRequired);
        assertTrue(result.changed);
        String out = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        assertTrue(out.contains(".method public static sheep$gen$add(II)I"), out);
        assertTrue(out.contains("Lsheep/mobile/MobileHooks;->isMethodHooked(Ljava/lang/String;)Z"), out);
        assertTrue(out.contains("Lsheep/mobile/MobileHooks;->beforeMethod(Ljava/lang/String;Ljava/lang/Object;[Ljava/lang/Object;)Lsheep/loader/hook/MethodHookBridge$Decision;"), out);
        assertTrue(out.contains("Lsheep/mobile/MobileHooks;->afterMethod(Ljava/lang/String;Ljava/lang/Object;[Ljava/lang/Object;Ljava/lang/Object;Z)Ljava/lang/Object;"), out);
        assertTrue(out.contains("invoke-direct {p0, p1}, Lsample/Target;->sheep$gen$hide(I)I") || out.contains("invoke-direct {p0, p1}, Lsample/Target;->sheep$gen$hide(I)I"), out);
        assertTrue(out.contains("return-wide v3"), out);
        assertTrue(out.contains("check-cast v5, Ljava/lang/Long;"), out);
        assertTrue(out.contains("check-cast v5, Ljava/lang/String;"), out);

        SmaliOptions so = new SmaliOptions();
        so.apiLevel = 26;
        Path outDex = tmp.resolve("out.dex");
        so.outputDexFile = outDex.toString();
        assertTrue(Smali.assemble(so, tmp.toString()), "generated generic wrappers must assemble");
        assertTrue(Files.isRegularFile(outDex));
        assertTrue(Files.size(outDex) > 500);
    }

    @Test
    void optionalCatalogSelectorsAreSkippedWhenMissing() throws Exception {
        assertEquals(30, SettlementHookCatalog.selectors().size());
        java.util.Set<String> keys = new java.util.HashSet<String>();
        for (String selector : SettlementHookCatalog.selectors()) {
            GenericHookSpec parsed = GenericHookSpec.parseOptionalSelector(selector);
            assertTrue(parsed.optional, selector);
            assertTrue(keys.add(parsed.key), "duplicate catalog selector " + selector);
        }
        GenericHookSpec optional = GenericHookSpec.parseOptionalSelector("sample/Missing#nope()V");
        assertTrue(optional.optional);
        assertFalse(GenericHookSpec.parseSelector("sample/Missing#nope()V").optional);
        GenericSmaliPatcher.Result result = new GenericSmaliPatcher(Collections.singletonList(optional))
                .patch(Arrays.asList(tmp));
        assertTrue(result.missingRequired.isEmpty(), result.missingRequired.toString());
        assertEquals(1, result.missingOptional.size());
        assertTrue(result.applied.isEmpty());
        assertTrue(result.notes.get(0).contains("optional generic hook skipped"));
    }

    @Test
    void selectorParsingAndHookFileCollectionWork() throws Exception {
        GenericHookSpec spec = GenericHookSpec.parseSelector("aoc.kingdoms.lukasz.jakowski.Game#foo(I)V");
        assertEquals("aoc/kingdoms/lukasz/jakowski/Game", spec.owner);
        assertEquals("aoc/kingdoms/lukasz/jakowski/Game#foo(I)V", spec.key);
        assertThrows(IllegalArgumentException.class, () -> GenericHookSpec.parseSelector("bad"));
        assertThrows(IllegalArgumentException.class, () -> new GenericHookSpec("x/Y", "<init>", "()V"));

        Path hookFile = tmp.resolve("hooks.json");
        Files.write(hookFile, ("{\"hooks\":[\"sample/Target#add(II)I\","
                + "\"sample/Target#note(Ljava/lang/String;)V\"]}").getBytes(StandardCharsets.UTF_8));
        PatchOptions options = new PatchOptions();
        options.hookFile = hookFile.toFile();
        List<GenericHookSpec> specs = GenericHookSpec.collect(options);
        assertEquals(2, specs.size());
        assertEquals("sample/Target#add(II)I", specs.get(0).key);

        Path indexFile = tmp.resolve("index.json");
        Files.write(indexFile, ("{\"schema\":1,\"classes\":[{\"name\":\"sample/Target\",\"methods\":["
                + "{\"name\":\"add\",\"desc\":\"(II)I\",\"hookable\":true,\"hook\":true},"
                + "{\"name\":\"mix\",\"desc\":\"(JI)J\",\"hookable\":true,\"hook\":false},"
                + "{\"name\":\"<init>\",\"desc\":\"()V\",\"hookable\":false}]}]}")
                .getBytes(StandardCharsets.UTF_8));
        PatchOptions all = new PatchOptions();
        all.hookFile = indexFile.toFile();
        all.hookAllHookable = true;
        List<GenericHookSpec> allSpecs = GenericHookSpec.collect(all);
        assertEquals(2, allSpecs.size(), allSpecs.toString());
        assertEquals("sample/Target#add(II)I", allSpecs.get(0).key);
        assertEquals("sample/Target#mix(JI)J", allSpecs.get(1).key);
    }
}
