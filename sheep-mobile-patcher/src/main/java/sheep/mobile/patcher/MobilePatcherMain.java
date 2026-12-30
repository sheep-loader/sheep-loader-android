package sheep.mobile.patcher;

import java.io.File;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** CLI entry point of the mobile patcher tool. */
public final class MobilePatcherMain {
    private MobilePatcherMain() {
    }

    public static void main(String[] args) {
        if (args == null || args.length == 0) {
            if (!java.awt.GraphicsEnvironment.isHeadless()) {
                MobilePatcherGui.launch();
                return;
            }
            usage(System.out);
            System.exit(1);
        }
        if ("gui".equals(args[0])) {
            MobilePatcherGui.launch();
            return;
        }
        int code = run(args, System.out, System.err);
        if (code != 0) {
            System.exit(code);
        }
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        if (args == null || args.length == 0 || "help".equals(args[0]) || "--help".equals(args[0]) || "-h".equals(args[0])) {
            usage(out);
            return args == null || args.length == 0 ? 1 : 0;
        }
        String cmd = args[0];
        try {
            if ("version".equals(cmd) || "--version".equals(cmd)) {
                out.println("sheep-mobile-patcher " + sheep.loader.adapter.Adapter.LOADER_VERSION);
                return 0;
            }
            if ("info".equals(cmd)) {
                if (args.length < 2) {
                    err.println("info requires an APK path");
                    return 2;
                }
                PatchReport r = ApkPatcher.inspect(new File(args[1]));
                out.println(r.toText());
                return r.compatible() ? 0 : 3;
            }
            if ("diff-index".equals(cmd)) {
                if (args.length < 3) {
                    err.println("diff-index requires old.json and new.json");
                    return 2;
                }
                String oldJson = new String(Files.readAllBytes(new File(args[1]).toPath()), StandardCharsets.UTF_8);
                String newJson = new String(Files.readAllBytes(new File(args[2]).toPath()), StandardCharsets.UTF_8);
                out.print(IndexDiff.diffJson(oldJson, newJson));
                return 0;
            }
            if ("index-apk".equals(cmd)) {
                if (args.length < 2) {
                    err.println("index-apk requires an APK path");
                    return 2;
                }
                File input = new File(args[1]);
                File output = null;
                for (int i = 2; i < args.length; i++) {
                    if ("-o".equals(args[i]) || "--output".equals(args[i])) {
                        output = new File(need(args, ++i, args[i]));
                    } else {
                        err.println("unknown option: " + args[i]);
                        usage(err);
                        return 2;
                    }
                }
                String json = ApkIndexer.toJson(input);
                if (output == null) {
                    out.print(json);
                    if (!json.endsWith("\n")) out.println();
                } else {
                    if (output.getAbsoluteFile().getParentFile() != null) {
                        output.getAbsoluteFile().getParentFile().mkdirs();
                    }
                    Files.write(output.toPath(), json.getBytes(StandardCharsets.UTF_8));
                    out.println("Wrote APK method index: " + output + " (" + json.length() + " chars)");
                }
                return 0;
            }
            if ("pairip".equals(cmd)) {
                if (args.length < 2) {
                    err.println("pairip requires an APK path");
                    return 2;
                }
                out.println(PairipPatcher.DISCLAIMER);
                out.println();
                File input = new File(args[1]);
                PatchOptions o = new PatchOptions();
                o.pairipOnly = true;
                for (int i = 2; i < args.length; i++) {
                    String a = args[i];
                    if ("-o".equals(a) || "--output".equals(a)) {
                        o.output = new File(need(args, ++i, a));
                    } else if ("--ks".equals(a)) {
                        o.keystore = new File(need(args, ++i, a));
                    } else if ("--ks-pass".equals(a)) {
                        o.storePass = need(args, ++i, a);
                    } else if ("--key-alias".equals(a)) {
                        o.keyAlias = need(args, ++i, a);
                    } else if ("--i-own-the-game".equals(a)) {
                        o.ownLegitCopy = true;
                    } else if ("--dry-run".equals(a)) {
                        o.dryRun = true;
                    } else if ("--quiet".equals(a)) {
                        o.quiet = true;
                    } else {
                        err.println("unknown option: " + a);
                        usage(err);
                        return 2;
                    }
                }
                if (!o.ownLegitCopy) {
                    err.println("Refusing to disable PairIP: pass --i-own-the-game to confirm that you own a legitimate copy of Age of History 3.");
                    return 2;
                }
                PatchReport r = ApkPatcher.patch(input, o);
                out.println(r.toText());
                if (r.patched) {
                    out.println();
                    out.println("PairIP neutralized in " + r.outputPath + " (the input APK was not modified).");
                    out.println("Next: install it, or run 'patch " + r.outputPath
                            + " --i-own-the-game -o <out.apk>' to add the sheep mobile runtime.");
                }
                return 0;
            }
            if ("patch".equals(cmd)) {
                if (args.length < 2) {
                    err.println("patch requires an APK path");
                    return 2;
                }
                File input = new File(args[1]);
                PatchOptions o = new PatchOptions();
                for (int i = 2; i < args.length; i++) {
                    String a = args[i];
                    if ("-o".equals(a) || "--output".equals(a)) {
                        o.output = new File(need(args, ++i, a));
                    } else if ("--ks".equals(a)) {
                        o.keystore = new File(need(args, ++i, a));
                    } else if ("--ks-pass".equals(a)) {
                        o.storePass = need(args, ++i, a);
                    } else if ("--key-alias".equals(a)) {
                        o.keyAlias = need(args, ++i, a);
                    } else if ("--mod-dir".equals(a)) {
                        o.modDir = need(args, ++i, a);
                    } else if ("--permission".equals(a)) {
                        o.extraPermissions.add(need(args, ++i, a));
                    } else if (a.startsWith("--permission=")) {
                        o.extraPermissions.add(a.substring("--permission=".length()));
                    } else if ("--hook".equals(a)) {
                        o.genericHookSelectors.add(need(args, ++i, a));
                    } else if (a.startsWith("--hook=")) {
                        o.genericHookSelectors.add(a.substring("--hook=".length()));
                    } else if ("--hook-file".equals(a)) {
                        o.hookFile = new File(need(args, ++i, a));
                    } else if (a.startsWith("--hook-file=")) {
                        o.hookFile = new File(a.substring("--hook-file=".length()));
                    } else if ("--hook-all-hookable".equals(a)) {
                        o.hookAllHookable = true;
                    } else if ("--i-own-the-game".equals(a)) {
                        o.ownLegitCopy = true;
                    } else if ("--dry-run".equals(a)) {
                        o.dryRun = true;
                    } else if ("--quiet".equals(a)) {
                        o.quiet = true;
                    } else {
                        err.println("unknown option: " + a);
                        usage(err);
                        return 2;
                    }
                }
                PatchReport r = ApkPatcher.patch(input, o);
                out.println(r.toText());
                if (r.patched) {
                    out.println();
                    out.println("Next steps:");
                    out.println("  1. Uninstall the old game (the signing key changed; saves may be lost unless backed up).");
                    out.println("  2. Install " + r.outputPath + " on the phone.");
                    out.println("  3. Launch once, grant \"All files access\" when prompted, then reopen the game.");
                    out.println("  4. Put data mods / DEX mod jars in " + (o.modDir == null ? ApkPatcher.DEFAULT_MOD_DIR : o.modDir));
                    out.println("  5. Check .sheep/logs/latest.log inside that folder.");
                }
                return 0;
            }
            if ("pack-mod".equals(cmd)) {
                if (args.length < 2) {
                    err.println("pack-mod requires a mod JAR path");
                    return 2;
                }
                File input = new File(args[1]);
                File output = null;
                for (int i = 2; i < args.length; i++) {
                    if ("-o".equals(args[i]) || "--output".equals(args[i])) {
                        output = new File(need(args, ++i, args[i]));
                    } else {
                        err.println("unknown option: " + args[i]);
                        usage(err);
                        return 2;
                    }
                }
                out.println(PackModTool.convert(input, output));
                return 0;
            }
            err.println("unknown command: " + cmd);
            usage(err);
            return 2;
        } catch (PatchException e) {
            err.println("error: " + e.getMessage());
            return 1;
        } catch (Throwable t) {
            err.println("error: " + t.getClass().getSimpleName() + ": " + t.getMessage());
            return 1;
        }
    }

    private static String need(String[] args, int i, String opt) {
        if (i >= args.length) {
            throw new IllegalArgumentException("missing value for " + opt);
        }
        return args[i];
    }

    private static void usage(PrintStream out) {
        out.println("Sheep Mobile Patcher " + sheep.loader.adapter.Adapter.LOADER_VERSION);
        out.println("Usage:");
        out.println("  sheep-mobile-patcher info <game.apk>");
        out.println("  sheep-mobile-patcher patch <game.apk> [-o out.apk] [--ks file --ks-pass pass --key-alias alias]");
        out.println("                                       [--mod-dir /storage/emulated/0/sheep-mod]");
        out.println("                                       [--permission android.permission.CAMERA]...");
        out.println("                                       [--hook owner#method(descriptor)]... [--hook-file hooks.json]");
        out.println("                                       [--hook-all-hookable] [--i-own-the-game] [--dry-run]");
        out.println("  sheep-mobile-patcher pairip <game.apk> --i-own-the-game [-o out.apk]");
        out.println("                                       [--ks file --ks-pass pass --key-alias alias] [--dry-run]");
        out.println("                                       Disable PairIP (integrity/licence/native VM gates) and re-sign;");
        out.println("                                       does not inject the sheep runtime (use patch afterwards for that).");
        out.println("  sheep-mobile-patcher index-apk <game.apk> [-o index.json]");
        out.println("  sheep-mobile-patcher diff-index <old.json> <new.json>");
        out.println("  sheep-mobile-patcher pack-mod <mod.jar> [-o out-android.jar]");
        out.println("  sheep-mobile-patcher gui          (also opens when run with no arguments)");
        out.println("  sheep-mobile-patcher version");
        out.println();
        out.println("PairIP notice / 免责声明:");
        out.println("  PairIP handling is only for owners of a legitimate copy of Age of History 3.");
        out.println("  You must own the game (for example purchased on Google Play). Do not use it for pirated");
        out.println("  copies, paid-content cracking, licence evasion, or redistribution of modified APKs/game files.");
        out.println("  Passing --i-own-the-game confirms that you own a legitimate copy.");
        out.println();
        out.println("The tool never modifies the input APK and never bundles game files or patched APKs.");
    }
}
