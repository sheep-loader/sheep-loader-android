[中文](API.md) | [English](API.en.md)

# Sheep API 0.9.6

> The public Java API has been frozen since **0.9.3**, and 1.0.0 contains no breaking changes; `mod.json` hard-switched to Fabric-style **`schemaVersion: 3`** in **0.9.5**; see [API stability](API_STABILITY.en.md) for cross-0.9.0+/1.0+ `depends.sheeploader` / `depends["sheep.api"]` forms and migration guidance, and [mod format](MOD_FORMAT.en.md) for the full format.
>
> **Android (0.9.6)**: the mobile runtime embeds this API (shared baseline with PC 0.9.6, including declarative rules, `SelfTest`, overlay hot reload, per-mod resource reads, built-in `sheep.api` dependency, plus generic method hook runtime, object access, save sidecar, UI input/map camera, editor, and UFMS reservation interfaces) and `sheep.loader.*`; events, accessors, and actions are bridged through DEX hooks; the 0.9.3 UI input fixes, default CJK font, and 8218 easter egg also enter the mobile runtime via shared `sheep-api` (desktop AWT resolution detection and prompts are skipped on Android). Mobile does not support Mixin/ASM runtime bytecode (including ASM-generated native buttons) or Nashorn scripts (`custom.sheep.scripts` / `scriptSandbox` are desktop only), and active Mixin configs are rejected by the resolver; nested JARs (`jars`) must first be merged with `pack-mod`. Code mod source is still compiled against this API and converted to a DEX jar with `sheep-cli mobile pack-mod`; `mod.json` uses `"environment": "android"` (or `"*"`) and may declare `"depends": {"sheep.api": ">=0.9.0, <2.0.0"}` (auto-satisfied at runtime). **See the [platform capability matrix](PLATFORMS.en.md)**; the function-table page is `site/sheep-api/index.html`; see the [Android guide](MOBILE.en.md) for details.

`sheep-api` uses a three-layer Fabric-like structure:

```text
sheep-loader (Agent)     loader core, unified class loading, SpongePowered Mixin, version adapters, data overrides, core hooks
Mod Mixins               any mod can write @Mixin directly to modify game bytecode
sheep-api (mod)          ordinary mod, id sheep.api: events, game access, actions, content lookup, UI API
```

`sheep-api.jar` is copied automatically by the installer to `sheep-mod/sheep-api.jar` and participates in dependency resolution and load order like an ordinary mod. Mods using the API declare in `mod.json`:

```json
"depends": { "sheep.api": ">=0.9.0, <2.0.0" }
```

---

## 1. Loader entry and Mixin

### 1.1 `ModInitializer` (`sheep.loader.api`)

```java
public final class MyMod implements sheep.loader.api.ModInitializer {
    @Override
    public void onLoad(sheep.loader.api.LoaderContext ctx) throws Exception {
        ctx.logger().info("loading " + ctx.mod().id());
        ctx.runOnMainThread(() -> { ... });
    }
}
```

`mod.json`:

```json
{
  "schemaVersion": 3,
  "id": "example.my_mod",
  "version": "1.0.0",
  "environment": "pc",
  "depends": {
    "sheeploader": ">=0.9.0, <2.0.0",
    "sheep.api": ">=0.9.0, <2.0.0"
  },
  "entrypoints": {
    "main": ["com.example.MyMod"]
  },
  "mixins": [
    { "config": "example.my_mod.mixins.json", "environment": "pc" }
  ]
}
```

`LoaderContext` provides: `mod()`, `logger()`, `configDir()` (isolated directory `sheep-mod/.sheep/config/<modId>/`), `loader()`, `isMainThread()`, `runOnMainThread()`, `isModLoaded(id)`, `modInfo(id)`, `readResource(relativePath)` / `hasResource(relativePath)` (reads only resources inside this mod's jar/directory, rejecting leading `/` absolute paths and `..` to avoid same-name resource conflicts across mods).

- **On-demand embedded code (`custom.sheep.embeddedCode`)**: if `mod.json` explicitly declares `embeddedCode` under `custom.sheep` (PC `.jar` / Android `.dex`), `ctx.hasEmbeddedCode()` returns true; when needed the mod calls `ctx.runEmbeddedCode(args...)` to execute the declared `entry`/`method` static method (`method(String[])` or `method()`, returning the method's return value). The loader **never executes it automatically**; calling it when undeclared or when the platform file is missing throws. If an Android mod declares `embeddedCode.dex`, it may also declare required Android permissions in `android-permissions.json` at the mod root (such as `android.permission.INTERNET`), and the loader checks the patched manifest at startup and requests ungranted permissions; see the Embedded code section of [mod format](MOD_FORMAT.en.md) for format and limits.

Load order: resolve/validate mods → append code mod jars (including nested JARs) to the system classloader → start Mixin and register all active Mixin configs → register composite Transformer (core hooks → Mixin) → **register all enabled mods and their `LoaderContext` first, then execute all entrypoint classes (`main` + platform key) `ModInitializer.onLoad` in load order** → build data/asset overlay.

- Entrypoints run only after Mixin configs and entrypoint classes are registered; Mixin config or initialization failures abort modded startup and log errors (never half-loaded).
- `mod.json` platform filtering uses `environment` (`"*"` / `"pc"` / `"android"`); the loader no longer filters mods by game build, and adapters only select hooks and adapt bytecode.

### 1.2 Low-level Mixin mods

No need to depend on `sheep-api`; declare `mixins` in `mod.json` and place Mixin configs at the jar root:

```json
{
  "required": true,
  "minVersion": "0.8",
  "package": "com.example.mixin",
  "compatibilityLevel": "JAVA_8",
  "mixins": ["ExampleLifecycleMixin"],
  "injectors": { "defaultRequire": 1 }
}
```

Supports SpongePowered Mixin 0.15.5 + Mixin 0.8.7 annotations (`@Inject`, `@Redirect`, `@ModifyArg`, `@ModifyVariable`, `@Overwrite`, `@Accessor`, `@Invoker`, etc.). Classes such as `AA_Game`, `Game_Calendar`, `MenuManager`, and `Game` in current builds are unobfuscated, so no refmap is needed.

---

## 2. `sheep-api` core

Entry class: `sheep.api.SheepApiMod`. After initialization:

| API | Description |
|---|---|
| `SheepApi.events()` | Typed synchronous event bus; `on(type, listener)`, `on(type, priority, listener)`, `on(type, Dispatch.MAIN_THREAD, listener)`, `on(type, priority, dispatch, listener)`, `post(event)`; listener exceptions isolated (removed after 5 consecutive errors) |
| `SheepApi.scheduler()` | `runOnMainThread(task)`, `submit(Callable)` / `callOnMainThread(Callable)` returning `Future`, `runLater(frames, task)`, `repeat(delay, interval, task)`, `runLaterSeconds(seconds, task)`, `repeatSeconds(...)`, `Cancellable.cancel()`, `clear()` |
| `SheepApi.configDir()` / `SheepApi.config(file)` | `sheep.api`'s own config directory/file (compatibility retained) |
| `SheepApi.configDir(modId)` / `SheepApi.config(modId, file)` | **Per-mod isolated** config directory/file: `sheep-mod/.sheep/config/<modId>/<file>`; both `modId` and `file` validate path traversal, absolute paths, and path separators |
| `SheepApi.sheepHome()` | Mod root directory (usually `<gameDir>/sheep-mod`) |
| `SheepApi.isMainThread()` | Whether currently on the main thread |
| `SheepApi.ui()` | UI registry (see §3) |
| `SheepApi.calendar()` | Calendar: `turn()`, `day()`, `month()`, `year()`, `hour()`, `gameSpeed()`, `nextDays(int)` |
| `SheepApi.game()` | `GameState`: `inMainMenu()`, `inGame()`, `currentViewId()`, `scenarioId()`, `difficultyId()`, `sandbox()`, `spectatorMode()`, `fogOfWar()`, `playerCivId()` |
| `SheepApi.playerCivilization()` / `civilizations()` / `civilization(id)` | Civilization handles; `Civilization.findByTag(tag)` / `findByName(name)` |
| `SheepApi.provinces()` / `province(id)` | Province handles; `Province.ownedBy(civId)` / `controlledBy(civId)` |
| `SheepApi.actions()` | Actions API, all returning `ActionResult` (see §2.3) |
| `SheepApi.hooks()` | Raw core hook subscription: `on(hook, listener)`, `onCancellable(hook, listener)`, `onAny(listener)`; argument arrays are copied before delivery |
| `SheepApi.methodHooks()` | Generic method-level hook registration/index/capability queries (`MethodHooks`, see §8.1) |
| `SheepApi.saveData(modId)` | Per save slot and per mod isolated sidecar JSON data (`SaveData`, see §8.3) |
| `SheepApi.mapView()` / `MapView` | Map camera coordinates, zoom, visible bounds, and map draw hooks (see §8.5) |
| `SheepApi.editor()` / `ScenarioEditor` | Current scenario editor object reads, custom page/entry mounting, and editor sidecar data (see §8.6) |
| `SheepApi.ufms()` / `Ufms` | Reserved UFMS commands, identity/order, time, and snapshot interfaces (see §8.7) |
| `SheepApi.content()` | Content lookup/typed wrappers (see §2.5) |
| `SheepApi.armies()` / `armiesOf(id)` / `playerArmies()` | Army queries; `Army.findByKey(key)` |
| `SheepApi.diplomacy(civId)` / `atWar(a,b)` / `allied(a,b)` / `economy(civId)` | Diplomacy/economy reads |
| `SheepApi.resources()` | classpath / overlay / **per-mod isolated** resource reads: `readModBytes(modId, path)`, `readModUtf8`, `modResourceExists` |
| `SheepApi.mods()` / `modInfo(id)` / `log()` | Loaded mod list/metadata and logger |
| `Localization` (`sheep.api.i18n`) | Programmatic translation registration, locale lookup (forced value → `sheep.locale` → game `SettingsManager.LANGUAGE_TAG`/`LanguageManager` → JVM locale), and `{0}` argument formatting |
| Language overrides (data layer) | Mod `lang/*.properties` merge by key into game `game/languages/Bundle*.properties`; see [language format](LANGUAGE_FORMAT.en.md) |

### 2.1 Events

`EventBus` executes synchronously on the firing thread by default; `Dispatch.MAIN_THREAD` posts listeners to the main-thread queue when fired off the main thread. Event object arguments are copied so listeners cannot pollute each other.

#### Lifecycle and time

| Event | Trigger | Thread/notes |
|---|---|---|
| `LoaderReadyEvent` | sheep-api initialization complete | Before game window creation |
| `GameReadyEvent` | Mixin `AA_Game.create()V` RETURN | Main thread |
| `FrameEvent(frame)` | Mixin `AA_Game.render()V` RETURN | Main thread, every frame |
| `GameShutdownEvent` | Mixin `AA_Game.dispose()V` HEAD | On shutdown |
| `DateChangedEvent(turn, day, month, year)` | Mixin `Game_Calendar.updateDateNextTurn()V` RETURN | After date advances |
| `MonthChangedEvent(turn)` / `YearChangedEvent(turn)` | Mixin `GameThread.updateNewMonth/Year()V` RETURN | After monthly/yearly update |
| `TurnEndEvent(days, turn, day, month, year)` | Core hook `Game_Calendar.nextDays` HEAD | Game thread, before turn advances |
| `TurnStartEvent(...)` | Core hook `Game_Calendar.nextDays` RETURN | Game thread, after turn advances |
| `EconomyIncomeEvent(civId, income)` | Mixin `Game.getIncomeFromEconomy(I)F` RETURN | **Writable**: `setIncome()` / `multiply()` |
| `SaveGameEvent(before)` / `LoadGameEvent(before)` | Core hook `Save_1` / `loadAction` | Before/after save/load |
| `ScenarioLoadedEvent(tag)` / `NewGameStartedEvent(tag, playerCivId)` / `SaveLoadedEvent(tag, playerCivId, saveKey)` | Core hooks | Scenario/new game/load completed |

#### UI events

| Event | Description |
|---|---|
| `ScreenOpenEvent(id)` / `ScreenCloseEvent(id)` | Custom replacement screen activated/closed (main thread) |
| `NativeScreenChangedEvent(viewId, screenId)` | Native view ID changed; `screenId=null` when unmapped |
| `MenuOpenEvent(screen, viewId)` / `MenuCloseEvent(screen, viewId)` | Native screen switch |
| `NativeElementClickEvent(rawMenu, rawElement, index, text, type)` | **Cancellable**: `element()` returns `NativeElement`; `cancel()` blocks vanilla click logic |
| `NativeElementRightClickEvent(...)` | **Cancellable**: before vanilla right-click action |
| `NativeElementHoverEvent(rawMenuManager, rawElement, text, type)` | Hovered vanilla element changed (`element()==null` on leave) |

#### Cancellable (before) events

Implement `Cancellable` (`isCancelled()` / `cancel()`); after the client calls `cancel()`, the core hook returns early to block the original game method:

| Event | Hook / game method | Fields |
|---|---|---|
| `WarDeclareEvent` | `DiplomacyManager.declareWar(int,int,boolean,List,boolean)` ENTRY | `attackerCivId()`, `defenderCivId()` |
| `BuildingQueueEvent` | `Province.addBuildingConstruction(int,int)` ENTRY | `provinceId()`, `building()`, `buildingId()` |
| `RecruitEvent` | `Civilization.recruitArmy(ArmyRecruit)` ENTRY | `civId()`, `provinceId()`, `unitId()`, `armyId()` |
| `ArmyMoveEvent` | `Civilization.newMove(int,int,String,int,boolean)` ENTRY | `civId()`, `fromProvinceId()`, `toProvinceId()`, `armyKey()`, `arg4()`, `arg5()` |
| `ProvinceOwnerChangeEvent` | `Province.setCivID_RemoveOldAddNewToCiv(int)` ENTRY | `provinceId()`, `oldCivId()`, `newCivId()` |
| `NativeElementClickEvent` | `Menu.actionElement(int)` ENTRY | As above |
| `NativeElementRightClickEvent` | `Menu.actionElementPPM(int)` ENTRY | As above |
| `AiDecisionEvent` | `AI_Manager.update_BuildInvest/update_RecruitArmy/update_RecruitGenerals/update_CoresReligion/update_MoveUnits/update_ReorganizeArmiesAtPeace(int)` ENTRY | `civId()`, `decision()`; cancelling skips that AI step |
| `PeaceTreatyEvent` | `PeaceTreaty.enforceDemands(boolean)` ENTRY | `treaty()` (`PeaceTreatyView`), `flag()`; cancelling prevents treaty enforcement |
| `EventOutcomeEvent` | `EventOption.executeOutcome(int)` ENTRY | `civId()`, `optionName()`, `rawOption()`; cancelling skips that option outcome |

#### Gameplay notification events

| Event | Trigger | Fields |
|---|---|---|
| `WarDeclaredEvent` | `declareWar` returns true | `attackerCivId()`, `defenderCivId()` |
| `PeaceMadeEvent` | `whitePeace` returns true | `warKey()` |
| `DiplomacyActionEvent` | Diplomatic treaty/alliance/access/guarantee/vassal | `action()`, `civA()`, `civB()` |
| `BuildingQueuedEvent` / `BuildingCompletedEvent` | Construction queued successfully / building completed | `provinceId()`, `building()`, `buildingId()` |
| `BuildingCanceledEvent` | `cancelBuildingConstruction` succeeded | `provinceId()`, `arg1()`, `building()`, `buildingId()` |
| `BuildingDestroyedEvent` | `destroyBuilding` returns | `provinceId()`, `building()`, `buildingId()` |
| `RecruitQueuedEvent` | `recruitArmy` succeeded | `civId()`, `provinceId()`, `unitId()`, `armyId()` |
| `ArmyMoveOrderedEvent` | `newMove` succeeded | `civId()`, `fromProvinceId()`, `toProvinceId()`, `armyKey()`, `arg4()`, `arg5()` |
| `ProvinceControllerChangedEvent` | `Province.setOccupiedByCivID(int)` ENTRY | `provinceId()`, `oldCivId()`, `newCivId()` |
| `TechnologyResearchedEvent` | `Civilization.setTechnologyResearched(int,boolean)` RETURN | `civId()`, `techId()`, `researched()` |
| `ResearchChangedEvent` | `Civilization.setActiveTechResearch(int)` RETURN | `civId()`, `techId()` |
| `LoanTakenEvent` | `Civilization.takeLoan()` succeeded | `civId()` |
| `LoanRepaidEvent` | `Civilization.repayLoan(int)` succeeded | `civId()`, `loanIndex()` |
| `BattleStartedEvent` / `BattleEndedEvent` | `Province.startBattle()` ENTRY / `updateArmy_BattleSummary(String)` RETURN | `provinceId()`; ended event also has `armyKey()` |
| `SiegeStatusEvent` / `SiegeProgressEvent` | `ProvinceData4.setIsUnderSiege_Just(boolean)` ENTRY / `setSiegeProgress(float)` RETURN | `provinceId()`, `underSiege()` / `progress()` |
| `LawAdoptedEvent` | `LawsManager.adoptReform(int,int,int)` succeeded | `civId()`, `lawId()`, `optionId()` |
| `EventDecisionEvent` | `EventsManager.takeEventDecision(int,int,int,int)` ENTRY | `civId()`, `eventType()`, `eventId()`, `optionIndex()` |
| `EventTriggerEvent` | `Event.runTriggers(int)` RETURN | `eventId()`, `civId()`, `passed()`, `rawEvent()` |
| `AiUpdateEvent` | `AI_Manager.updateAll()` ENTRY | `rawAiManager()` (AI update batch start) |
| `BattleCreatedEvent` | `BattleManager.addBattle(Battle)` ENTRY | `battle()` (`BattleView`: `key()/provinceId()/round()/battleWidth()`), `rawBattle()` |
| `BattleUpdateEvent` | `Battle.updateBattle()` ENTRY | Same as above; fires each battle update tick |
| `GameHookEvent(hook, args)` | Broadcast for every core hook | `hook()`, `args()` (copy), `arg/intArg/longArg/floatArg/doubleArg/booleanArg/stringArg` |

Core hook name constants are also provided in `sheep.api.hook.Hooks`; `SheepApi.hooks().onAny` observes all hooks and raw arguments (copied). The 9 native settlement events added in 0.9.6 are in §8.9.

### 2.2 Civilization/province/army/diplomacy/economy access

`Civilization`:

- Static: `find(id)`, `findByTag(tag)`, `findByName(name)`, `all()` (per-frame snapshot), `player()`
- Basic: `id()`, `name()`, `tag()`, `gold()`, `legacy()`, `manpower()`, `maxManpower()`, `monthlyIncome()`, `monthlyExpenses()`, `armyMaintenance()`, `regiments()`, `provinceCount()`, `provinces()`, `capitalProvinceId()`, `stabilityLost()`, `isAlive()`, `governmentId()`, `diplomacyPoints()`, `regimentsLimit()`, `researchPerMonth()`, `balance()`, `capital()`, `diplomacy()`, `economy()`, `atWarWith()`, `allies()`, `isAtWarWith(id)`, `isAlliedWith(id)`
- 0.9.0 tech/loans/war weariness: `researchedTechnologyCount()`, `hasTechnology(techId)`, `activeResearchId()`, `researchProgress(techId)`, `researchLevel()`, `warWeariness()`, `loansCost()`, `loanCount()`, `loans()`, `loan(index)` (`LoanInfo`)
- Mutation: `addGold(float)`, `setGold(float)`, `addManpower(double)`, `setManpower(double)`, `addDiplomacyPoints(float)`, `unwrap()`

`Province`:

- Static: `find(id)`, `all()` (per-frame snapshot), `ownedBy(civId)`, `controlledBy(civId)`
- Instance: `id()`, `ownerCivId()`, `occupiedByCivId()`, `wastelandLevel()`, `isWasteland()`, `income()`, `maintenance()`, `population()`, `baseDevelopment()`, `baseGrowthRate()`, `isCapital()`, `buildingsCount()`, `constructionCount()`, `devastation()`, `loot()`, `taxEfficiency()`, `manpowerEfficiency()`, `isUnderSiege()`, `siegeProgress()`, `name()`, `terrainId()`, `resourceId()`, `levelOfPort()`, `isSea()`, `isOccupied()`, `controllerCivId()`, `neighbors()`, `armies()`, `unwrapProvince()`
- 0.9.0 full data layer: `data()`, `data2()` … `data10()`, `populationData()`, `rawData(index)` (1–10, 11 for population data, corresponding to `lProvincesData` … `lProvincesData10`, `lProvincesPopulation`)
- Mutation: `setTaxEfficiency(float)`, `setDevastation(float)`, `setLoot(float)`

`Army`: `all()` (per-frame snapshot), `findByKey(key)`, `inProvince(id)`, `ofCiv(civId)`, `playerArmies()`, `key()`, `civId()`, `provinceId()`, `morale()`, `regiments()`, `inMovement()`, `inBattle()`, `inRetreat()`, `unwrap()`.

`Diplomacy`: `of(civId)`, `relationTo(id)`, `isAtWarWith(id)`, `isAlliedWith(id)`, `haveTruce/haveNonAggressionPact/haveMilitaryAccess/haveGuarantee/haveGuaranteeByCivID/haveDefensivePact/isRival(id)`, `atWarWith()`, `allies()`, `truces()`, `nonAggressionPacts()`, `militaryAccessPartners()`, `guarantees()`, `guaranteedBy()`, `defensivePacts()`, `rivals()`, `improvingRelations()`, `damagingRelations()`, `vassals()` (`VassalInfo`: `civId()/tributeLevel()/manpowerLevel()/canDeclareWar()/libertyDesire()`), `vassalCivIds()`, `overlordCivId()`, `isVassal()`; static `atWar(a,b)`, `allied(a,b)`, `relation(a,b)`.

`Economy`: `of(civId)`, `income()`, `expenses()`, `balance()`, `treasury()`, `armyMaintenance()`, `loansCost()`, `loansCount()`, `loans()`.

All world queries (`Civilization.all`, `Province.all`, `Army.all`) use per-frame snapshot caches that invalidate automatically on lifecycle events (GameReady/Scenario/NewGame/SaveLoad/Shutdown); repeated calls within the same frame do not repeat reflection/allocation.

### 2.3 Actions API (0.9.0: `ActionResult`)

All `SheepApi.actions()` methods return `sheep.api.action.ActionResult`: `ok()`/`isSuccess()`, `action()`, `reason()`, `error()`, `toString()`. Failure reasons (unknown id, not on main thread, game rejected, method missing, underlying exception) are all logged to the mod log; **call only on the main thread**, otherwise failure is returned instead of corrupting game state.

Available actions:

- Time: `setGameSpeed(float)` (automatically clamped to `GAME_SPEED_MIN..MAX`), `pauseGame()`, `resumeGame()`, `advanceDays(int)`
- Economy/provinces: `addGold/setGold/addManpower`, `setTaxEfficiency/setDevastation/setLoot`, `addBuildingConstruction(provinceId, building, buildingId)`, `cancelBuildingConstruction(provinceId, arg1, building, buildingId)`, `completeBuilding`, `destroyBuilding`, `setProvinceOwner`, `setProvinceController`, `setWasteland`
- Diplomacy: `declareWar`, `makePeace`, `addAlliance/removeAlliance`, `addTruce/removeTruce`, `addNonAggressionPact/removeNonAggressionPact`, `addMilitaryAccess/removeMilitaryAccess`, `addGuarantee/removeGuarantee`, `addVassal/removeVassal`, `setRelation`, `setVassalTributeLevel`, `setVassalManpowerLevel`, `setVassalCanDeclareWar`
- Military: `recruitArmy(provinceId, unitId, armyId, toArmyKey)`, `moveArmy(civId, from, to, armyKey, arg4, arg5)` / `moveArmy(armyKey, toProvinceId)`, `disbandArmy(armyKey)`, `cancelAllRecruits(civId)`, `moveCapital`
- Domestic/tech/loans: `setGovernmentId`, `setStabilityLost`, `setActiveResearch(civId, techId)`, `takeLoan(civId)`, `repayLoan(civId, loanIndex)`, `setWarWeariness(civId, value)`

### 2.4 Raw arbitrary access and generic hooks

```java
Object gameThread = Raw.gameThread();
boolean playing = (Boolean) Raw.get(gameThread, "play");
Raw.set(gameThread, "play", Boolean.FALSE);

Object val = Raw.callStatic(Raw.CALENDAR, "getCurrentDate");
Object recruit = Raw.create("aoc.kingdoms.lukasz.map.army.ArmyRecruit", 1, 2, 3, "");

Hooks.Subscription sub = SheepApi.hooks().onAny((hook, args) -> { ... });
Hooks.Subscription cancel = SheepApi.hooks().onCancellable(Hooks.WAR_DECLARE_BEFORE, (hook, args) -> {
    return true; // cancel war declaration
});
```

- `Raw` throws `IllegalStateException` with target/arguments on failure; use `getStaticSafe`, `callStaticSafe`, `callSafe` for tolerant access.
- `Raw` and `GameReflect` automatically search superclass members and match primitive/wrapper parameters.
- `GameHookEvent` broadcasts every core hook automatically; arrays received by `args()` and `Hooks` listeners are copies.

### 2.5 Typed content lookup

`SheepApi.content()` (`ContentLookup`):

- Raw tables: `buildings()`, `technologies()`, `events()`, `eventsScenario()`, `eventsGlobal()`, `eventsSiege()`, `eventsGlobalScenario()`, `eventsSiegeScenario()`, `civilizations()`, `provinces()`, `provinceData()`…`provinceData10()`, `provincePopulation()`, `laws()`, `unitTypes()`, `armiesRaw()`, `governmentsRaw()`, `religionsRaw()`, `scenariosRaw()`, generic `list(className, field)` / `map` / `object` / `field` / `call`.
- Typed wrappers and by-id/tag lookup:
  - `buildingTypes()` / `buildingById(int)` → `BuildingType` (`id()`, `name()`, `names()`, `groupId()`, `costGold()`, `maintenanceCost()`, `constructionTime()`, `requiredTechIds()`, `requiredGovernmentId()`, `requiredReligionId()`, `raw()`)
  - `technologyTypes()` / `technologyById(int)` → `TechnologyType` (`index()`, `gameId()`, `name()`, `researchCost()`, `requiredTech()`, `requiredTech2()`, `repeatable()`, `unlocksNukes()`)
  - `eventDefinitions()` / `eventById(String)` → `EventDefinition` (`id()`, `title()`, `description()`, `missionDescription()`, `popUp()`, `onceOnly()`, `showInMissions()`, `options()`)
  - `governments()` / `governmentById(int)` → `GovernmentType` (`id()`, `name()`, `extraTag()`, `groupId()`, `requiredTechnology()`, `tribal()`, `cityState()`)
  - `religions()` / `religionById(int)` → `ReligionType` (`id()`, `name()`, `icon()`, `groupId()`, `tribal()`)
  - `lawTypes()` / `lawById(int)` → `LawType` (`id()`, `title()`, `lawNames()`)
  - `unitTypeList()` / `unitTypeById(int)` → `UnitType`; `armyTypes()` / `armyType(group, index)` → `ArmyType` (`name()`, `imageId()`, `unitLevel()`, `attack()`, `defense()`, `movementSpeed()`, `cost()`, `maintenanceCost()`, `recruitmentTime()`, `requiredTechId()`)
  - `scenarios()` / `scenarioByTag(String)` → `ScenarioInfo` (`tag()`, `name()`, `author()`, `civs()`, `age()`, `year()`, `month()`, `day()`, `campaign()`)
- All wrappers extend `ContentObject`: `raw()`, `field(name)`, `intField`, `floatField`, `doubleField`, `booleanField`, `stringField`, `call`, `callSafe`, for reading fields not directly exposed.

---

## 3. UI API (`sheep.api.ui`)

Built on the game's bundled libGDX Scene2D (Steam build 1.10.0, 2024 builds 1.13.0; API compiled against 1.10.0 baseline); logical viewport **1920×1080** (`FitViewport`).

### 3.1 HUD / overlays / modal layers

- `UiLayer`: `HUD` → `WINDOW` → `MODAL` → `TOOLTIP` → `DEBUG`.
- `addOverlay(id, layer, UiOverlay)`, `removeOverlay(id)`, `hasOverlay(id)`, `overlayIds()`; a `MODAL` layer overlay blocks vanilla input.
- `UiKit` widgets: `label`, `mutedLabel`, `title`, `button`, `column`, `panel`, `textField`, `checkBox`, `progressBar`, `slider`, `selectBox`, `scrollPane`, `window`, `skin`, `theme`, `color`.
- Dialogs: `showModalDialog(title, message, okText, onOk)`, `showConfirmDialog(title, message, okText, cancelText, onOk, onCancel)`, `showInputDialog(title, message, initialText, hint, okText, Consumer<String> onSubmit)`, all returning an overlay id.
- `toast(message)` / `toast(message, frames)` auto-dismissing toasts.
- `UiTheme` colors/padding/fonts: `background`, `panel`, `panelBorder`, `text`, `mutedText`, `accent`, `button`, `buttonHover`, `buttonPressed`, `danger`, `pad`, `fontPath`, `fontSize`, `useDefaultCjkFont(size)`, `useFont(path,size)` (effective when set before the first UI frame).
- `FontManager`: `loadFont`, `loadFontHandle`, `loadDefaultCjkFont`, `loadClasspathFont` (cache hits no longer leak streams).

### 3.2 Full-screen replacement and complete `ScreenIds`

- `Ui.screens()`: `replace(ScreenId, UiScreenFactory|UiScreen)`, `restore(id)`, `isReplaced(id)`.
- `ScreenIds` now maps **all 165 public int view fields of Steam `MenuManager`** and provides `ScreenIds.byNativeField("FIELD")` dynamic lookup; new fields missing from old 2024 builds are safely ignored at runtime.
- While a replacement screen is active, Mixin suppresses vanilla rendering/input; `UiScreen.captureAllInput()` controls capturing all input; removing the replacement restores the vanilla screen.

### 3.3 Safe vanilla UI bridge

- `NativeUi.currentScreen()`, `activeMenus()`, `topMenu()`, `allElements()`.
- **Safe mutation queue (0.9.0)**: `NativeUi.enqueue(Runnable)` defers modifications to native menus/elements to the next frame boundary (main thread), avoiding list mutation during vanilla draw/iteration; `NativeUi.queuedMutations()` shows the pending count. Putting all `NativeMenu.add/remove/clear` and element text/layout changes in `enqueue` is recommended.
- `NativeMenu`: `unwrap()`, `isVisible()/setVisible()`, `size()`, `element(i)`, `elements()`, `set(i, raw)`, `add(raw)`, `remove(i)`, `clear()`.
- `NativeElement`: `unwrap()`, `type()`, `x/y/width/height`, `setPosition`, `setSize`, `isVisible/setVisible`, `isClickable/setClickable`, `text/setText`, `textToDraw()`, `setText2`, `isHovered`, `current/setCurrent`, `checkboxState/setCheckboxState`, `click()`, `rightClick()`, `value1/value2`, `setMin/setMax/updateSlider`, `updateHovered()`, `rawField/setRawField/hasNativeMethod`.
- Typed wrappers: `NativeElement.wrap(raw)` returns `NativeButton` (`isCheckboxButton()`, `setCheckbox(boolean)`), `NativeText` (`textToDraw()`), `NativeSlider` (`value1/value2`, `setMin/setMax/updateSlider`).
- Events: `NativeElementClickEvent` (cancellable), `NativeElementRightClickEvent` (cancellable), `NativeElementHoverEvent`.
- **Native menu button injection (0.9.0)**:
  - Persistent registration: `NativeUi.Registration reg = NativeUi.addButton(ScreenIds.MAIN_MENU, "mymod.menu", "My Button", x, y, width, height, () -> { ... });`; the button is an ASM-generated runtime `Button` subclass injected into the top native menu via `NativeUi.enqueue` whenever the target screen opens; `reg.close()` / `NativeUi.removeButton(id)` unregisters and removes it from current menus.
  - Manual injection: `NativeMenu menu = NativeUi.topMenu(); menu.addButton("My Button", x, y, width, height, () -> {...});` (called on main thread, or inside `NativeUi.enqueue(...)`).
  - Coordinates/sizes use native menu pixel space; default font is `CFG.FONT_BOLD` and height is `CFG.BUTTON_HEIGHT` (0 or negative width/height uses defaults). Callbacks run on the main thread.

### 3.4 Keybindings, main-menu buttons, and Mod settings pages (0.9.0)

```java
// Global keybinding (fires on main thread; uses com.badlogic.gdx.Input.Keys constants)
Ui.keybindings().bind(Input.Keys.F8, () -> Ui.toast("F8 pressed"));
Keybindings.Binding binding = Ui.keybindings().bind("mymod.toggleHud", Input.Keys.F9, () -> { ... });
binding.close();

// Main-menu toolbar button (shown only on the vanilla main menu)
Ui.menuButtons().add("mymod.about", "My Mod", () -> Ui.toast("Hello from My Mod"));

// Mod settings page: appears automatically in the "Mod Settings" hub on the main-menu toolbar
Ui.settings().register("com.example.mymod", "My Mod Settings", new SettingsPage() {
    @Override public Actor createActor(UiContext ctx) {
        Table panel = ctx.kit().panel();
        ModConfig cfg = SheepApi.config("com.example.mymod", "config.json");
        CheckBox box = ctx.kit().checkBox("Enable feature", cfg.getBoolean("enabled", true), v -> {
            cfg.set("enabled", v).save();
        });
        panel.add(box).left();
        return panel;
    }
});
Ui.settings().open(); // open the settings hub directly (main thread)
```

- `Keybindings`: `bind(keyCode, action)`, `bind(id, keyCode, action)`, `unbind(keyCode)`, `unbind(id)`, `clear()`, `boundKeys()`.
- `MenuButtons`: `add(id, label, onClick)`, `remove(id)`, `ids()`; returns a closeable subscription.
- `ModSettings`: `register(modId, title, SettingsPage)`, `unregister(modId)`, `modIds()`, `open()`; calls `SettingsPage.dispose()` when a page is closed/replaced.

### 3.5 In-game Mod Manager (0.9.0)

- Press **F10**, or click **Mod Manager** in the bottom-left `Sheep` toolbar on the main menu, or call `SheepApi.ui().openModManager()` to open the built-in panel.
- The panel shows loader/API/adapter versions, `sheep-mod` path, installed mods (id, version, name, source package, loaded state), and recent `latest.log` lines.
- Mods can be checked/unchecked directly (`sheep.api` locked enabled); changes write the `disabled` array in `sheep-mod/config.json` while preserving `order` and other keys, **effective next launch**. `Ui.closeModManager()` / `Ui.isModManagerOpen()` provide programmatic control.
- The main-menu `Sheep` toolbar always has a built-in Mod Manager button plus registered `Ui.menuButtons()` and `Ui.settings()` entries.
- 0.9.0 enhancements: each mod has **Up/Dn** buttons to adjust load order (written to `config.json.order`); the log area has a filter box (text-filtered `latest.log`); **Self-Test** runs built-in self-test and writes `.sheep/reports/selftest-report.json`; **Reload Data** / **Reload Scripts** hot-reload overlays and scripts/rules (dev mode `SHEEP_DEV=1` also binds F11/F12).
- New `SheepApi`: `runSelfTest()`, `reloadData()`, `reloadScripts()`, `reloadRules()`, `isDevMode()`; new `LoaderContext`: `reloadData()` / `isDevMode()` (default implementations, compatible with older loaders).

### 3.6 Script mods (JavaScript, 0.9.0) and declarative rules

- Declare `["scripts/main.js"]` in `custom.sheep.scripts` in `mod.json` (paths relative to the mod root) and place script files in the mod's `scripts/` directory; `sheep-api` loads them at initialization (before `LoaderReadyEvent`) using JRE 8 Nashorn (mobile does not support scripts).
- Scripts bind the `Sheep` facade: `Sheep.on(eventName, fn)`, `onHook`, `onCancellableHook`, `scheduleFrames/Seconds`, `repeatFrames/Seconds`, `config`, `actions()`, `content()`, `ui()`, `playerCivilization()`, etc.; supports all typed event names and cancellation with `e.cancel()`.
- `scripts/` is excluded from overlay targets; script load/listener exceptions write `[script:<modId>:<file>]` logs and disable that script without affecting ordinary mods.
- See [scripting](SCRIPTING.en.md) for full documentation, event name list, and examples; source example in `examples/example-script-mod/` (not in release packages).
- When no script mods exist the JS engine is not started (lazy loading); `custom.sheep.scriptSandbox: true` enables the Nashorn ClassFilter allow-list sandbox; `SheepApi.reloadScripts()` hot-reloads scripts (old listeners released). Listener exceptions disable the script and remove it from loaded/active.
- **Declarative JSON rules (0.9.0)**: `custom.sheep.rules` in `mod.json` (e.g., `["rules/main.json"]`) loaded by `RuleEngine`, supporting event names, field conditions (`eq/ne/gt/gte/lt/lte/contains/in/truthy`), `chance`, `cancel`, and actions such as `addGold/setRelation/declareWar/toast/log`; see [declarative rules](RULES.en.md), source example `examples/example-rules-mod/`.

---

## 4. Configuration, resources, localization

- **Per-mod config**: `SheepApi.config(modId, "config.json")` or `ModConfig.load(ctx.configDir(), "config.json")`; `ModConfig` supports `getString/getInt/getLong/getDouble/getBoolean/set/save/trySave`. `save()` now throws `IllegalStateException` on I/O failure (`trySave()` returns false) instead of silently losing config.
- **Per-mod resources**: `ctx.readResource(path)` (`LoaderContext`) or `SheepApi.resources().readModBytes(modId, path)` / `readModUtf8` / `modResourceExists`; rejects absolute paths and `..`. Legacy classpath read APIs remain, but use per-mod APIs for same-name resources across mods.
- **Localization**: `Localization.currentLocale()` detects the game's current language (`SettingsManager.LANGUAGE_TAG` / game `LanguageManager` bundle locale); override with `setLocale` or `-Dsheep.locale`; `register(locale,key,value)`, `registerAll(locale,map)`, `format(key,args...)`.
- **Text formatting**: `TextFormat.number(double)` always uses `Locale.ROOT` with a ThreadLocal `DecimalFormat`; `compact(double)` stays stable.

---

## 5. Example mods and documentation

- Release packages **do not contain** example/test mods, and the installer never installs them; examples below live only in the source repository's `examples/` modules for developers and testers to build:
  - `examples/example-code-mod` (depends on `sheep.api`): uses per-mod `config.json`, logs lifecycle/economy/cancellable war-declare events, adds a custom HUD overlay; setting `SHEEP_EXAMPLE_CUSTOM_MENU=1` enables experimental custom main menu replacement.
  - `examples/example-mixin-mod` (no `sheep.api` dependency): pure Mixin mod.
  - `examples/example-data-mod`: overlay JSON patch example.
- Common task snippets are in the [API cookbook](API_COOKBOOK.en.md).

---

## 6. Offline validation

- `HookTransformerTest` performs ASM transformation on **22 target classes** across the three supported builds (2024-10-21 / 2024-10-25 `aoh3.exe` and 2026-12-19 Steam `game.jar`) and validates with `CheckClassAdapter`.
- `AdapterGeneratorTest` verifies all **22 target classes / 67 hooks** match across the three builds.
- `GameContractTest` uses ASM to read class files from the three builds and verifies all hardcoded API class/field/method signatures exist (including all `ScreenIds` fields, content tables, Diplomacy/Vassal, tech/loans, battle/siege/law/event decisions, map/editor, etc.).
- The above are offline static checks (**no game is launched automatically**); see [testing](TESTING.en.md) for on-device validation records, and continue regression using the detailed checklist.
- `sheep-installer.jar report` (or GUI "Export report") generates a diagnostics zip with environment/status/doctor/overlay/mod inventory/log tails/adapter summary; since 0.9.0 it also includes `workshop.txt`, recovery state (`recovery.json`/`recovery-needed`), backup state, and `reports/selftest-report.json`. `preflight` runs overlay dry-run, load-order conflict, and JSON overlay result syntax checks, and outputs `OverlayEngine` diagnostics.
- 0.9.0 toolchain: `new-mod`, `install-mod`, `registry-install`, `import-workshop`, `keygen`, `sign-mod`, `verify-mod`, `portable`, `rollback`. See the [usage guide](USAGE.en.md) and [building](BUILDING.en.md).

## 7. Known limitations

- `Actions` and some getters still call game methods via reflection; if game updates change signatures, adapters or the API must be updated, and `GameContractTest` detects signature drift early.
- Events currently cover lifecycle, time, economy, diplomacy, construction, recruitment, movement, province ownership/control, technology, loans, battle creation/update/start/end, siege status/progress, laws, event decision/trigger/outcome, AI update and 6 AI decision steps, before peace treaty enforcement, and the native settlement events in §8.9; finer battle unit internal damage, more AI sub-decisions, per-item event condition evaluation, etc. can still be extended via Mixin/future hooks.
- Native UI settings pages remain custom Scene2D toolbar/settings hub; native button injection supports `Button` subclasses (`NativeUi.addButton` / `NativeMenu.addButton`), while other native controls (checkbox/slider/text field) are still best done with custom Scene2D overlays or Mixin extensions. Native element mutations should still run via `NativeUi.enqueue` at main-thread frame boundaries.
- Hot reload covers data/language overlays, scripts, and declarative rules (`reloadData`/`reloadScripts`); Java class bytecode and Mixin do not support runtime hot replacement and require restarting the game.

---

## 8. Extension APIs (0.9.6)

### 8.1 Generic method-level hooks (`sheep.api.hook`)

`SheepApi.methodHooks()` returns `MethodHooks`, locating game methods by descriptor without writing a separate Mixin for each target:

```java
// Selectors accept owner#name(descriptor), or indexed/registered stable ids
HookRegistration reg =
    SheepApi.methodHooks().on(
        "aoc.kingdoms.lukasz.jakowski.Game_Calendar#nextDays(I)V",
        new MethodHook() {
            @Override public void before(MethodHookContext ctx) {
                int days = ((Number) ctx.arg(0)).intValue();
                ctx.setArg(0, days + 1);              // modify argument
                if (days < 0) ctx.skipOriginal();      // skip original implementation for void methods
            }
            @Override public void after(MethodHookContext ctx) {
                // ctx.returnValue() / ctx.setReturnValue(...)
            }
        });
reg.close();

// Stable id + degrade when missing (returns null instead of throwing)
MethodHooks.INSTANCE.registerAlias("calendar.nextDays",
        "aoc.kingdoms.lukasz.jakowski.Game_Calendar#nextDays(I)V");
HookRegistration r = MethodHooks.INSTANCE.onIfAvailable("calendar.nextDays",
        ctx -> { /* modify or observe arguments/return value */ });
```

- `MethodHooks.registerMethod(MethodInfo)` / `registerMethods` / `loadIndexJson(String)` / `loadIndexFile(Path)` load method indexes; `SheepApiRuntime` reads `sheep-mod/.sheep/method-index.json` automatically at startup.
- `MethodHookContext`: `phase()/isBefore()/isAfter()`, `method()`, `self()` (instance receiver), `args()/arg(i)/setArg(i,v)` (auto-converted by descriptor type), `returnValue()/setReturnValue(v)`, `skipOriginal()`, `skipWith(v)`.
- Higher priority runs first; same priority follows registration order; listener exceptions are isolated and counted in `MethodHooks.errorCount()/lastError()/diagnostics()`; `onIfAvailable` returns null when the method is unknown or unhookable.
- `MethodInfo` / `HookOperation` provide `isHookable()`, `capabilities()`, `supports(BEFORE/AFTER/MODIFY_ARGS/MODIFY_RETURN/SKIP_ORIGINAL/SELF_REFERENCE/ERROR_CALLBACK)`; `query()` / `methods()` enumerate registered methods.
- **PC**: `GenericMethodHookTransformer` generates wrappers at the Agent stage for methods with registered hooks (supports primitive/wide/instance/private/static, modifying arguments/return value, skipping original); restart the game after changing the hook set. When `Save_1` throws, `GameHooks.SAVE_FAILED` fires (arguments: `Throwable, saveKey`), mapping to `SaveDataEvent.SAVE_FAILURE`.
- **Android**: ART cannot modify game classes at runtime, so generic hooks must be written into wrappers at patch time. `sheep-mobile-patcher` supports `--hook owner#method(descriptor)` (repeatable), `--hook-file hooks.json`, and `--hook-all-hookable`; wrapper generation goes through smali and calls `MobileHooks.isMethodHooked/beforeMethod/afterMethod`, dispatched at runtime by the same `MethodHooks` without modifying loader Java code.
- The `Save_1` exception path is caught and rethrown in both PC bytecode and Android smali wrappers, so the original exception is never lost.

### 8.2 Native object access (`sheep.api.game`)

```java
GameObject civ = GameObjects.of(SheepApi.playerCivilization().unwrap());
float gold = ((Number) civ.get("fGold")).floatValue();
civ.trySet("fGold", 1234f);
Object name = civ.call("getCivName");
List<GameObject> big = GameObjects.query(GameObjects.civilizations(),
        o -> ((Number) o.getSafe("iRegions", 0)).intValue() > 3);
List<GameObject> provinces = GameObjects.provinces();
List<GameObject> armies = GameObjects.armies();
```

- `GameObject.of(raw)`: `raw()/unwrap()`, `get/getSafe/set/trySet`, `call/callSafe`, `fieldNames()/methodNames()`, `isValid()`.
- `GameObjects`: `of`, `wrapAll`, `listStatic`, `listField`, `mapValues`, `query` (static list/list filtering), `find`, `civilizations()`, `provinces()`, `armies()`, `refreshWorld()`.
- `GameTasks` (`sheep.api.core`): `isMainThread()`, `requireMainThread()`, `runOnMainThread(Runnable)`, `submit(Callable)`, `callOnMainThread(Callable)`, `runLaterSeconds`, `repeatSeconds`; `SheepApi.refreshWorld()` equals `WorldCache.invalidate()`, call it after bulk world-object mutations.
- For reflective access, still validate before writing with typed APIs/`Raw`; Android uses the same class set as PC, but actual writable fields are limited by the game/ART.

### 8.3 Save extension (`sheep.api.save`)

```java
SaveData data = SheepApi.saveData(ctx.mod().id());
int pending = data.getInt("pending_event", 0);
data.set("pending_event", pending + 1).flush();

// save/load lifecycle
SheepApi.events().on(SaveDataEvent.class, e -> {
    if (e.isSaveFailure()) log("save failed: " + e.errorMessage() + " slot=" + e.slotKey());
});
```

- Sidecar file path: `sheep-mod/.sheep/save-data/<slot>/<modId>.json`, isolated per save slot + mod; never edits vanilla save binaries; files remain after a mod is disabled and recover when re-enabled/loaded.
- `SaveData`: `snapshot()/keys()/containsKey/get/getString/getInt/getLong/getDouble/getBoolean/set/remove/clear/isDirty/flush/tryFlush/reload/deleteCurrentSlot/loadedSlot()`; atomic writes (temp file + rename).
- Lifecycle events: `SaveDataEvent.Stage.BEFORE_SAVE / SAVE_SUCCESS / SAVE_FAILURE / LOAD_COMPLETE`, with `stage()/modId()/slotKey()/error()/errorMessage()` and predicates such as `isSaveFailure()`.
- Vanilla `Save_1` success/failure: success fires `SAVE_AFTER` and flushes sidecars; sidecar write failure fires `SAVE_FAILURE`; a vanilla `Save_1` exception is caught by the wrapper, fires `GameHooks.SAVE_FAILED` → `SaveDataEvent.SAVE_FAILURE`, then rethrows the original exception.
- The current slot updates via save event parameters; tests/special cases can use `SaveDataStore.setCurrentSlot(key)` (normalized internally by filename rules).

### 8.4 UI takeover: input interception (`sheep.api.ui`)

```java
UiInput.Registration reg = SheepApi.ui().input().register(100, new UiInput.InputInterceptor() {
    @Override public boolean keyDown(int keycode) {
        return keycode == Input.Keys.F8; // once consumed, no longer passed to custom Stage/game
    }
    @Override public boolean touchDown(float screenX, float screenY, int pointer, int button) {
        return false;
    }
});
reg.close();
```

- `SheepApi.ui().input()` / `UiInput.INSTANCE`: `register(priority, interceptor)`, `clear()`, returning a closeable registration; higher priority runs first, same priority keeps registration order.
- Interceptor methods: `keyDown/keyUp/keyTyped/touchDown/touchUp/touchDragged/touchCancelled/mouseMoved/scrolled`; returning `true` consumes the event and stops further propagation; exceptions are isolated and logged under `[sheep-ui]`.
- Interceptors run before custom UI Stage and vanilla input; native menu reads/writes still go through `NativeUi`/`NativeMenu`/`NativeElement` (see §3.3; frame-boundary mutation via `NativeUi.enqueue` recommended).

### 8.5 Map camera, coordinates, and zoom (`MapView`)

```java
MapView map = SheepApi.mapView();
float sx = map.provinceCenterToScreenX(42, 1f);
float sy = map.provinceCenterToScreenY(42, 1f);
map.centerOnProvince(42);
map.setZoom(1.25f);
float[] bounds = map.visibleViewBounds(); // [minX, minY, maxX, maxY] or null
HookRegistration draw = map.onDrawAfter(() -> { /* draw custom content after map rendering */ });
```

- Reads: `screenToViewX/Y(screenX,screenY[,height])`, `mapToScreenX/Y`, `viewToScreenX/Y`, `provinceCenterToScreenX/Y`, `cameraAngle()`, `cameraHeight()`, `cameraNearMagnification()`, `cameraTilted()`, `cameraMatrix()` (`Matrix4.val` copy or null), `visibleViewBounds()`.
- Map position/zoom: `mapX()/mapY()`, `setMapPosition(x,y)`, `centerOnProvince(id)`, `setMapMovementDisabled(bool)`, `isMapMovementDisabled()`, `zoom()`, `setZoom(scale)`, `scrollZoom(steps)`, `isZoomEnabled()/setZoomEnabled(bool)`, `minZoom()/maxZoom()`.
- Draw hooks: `onDrawBefore(Runnable)` / `onDrawAfter(Runnable)` attach to `Map.drawMap(SpriteBatch)`, and `onDrawBorderBefore(Runnable)` attaches to `Map.drawMapBorder(SpriteBatch)`; implemented via generic `MethodHooks`, returning null when missing.
- On old 2024 builds lacking `MapCamera`, coordinate/camera methods return `NaN` / `null` / safe defaults without throwing; new builds (Steam 2026-12-19) are fully supported. 3D rendering extensions can use `cameraMatrix()` and generic method hooks (such as `MapCamera`/`RendererGame` `draw*` methods) as integration points.

### 8.6 Scenario editor interface (`sheep.api.editor`)

```java
ScenarioEditor editor = SheepApi.editor();
if (editor.isEditingScenario()) {
    ScenarioInfo info = editor.scenario();       // Name/Author/Civs/Age/Year/... read/write via ContentObject
    GameObject details = editor.details();      // generic read/write handle for raw MapScenarios$Details
    String tag = editor.scenarioTag();
    boolean campaign = editor.isCampaign();
}
// Mount a custom page + editor screen entry button
ScenarioEditor.PageRegistration page = editor.addPage("com.example.mod", "helper", "Helper Page", overlay);
ScenarioEditor.EntryRegistration entry = editor.addEntry("com.example.mod", "helper",
        ScreenIds.SCENARIO_SETTINGS, "Helper", 20, 20, 160, 36);
// or editor.addEntryToEditorScreens(...) to mount on all editor_/scenario_ screens
// full-screen replacement: editor.replaceScreen(screenId, factory) / editor.restoreScreen(screenId)

// Per-mod + per-scenario isolated editor sidecar data
EditorData data = SheepApi.editor().data("com.example.mod"); // current scenarioTag, "default" when missing
data.set("selectedProvince", 12).save();                     // .sheep/editor-data/<modId>/<scenarioTag>.json
data.copyTo("other_scenario");                               // copy to another scenario
data.exportTo(Paths.get("backup.json"));                     // export
data.importFrom(Paths.get("backup.json"));                   // import (call save() to persist)

page.close();  // closes open pages and removes entries
```

- Current editing object: `isEditingScenario()`, `isEditorScreenActive()`, `isMapEditor()`, `isEditorScreen(ScreenId)`, `editorScreens()`, `scenarioTag()`, `isCampaign()`, `scenario()`, `details()`, `activeProvinceId()`, `hoveredProvinceId()`.
- `addPage(modId, pageId, title, UiOverlay)` opens a custom page as a MODAL overlay; `openPage/closePage/isPageOpen`; `addEntry(...)` attaches to a native screen and opens the page on click; `replaceScreen/restoreScreen` forward to `Ui.screens()`.
- `EditorData` has the same data access methods as `SaveData`, plus `save()/trySave()/reload()/load(tag)/copyTo(tag)/exportTo(Path)/importFrom(Path)/delete()`; path `<sheepHome>/.sheep/editor-data/<modId>/<scenarioTag>.json`, rejecting path traversal automatically.
- Editor reads depend on real game `MapScenarios.scenarioEditorDetails`, `sActiveScenarioTag`, `scenarioEditor_isCampaign`, and `Game` current province fields; without game classes/outside the editor it safely returns null/empty/`-1`.

### 8.7 UFMS reservation (`sheep.api.ufms`, interfaces reserved only)

```java
Ufms ufms = SheepApi.ufms();
UfmsCommands.Registration cmd = ufms.commands().register("sheep.ping", "health check",
        ctx -> { ctx.reply("pong " + ctx.actor().name()); return null; });
UfmsCommands.CommandResult result = ufms.commands().dispatch("/sheep.ping");
UfmsParticipant me = ufms.identity().local();
int order = ufms.identity().orderOf("local");
UfmsResult pause = ufms.time().pause();
UfmsSnapshots.Snapshot snap = ufms.snapshots().capture("before_turn");
// restore returns unsupported by default; future protocols take over via Ufms.setProvider(...)
```

- Commands: `register(name[, aliases, description], handler)` returns a closeable registration; `has/unregister/names/description`; `intercept(interceptor)` registers a pre-interceptor (non-null result consumes/cancels the command); `dispatch(line)` / `dispatch(actor, line)` parse the `/` prefix and whitespace arguments, unknown commands return `handled=false`, handler exceptions return `failure`, and each `CommandContext` carries `actor()/command()/args()/rawLine()/reply()`.
- Identity and order: `UfmsParticipant(id, name, civId, order, host, local)`; `UfmsIdentity.all()/local()/isHost()/byId/byCivId/byName/orderOf`. Default single-player fallback is `id="local"` + current player civilization; installing a `UfmsProvider` lets the session layer supply real participant lists and order.
- Time: `UfmsTime.pause()/resume()/setSpeed(float)/advanceDays(int)/advanceTurns(int)/isPaused()/speed()`; local fallback reuses `Actions.pauseGame/resumeGame/setGameSpeed/advanceDays`; `advanceTurns` requires `UfmsProvider.advanceTurns` (otherwise unsupported).
- Snapshots: `UfmsSnapshots.capture([label[, metadata]])` currently records only turn/date/scenario/player civilization/civilization/province/army counts and custom metadata, retaining `last()`; `restore(snapshot)` only calls the provider when `UfmsProvider.supportsSnapshotRestore()` is true, otherwise returns unsupported. Full world-state serialization/restore is left for future UFMS implementation.
- `UfmsProvider` is a replaceable extension point: `participants()`, `pause/resume/setSpeed/advanceDays/advanceTurns` (returning null falls back to local), `supportsSnapshotRestore()/restoreSnapshot`. `Ufms.INSTANCE` is accessible through `SheepApi.ufms()`; `setProvider/clearProviderForTests/status()` support integration and diagnostics.

### 8.8 Version index and diff tools (Android)

```bash
# export full class/method/field and method capability index (schema 1)
java -jar sheep-mobile-patcher.jar index-apk game.apk -o index.json
# compare two APK indices (added/removed/changed methods and fields)
java -jar sheep-mobile-patcher.jar diff-index old.json new.json
# attach generic method hooks at patch time (locator uses owner#method(descriptor))
java -jar sheep-mobile-patcher.jar patch game.apk -o patched.apk \
  --hook 'aoc.kingdoms.lukasz.jakowski.Game_Calendar#nextDays(I)V' \
  --hook-file hooks.json
```

- Index JSON example: `{"schema":1,"kind":"android-apk","package":"...","versionName":"...","versionCode":...,"classes":[{"name":"owner/Internal","methods":[{"name":"foo","desc":"(I)V","key":"owner/Internal#foo(I)V","static":false,"hookable":true,"capabilities":["BEFORE",...]}],"fields":[...]}]}`.
- `--hook-file` accepts a string array, `{"hooks":["owner#method(desc)"]}`, or an index JSON; index mode selects only methods with `"hook": true` by default, and with `--hook-all-hookable` generates wrappers in batch for methods with `"hookable": true` in the index.
- Android generic wrappers are written by `GenericSmaliPatcher` at patch time and dispatched at runtime through `MobileHooks` → `MethodHookBridge` to `MethodHooks`; `index-apk` also outputs PairIP/package info, hook capabilities, and field lists, and `diff-index` quickly detects method signature drift after game updates.

### 8.9 Native settlement hook event catalog (0.9.6 addendum, version number unchanged)

At `SheepApiRuntime` initialization, `SettlementHooks` registers 30 native method entries as generic `MethodHooks` and converts each invocation into a typed event + raw hook event (`args[0]` is the event object). The catalog can be enumerated via `SheepApi.settlementCatalog()` / `SettlementCatalog.all()`, and each `Entry` provides `id()/category()/selector()/beforeHook()/afterHook()/eventType()/eventName()/description()/cancellable()`.

| Category | Event class / script event name | Catalog IDs | Covered native entries |
|---|---|---|---|
| Economy | `EconomySettlementEvent` / `economysettlement` | `economy.global.total_income`, `economy.global.gold`, `economy.civ.total_income`, `economy.civ.province_income`, `economy.civ.income` | `GameThread.updateTotalIncomePerMonth/updateGold`, `Civilization.updateTotalIncomePerMonth/updateProvincesIncomeAndExpenses/updateIncome` |
| Finance | `FinanceSettlementEvent` / `financesettlement` | `finance.global.gold_second`, `finance.global.army_maintenance`, `finance.global.loans`, `finance.global.legacy`, `finance.civ.army_maintenance`, `finance.civ.loans`, `finance.civ.legacy`, `finance.civ.manpower`, `finance.civ.diplomacy` | `GameThread.updateGold_2/updateArmyMaintenance/updateLoans/updateLegacyPerMonth`, `Civilization.updateArmyMaintenance/updateLoans/updateLegacyPerMonth/updateManpowerPerMonth/updateDiplomacyPerMonth` |
| Research | `ResearchSettlementEvent` / `researchsettlement` | `research.global.update`, `research.global.monthly`, `research.civ.monthly`, `research.civ.progress` | `GameThread.updateResearch/updateResearchPerMonth`, `Civilization.updateResearchPerMonth/addResearchProgress(F)` |
| Construction | `ConstructionSettlementEvent` / `constructionsettlement` | `construction.global.buildings`, `construction.global.wonders`, `construction.province.building`, `construction.province.wonder` | `GameThread_Turns.updateBuildingsUnderConstruction(I)/updateProvinceWonderConstruction`, `Province.updateBuildingsUnderConstrucion(I)/updateWonderConstruction` |
| Army arrival | `ArmyArrivalEvent` / `armyarrival` | `army.arrival` | `Game.updateActiveArmy_MoveUnits(String,int,int)` |
| Casualties | `CasualtyEvent` / `casualty` | `casualty.battle`, `casualty.army_destroyed`, `casualty.war_tally` | `Battle.updateBattle_SummaryCasualties(Z)`, `Province.armyDestroyed(String)`, `War.addCasualties(int,int)` |
| Country eliminated | `CountryEliminatedEvent` / `countryeliminated` | `country.eliminated`, `country.elimination_cleanup` | `Game.removeCivilization(I)`, `DiplomacyManager.updateAfterRemoveCiv(I)` |
| Surrender | `SurrenderEvent` / `surrender` | `surrender.war` | `DiplomacyManager.surrenderWar(String,int)` (`before` cancellable; skipping returns `false`) |
| Victory/defeat | `VictoryDefeatEvent` / `victorydefeat` | `victory_defeat.check` | `GameThread.checkGameOver()` |

- Every event has `SettlementStage stage()`, `isBefore()`, `isAfter()`, and `methodId()`; raw hook constants in `Hooks` are `SETTLEMENT_*_BEFORE/AFTER` (`settlement.economy.*`, `settlement.finance.*`, `settlement.research.*`, `settlement.construction.*`, `settlement.army.arrival.*`, `settlement.casualties.*`, `settlement.country.eliminated.*`, `settlement.surrender.*`, `settlement.victory_defeat.*`).
- Economy/finance event fields: `kind()`, `civId()` (`-1` for global `GameThread` stages), `gold()`, `totalIncome()`, `totalExpenses()`, `manpower()`.
- Research event fields: `kind()`, `civId()`, `techId()`, `progress()`, `researchPerMonth()`, `researchLevel()`, `delta()` (increment argument of `addResearchProgress`).
- Construction event fields: `kind()`, `civId()`, `provinceId()`, `building()`, `buildingId()`, `constructionTimeLeft()`, `constructionTime()`; `construction.province.building` before saves the original building identity, after reads the decremented remaining time (0 when completed and removed).
- Army arrival fields: `armyKey()`, `fromProvinceId()`, `toProvinceId()`, `civId()`.
- Casualty fields: `kind()` (`BATTLE_SUMMARY` / `ARMY_DESTROYED` / `WAR_TALLY`), `provinceId()`, `battleKey()`, `armyKey()`, `civId()`, `casualties()`, `regiments()`, `attackerCivs()/defenderCivs()`, `attackerCasualties()/defenderCasualties()`, `attackerDefeatedArmies()/defenderDefeatedArmies()`, `flag()`; for army-destroyed events `civId/regiments` are captured in before and carried to after.
- Country eliminated fields: `kind()` (`REMOVED` / `DIPLOMACY_CLEANUP`), `civId()`, `civName()`, `civTag()`, `provinceCount()`, `capitalProvinceId()` (read in before, reused captured value in after).
- Surrender fields: `warKey()`, `civId()`, `accepted()` (native return value in after, always `false` in before); `SurrenderEvent` implements `Cancellable`; cancelling before skips the original method and returns `false`, without firing after.
- Victory/defeat fields: `outcome()` (`NONE` / `DEFEAT` / `VICTORY`), `playerCivId()`, `playerProvinceCount()`, `aliveCivCount()`, `spectatorMode()`, `defeat()`, `victory()`, `gameLostScreen()`; `defeat` corresponds to the player having 0 provinces, `victory()` is the heuristic "player still has provinces and only 1 alive civilization", and the native build only has a `GAME_LOST` screen (no separate victory screen).
- **PC**: `SheepApiRuntime` registers these hooks at startup before game classes load; `GenericMethodHookTransformer` automatically generates wrappers for entries existing in Steam/old builds; entries missing from old builds simply never fire, without affecting other events.
- **Android**: `ApkPatcher` automatically adds the catalog's 30 entries as **optional** generic wrappers during patching (missing methods are skipped and recorded in notes); at runtime `SettlementHooks.register()` registers them into `MethodHooks` likewise. Old 0.9.6 patched APKs must be re-patched to get these native settlement events.
- Scripts/rules can subscribe using the lowercase event names in the table above; `RuleEngine` placeholders (such as `{event.civId}`, `{event.kind}`, `{event.warKey}`) resolve automatically through event getters, and `cancel: true` on `surrender` can block surrender.
