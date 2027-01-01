[中文](API_COOKBOOK.md) | [English](API_COOKBOOK.en.md)

# Sheep API 示例集（1.0.0）

以下片段均假定 Mod 在 `mod.json` 中依赖 `"sheep.api": ">=0.9.0, <2.0.0"`，并在 `ModInitializer.onLoad(LoaderContext ctx)` 中注册。完整接口参考见 [API 参考](API.md)。

## 1. 按 Mod 隔离的配置

```java
ModConfig cfg = SheepApi.config(ctx.mod().id(), "config.json");
boolean enabled = cfg.getBoolean("enabled", true);
if (!cfg.data().containsKey("enabled")) {
    cfg.set("enabled", true).set("interval", 120).save();
}
```

- 文件位于 `sheep-mod/.sheep/config/<modId>/config.json`。
- `SheepApi.config("config.json")` 只用于 `sheep.api` 自身配置，其他 Mod 不要使用。
- `save()` 失败会抛出 `IllegalStateException`；不想处理异常时用 `trySave()`。

## 2. 读取本 Mod 的资源

```java
byte[] icon = ctx.readResource("assets/icon.png");       // 仅本 Mod 的 jar/目录
String json = new String(ctx.readResource("data/table.json"), StandardCharsets.UTF_8);

// 或通过 ResourceManager 读取指定 Mod
String other = SheepApi.resources().readModUtf8("some.other.mod", "lang/en.properties");
```

资源读取不会与其他 Mod 的同名资源冲突，并拒绝绝对路径与 `..`。

## 3. 可取消事件（前置 Hook）

```java
SheepApi.events().on(WarDeclareEvent.class, e -> {
    if (e.attackerCivId() == SheepApi.game().playerCivId()
            && SheepApi.civilization(e.defenderCivId()).tag().equals("ZZZ")) {
        e.cancel(); // 阻止这次宣战
        SheepApi.ui().toast("Alliance treaty forbids this war");
    }
});

SheepApi.events().on(BuildingQueueEvent.class, e -> {
    if (!allowed(e.provinceId(), e.building())) e.cancel();
});
SheepApi.events().on(RecruitEvent.class, e -> { if (e.unitId() == 99) e.cancel(); });
SheepApi.events().on(ArmyMoveEvent.class, e -> { if (forbidden(e)) e.cancel(); });
SheepApi.events().on(ProvinceOwnerChangeEvent.class, e -> { if (locked(e.provinceId())) e.cancel(); });
SheepApi.events().on(NativeElementClickEvent.class, e -> {
    if ("Quit".equals(e.text())) e.cancel();
});
```

## 4. 监听玩法事件

```java
SheepApi.events().on(BattleStartedEvent.class, e -> log("battle in " + e.provinceId()));
SheepApi.events().on(SiegeProgressEvent.class, e -> log("siege " + e.progress()));
SheepApi.events().on(TechnologyResearchedEvent.class, e -> log("tech " + e.techId()));
SheepApi.events().on(LawAdoptedEvent.class, e -> log("law " + e.lawId()));
SheepApi.events().on(EventDecisionEvent.class, e -> log("option " + e.optionIndex()));
SheepApi.events().on(LoanTakenEvent.class, e -> log("loan civ=" + e.civId()));

// 用 Dispatch.MAIN_THREAD 把游戏线程事件切回主线程处理（例如改 UI）
SheepApi.events().on(TurnEndEvent.class, Dispatch.MAIN_THREAD, e -> {
    SheepApi.ui().toast("Turn end: " + e.year() + "-" + e.month() + "-" + e.day());
});

// 通用观察任意当前/未来核心 Hook
SheepApi.hooks().onAny((hook, args) -> { ... });
Hooks.Subscription cancelSub = SheepApi.hooks().onCancellable(Hooks.WAR_DECLARE_BEFORE, (hook, args) -> {
    return shouldVeto(args);
});
```

## 5. 动作 API 与错误处理

```java
ActionResult r = SheepApi.actions().addGold(playerId, 500f);
if (!r.ok()) {
    SheepApi.log().warn("addGold failed: " + r.reason());
}
SheepApi.actions().takeLoan(playerId).reason();
SheepApi.actions().setActiveResearch(playerId, 12);
SheepApi.actions().declareWar(a, b).ok();
SheepApi.actions().setVassalTributeLevel(lord, vassal, 2);
```

- 所有动作必须在主线程调用；否则返回 `ok=false, reason="must be called on the game main thread"`。
- `cancelAllRecruits` 只有在游戏方法实际调用成功时才返回 `ok=true`。

## 6. 主线程调度

```java
// 从后台线程投递并等待结果（不要在游戏线程上阻塞等待主线程）
Future<Integer> f = SheepApi.scheduler().callOnMainThread(() -> SheepApi.provinces().size());
// 主线程上立即执行
int n = SheepApi.scheduler().submit(() -> SheepApi.provinces().size()).get();

SheepApi.scheduler().runLaterSeconds(2.5, () -> SheepApi.ui().toast("2.5s later"));
SheepApi.scheduler().repeatSeconds(1.0, 5.0, this::pollSomething);
```

## 7. 类型化内容查询

```java
ContentLookup content = SheepApi.content();

BuildingType farm = content.buildingById(3);
if (farm != null) log(farm.name() + " cost lvl0=" + farm.costGold()[0]);

TechnologyType tech = content.technologyById(7);
TechnologyType byIndex = content.technologyTypes().get(7);
log(tech.name() + " cost=" + tech.researchCost());

EventDefinition ev = content.eventById("my_event_id");
for (ScenarioInfo s : content.scenarios()) {
    if ("1440".equals(s.tag())) log(s.name() + " by " + s.author());
}
GovernmentType gov = content.governmentById(SheepApi.playerCivilization().governmentId());
ReligionType rel = content.religionById(0);
LawType law = content.lawById(1);
ArmyType unit = content.armyType(0, 0);
```

`ContentObject` 还提供 `field(name)`、`intField/floatField/booleanField/stringField`、`call/callSafe`，便于访问未包装字段。

## 8. 文明 / 省份 / 外交 / 军队

```java
Civilization civ = SheepApi.playerCivilization();
civ.warWeariness();
civ.hasTechnology(4);
civ.loans().size();
for (LoanInfo loan : civ.loans()) log(loan.remainingValue() + " due turn " + loan.expiresTurn());

Province p = SheepApi.province(10);
Object raw5 = p.data5();          // ProvinceData5..10 + populationData()
for (Province mine : Province.ownedBy(civ.id())) { ... }

Diplomacy d = civ.diplomacy();
for (VassalInfo v : d.vassals()) log(v.civId() + " tribute=" + v.tributeLevel());
int lord = d.overlordCivId();
d.rivals(); d.defensivePacts(); d.guaranteedBy();

Army army = Army.findByKey("some-key");
if (army != null) SheepApi.actions().moveArmy(army.key(), 42);
```

## 9. UI：快捷键、按钮、设置页、对话框

```java
Ui ui = SheepApi.ui();

ui.keybindings().bind(Input.Keys.F8, () -> ui.toast("F8"));
ui.menuButtons().add("mymod.about", "My Mod", () -> ui.toast("Hello!"));

ui.settings().register(ctx.mod().id(), "My Mod Settings", new SettingsPage() {
    @Override public Actor createActor(UiContext c) {
        ModConfig cfg = SheepApi.config(ctx.mod().id(), "config.json");
        Table panel = c.kit().panel();
        panel.add(c.kit().title("My Mod")).left().row();
        panel.add(c.kit().checkBox("Enabled", cfg.getBoolean("enabled", true), v ->
                cfg.set("enabled", v).save())).left().row();
        panel.add(c.kit().button("Reset", () -> {
            c.kit().showConfirmDialog("Reset", "Restore defaults?", "Reset", "Cancel",
                    () -> { cfg.set("enabled", true).save(); },
                    null);
        })).left().row();
        return panel;
    }
});
```

> `UiKit`/`UiContext` 只在首个 UI 帧后可用；在 `UiOverlay.createActor`、`SettingsPage.createActor` 或 `GameReadyEvent` 之后的主线程回调里通过 `ctx.kit()` 获取。

## 10. 原版 UI 安全修改

```java
NativeUi.enqueue(() -> {
    NativeMenu menu = NativeUi.topMenu();
    if (menu == null) return;
    for (NativeElement el : menu.elements()) {
        if (el.text().contains("Continue")) el.setText("Continue [mod]");
    }
});

NativeUi.enqueue(() -> {
    // NativeMenu.add/remove/set/clear 也可以放在这里
});

SheepApi.events().on(NativeElementHoverEvent.class, e -> {
    if (!e.isNone()) log("hover " + e.text());
});
SheepApi.events().on(NativeElementRightClickEvent.class, e -> {
    if ("Province".equals(e.text())) e.cancel();
});
```

修改原生列表/元素不要在游戏绘制或原版 `actionElement` 迭代内部直接执行；使用 `NativeUi.enqueue` 会延迟到下一帧 `UiRuntime.onFrame`（主线程安全边界）再运行。

## 11. 本地化

```java
Localization.register("cn_sp", "mymod.greet", "你好，{0}！");
Localization.register("mymod.greet", "Hello, {0}!");
String msg = Localization.format("mymod.greet", civ.name());
String locale = Localization.currentLocale(); // 自动读取游戏当前语言
```

## 12. 大型玩法 Hook：AI / 战斗 / 和平条约 / 事件（0.9.0）

```java
// 阻止某文明的 AI 扩军步骤
SheepApi.events().on(AiDecisionEvent.class, e -> {
    if (e.civId() == 5 && "recruit_army".equals(e.decision())) e.cancel();
});

// AI 批次开始
SheepApi.events().on(AiUpdateEvent.class, e -> log("AI update starts"));

// 战斗创建与每 tick 更新
SheepApi.events().on(BattleCreatedEvent.class, e -> {
    BattleView b = e.battle();
    log("battle created in province " + b.provinceId() + " key=" + b.key());
});
SheepApi.events().on(BattleUpdateEvent.class, e -> {
    if (e.battle().round() == 3) { ... }
});

// 和平条约执行前检查/否决
SheepApi.events().on(PeaceTreatyEvent.class, e -> {
    PeaceTreatyView t = e.treaty();
    if (t.vassalization() && t.civB() == SheepApi.game().playerCivId()) e.cancel();
});

// 事件条件求值结果 / 选项结果执行前
SheepApi.events().on(EventTriggerEvent.class, e -> {
    log("event " + e.eventId() + " passed=" + e.passed());
});
SheepApi.events().on(EventOutcomeEvent.class, e -> {
    if ("forbidden_option".equals(e.optionName())) e.cancel();
});
```

## 13. 原生菜单按钮注入（0.9.0）

```java
// 持久按钮：主菜单每次打开都会注入顶层原生菜单
NativeUi.Registration reg = NativeUi.addButton(
        ScreenIds.MAIN_MENU, "mymod.menu",
        "My Mod Panel", 40, 980, 320, 48,
        () -> SheepApi.ui().toast("Native button clicked"));
// 不再需要时
reg.close(); // 或 NativeUi.removeButton("mymod.menu")

// 立即向当前顶层原生菜单添加按钮（主线程；建议放进 NativeUi.enqueue）
NativeUi.enqueue(() -> {
    NativeMenu menu = NativeUi.topMenu();
    if (menu != null) {
        menu.addButton("Quick Action", 1600, 40, 260, 44, () -> { ... });
    }
});
```

坐标/宽高是游戏原生菜单像素坐标；高度/宽度传 0 时使用默认值。生成的按钮是 `Button` 子类，回调在主线程执行。

## 14. 脚本 Mod（JavaScript）

```json
{
  "schemaVersion": 3,
  "id": "example.my_script",
  "version": "1.0.0",
  "environment": "pc",
  "depends": {
    "sheeploader": ">=0.9.0, <2.0.0",
    "sheep.api": ">=0.9.0, <2.0.0"
  },
  "custom": {
    "sheep": {
      "scripts": ["scripts/main.js"]
    }
  }
}
```

`scripts/main.js`：

```javascript
Sheep.on("warDeclare", function (e) {
    var p = Sheep.playerCivilization();
    if (p !== null && e.attackerCivId() === p.id()) e.cancel();
});
Sheep.scheduleSeconds(2, function () { Sheep.ui().toast("2s later"); });
```

完整事件名、`Sheep` 门面方法与安全说明见[脚本说明](SCRIPTING.md)。

## 15. 自测、热重载与声明式规则（0.9.0）

```java
// 运行内置自测（写 sheep-mod/.sheep/reports/selftest-report.json）
SelfTest.Result result = SheepApi.runSelfTest();
result.ok();
result.reportPath();

// 开发模式（-Dsheep.dev=true / SHEEP_DEV=1）下热重载
SheepApi.reloadData();     // 重建 JSON/语言/文件覆盖层
SheepApi.reloadScripts();  // 释放旧脚本/规则并重新加载
SheepApi.reloadRules();    // 只重新加载声明式规则
```

声明式规则（无需 Java/JS，详见[声明式规则](RULES.md)）：

```json
{
  "rules": [
    {
      "id": "reward-player",
      "on": "turnStart",
      "when": { "turn": { "gte": 10 } },
      "do": [
        { "action": "log", "message": "turn {event.turn} year {event.year}" },
        { "action": "addGold", "civ": "$player", "amount": 50 }
      ]
    },
    {
      "id": "stop-ai-recruit",
      "on": "aiDecision",
      "when": { "civId": 5, "decision": "recruit_army" },
      "cancel": true,
      "do": []
    }
  ]
}
```

脚本沙箱：`mod.json` 在 `custom.sheep` 下添加 `"scriptSandbox": true`，脚本 `Java.type` 只允许 `java.lang` 基础类型与 `java.util` 基础集合，`Sheep` 门面照常可用。

## 16. 直接使用 Mixin（可选）

需要修改 API 未覆盖的字节码时，仍可在同一 Mod 中提供 Mixin 配置；`sheep-api` 的事件系统与 Mixin 可共存。参见 [API 参考](API.md) §1.2。

## 17. 通用方法 Hook、对象访问与存档旁车（0.9.6）

```java
// 方法级 Hook：改参数/返回值/跳过原方法（PC 启动时生成包装器；Android 需改包时 --hook）
HookRegistration hook = SheepApi.methodHooks().on(
        "aoc.kingdoms.lukasz.jakowski.Game_Calendar#nextDays(I)V",
        ctx -> {
            if (ctx.isBefore()) ctx.setArg(0, ((Number) ctx.arg(0)).intValue() + 1);
            if (ctx.isAfter()) SheepApi.log().info("days advanced");
        });
hook.close();

// 任意原生对象读写/调用
GameObject target = GameObjects.of(SheepApi.playerCivilization().unwrap());
float gold = ((Number) target.getSafe("fGold", 0f)).floatValue();
target.trySet("fGold", gold + 100f);
SheepApi.refreshWorld(); // 批量改动后刷新按帧世界快照

// 按存档槽 + Mod 隔离的旁车数据
SaveData save = SheepApi.saveData(ctx.mod().id());
save.set("pending_event", save.getInt("pending_event", 0) + 1).flush();
SheepApi.events().on(SaveDataEvent.class, e -> {
    if (e.isSaveFailure()) SheepApi.log().warn("save failed: " + e.errorMessage());
});
```

Android 改包阶段附加通用方法 Hook：

```bash
java -jar sheep-mobile-patcher.jar index-apk game.apk -o index.json
java -jar sheep-mobile-patcher.jar diff-index old.json new.json
java -jar sheep-mobile-patcher.jar patch game.apk -o patched.apk \
  --hook 'aoc.kingdoms.lukasz.jakowski.Game_Calendar#nextDays(I)V' \
  --hook-file hooks.json
```

## 18. UI 输入拦截、地图相机与绘制 Hook（0.9.6）

```java
UiInput.Registration input = SheepApi.ui().input().register(50, new UiInput.InputInterceptor() {
    @Override public boolean keyDown(int keyCode) {
        return keyCode == Input.Keys.F8; // 消费后不再传递
    }
    @Override public boolean scrolled(float dx, float dy) {
        SheepApi.mapView().scrollZoom(dy > 0 ? 1 : -1);
        return true;
    }
});

MapView map = SheepApi.mapView();
map.centerOnProvince(12);
float sx = map.provinceCenterToScreenX(12, 1f);
float sy = map.provinceCenterToScreenY(12, 1f);
HookRegistration mapDraw = map.onDrawAfter(() -> { /* 自定义地图叠加绘制 */ });
```

- `UiInput` 在自定义 UI Stage 和游戏输入之前运行；优先级高先执行，返回 `true` 消费事件。
- `MapView` 在缺少 `MapCamera` 的旧构建上安全返回 `NaN`/`null`/默认值；`cameraMatrix()` 可供后续 3D 渲染接入。

## 19. 剧本编辑器页面、入口与旁车导出（0.9.6）

```java
ScenarioEditor editor = SheepApi.editor();
if (editor.isEditingScenario()) {
    ScenarioInfo info = editor.scenario();
    GameObject raw = editor.details(); // 可 get/set/call 任意 Details 字段
    SheepApi.log().info("editing " + editor.scenarioTag() + " campaign=" + editor.isCampaign());
}

ScenarioEditor.PageRegistration page = editor.addPage(ctx.mod().id(), "tools", "Editor Tools", overlay);
ScenarioEditor.EntryRegistration entry = editor.addEntry(ctx.mod().id(), "tools",
        ScreenIds.SCENARIO_SETTINGS, "Editor Tools", 20, 20, 180, 36);
// editor.addEntryToEditorScreens(...): 挂到全部 editor_/scenario_ 画面

EditorData data = editor.data(ctx.mod().id());
data.set("selection", 12).save();
data.copyTo("other_scenario");
data.exportTo(SheepApi.sheepHome().resolve("editor-backup.json"));
```

## 20. UFMS 预留接口示例（0.9.6）

```java
Ufms ufms = SheepApi.ufms();
UfmsCommands.Registration ping = ufms.commands().register("my.ping", "reply pong",
        ctx -> { ctx.reply("pong " + ctx.actor().name()); return null; });
UfmsCommands.CommandResult r = ufms.commands().dispatch("/my.ping");
UfmsResult pause = ufms.time().pause();
UfmsSnapshots.Snapshot snap = ufms.snapshots().capture("manual");
// 未来联机协议实现 UfmsProvider 后：ufms.setProvider(provider); 快照恢复才会生效
```

## 21. 原生结算 Hook 事件目录（0.9.6 追加）

```java
// 经济/财政月度结算
SheepApi.events().on(EconomySettlementEvent.class, e -> {
    if (e.isAfter() && e.kind() == EconomySettlementEvent.Kind.TOTAL_INCOME && e.civId() == playerId) {
        log("income=" + e.totalIncome() + " expenses=" + e.totalExpenses() + " gold=" + e.gold());
    }
});
SheepApi.events().on(FinanceSettlementEvent.class, e -> {
    if (e.kind() == FinanceSettlementEvent.Kind.LOANS) log("loans civ=" + e.civId());
});

// 科研与建设结算
SheepApi.events().on(ResearchSettlementEvent.class, e -> {
    if (e.kind() == ResearchSettlementEvent.Kind.MONTHLY_RESEARCH) log("research " + e.progress());
});
SheepApi.events().on(ConstructionSettlementEvent.class, e -> {
    if (e.isAfter() && e.kind() == ConstructionSettlementEvent.Kind.BUILDING_PROGRESS) {
        log("province=" + e.provinceId() + " building=" + e.building() + " left=" + e.constructionTimeLeft());
    }
});

// 军队到达 / 伤亡 / 灭国
SheepApi.events().on(ArmyArrivalEvent.class, e -> log(e.armyKey() + " -> " + e.toProvinceId()));
SheepApi.events().on(CasualtyEvent.class, e -> log(e.kind() + " casualties=" + e.casualties()));
SheepApi.events().on(CountryEliminatedEvent.class, e -> log("eliminated civ=" + e.civId()));

// 投降前可取消（取消后原方法跳过并返回 false，不触发 after）
SheepApi.events().on(SurrenderEvent.class, e -> {
    if (e.isBefore() && e.civId() == playerId) e.cancel();
});

// 胜负检查（原生只有 GAME_LOST；victory 为启发式判断）
SheepApi.events().on(VictoryDefeatEvent.class, e -> {
    if (e.isAfter() && e.outcome() != VictoryDefeatEvent.Outcome.NONE) log("outcome=" + e.outcome());
});

// 枚举目录（30 个入口）
for (SettlementCatalog.Entry entry : SheepApi.settlementCatalog()) {
    log(entry.id() + " -> " + entry.selector() + " -> " + entry.eventName());
}
```

脚本/规则示例：

```javascript
Sheep.on("surrender", function (e) {
    if (e.isBefore() && e.civId() === 2) e.cancel();
});
Sheep.on("casualty", function (e) { Sheep.log("losses " + e.casualties()); });
```

```json
{ "id": "block-surrender", "on": "surrender", "when": { "civId": 2 }, "cancel": true, "do": [] }
```

Android 重新改包时，patcher 会自动把目录中存在的 30 个入口作为可选通用包装器一起写入；缺失入口跳过并记录在 notes 中，不会导致改包失败。
