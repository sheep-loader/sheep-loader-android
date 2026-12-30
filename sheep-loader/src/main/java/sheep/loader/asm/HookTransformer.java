package sheep.loader.asm;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.commons.AdviceAdapter;
import sheep.loader.SheepRuntime;
import sheep.loader.util.Hashes;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.IllegalClassFormatException;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Applies the version adapter's bytecode hooks at class-load time. Only
 * classes with an expected hash in the adapter are transformed; the original
 * game files are never written.
 */
public final class HookTransformer implements ClassFileTransformer {
    private static final String HOOKS = "sheep/loader/hooks/SheepHooks";
    private static final String FILE_HANDLE = "Lcom/badlogic/gdx/files/FileHandle;";
    private static final String FILE_DESC = "(Ljava/lang/String;)Lcom/badlogic/gdx/files/FileHandle;";

    private static final String AA_GAME = "aoc/kingdoms/lukasz/jakowski/AA_Game";
    private static final String FILE_MANAGER = "aoc/kingdoms/lukasz/jakowski/FileManager";
    private static final String GAME_CALENDAR = "aoc/kingdoms/lukasz/jakowski/Game_Calendar";
    private static final String GAME_THREAD = "aoc/kingdoms/lukasz/jakowski/GameThreads/GameThread";
    private static final String SAVE_GAME_MANAGER = "aoc/kingdoms/lukasz/jakowski/SaveLoad/SaveGameManager";
    private static final String MENU_LOAD_SAVED_GAME = "aoc/kingdoms/lukasz/menus/LoadSave/Menu_LoadSavedGame";
    private static final String MENU_MANAGER = "aoc/kingdoms/lukasz/menu/MenuManager";
    private static final String MENU = "aoc/kingdoms/lukasz/menu/Menu";
    private static final String DIPLOMACY_MANAGER = "aoc/kingdoms/lukasz/map/diplomacy/DiplomacyManager";
    private static final String PROVINCE = "aoc/kingdoms/lukasz/map/province/Province";
    private static final String CIVILIZATION = "aoc/kingdoms/lukasz/map/civilization/Civilization";
    private static final String NEW_GAME = "aoc/kingdoms/lukasz/menus/NewGame/NewGame";
    private static final String MAP_SCENARIOS = "aoc/kingdoms/lukasz/map/map/MapScenarios";
    private static final String PROVINCE_DATA4 = "aoc/kingdoms/lukasz/map/province/data/ProvinceData4";
    private static final String LAWS_MANAGER = "aoc/kingdoms/lukasz/map/LawsManager";
    private static final String EVENTS_MANAGER = "aoc/kingdoms/lukasz/events/EventsManager";
    private static final String AI_MANAGER = "aoc/kingdoms/lukasz/jakowski/AI/AI_Manager";
    private static final String BATTLE_MANAGER = "aoc/kingdoms/lukasz/map/battles/BattleManager";
    private static final String BATTLE = "aoc/kingdoms/lukasz/map/battles/Battle";
    private static final String PEACE_TREATY = "aoc/kingdoms/lukasz/map/PeaceTreaty";
    private static final String EVENT = "aoc/kingdoms/lukasz/events/Event";
    private static final String EVENT_OPTION = "aoc/kingdoms/lukasz/events/EventOption";
    private static final String STEAM_MANAGER = "aoc/kingdoms/lukasz/jakowski/Steam/SteamManager";
    private static final String STEAM_USER_STATS = "com/codedisaster/steamworks/SteamUserStats";
    private static final String VIEW_DESC = "(Laoc/kingdoms/lukasz/menu/View;)V";

    private static final Set<String> TARGETS = new HashSet<String>(Arrays.asList(
            AA_GAME, FILE_MANAGER, GAME_CALENDAR, GAME_THREAD,
            SAVE_GAME_MANAGER, MENU_LOAD_SAVED_GAME, MENU_MANAGER, MENU,
            DIPLOMACY_MANAGER, PROVINCE, CIVILIZATION, NEW_GAME, MAP_SCENARIOS,
            PROVINCE_DATA4, LAWS_MANAGER, EVENTS_MANAGER,
            AI_MANAGER, BATTLE_MANAGER, BATTLE, PEACE_TREATY, EVENT, EVENT_OPTION));

    private final SheepRuntime runtime;

    public HookTransformer(SheepRuntime runtime) {
        this.runtime = runtime;
    }

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                            ProtectionDomain protectionDomain, byte[] classfileBuffer) throws IllegalClassFormatException {
        if (className == null || !TARGETS.contains(className)) {
            return null;
        }
        try {
            String expected = runtime.adapter().classHashes.get(className);
            if (expected == null) {
                runtime.hookFailed(className, "*", "*", "adapter-hash", new IllegalStateException("adapter has no class hash"));
                return null;
            }
            String actual = Hashes.sha256Hex(classfileBuffer);
            if (!actual.equalsIgnoreCase(expected)) {
                runtime.hookFailed(className, "*", "*", "adapter-hash",
                        new IllegalStateException("class hash mismatch: expected " + expected + ", got " + actual));
                return null;
            }
            TransformResult result = transformTarget(className, classfileBuffer);
            if (result == null) {
                return null;
            }
            for (String[] hook : result.hooks) {
                runtime.hookApplied(className, hook[0], hook[1], hook[2]);
            }
            return result.bytes;
        } catch (Throwable t) {
            runtime.hookFailed(className, "*", "*", "transform", t);
            return null;
        }
    }

    private static final class TransformResult {
        final byte[] bytes;
        final List<String[]> hooks;

        TransformResult(byte[] bytes, List<String[]> hooks) {
            this.bytes = bytes;
            this.hooks = hooks;
        }
    }

    private TransformResult transformTarget(String className, byte[] bytes) {
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        HookClassVisitor visitor = new HookClassVisitor(writer, className);
        reader.accept(visitor, ClassReader.EXPAND_FRAMES);
        if (visitor.hooks.isEmpty()) {
            return null;
        }
        return new TransformResult(writer.toByteArray(), visitor.hooks);
    }

    private static final class HookClassVisitor extends ClassVisitor {
        private final String owner;
        final List<String[]> hooks = new ArrayList<String[]>();

        HookClassVisitor(ClassVisitor cv, String owner) {
            super(Opcodes.ASM9, cv);
            this.owner = owner;
        }

        @Override
        public MethodVisitor visitMethod(int access, String name, String descriptor, String signature, String[] exceptions) {
            MethodVisitor mv = super.visitMethod(access, name, descriptor, signature, exceptions);
            if (AA_GAME.equals(owner)) {
                return hookAaGame(mv, access, name, descriptor);
            }
            if (FILE_MANAGER.equals(owner)) {
                return hookFileManager(mv, access, name, descriptor);
            }
            if (GAME_CALENDAR.equals(owner)) {
                return hookCalendar(mv, access, name, descriptor);
            }
            if (GAME_THREAD.equals(owner)) {
                return hookGameThread(mv, access, name, descriptor);
            }
            if (SAVE_GAME_MANAGER.equals(owner)) {
                return hookSaveGameManager(mv, access, name, descriptor);
            }
            if (MENU_LOAD_SAVED_GAME.equals(owner)) {
                return hookLoadSavedGame(mv, access, name, descriptor);
            }
            if (MENU_MANAGER.equals(owner)) {
                return hookMenuManager(mv, access, name, descriptor);
            }
            if (MENU.equals(owner)) {
                return hookMenu(mv, access, name, descriptor);
            }
            if (DIPLOMACY_MANAGER.equals(owner)) {
                return hookDiplomacyManager(mv, access, name, descriptor);
            }
            if (PROVINCE.equals(owner)) {
                return hookProvince(mv, access, name, descriptor);
            }
            if (CIVILIZATION.equals(owner)) {
                return hookCivilization(mv, access, name, descriptor);
            }
            if (NEW_GAME.equals(owner)) {
                return hookNewGame(mv, access, name, descriptor);
            }
            if (MAP_SCENARIOS.equals(owner)) {
                return hookMapScenarios(mv, access, name, descriptor);
            }
            if (PROVINCE_DATA4.equals(owner)) {
                return hookProvinceData4(mv, access, name, descriptor);
            }
            if (LAWS_MANAGER.equals(owner)) {
                return hookLawsManager(mv, access, name, descriptor);
            }
            if (EVENTS_MANAGER.equals(owner)) {
                return hookEventsManager(mv, access, name, descriptor);
            }
            if (AI_MANAGER.equals(owner)) {
                return hookAiManager(mv, access, name, descriptor);
            }
            if (BATTLE_MANAGER.equals(owner)) {
                return hookBattleManager(mv, access, name, descriptor);
            }
            if (BATTLE.equals(owner)) {
                return hookBattle(mv, access, name, descriptor);
            }
            if (PEACE_TREATY.equals(owner)) {
                return hookPeaceTreaty(mv, access, name, descriptor);
            }
            if (EVENT.equals(owner)) {
                return hookEvent(mv, access, name, descriptor);
            }
            if (EVENT_OPTION.equals(owner)) {
                return hookEventOption(mv, access, name, descriptor);
            }
            return mv;
        }

        private void addHook(String method, String desc, String handler) {
            hooks.add(new String[]{method, desc, handler});
        }

        private AdviceAdapter newAdapter(final MethodVisitor mv, final int access, final String name, final String descriptor) {
            return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
            };
        }

        /**
         * Injects a cancellable check at method entry. The handler receives
         * {@code this} (for instance methods) followed by the original method
         * arguments and returns true to cancel. A cancelled boolean method
         * returns false; a cancelled void method returns immediately.
         */
        private MethodVisitor cancellableGuard(MethodVisitor mv, int access, String owner,
                                               String descriptor, String handler,
                                               String handlerDesc, boolean booleanReturn) {
            return cancellableGuard(mv, access, owner, descriptor, handler, handlerDesc, booleanReturn, null);
        }

        private MethodVisitor cancellableGuard(MethodVisitor mv, int access, final String owner,
                                               String descriptor, final String handler,
                                               final String handlerDesc, final boolean booleanReturn,
                                               final String tag) {
            final boolean isStatic = (access & Opcodes.ACC_STATIC) != 0;
            final Object[] locals = frameLocals(owner, isStatic, descriptor);
            return new MethodVisitor(Opcodes.ASM9, mv) {
                @Override
                public void visitCode() {
                    super.visitCode();
                    if (tag != null) {
                        visitLdcInsn(tag);
                    }
                    if (!isStatic) {
                        visitVarInsn(Opcodes.ALOAD, 0);
                    }
                    loadArguments(this, descriptor, isStatic ? 0 : 1);
                    visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, handler, handlerDesc, false);
                    Label proceed = new Label();
                    visitJumpInsn(Opcodes.IFEQ, proceed);
                    if (booleanReturn) {
                        visitInsn(Opcodes.ICONST_0);
                        visitInsn(Opcodes.IRETURN);
                    } else {
                        visitInsn(Opcodes.RETURN);
                    }
                    visitLabel(proceed);
                    visitFrame(Opcodes.F_NEW, locals.length, locals, 0, new Object[0]);
                }
            };
        }

        private void loadArguments(MethodVisitor visitor, String descriptor, int slot) {
            int i = 1;
            while (descriptor.charAt(i) != ')') {
                char c = descriptor.charAt(i);
                switch (c) {
                    case 'Z': case 'B': case 'C': case 'S': case 'I':
                        visitor.visitVarInsn(Opcodes.ILOAD, slot); slot++; i++; break;
                    case 'F':
                        visitor.visitVarInsn(Opcodes.FLOAD, slot); slot++; i++; break;
                    case 'J':
                        visitor.visitVarInsn(Opcodes.LLOAD, slot); slot += 2; i++; break;
                    case 'D':
                        visitor.visitVarInsn(Opcodes.DLOAD, slot); slot += 2; i++; break;
                    case 'L': {
                        int semi = descriptor.indexOf(';', i);
                        visitor.visitVarInsn(Opcodes.ALOAD, slot); slot++; i = semi + 1; break;
                    }
                    case '[': {
                        int j = i;
                        while (descriptor.charAt(j) == '[') j++;
                        if (descriptor.charAt(j) == 'L') {
                            int semi = descriptor.indexOf(';', j);
                            i = semi + 1;
                        } else {
                            i = j + 1;
                        }
                        visitor.visitVarInsn(Opcodes.ALOAD, slot); slot++; break;
                    }
                    default:
                        i++;
                }
            }
        }

        private static Object[] frameLocals(String owner, boolean isStatic, String descriptor) {
            java.util.List<Object> locals = new ArrayList<Object>();
            if (!isStatic) {
                locals.add(owner);
            }
            int i = 1;
            while (descriptor.charAt(i) != ')') {
                char c = descriptor.charAt(i);
                switch (c) {
                    case 'Z': case 'B': case 'C': case 'S': case 'I':
                        locals.add(Integer.valueOf(Opcodes.INTEGER)); i++; break;
                    case 'F':
                        locals.add(Integer.valueOf(Opcodes.FLOAT)); i++; break;
                    case 'J':
                        locals.add(Integer.valueOf(Opcodes.LONG)); i++; break;
                    case 'D':
                        locals.add(Integer.valueOf(Opcodes.DOUBLE)); i++; break;
                    case 'L': {
                        int semi = descriptor.indexOf(';', i);
                        locals.add(descriptor.substring(i + 1, semi));
                        i = semi + 1;
                        break;
                    }
                    case '[': {
                        int j = i;
                        while (descriptor.charAt(j) == '[') j++;
                        if (descriptor.charAt(j) == 'L') {
                            int semi = descriptor.indexOf(';', j);
                            locals.add(descriptor.substring(i, semi + 1));
                            i = semi + 1;
                        } else {
                            locals.add(descriptor.substring(i, j + 1));
                            i = j + 1;
                        }
                        break;
                    }
                    default:
                        i++;
                }
            }
            return locals.toArray(new Object[locals.size()]);
        }

        private MethodVisitor hookAaGame(MethodVisitor mv, int access, String name, String descriptor) {
            if (!"()V".equals(descriptor)) {
                return mv;
            }
            if ("create".equals(name)) {
                addHook("create", descriptor, "onGameCreate");
                addHook("create", descriptor, "onGameReady");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodEnter() {
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onGameCreate", "()V", false);
                    }

                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onGameReady", "()V", false);
                        }
                    }

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String methodName, String methodDesc, boolean itf) {
                        // Route Steam startup through the loader so Wine/non-Steam launches do not crash in native Steamworks code.
                        if (opcode == Opcodes.INVOKESTATIC && STEAM_MANAGER.equals(owner)
                                && "init".equals(methodName) && "()V".equals(methodDesc)) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "steamInit", "()V", false);
                            return;
                        }
                        if (opcode == Opcodes.INVOKEVIRTUAL && STEAM_USER_STATS.equals(owner)
                                && "requestCurrentStats".equals(methodName) && "()Z".equals(methodDesc)) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "steamRequestCurrentStats", "(Ljava/lang/Object;)Z", false);
                            return;
                        }
                        super.visitMethodInsn(opcode, owner, methodName, methodDesc, itf);
                    }
                };
            }
            if ("render".equals(name)) {
                addHook("render", descriptor, "onFrame");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onFrame", "()V", false);
                        }
                    }
                };
            }
            if ("dispose".equals(name)) {
                addHook("dispose", descriptor, "onDispose");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodEnter() {
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onDispose", "()V", false);
                    }
                };
            }
            return mv;
        }

        private MethodVisitor hookFileManager(MethodVisitor mv, int access, String name, String descriptor) {
            if (!"loadFile".equals(name) || !FILE_DESC.equals(descriptor)) {
                return mv;
            }
            addHook("loadFile", descriptor, "resolveFile");
            return new MethodVisitor(Opcodes.ASM9, mv) {
                @Override
                public void visitCode() {
                    super.visitCode();
                    super.visitVarInsn(Opcodes.ALOAD, 0);
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "resolveFile", FILE_DESC, false);
                    super.visitInsn(Opcodes.DUP);
                    Label fallback = new Label();
                    super.visitJumpInsn(Opcodes.IFNULL, fallback);
                    super.visitInsn(Opcodes.ARETURN);
                    super.visitLabel(fallback);
                    super.visitFrame(Opcodes.F_NEW, 1, new Object[]{"java/lang/String"}, 1, new Object[]{"com/badlogic/gdx/files/FileHandle"});
                    super.visitInsn(Opcodes.POP);
                }
            };
        }

        private MethodVisitor hookCalendar(MethodVisitor mv, int access, String name, String descriptor) {
            if ("updateDateNextTurn".equals(name) && "()V".equals(descriptor)) {
                addHook("updateDateNextTurn", descriptor, "onDateChanged");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onDateChanged", "()V", false);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onDateChangedGameHook", "()V", false);
                        }
                    }
                };
            }
            if ("nextDays".equals(name) && "(I)V".equals(descriptor)) {
                addHook("nextDays", descriptor, "onTurnBefore");
                addHook("nextDays", descriptor, "onTurnAfter");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodEnter() {
                        loadArg(0);
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onTurnBefore", "(I)V", false);
                    }

                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            loadArg(0);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onTurnAfter", "(I)V", false);
                        }
                    }
                };
            }
            return mv;
        }

        private MethodVisitor hookGameThread(MethodVisitor mv, int access, String name, String descriptor) {
            if (!"()V".equals(descriptor)) {
                return mv;
            }
            final String hookName;
            final String gameHookName;
            if ("updateNewMonth".equals(name)) {
                hookName = "onMonthChanged";
                gameHookName = "onMonthChangedGameHook";
            } else if ("updateNewYear".equals(name)) {
                hookName = "onYearChanged";
                gameHookName = "onYearChangedGameHook";
            } else {
                return mv;
            }
            addHook(name, descriptor, hookName);
            return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                @Override
                protected void onMethodExit(int opcode) {
                    if (opcode == Opcodes.RETURN) {
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, hookName, "()V", false);
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, gameHookName, "()V", false);
                    }
                }
            };
        }

        private MethodVisitor hookSaveGameManager(MethodVisitor mv, int access, String name, String descriptor) {
            if (!"Save_1".equals(name) || !"()V".equals(descriptor)) {
                return mv;
            }
            addHook("Save_1", descriptor, "onSaveBefore");
            addHook("Save_1", descriptor, "onSaveAfter");
            return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                private final Label tryStart = new Label();
                private final Label tryEnd = new Label();
                private final Label handler = new Label();

                @Override
                protected void onMethodEnter() {
                    visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onSaveBefore", "()V", false);
                    visitLabel(tryStart);
                }

                @Override
                protected void onMethodExit(int opcode) {
                    if (opcode == Opcodes.RETURN) {
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onSaveAfter", "()V", false);
                    }
                }

                @Override
                public void visitMaxs(int maxStack, int maxLocals) {
                    visitLabel(tryEnd);
                    visitTryCatchBlock(tryStart, tryEnd, handler, null);
                    visitLabel(handler);
                    visitFrame(Opcodes.F_NEW, 0, new Object[0], 1, new Object[]{"java/lang/Throwable"});
                    visitInsn(Opcodes.DUP);
                    visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onSaveFailed", "(Ljava/lang/Throwable;)V", false);
                    visitInsn(Opcodes.ATHROW);
                    super.visitMaxs(Math.max(maxStack, 2), maxLocals);
                }
            };
        }

        private MethodVisitor hookLoadSavedGame(MethodVisitor mv, int access, String name, String descriptor) {
            if (!"loadAction".equals(name) || !"()V".equals(descriptor)) {
                return mv;
            }
            // loadAction is a step state machine called every frame while loading.
            // HEAD only emits LOAD_BEFORE on step 0; the single SAVE_LOADED event is
            // emitted from NewGame.initNewGame() after loading finishes.
            addHook("loadAction", descriptor, "onLoadBefore");
            return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                @Override
                protected void onMethodEnter() {
                    loadThis();
                    visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onLoadBefore", "(Ljava/lang/Object;)V", false);
                }

                @Override
                public void visitMethodInsn(int opcode, String owner, String methodName, String methodDesc, boolean itf) {
                    if (opcode == Opcodes.INVOKESTATIC && NEW_GAME.equals(owner)
                            && "initNewGame".equals(methodName) && "()V".equals(methodDesc)) {
                        // Mark that the following initNewGame belongs to a save load so
                        // onGameInitialized can distinguish SAVE_LOADED from NEW_GAME_STARTED.
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onSaveLoadInitialize", "()V", false);
                    }
                    super.visitMethodInsn(opcode, owner, methodName, methodDesc, itf);
                }
            };
        }

        private MethodVisitor hookNewGame(MethodVisitor mv, int access, String name, String descriptor) {
            if (!"initNewGame".equals(name) || !"()V".equals(descriptor)) {
                return mv;
            }
            addHook("initNewGame", descriptor, "onGameInitialized");
            return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                @Override
                protected void onMethodExit(int opcode) {
                    if (opcode == Opcodes.RETURN) {
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onGameInitialized", "()V", false);
                    }
                }
            };
        }

        private MethodVisitor hookMapScenarios(MethodVisitor mv, int access, String name, String descriptor) {
            if (!"loadScenario_64".equals(name) || !"()V".equals(descriptor)) {
                return mv;
            }
            addHook("loadScenario_64", descriptor, "onScenarioLoaded");
            return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                @Override
                protected void onMethodExit(int opcode) {
                    if (opcode == Opcodes.RETURN) {
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onScenarioLoaded", "()V", false);
                    }
                }
            };
        }

        private MethodVisitor hookMenuManager(MethodVisitor mv, int access, String name, String descriptor) {
            if (("setViewID".equals(name) || "setViewIDWithoutAnimation".equals(name)) && VIEW_DESC.equals(descriptor)) {
                addHook(name, descriptor, "onMenuViewChanged");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            loadThis();
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onMenuViewChanged", "(Ljava/lang/Object;)V", false);
                        }
                    }
                };
            }
            if ("actionMove".equals(name) && "(II)Z".equals(descriptor)) {
                addHook("actionMove", descriptor, "onMenuMouseMove");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodEnter() {
                        loadThis();
                        loadArg(0);
                        loadArg(1);
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onMenuMouseMove", "(Ljava/lang/Object;II)V", false);
                    }
                };
            }
            return mv;
        }

        private MethodVisitor hookMenu(MethodVisitor mv, int access, String name, String descriptor) {
            if ("actionElement".equals(name) && "(I)V".equals(descriptor)) {
                addHook("actionElement", descriptor, "onMenuElementAction");
                return cancellableGuard(mv, access, MENU, descriptor,
                        "onMenuElementAction", "(Ljava/lang/Object;I)Z", false);
            }
            if ("actionElementPPM".equals(name) && "(I)V".equals(descriptor)) {
                addHook("actionElementPPM", descriptor, "onMenuElementRightClick");
                return cancellableGuard(mv, access, MENU, descriptor,
                        "onMenuElementRightClick", "(Ljava/lang/Object;I)Z", false);
            }
            return mv;
        }

        private static final String[][] DIPLOMACY_VOID_ACTIONS = {
                {"addAlliance", "alliance.add"},
                {"removeAlliance", "alliance.remove"},
                {"addTruce", "truce.add"},
                {"removeTruce", "truce.remove"},
                {"addNonAggressionPact", "non_aggression.add"},
                {"removeNonAggressionPact", "non_aggression.remove"},
                {"removeMilitaryAccess", "military_access.remove"},
                {"addGuarantee", "guarantee.add"},
                {"removeGuarantee", "guarantee.remove"},
                {"addVassal", "vassal.add"},
        };

        private MethodVisitor hookDiplomacyManager(MethodVisitor mv, final int access, final String name, final String descriptor) {
            if ("declareWar".equals(name) && "(IIZLjava/util/List;Z)Z".equals(descriptor)) {
                addHook(name, descriptor, "onDeclareWarBefore");
                addHook(name, descriptor, "onDeclareWarResult");
                final MethodVisitor resultHook = new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.IRETURN) {
                            // Stack: [result]. dup + args -> hook(result, attacker, defender); original result remains for IRETURN.
                            dup();
                            loadArg(0);
                            loadArg(1);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onDeclareWarResult", "(III)V", false);
                        }
                    }
                };
                return cancellableGuard(resultHook, access, DIPLOMACY_MANAGER, descriptor,
                        "onDeclareWarBefore", "(IIZLjava/lang/Object;Z)Z", true);
            }
            if ("whitePeace".equals(name) && "(Ljava/lang/String;)Z".equals(descriptor)) {
                addHook(name, descriptor, "onPeaceResult");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.IRETURN) {
                            dup();
                            loadArg(0);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onPeaceResult", "(ILjava/lang/String;)V", false);
                        }
                    }
                };
            }
            if ("addMilitaryAccess".equals(name) && "(II)Z".equals(descriptor)) {
                addHook(name, descriptor, "onDiplomacyAccessResult");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.IRETURN) {
                            dup();
                            loadArg(0);
                            loadArg(1);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onDiplomacyAccessResult", "(III)V", false);
                        }
                    }
                };
            }
            if ("(II)V".equals(descriptor)) {
                for (String[] mapping : DIPLOMACY_VOID_ACTIONS) {
                    if (mapping[0].equals(name)) {
                        final String action = mapping[1];
                        addHook(name, descriptor, "onDiplomacyAction");
                        return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                            @Override
                            protected void onMethodExit(int opcode) {
                                if (opcode == Opcodes.RETURN) {
                                    push(action);
                                    loadArg(0);
                                    loadArg(1);
                                    visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onDiplomacyAction", "(Ljava/lang/String;II)V", false);
                                }
                            }
                        };
                    }
                }
            }
            return mv;
        }

        private MethodVisitor hookProvince(MethodVisitor mv, final int access, final String name, final String descriptor) {
            if ("addBuildingConstruction".equals(name) && "(II)Z".equals(descriptor)) {
                addHook(name, descriptor, "onBuildingQueueBefore");
                addHook(name, descriptor, "onBuildingQueuedResult");
                final MethodVisitor resultHook = new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.IRETURN) {
                            dup();
                            loadThis();
                            loadArg(0);
                            loadArg(1);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onBuildingQueuedResult", "(ILjava/lang/Object;II)V", false);
                        }
                    }
                };
                return cancellableGuard(resultHook, access, PROVINCE, descriptor,
                        "onBuildingQueueBefore", "(Ljava/lang/Object;II)Z", true);
            }
            if ("addNewBuilding".equals(name)
                    && "(Laoc/kingdoms/lukasz/map/province/ProvinceConstructedBuilding;)V".equals(descriptor)) {
                addHook(name, descriptor, "onBuildingCompleted");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodEnter() {
                        loadThis();
                        loadArg(0);
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onBuildingCompleted", "(Ljava/lang/Object;Ljava/lang/Object;)V", false);
                    }
                };
            }
            if ("cancelBuildingConstruction".equals(name) && "(III)Z".equals(descriptor)) {
                addHook(name, descriptor, "onBuildingCanceledResult");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.IRETURN) {
                            dup();
                            loadThis();
                            loadArg(0);
                            loadArg(1);
                            loadArg(2);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onBuildingCanceledResult",
                                    "(ILjava/lang/Object;III)V", false);
                        }
                    }
                };
            }
            if ("destroyBuilding".equals(name) && "(II)V".equals(descriptor)) {
                addHook(name, descriptor, "onBuildingDestroyed");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            loadThis();
                            loadArg(0);
                            loadArg(1);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onBuildingDestroyed", "(Ljava/lang/Object;II)V", false);
                        }
                    }
                };
            }
            if ("setCivID_RemoveOldAddNewToCiv".equals(name) && "(I)V".equals(descriptor)) {
                addHook(name, descriptor, "onProvinceOwnerBefore");
                return cancellableGuard(mv, access, PROVINCE, descriptor,
                        "onProvinceOwnerBefore", "(Ljava/lang/Object;I)Z", false);
            }
            if ("setOccupiedByCivID".equals(name) && "(I)V".equals(descriptor)) {
                addHook(name, descriptor, "onProvinceControllerChange");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodEnter() {
                        loadThis();
                        loadArg(0);
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onProvinceControllerChange", "(Ljava/lang/Object;I)V", false);
                    }
                };
            }
            if ("startBattle".equals(name) && "()V".equals(descriptor)) {
                addHook(name, descriptor, "onBattleStart");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodEnter() {
                        loadThis();
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onBattleStart", "(Ljava/lang/Object;)V", false);
                    }
                };
            }
            if ("updateArmy_BattleSummary".equals(name) && "(Ljava/lang/String;)V".equals(descriptor)) {
                addHook(name, descriptor, "onBattleEnded");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            loadThis();
                            loadArg(0);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onBattleEnded", "(Ljava/lang/Object;Ljava/lang/String;)V", false);
                        }
                    }
                };
            }
            return mv;
        }

        private MethodVisitor hookProvinceData4(MethodVisitor mv, final int access, final String name, final String descriptor) {
            if ("setIsUnderSiege_Just".equals(name) && "(Z)V".equals(descriptor)) {
                addHook(name, descriptor, "onSiegeStatus");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodEnter() {
                        loadThis();
                        loadArg(0);
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onSiegeStatus", "(Ljava/lang/Object;Z)V", false);
                    }
                };
            }
            if ("setSiegeProgress".equals(name) && "(F)V".equals(descriptor)) {
                addHook(name, descriptor, "onSiegeProgress");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            loadThis();
                            loadArg(0);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onSiegeProgress", "(Ljava/lang/Object;F)V", false);
                        }
                    }
                };
            }
            return mv;
        }

        private MethodVisitor hookLawsManager(MethodVisitor mv, final int access, final String name, final String descriptor) {
            if ("adoptReform".equals(name) && "(III)Z".equals(descriptor)) {
                addHook(name, descriptor, "onLawAdoptedResult");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.IRETURN) {
                            dup();
                            loadArg(0);
                            loadArg(1);
                            loadArg(2);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onLawAdoptedResult", "(IIII)V", false);
                        }
                    }
                };
            }
            return mv;
        }

        private MethodVisitor hookEventsManager(MethodVisitor mv, final int access, final String name, final String descriptor) {
            if ("takeEventDecision".equals(name) && "(IIII)V".equals(descriptor)) {
                addHook(name, descriptor, "onEventDecision");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodEnter() {
                        loadArg(0);
                        loadArg(1);
                        loadArg(2);
                        loadArg(3);
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onEventDecision", "(IIII)V", false);
                    }
                };
            }
            return mv;
        }

        private static final String[][] AI_DECISIONS = {
                {"update_BuildInvest", "build_invest"},
                {"update_RecruitArmy", "recruit_army"},
                {"update_RecruitGenerals", "recruit_generals"},
                {"update_CoresReligion", "cores_religion"},
                {"update_MoveUnits", "move_units"},
                {"update_ReorganizeArmiesAtPeace", "reorganize_peace"},
        };

        private MethodVisitor hookAiManager(MethodVisitor mv, final int access, final String name, final String descriptor) {
            if ("updateAll".equals(name) && "()V".equals(descriptor)) {
                addHook(name, descriptor, "onAiUpdate");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodEnter() {
                        loadThis();
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onAiUpdate", "(Ljava/lang/Object;)V", false);
                    }
                };
            }
            if ("(I)V".equals(descriptor)) {
                for (String[] d : AI_DECISIONS) {
                    if (d[0].equals(name)) {
                        addHook(name, descriptor, "onAiDecisionBefore");
                        return cancellableGuard(mv, access, AI_MANAGER, descriptor,
                                "onAiDecisionBefore", "(Ljava/lang/String;Ljava/lang/Object;I)Z", false, d[1]);
                    }
                }
            }
            return mv;
        }

        private MethodVisitor hookBattleManager(MethodVisitor mv, final int access, final String name, final String descriptor) {
            if ("addBattle".equals(name)
                    && "(Laoc/kingdoms/lukasz/map/battles/Battle;)V".equals(descriptor)) {
                addHook(name, descriptor, "onBattleCreated");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodEnter() {
                        loadArg(0);
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onBattleCreated", "(Ljava/lang/Object;)V", false);
                    }
                };
            }
            return mv;
        }

        private MethodVisitor hookBattle(MethodVisitor mv, final int access, final String name, final String descriptor) {
            if ("updateBattle".equals(name) && "()V".equals(descriptor)) {
                addHook(name, descriptor, "onBattleUpdate");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodEnter() {
                        loadThis();
                        visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onBattleUpdate", "(Ljava/lang/Object;)V", false);
                    }
                };
            }
            return mv;
        }

        private MethodVisitor hookPeaceTreaty(MethodVisitor mv, final int access, final String name, final String descriptor) {
            if ("enforceDemands".equals(name) && "(Z)Z".equals(descriptor)) {
                addHook(name, descriptor, "onPeaceTreatyEnforceBefore");
                return cancellableGuard(mv, access, PEACE_TREATY, descriptor,
                        "onPeaceTreatyEnforceBefore", "(Ljava/lang/Object;Z)Z", true);
            }
            return mv;
        }

        private MethodVisitor hookEvent(MethodVisitor mv, final int access, final String name, final String descriptor) {
            if ("runTriggers".equals(name) && "(I)Z".equals(descriptor)) {
                addHook(name, descriptor, "onEventTriggerResult");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.IRETURN) {
                            dup();
                            loadThis();
                            loadArg(0);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onEventTriggerResult",
                                    "(ILjava/lang/Object;I)V", false);
                        }
                    }
                };
            }
            return mv;
        }

        private MethodVisitor hookEventOption(MethodVisitor mv, final int access, final String name, final String descriptor) {
            if ("executeOutcome".equals(name) && "(I)V".equals(descriptor)) {
                addHook(name, descriptor, "onEventOutcomeBefore");
                return cancellableGuard(mv, access, EVENT_OPTION, descriptor,
                        "onEventOutcomeBefore", "(Ljava/lang/Object;I)Z", false);
            }
            return mv;
        }

        private MethodVisitor hookCivilization(MethodVisitor mv, final int access, final String name, final String descriptor) {
            if ("recruitArmy".equals(name)
                    && "(Laoc/kingdoms/lukasz/map/army/ArmyRecruit;)Z".equals(descriptor)) {
                addHook(name, descriptor, "onRecruitBefore");
                addHook(name, descriptor, "onRecruitQueuedResult");
                final MethodVisitor resultHook = new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.IRETURN) {
                            dup();
                            loadThis();
                            loadArg(0);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onRecruitQueuedResult", "(ILjava/lang/Object;Ljava/lang/Object;)V", false);
                        }
                    }
                };
                return cancellableGuard(resultHook, access, CIVILIZATION, descriptor,
                        "onRecruitBefore", "(Ljava/lang/Object;Ljava/lang/Object;)Z", true);
            }
            if ("newMove".equals(name) && "(IILjava/lang/String;IZ)Z".equals(descriptor)) {
                addHook(name, descriptor, "onArmyMoveBefore");
                addHook(name, descriptor, "onArmyMoveOrderedResult");
                final MethodVisitor resultHook = new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.IRETURN) {
                            dup();
                            loadThis();
                            loadArg(0);
                            loadArg(1);
                            loadArg(2);
                            loadArg(3);
                            loadArg(4);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onArmyMoveOrderedResult",
                                    "(ILjava/lang/Object;IILjava/lang/String;II)V", false);
                        }
                    }
                };
                return cancellableGuard(resultHook, access, CIVILIZATION, descriptor,
                        "onArmyMoveBefore", "(Ljava/lang/Object;IILjava/lang/String;II)Z", true);
            }
            if ("takeLoan".equals(name) && "()Z".equals(descriptor)) {
                addHook(name, descriptor, "onLoanTakenResult");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.IRETURN) {
                            dup();
                            loadThis();
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onLoanTakenResult", "(ILjava/lang/Object;)V", false);
                        }
                    }
                };
            }
            if ("repayLoan".equals(name) && "(I)Z".equals(descriptor)) {
                addHook(name, descriptor, "onLoanRepaidResult");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.IRETURN) {
                            dup();
                            loadThis();
                            loadArg(0);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onLoanRepaidResult", "(ILjava/lang/Object;I)V", false);
                        }
                    }
                };
            }
            if ("setTechnologyResearched".equals(name) && "(IZ)V".equals(descriptor)) {
                addHook(name, descriptor, "onTechnologyResearched");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            loadThis();
                            loadArg(0);
                            loadArg(1);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onTechnologyResearched", "(Ljava/lang/Object;II)V", false);
                        }
                    }
                };
            }
            if ("setActiveTechResearch".equals(name) && "(I)V".equals(descriptor)) {
                addHook(name, descriptor, "onResearchChanged");
                return new AdviceAdapter(Opcodes.ASM9, mv, access, name, descriptor) {
                    @Override
                    protected void onMethodExit(int opcode) {
                        if (opcode == Opcodes.RETURN) {
                            loadThis();
                            loadArg(0);
                            visitMethodInsn(Opcodes.INVOKESTATIC, HOOKS, "onResearchChanged", "(Ljava/lang/Object;I)V", false);
                        }
                    }
                };
            }
            return mv;
        }
    }
}
