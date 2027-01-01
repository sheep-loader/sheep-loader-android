[中文](API_COOKBOOK.md) | [English](API_COOKBOOK.en.md)

# Sheep API Cookbook (1.0.0)

All snippets assume the mod depends on `"sheep.api": ">=0.9.0, <2.0.0"` in `mod.json` and registers in `ModInitializer.onLoad(LoaderContext ctx)`. For the complete interface reference see the [API reference](API.en.md).

## 1. Per-mod isolated configuration

```java
ModConfig cfg = SheepApi.config(ctx.mod().id(), "config.json");
boolean enabled = cfg.getBoolean("enabled", true);
if (!cfg.data().containsKey("enabled")) {
    cfg.set("enabled", true).set("interval", 120).save();
}
```

- The file lives at `sheep-mod/.sheep/config/<modId>/config.json`.
- `SheepApi.config("config.json")` is only for `sheep.api`'s own config; other mods must not use it.
- `save()` throws `IllegalStateException` on failure; use `trySave()` if you do not want to handle exceptions.

## 2. Reading this mod's resources

```java
byte[] icon = ctx.readResource("assets/icon.png");       // only this mod's jar/directory
String json = new String(ctx.readResource("data/table.json"), StandardCharsets.UTF_8);

// or read a specified mod via ResourceManager
String other = SheepApi.resources().readModUtf8("some.other.mod", "lang/en.properties");
```

Resource reads do not conflict with same-name resources in other mods and reject absolute paths and `..`.

## 3. Cancellable events (before hooks)

```java
SheepApi.events().on(WarDeclareEvent.class, e -> {
    if (e.attackerCivId() == SheepApi.game().playerCivId()
            && SheepApi.civilization(e.defenderCivId()).tag().equals("ZZZ")) {
        e.cancel(); // block this war declaration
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

## 4. Listening to gameplay events

```java
SheepApi.events().on(BattleStartedEvent.class, e -> log("battle in " + e.provinceId()));
SheepApi.events().on(SiegeProgressEvent.class, e -> log("siege " + e.progress()));
SheepApi.events().on(TechnologyResearchedEvent.class, e -> log("tech " + e.techId()));
SheepApi.events().on(LawAdoptedEvent.class, e -> log("law " + e.lawId()));
SheepApi.events().on(EventDecisionEvent.class, e -> log("option " + e.optionIndex()));
SheepApi.events().on(LoanTakenEvent.class, e -> log("loan civ=" + e.civId()));

// Use Dispatch.MAIN_THREAD to switch game-thread events back to the main thread (e.g., for UI)
SheepApi.events().on(TurnEndEvent.class, Dispatch.MAIN_THREAD, e -> {
    SheepApi.ui().toast("Turn end: " + e.year() + "-" + e.month() + "-" + e.day());
});

// Generically observe any current/future core hook
SheepApi.hooks().onAny((hook, args) -> { ... });
Hooks.Subscription cancelSub = SheepApi.hooks().onCancellable(Hooks.WAR_DECLARE_BEFORE, (hook, args) -> {
    return shouldVeto(args);
});
```

## 5. Actions API and error handling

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

- All actions must be called on the main thread; otherwise they return `ok=false, reason="must be called on the game main thread"`.
- `cancelAllRecruits` returns `ok=true` only when the game method actually succeeds.

## 6. Main-thread scheduling

```java
// Post from a background thread and wait for the result (never block the game thread waiting for the main thread)
Future<Integer> f = SheepApi.scheduler().callOnMainThread(() -> SheepApi.provinces().size());
// Execute immediately on the main thread
int n = SheepApi.scheduler().submit(() -> SheepApi.provinces().size()).get();

SheepApi.scheduler().runLaterSeconds(2.5, () -> SheepApi.ui().toast("2.5s later"));
SheepApi.scheduler().repeatSeconds(1.0, 5.0, this::pollSomething);
```

## 7. Typed content lookup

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

`ContentObject` also provides `field(name)`, `intField/floatField/booleanField/stringField`, and `call/callSafe` for accessing unwrapped fields.

## 8. Civilization / province / diplomacy / army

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

## 9. UI: keybindings, buttons, settings pages, dialogs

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

> `UiKit`/`UiContext` are only available after the first UI frame; access via `ctx.kit()` inside `UiOverlay.createActor`, `SettingsPage.createActor`, or main-thread callbacks after `GameReadyEvent`.

## 10. Safe vanilla UI mutations

```java
NativeUi.enqueue(() -> {
    NativeMenu menu = NativeUi.topMenu();
    if (menu == null) return;
    for (NativeElement el : menu.elements()) {
        if (el.text().contains("Continue")) el.setText("Continue [mod]");
    }
});

NativeUi.enqueue(() -> {
    // NativeMenu.add/remove/set/clear can also go here
});

SheepApi.events().on(NativeElementHoverEvent.class, e -> {
    if (!e.isNone()) log("hover " + e.text());
});
SheepApi.events().on(NativeElementRightClickEvent.class, e -> {
    if ("Province".equals(e.text())) e.cancel();
});
```

Do not modify native lists/elements directly during game rendering or vanilla `actionElement` iteration; `NativeUi.enqueue` defers them to the next frame's `UiRuntime.onFrame` (main-thread safe boundary).

## 11. Localization

```java
Localization.register("cn_sp", "mymod.greet", "Hello, {0}!");
Localization.register("mymod.greet", "Hello, {0}!");
String msg = Localization.format("mymod.greet", civ.name());
String locale = Localization.currentLocale(); // automatically reads the game's current language
```

## 12. Large gameplay hooks: AI / battle / peace treaty / events (0.9.0)

```java
// Block a civilization's AI recruitment step
SheepApi.events().on(AiDecisionEvent.class, e -> {
    if (e.civId() == 5 && "recruit_army".equals(e.decision())) e.cancel();
});

// AI batch start
SheepApi.events().on(AiUpdateEvent.class, e -> log("AI update starts"));

// Battle creation and per-tick updates
SheepApi.events().on(BattleCreatedEvent.class, e -> {
    BattleView b = e.battle();
    log("battle created in province " + b.provinceId() + " key=" + b.key());
});
SheepApi.events().on(BattleUpdateEvent.class, e -> {
    if (e.battle().round() == 3) { ... }
});

// Check/veto before peace treaty enforcement
SheepApi.events().on(PeaceTreatyEvent.class, e -> {
    PeaceTreatyView t = e.treaty();
    if (t.vassalization() && t.civB() == SheepApi.game().playerCivId()) e.cancel();
});

// Event condition evaluation results / before option outcome execution
SheepApi.events().on(EventTriggerEvent.class, e -> {
    log("event " + e.eventId() + " passed=" + e.passed());
});
SheepApi.events().on(EventOutcomeEvent.class, e -> {
    if ("forbidden_option".equals(e.optionName())) e.cancel();
});
```

## 13. Native menu button injection (0.9.0)

```java
// Persistent button: injected into the top native menu every time the main menu opens
NativeUi.Registration reg = NativeUi.addButton(
        ScreenIds.MAIN_MENU, "mymod.menu",
        "My Mod Panel", 40, 980, 320, 48,
        () -> SheepApi.ui().toast("Native button clicked"));
// When no longer needed
reg.close(); // or NativeUi.removeButton("mymod.menu")

// Add a button to the current top native menu immediately (main thread; prefer inside NativeUi.enqueue)
NativeUi.enqueue(() -> {
    NativeMenu menu = NativeUi.topMenu();
    if (menu != null) {
        menu.addButton("Quick Action", 1600, 40, 260, 44, () -> { ... });
    }
});
```

Coordinates/width/height are native menu pixel coordinates; passing 0 for height/width uses defaults. The generated button is a `Button` subclass and callbacks run on the main thread.

## 14. Script mods (JavaScript)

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

`scripts/main.js`:

```javascript
Sheep.on("warDeclare", function (e) {
    var p = Sheep.playerCivilization();
    if (p !== null && e.attackerCivId() === p.id()) e.cancel();
});
Sheep.scheduleSeconds(2, function () { Sheep.ui().toast("2s later"); });
```

For full event names, `Sheep` facade methods, and security notes see [scripting](SCRIPTING.en.md).

## 15. Self-test, hot reload, and declarative rules (0.9.0)

```java
// Run built-in self-test (writes sheep-mod/.sheep/reports/selftest-report.json)
SelfTest.Result result = SheepApi.runSelfTest();
result.ok();
result.reportPath();

// Hot reload in dev mode (-Dsheep.dev=true / SHEEP_DEV=1)
SheepApi.reloadData();     // rebuild JSON/language/file overlays
SheepApi.reloadScripts();  // release old scripts/rules and reload
SheepApi.reloadRules();    // reload only declarative rules
```

Declarative rules (no Java/JS needed; see [declarative rules](RULES.en.md)):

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

Script sandbox: add `"scriptSandbox": true` under `custom.sheep` in `mod.json`; script `Java.type` only allows basic `java.lang` types and basic `java.util` collections, while the `Sheep` facade remains available.

## 16. Using Mixin directly (optional)

When bytecode beyond API coverage needs changing, you can still provide a Mixin config in the same mod; the `sheep-api` event system and Mixin coexist. See [API reference](API.en.md) §1.2.

## 17. Generic method hooks, object access, and save sidecar (0.9.6)

```java
// Method-level hook: modify args/return value/skip original (PC generates wrappers at startup; Android needs --hook at patch time)
HookRegistration hook = SheepApi.methodHooks().on(
        "aoc.kingdoms.lukasz.jakowski.Game_Calendar#nextDays(I)V",
        ctx -> {
            if (ctx.isBefore()) ctx.setArg(0, ((Number) ctx.arg(0)).intValue() + 1);
            if (ctx.isAfter()) SheepApi.log().info("days advanced");
        });
hook.close();

// Read/write/call any native object
GameObject target = GameObjects.of(SheepApi.playerCivilization().unwrap());
float gold = ((Number) target.getSafe("fGold", 0f)).floatValue();
target.trySet("fGold", gold + 100f);
SheepApi.refreshWorld(); // refresh per-frame world snapshot after bulk changes

// Per save slot + mod isolated sidecar data
SaveData save = SheepApi.saveData(ctx.mod().id());
save.set("pending_event", save.getInt("pending_event", 0) + 1).flush();
SheepApi.events().on(SaveDataEvent.class, e -> {
    if (e.isSaveFailure()) SheepApi.log().warn("save failed: " + e.errorMessage());
});
```

Attach generic method hooks at Android patch time:

```bash
java -jar sheep-mobile-patcher.jar index-apk game.apk -o index.json
java -jar sheep-mobile-patcher.jar diff-index old.json new.json
java -jar sheep-mobile-patcher.jar patch game.apk -o patched.apk \
  --hook 'aoc.kingdoms.lukasz.jakowski.Game_Calendar#nextDays(I)V' \
  --hook-file hooks.json
```

## 18. UI input interception, map camera, and draw hooks (0.9.6)

```java
UiInput.Registration input = SheepApi.ui().input().register(50, new UiInput.InputInterceptor() {
    @Override public boolean keyDown(int keyCode) {
        return keyCode == Input.Keys.F8; // consumed, no longer passed on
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
HookRegistration mapDraw = map.onDrawAfter(() -> { /* custom map overlay drawing */ });
```

- `UiInput` runs before custom UI Stage and game input; higher priority runs first, returning `true` consumes the event.
- `MapView` safely returns `NaN`/`null`/defaults on old builds lacking `MapCamera`; `cameraMatrix()` is available for future 3D rendering integration.

## 19. Scenario editor pages, entries, and sidecar export (0.9.6)

```java
ScenarioEditor editor = SheepApi.editor();
if (editor.isEditingScenario()) {
    ScenarioInfo info = editor.scenario();
    GameObject raw = editor.details(); // get/set/call any Details field
    SheepApi.log().info("editing " + editor.scenarioTag() + " campaign=" + editor.isCampaign());
}

ScenarioEditor.PageRegistration page = editor.addPage(ctx.mod().id(), "tools", "Editor Tools", overlay);
ScenarioEditor.EntryRegistration entry = editor.addEntry(ctx.mod().id(), "tools",
        ScreenIds.SCENARIO_SETTINGS, "Editor Tools", 20, 20, 180, 36);
// editor.addEntryToEditorScreens(...): mount on all editor_/scenario_ screens

EditorData data = editor.data(ctx.mod().id());
data.set("selection", 12).save();
data.copyTo("other_scenario");
data.exportTo(SheepApi.sheepHome().resolve("editor-backup.json"));
```

## 20. UFMS reservation example (0.9.6)

```java
Ufms ufms = SheepApi.ufms();
UfmsCommands.Registration ping = ufms.commands().register("my.ping", "reply pong",
        ctx -> { ctx.reply("pong " + ctx.actor().name()); return null; });
UfmsCommands.CommandResult r = ufms.commands().dispatch("/my.ping");
UfmsResult pause = ufms.time().pause();
UfmsSnapshots.Snapshot snap = ufms.snapshots().capture("manual");
// After a future multiplayer protocol implements UfmsProvider: ufms.setProvider(provider); snapshot restore becomes effective
```

## 21. Native settlement hook event catalog (0.9.6 addendum)

```java
// Economy/finance monthly settlement
SheepApi.events().on(EconomySettlementEvent.class, e -> {
    if (e.isAfter() && e.kind() == EconomySettlementEvent.Kind.TOTAL_INCOME && e.civId() == playerId) {
        log("income=" + e.totalIncome() + " expenses=" + e.totalExpenses() + " gold=" + e.gold());
    }
});
SheepApi.events().on(FinanceSettlementEvent.class, e -> {
    if (e.kind() == FinanceSettlementEvent.Kind.LOANS) log("loans civ=" + e.civId());
});

// Research and construction settlement
SheepApi.events().on(ResearchSettlementEvent.class, e -> {
    if (e.kind() == ResearchSettlementEvent.Kind.MONTHLY_RESEARCH) log("research " + e.progress());
});
SheepApi.events().on(ConstructionSettlementEvent.class, e -> {
    if (e.isAfter() && e.kind() == ConstructionSettlementEvent.Kind.BUILDING_PROGRESS) {
        log("province=" + e.provinceId() + " building=" + e.building() + " left=" + e.constructionTimeLeft());
    }
});

// Army arrival / casualties / country eliminated
SheepApi.events().on(ArmyArrivalEvent.class, e -> log(e.armyKey() + " -> " + e.toProvinceId()));
SheepApi.events().on(CasualtyEvent.class, e -> log(e.kind() + " casualties=" + e.casualties()));
SheepApi.events().on(CountryEliminatedEvent.class, e -> log("eliminated civ=" + e.civId()));

// Cancellable before surrender (cancelling skips the original method, returns false, and does not fire after)
SheepApi.events().on(SurrenderEvent.class, e -> {
    if (e.isBefore() && e.civId() == playerId) e.cancel();
});

// Victory/defeat check (native only has GAME_LOST; victory is a heuristic)
SheepApi.events().on(VictoryDefeatEvent.class, e -> {
    if (e.isAfter() && e.outcome() != VictoryDefeatEvent.Outcome.NONE) log("outcome=" + e.outcome());
});

// Enumerate the catalog (30 entries)
for (SettlementCatalog.Entry entry : SheepApi.settlementCatalog()) {
    log(entry.id() + " -> " + entry.selector() + " -> " + entry.eventName());
}
```

Script/rule examples:

```javascript
Sheep.on("surrender", function (e) {
    if (e.isBefore() && e.civId() === 2) e.cancel();
});
Sheep.on("casualty", function (e) { Sheep.log("losses " + e.casualties()); });
```

```json
{ "id": "block-surrender", "on": "surrender", "when": { "civId": 2 }, "cancel": true, "do": [] }
```

When re-patching on Android, the patcher automatically writes the catalog's existing 30 entries as optional generic wrappers; missing entries are skipped and recorded in notes, never causing the patch to fail.
