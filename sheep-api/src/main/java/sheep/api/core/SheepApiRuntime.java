package sheep.api.core;

import sheep.api.SheepApi;
import sheep.api.event.*;
import sheep.api.game.Calendar;
import sheep.api.game.WorldCache;
import sheep.api.ui.ScreenId;
import sheep.api.ui.impl.NativeBridge;
import sheep.api.ui.impl.UiRuntime;
import sheep.loader.api.GameHooks;
import sheep.loader.api.LoaderContext;
import sheep.loader.api.ModInfo;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Internal runtime behind {@link SheepApi}. Public entry methods are called by
 * Sheep API Mixins injected into game lifecycle methods.
 */
public final class SheepApiRuntime {
    private static volatile SheepApiRuntime INSTANCE;

    private final LoaderContext context;
    private final EventBusImpl events;
    private final Scheduler scheduler;
    private long frames;
    private boolean uiInitialized;
    private boolean easterEggChecked;

    private SheepApiRuntime(LoaderContext context) {
        this.context = context;
        this.events = new EventBusImpl(context.logger(), context);
        this.scheduler = new Scheduler(context);
    }

    /** Test-only singleton reset so the next init() binds a fresh context; not for production mods. */
    public static synchronized void resetForTests() {
        INSTANCE = null;
        SheepApi.setRuntime(null);
        GameHooks.clear();
    }

    public static synchronized void init(LoaderContext context) {
        if (INSTANCE != null) {
            return;
        }
        SheepApiRuntime rt = new SheepApiRuntime(context);
        INSTANCE = rt;
        SheepApi.setRuntime(rt);
        WorldCache.invalidate();
        try {
            sheep.api.hook.MethodHooks.bootstrap(context.logger());
            if (context.loader() != null && context.loader().sheepHome() != null) {
                int indexed = sheep.api.hook.MethodHooks.loadIndexFile(
                        context.loader().sheepHome().resolve(".sheep").resolve("method-index.json"));
                if (indexed > 0) {
                    context.logger().info("Loaded method index metadata (" + indexed + " methods)");
                }
            }
        } catch (Throwable t) {
            context.logger().error("Method hook runtime failed to initialize", t);
        }
        try {
            int settlementEntries = sheep.api.event.SettlementHooks.register();
            if (settlementEntries > 0) {
                context.logger().info("Registered native settlement hook catalog (" + settlementEntries + " entries)");
            }
        } catch (Throwable t) {
            context.logger().error("Settlement hook catalog failed to initialize", t);
        }
        try {
            sheep.api.save.SaveDataStore.configure(context.loader() != null && context.loader().sheepHome() != null
                    ? context.loader().sheepHome().resolve(".sheep").resolve("save-data") : null);
        } catch (Throwable t) {
            context.logger().error("Save data store failed to initialize", t);
        }
        try {
            sheep.api.editor.EditorDataStore.configure(context.loader() != null && context.loader().sheepHome() != null
                    ? context.loader().sheepHome().resolve(".sheep").resolve("editor-data") : null);
        } catch (Throwable t) {
            context.logger().error("Editor data store failed to initialize", t);
        }
        context.logger().info("Sheep API " + context.mod().version() + " initializing");
        rt.registerLoaderHooks();
        try {
            sheep.api.ui.impl.NativeMenuInjector.init();
        } catch (Throwable t) {
            context.logger().error("Native menu injector failed to initialize", t);
        }
        try {
            sheep.api.rules.RuleEngine.loadAll(context);
        } catch (Throwable t) {
            context.logger().error("Rule engine failed to initialize", t);
        }
        try {
            sheep.api.script.ScriptRuntime.loadAll(context);
        } catch (Throwable t) {
            context.logger().error("Script runtime failed to initialize", t);
        }
        rt.events.fire(LoaderReadyEvent.INSTANCE);
    }

    /** Bridges loader core GameHooks into typed sheep-api events. */
    private void registerLoaderHooks() {
        GameHooks.onAny(new GameHooks.Listener() {
            @Override
            public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) {
                    rt.events.fire(new GameHookEvent(hook, args));
                    if (hook != null && hook.startsWith("settlement.")
                            && !GameHooks.SETTLEMENT_SURRENDER_BEFORE.equals(hook)
                            && args != null && args.length > 0 && args[0] != null) {
                        rt.fireSettlementEvent(args[0]);
                    }
                }
            }
        });
        GameHooks.onCancellable(GameHooks.SETTLEMENT_SURRENDER_BEFORE, new GameHooks.CancellableListener() {
            @Override
            public boolean onHookCancellable(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt == null || args == null || args.length == 0 || !(args[0] instanceof sheep.api.event.SurrenderEvent)) {
                    return false;
                }
                sheep.api.event.SurrenderEvent event = (sheep.api.event.SurrenderEvent) args[0];
                rt.events.fire(event);
                return event.isCancelled();
            }
        });
        GameHooks.on(GameHooks.SCENARIO_LOADED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) {
                    WorldCache.invalidate();
                    rt.events.fire(new ScenarioLoadedEvent(stringArg(args, 0, "")));
                }
            }
        });
        GameHooks.on(GameHooks.NEW_GAME_STARTED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) {
                    WorldCache.invalidate();
                    rt.events.fire(new NewGameStartedEvent(stringArg(args, 0, ""), intArg(args, 1, -1)));
                }
            }
        });
        GameHooks.on(GameHooks.SAVE_LOADED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) {
                    WorldCache.invalidate();
                    sheep.api.save.SaveDataStore.onLoadComplete(stringArg(args, 2, ""));
                    rt.events.fire(new SaveLoadedEvent(stringArg(args, 0, ""), intArg(args, 1, -1), stringArg(args, 2, "")));
                }
            }
        });
        GameHooks.on(GameHooks.TURN_BEFORE, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new TurnEndEvent(intArg(args, 0, 0), Calendar.INSTANCE.turn(),
                        Calendar.INSTANCE.day(), Calendar.INSTANCE.month(), Calendar.INSTANCE.year()));
            }
        });
        GameHooks.on(GameHooks.TURN_AFTER, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new TurnStartEvent(intArg(args, 0, 0), Calendar.INSTANCE.turn(),
                        Calendar.INSTANCE.day(), Calendar.INSTANCE.month(), Calendar.INSTANCE.year()));
            }
        });
        GameHooks.on(GameHooks.SAVE_BEFORE, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) {
                    sheep.api.save.SaveDataStore.onSaveBefore(stringArg(args, 0, ""));
                    rt.events.fire(new SaveGameEvent(true));
                }
            }
        });
        GameHooks.on(GameHooks.SAVE_AFTER, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) {
                    sheep.api.save.SaveDataStore.onSaveAfter(stringArg(args, 0, ""));
                    rt.events.fire(new SaveGameEvent(false));
                }
            }
        });
        GameHooks.on(GameHooks.SAVE_FAILED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) {
                    Throwable error = args != null && args.length > 0 && args[0] instanceof Throwable
                            ? (Throwable) args[0] : null;
                    if (args != null && args.length > 1 && args[1] instanceof String) {
                        String key = (String) args[1];
                        if (!key.trim().isEmpty()) {
                            sheep.api.save.SaveDataStore.setCurrentSlot(key);
                        }
                    }
                    sheep.api.save.SaveDataStore.onSaveFailed(error);
                }
            }
        });
        GameHooks.on(GameHooks.LOAD_BEFORE, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) {
                    WorldCache.invalidate();
                    rt.events.fire(new LoadGameEvent(true));
                }
            }
        });
        GameHooks.on(GameHooks.LOAD_AFTER, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) {
                    WorldCache.invalidate();
                    rt.events.fire(new LoadGameEvent(false));
                }
            }
        });
        GameHooks.on(GameHooks.MENU_VIEW_CHANGED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt == null) return;
                int oldId = intArg(args, 0, Integer.MIN_VALUE);
                int newId = intArg(args, 1, Integer.MIN_VALUE);
                ScreenId oldScreen = oldId == Integer.MIN_VALUE ? null : safeScreen(oldId);
                ScreenId newScreen = newId == Integer.MIN_VALUE ? null : safeScreen(newId);
                if (oldId != Integer.MIN_VALUE) {
                    rt.events.fire(new MenuCloseEvent(oldScreen, oldId));
                }
                if (newId != Integer.MIN_VALUE) {
                    rt.events.fire(new MenuOpenEvent(newScreen, newId));
                }
            }
        });
        // Click: cancellable; typed listeners can veto the native action.
        GameHooks.onCancellable(GameHooks.MENU_ELEMENT_CLICK, new GameHooks.CancellableListener() {
            @Override public boolean onHookCancellable(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt == null) return false;
                NativeElementClickEvent event = new NativeElementClickEvent(arg(args, 0), arg(args, 2), intArg(args, 1, -1),
                        stringArg(args, 3, ""), stringArg(args, 4, ""));
                rt.events.fire(event);
                return event.isCancelled();
            }
        });
        GameHooks.onCancellable(GameHooks.MENU_ELEMENT_RIGHT_CLICK, new GameHooks.CancellableListener() {
            @Override public boolean onHookCancellable(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt == null) return false;
                NativeElementRightClickEvent event = new NativeElementRightClickEvent(arg(args, 0), arg(args, 2),
                        intArg(args, 1, -1), stringArg(args, 3, ""), stringArg(args, 4, ""));
                rt.events.fire(event);
                return event.isCancelled();
            }
        });
        GameHooks.on(GameHooks.MENU_ELEMENT_HOVER, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) {
                    rt.events.fire(new NativeElementHoverEvent(arg(args, 0), arg(args, 1),
                            stringArg(args, 2, ""), stringArg(args, 3, "")));
                }
            }
        });
        GameHooks.onCancellable(GameHooks.WAR_DECLARE_BEFORE, new GameHooks.CancellableListener() {
            @Override public boolean onHookCancellable(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt == null) return false;
                WarDeclareEvent event = new WarDeclareEvent(intArg(args, 0, -1), intArg(args, 1, -1));
                rt.events.fire(event);
                return event.isCancelled();
            }
        });
        GameHooks.on(GameHooks.WAR_DECLARED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new WarDeclaredEvent(intArg(args, 0, -1), intArg(args, 1, -1)));
            }
        });
        GameHooks.on(GameHooks.PEACE_MADE, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new PeaceMadeEvent(stringArg(args, 0, "")));
            }
        });
        GameHooks.on(GameHooks.DIPLOMACY_ACTION, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new DiplomacyActionEvent(stringArg(args, 0, ""),
                        intArg(args, 1, -1), intArg(args, 2, -1)));
            }
        });
        GameHooks.onCancellable(GameHooks.BUILDING_QUEUE_BEFORE, new GameHooks.CancellableListener() {
            @Override public boolean onHookCancellable(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt == null) return false;
                BuildingQueueEvent event = new BuildingQueueEvent(provinceId(arg(args, 0)),
                        intArg(args, 1, -1), intArg(args, 2, -1));
                rt.events.fire(event);
                return event.isCancelled();
            }
        });
        GameHooks.on(GameHooks.BUILDING_QUEUED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new BuildingQueuedEvent(provinceId(arg(args, 0)),
                        intArg(args, 1, -1), intArg(args, 2, -1)));
            }
        });
        GameHooks.on(GameHooks.BUILDING_COMPLETED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new BuildingCompletedEvent(provinceId(arg(args, 0)),
                        intField(arg(args, 1), "getBuilding", "building", -1),
                        intField(arg(args, 1), "getBuildingID", "buildingID", -1)));
            }
        });
        GameHooks.on(GameHooks.BUILDING_CANCELED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new BuildingCanceledEvent(provinceId(arg(args, 0)),
                        intArg(args, 1, -1), intArg(args, 2, -1), intArg(args, 3, -1)));
            }
        });
        GameHooks.on(GameHooks.BUILDING_DESTROYED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new BuildingDestroyedEvent(provinceId(arg(args, 0)),
                        intArg(args, 1, -1), intArg(args, 2, -1)));
            }
        });
        GameHooks.onCancellable(GameHooks.RECRUIT_BEFORE, new GameHooks.CancellableListener() {
            @Override public boolean onHookCancellable(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt == null) return false;
                Object recruit = arg(args, 1);
                RecruitEvent event = new RecruitEvent(civIdOf(arg(args, 0)),
                        intField(recruit, "getProvinceID", "provinceID", -1),
                        intField(recruit, "getUnitID", "unitID", -1),
                        intField(recruit, "getArmyID", "armyID", -1));
                rt.events.fire(event);
                return event.isCancelled();
            }
        });
        GameHooks.on(GameHooks.RECRUIT_QUEUED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new RecruitQueuedEvent(intField(arg(args, 0), "getCivID", "iCivID", -1),
                        intField(arg(args, 1), "getProvinceID", "provinceID", -1),
                        intField(arg(args, 1), "getUnitID", "unitID", -1),
                        intField(arg(args, 1), "getArmyID", "armyID", -1)));
            }
        });
        GameHooks.onCancellable(GameHooks.ARMY_MOVE_BEFORE, new GameHooks.CancellableListener() {
            @Override public boolean onHookCancellable(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt == null) return false;
                ArmyMoveEvent event = new ArmyMoveEvent(civIdOf(arg(args, 0)),
                        intArg(args, 1, -1), intArg(args, 2, -1), stringArg(args, 3, ""),
                        intArg(args, 4, 0), intArg(args, 5, 0));
                rt.events.fire(event);
                return event.isCancelled();
            }
        });
        GameHooks.on(GameHooks.ARMY_MOVE_ORDERED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new ArmyMoveOrderedEvent(intField(arg(args, 0), "getCivID", "iCivID", -1),
                        intArg(args, 1, -1), intArg(args, 2, -1), stringArg(args, 3, ""),
                        intArg(args, 4, 0), intArg(args, 5, 0)));
            }
        });
        GameHooks.on(GameHooks.LOAN_TAKEN, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new LoanTakenEvent(civIdOf(arg(args, 0))));
            }
        });
        GameHooks.on(GameHooks.LOAN_REPAID, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new LoanRepaidEvent(civIdOf(arg(args, 0)), intArg(args, 1, -1)));
            }
        });
        GameHooks.on(GameHooks.TECHNOLOGY_RESEARCHED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new TechnologyResearchedEvent(civIdOf(arg(args, 0)),
                        intArg(args, 1, -1), intArg(args, 2, 0) != 0));
            }
        });
        GameHooks.on(GameHooks.RESEARCH_CHANGED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new ResearchChangedEvent(civIdOf(arg(args, 0)), intArg(args, 1, -1)));
            }
        });
        GameHooks.onCancellable(GameHooks.PROVINCE_OWNER_BEFORE, new GameHooks.CancellableListener() {
            @Override public boolean onHookCancellable(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt == null) return false;
                ProvinceOwnerChangeEvent event = new ProvinceOwnerChangeEvent(provinceId(arg(args, 0)),
                        intArg(args, 1, -1), intArg(args, 2, -1));
                rt.events.fire(event);
                return event.isCancelled();
            }
        });
        GameHooks.on(GameHooks.PROVINCE_CONTROLLER_CHANGED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new ProvinceControllerChangedEvent(provinceId(arg(args, 0)),
                        intArg(args, 1, -1), intArg(args, 2, -1)));
            }
        });
        GameHooks.on(GameHooks.BATTLE_STARTED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new BattleStartedEvent(provinceId(arg(args, 0))));
            }
        });
        GameHooks.on(GameHooks.BATTLE_ENDED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new BattleEndedEvent(provinceId(arg(args, 0)), stringArg(args, 1, "")));
            }
        });
        GameHooks.on(GameHooks.SIEGE_STATUS, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new SiegeStatusEvent(intArg(args, 0, -1),
                        arg(args, 1) instanceof Boolean && (Boolean) arg(args, 1)));
            }
        });
        GameHooks.on(GameHooks.SIEGE_PROGRESS, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new SiegeProgressEvent(intArg(args, 0, -1), floatArg(args, 1, 0F)));
            }
        });
        GameHooks.on(GameHooks.LAW_ADOPTED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new LawAdoptedEvent(intArg(args, 0, -1), intArg(args, 1, -1), intArg(args, 2, -1)));
            }
        });
        GameHooks.on(GameHooks.EVENT_DECISION, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new EventDecisionEvent(intArg(args, 0, -1), intArg(args, 1, -1),
                        intArg(args, 2, -1), intArg(args, 3, -1)));
            }
        });
        GameHooks.on(GameHooks.AI_UPDATE, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new AiUpdateEvent(arg(args, 0)));
            }
        });
        GameHooks.onCancellable(GameHooks.AI_DECISION, new GameHooks.CancellableListener() {
            @Override public boolean onHookCancellable(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt == null) return false;
                AiDecisionEvent event = new AiDecisionEvent(intArg(args, 1, -1), stringArg(args, 0, ""), arg(args, 2));
                rt.events.fire(event);
                return event.isCancelled();
            }
        });
        GameHooks.on(GameHooks.BATTLE_CREATED, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new BattleCreatedEvent(arg(args, 0)));
            }
        });
        GameHooks.on(GameHooks.BATTLE_UPDATE, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) rt.events.fire(new BattleUpdateEvent(arg(args, 0)));
            }
        });
        GameHooks.onCancellable(GameHooks.PEACE_TREATY_ENFORCE_BEFORE, new GameHooks.CancellableListener() {
            @Override public boolean onHookCancellable(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt == null) return false;
                PeaceTreatyEvent event = new PeaceTreatyEvent(arg(args, 0),
                        arg(args, 1) instanceof Boolean && (Boolean) arg(args, 1));
                rt.events.fire(event);
                return event.isCancelled();
            }
        });
        GameHooks.on(GameHooks.EVENT_TRIGGER, new GameHooks.Listener() {
            @Override public void onHook(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt != null) {
                    Object rawEvent = arg(args, 0);
                    String id = stringField(rawEvent, "id", "");
                    rt.events.fire(new EventTriggerEvent(id, intArg(args, 2, -1), intArg(args, 1, 0) != 0, rawEvent));
                }
            }
        });
        GameHooks.onCancellable(GameHooks.EVENT_OUTCOME_BEFORE, new GameHooks.CancellableListener() {
            @Override public boolean onHookCancellable(String hook, Object[] args) {
                SheepApiRuntime rt = INSTANCE;
                if (rt == null) return false;
                Object option = arg(args, 0);
                EventOutcomeEvent event = new EventOutcomeEvent(intArg(args, 1, -1),
                        stringField(option, "name", ""), option);
                rt.events.fire(event);
                return event.isCancelled();
            }
        });
    }

    private static String stringField(Object obj, String field, String fallback) {
        if (obj == null) return fallback;
        Object v = GameReflect.instanceField(obj, field);
        return v == null ? fallback : String.valueOf(v);
    }

    private static int civIdOf(Object civ) {
        return intField(civ, "getCivID", "iCivID", -1);
    }

    private static ScreenId safeScreen(int viewId) {
        try {
            return NativeBridge.fromViewId(viewId);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Object arg(Object[] args, int index) {
        return args != null && index >= 0 && index < args.length ? args[index] : null;
    }

    private static int intArg(Object[] args, int index, int fallback) {
        Object v = arg(args, index);
        return v instanceof Number ? ((Number) v).intValue() : fallback;
    }

    private static float floatArg(Object[] args, int index, float fallback) {
        Object v = arg(args, index);
        return v instanceof Number ? ((Number) v).floatValue() : fallback;
    }

    private static String stringArg(Object[] args, int index, String fallback) {
        Object v = arg(args, index);
        return v == null ? fallback : String.valueOf(v);
    }

    static int provinceId(Object province) {
        if (province == null) return -1;
        try {
            Field f = province.getClass().getDeclaredField("iProvinceID");
            f.setAccessible(true);
            return f.getInt(province);
        } catch (Throwable ignored) {
        }
        try {
            Method m = province.getClass().getMethod("getProvinceID");
            m.setAccessible(true);
            Object v = m.invoke(province);
            return v instanceof Number ? ((Number) v).intValue() : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    static int intField(Object obj, String getter, String field, int fallback) {
        if (obj == null) return fallback;
        try {
            Method m = obj.getClass().getMethod(getter);
            m.setAccessible(true);
            Object v = m.invoke(obj);
            if (v instanceof Number) return ((Number) v).intValue();
        } catch (Throwable ignored) {
        }
        try {
            Field f = obj.getClass().getDeclaredField(field);
            f.setAccessible(true);
            Object v = f.get(obj);
            if (v instanceof Number) return ((Number) v).intValue();
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    public static SheepApiRuntime get() {
        return INSTANCE;
    }

    public static EventBusImpl eventsInternal() {
        SheepApiRuntime rt = INSTANCE;
        return rt == null ? null : rt.events;
    }

    public static Scheduler schedulerInternal() {
        SheepApiRuntime rt = INSTANCE;
        return rt == null ? null : rt.scheduler;
    }

    public LoaderContext context() {
        return context;
    }

    /** Monotonic frame counter of the current game launch. */
    public static long currentFrame() {
        SheepApiRuntime rt = INSTANCE;
        return rt == null ? 0L : rt.frames;
    }

    // ------------------------------------------------------------------
    // Mixin callbacks
    // ------------------------------------------------------------------

    /** Injected at AA_Game.create() RETURN. */
    public static void onGameReady() {
        SheepApiRuntime rt = INSTANCE;
        if (rt == null) {
            return;
        }
        WorldCache.invalidate();
        UiRuntime.onGameReady();
        if (!rt.easterEggChecked) {
            rt.easterEggChecked = true;
            try {
                List<ModInfo> loaded = rt.context.loadedMods();
                if (loaded != null) {
                    for (ModInfo mod : loaded) {
                        if (matches8218RainfallEasterEgg(mod)) {
                            UiRuntime.show8218Window();
                            break;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        rt.events.fire(GameReadyEvent.INSTANCE);
    }

    static boolean matches8218RainfallEasterEgg(ModInfo mod) {
        if (mod == null || !mod.rainfall() || mod.name() == null) {
            return false;
        }
        return "8218".equals(mod.name().trim());
    }

    /** Injected at AA_Game.render() RETURN. */
    public static void onFrame() {
        SheepApiRuntime rt = INSTANCE;
        if (rt == null) {
            return;
        }
        rt.frames++;
        double delta = 0d;
        try {
            if (com.badlogic.gdx.Gdx.graphics != null) {
                delta = com.badlogic.gdx.Gdx.graphics.getDeltaTime();
            }
        } catch (Throwable ignored) {
        }
        try {
            rt.scheduler.tick(delta);
        } catch (Throwable t) {
            rt.context.logger().error("Scheduler tick failed", t);
        }
        try {
            UiRuntime.onFrame();
        } catch (Throwable t) {
            rt.context.logger().error("UI frame failed", t);
        }
        if (rt.events.hasListeners(FrameEvent.class)) {
            rt.events.fire(new FrameEvent(rt.frames));
        }
    }

    /** Injected at AA_Game.dispose() HEAD. */
    public static void onShutdown() {
        SheepApiRuntime rt = INSTANCE;
        if (rt == null) {
            return;
        }
        try {
            rt.scheduler.clear();
        } catch (Throwable ignored) {
        }
        WorldCache.invalidate();
        try {
            UiRuntime.onShutdown();
        } catch (Throwable ignored) {
        }
        rt.events.fire(GameShutdownEvent.INSTANCE);
    }

    public static void onDateChanged(int turn, int day, int month, int year) {
        SheepApiRuntime rt = INSTANCE;
        if (rt != null) {
            rt.events.fire(new DateChangedEvent(turn, day, month, year));
        }
    }

    public static void onMonthChanged(int turn) {
        SheepApiRuntime rt = INSTANCE;
        if (rt != null) {
            rt.events.fire(new MonthChangedEvent(turn));
        }
    }

    public static void onYearChanged(int turn) {
        SheepApiRuntime rt = INSTANCE;
        if (rt != null) {
            rt.events.fire(new YearChangedEvent(turn));
        }
    }

    /** Called by MixinGameEconomy; listeners may mutate the event value. */
    public static float onEconomyIncome(int civId, float income) {
        SheepApiRuntime rt = INSTANCE;
        if (rt == null) {
            return income;
        }
        EconomyIncomeEvent event = new EconomyIncomeEvent(civId, income);
        rt.events.fire(event);
        return event.income();
    }

    private void fireSettlementEvent(Object event) {
        if (event instanceof EconomySettlementEvent) events.fire((EconomySettlementEvent) event);
        else if (event instanceof FinanceSettlementEvent) events.fire((FinanceSettlementEvent) event);
        else if (event instanceof ResearchSettlementEvent) events.fire((ResearchSettlementEvent) event);
        else if (event instanceof ConstructionSettlementEvent) events.fire((ConstructionSettlementEvent) event);
        else if (event instanceof ArmyArrivalEvent) events.fire((ArmyArrivalEvent) event);
        else if (event instanceof CasualtyEvent) events.fire((CasualtyEvent) event);
        else if (event instanceof CountryEliminatedEvent) events.fire((CountryEliminatedEvent) event);
        else if (event instanceof SurrenderEvent) events.fire((SurrenderEvent) event);
        else if (event instanceof VictoryDefeatEvent) events.fire((VictoryDefeatEvent) event);
    }

    public static void onScreenOpen(sheep.api.ui.ScreenId id) {
        SheepApiRuntime rt = INSTANCE;
        if (rt != null) {
            rt.events.fire(new ScreenOpenEvent(id));
        }
    }

    public static void onScreenClose(sheep.api.ui.ScreenId id) {
        SheepApiRuntime rt = INSTANCE;
        if (rt != null) {
            rt.events.fire(new ScreenCloseEvent(id));
        }
    }

    public static void onNativeScreenChanged(int viewId, sheep.api.ui.ScreenId id) {
        SheepApiRuntime rt = INSTANCE;
        if (rt != null) {
            rt.events.fire(new NativeScreenChangedEvent(viewId, id));
        }
    }

    /** Reads Game_Calendar.TURN_ID through reflection (used by Mixins without game class imports). */
    public static int currentTurn() {
        Class<?> cal = Calendar.calendarClass();
        return GameReflect.intField(cal, "TURN_ID", -1);
    }
}
