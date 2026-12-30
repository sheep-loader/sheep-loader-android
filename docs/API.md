# Sheep API 0.9.6

> 公开 Java API 自 **0.9.3** 起冻结，1.0.0 不包含破坏性变更；`mod.json` 自 **0.9.5** 起硬切 Fabric 风格 **`schemaVersion: 3`**；跨 0.9.0+ / 1.0+ 的 `depends.sheeploader` / `depends["sheep.api"]` 写法与迁移规范见 [API_STABILITY.md](API_STABILITY.md)，完整格式见 [MOD_FORMAT.md](MOD_FORMAT.md)。  
> **Android（0.9.6）**：手机运行时内置本 API（与 PC 0.9.6 共享基线，含声明式规则、`SelfTest`、overlay 热重载、每 mod 资源读取、内置 `sheep.api` 依赖，以及通用方法 Hook 运行时、对象访问、存档旁车、UI 输入/地图相机、编辑器与 UFMS 预留接口）及 `sheep.loader.*`，事件与访问器/动作通过 DEX Hook 桥接；0.9.3 的 UI 输入修复、默认 CJK 字体与 8218 彩蛋同样随共享 `sheep-api` 进入手机运行时（桌面 AWT 分辨率检测与提示在 Android 上跳过）。手机端不支持 Mixin/ASM 运行时字节码（含 ASM 生成的原生按钮）与 Nashorn 脚本（`custom.sheep.scripts` / `scriptSandbox` 仅桌面端可用），生效的 Mixin 配置会被解析器拒绝；嵌套 JAR（`jars`）需先用 `pack-mod` 合并。代码 mod 源码仍按本 API 编译，再用 `sheep-cli mobile pack-mod` 转成 DEX jar；`mod.json` 使用 `"environment": "android"`（或 `"*"`），可声明 `"depends": {"sheep.api": ">=0.9.0, <2.0.0"}`（运行时自动满足）。**平台能力矩阵见 [PLATFORMS.md](PLATFORMS.md)**；函数表网页见 `site/sheep-api/index.html`；详见 [MOBILE.md](MOBILE.md)。

`sheep-api` 采用与 Fabric 类似的三层结构：

```text
sheep-loader (Agent)     加载器核心、统一类加载、SpongePowered Mixin、版本适配、数据覆盖、核心 Hook
Mod Mixins               任意 mod 可直接写 @Mixin 修改游戏字节码
sheep-api (mod)          普通 mod，id sheep.api：事件、游戏访问、动作、内容查询、UI API
```

`sheep-api.jar` 由安装器自动复制到 `sheep-mod/sheep-api.jar`，和普通 mod 一样参与依赖解析与加载顺序。使用 API 的 mod 在 `mod.json` 中声明：

```json
"depends": { "sheep.api": ">=0.9.0, <2.0.0" }
```

---

## 1. 加载器入口与 Mixin

### 1.1 `ModInitializer`（`sheep.loader.api`）

```java
public final class MyMod implements sheep.loader.api.ModInitializer {
    @Override
    public void onLoad(sheep.loader.api.LoaderContext ctx) throws Exception {
        ctx.logger().info("loading " + ctx.mod().id());
        ctx.runOnMainThread(() -> { ... });
    }
}
```

`mod.json`：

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

`LoaderContext` 提供：`mod()`、`logger()`、`configDir()`（独立目录 `sheep-mod/.sheep/config/<modId>/`）、`loader()`、`isMainThread()`、`runOnMainThread()`、`isModLoaded(id)`、`modInfo(id)`、`readResource(relativePath)` / `hasResource(relativePath)`（只读本 mod jar/目录内的资源，拒绝前导 `/` 绝对路径与 `..`，避免多个 mod 同名资源冲突）。

- **嵌入代码按需执行（`custom.sheep.embeddedCode`）**：若 `mod.json` 在 `custom.sheep` 中显式声明了 `embeddedCode`（PC `.jar` / Android `.dex`），`ctx.hasEmbeddedCode()` 返回 true；Mod 在需要时调用 `ctx.runEmbeddedCode(args...)` 执行声明的 `entry`/`method` 静态方法（`method(String[])` 或 `method()`，返回方法返回值）。加载器**不会自动执行**；未声明或当前平台缺少对应文件时调用会抛异常。Android Mod 若声明了 `embeddedCode.dex`，还可在 Mod 根目录通过 `android-permissions.json` 声明所需 Android 权限（如 `android.permission.INTERNET`），由加载器启动时检查改包 Manifest 并申请未授予的权限；格式与限制见 [MOD_FORMAT.md](MOD_FORMAT.md) 的 Embedded code 一节。

加载顺序：解析/校验 mod → 把代码 mod 的 jar（含嵌套 JAR）追加到系统类加载器 → 启动 Mixin 并注册所有生效的 Mixin 配置 → 注册复合 Transformer（核心 Hook → Mixin）→ **先注册所有启用 Mod 及其 `LoaderContext`，再按加载顺序执行所有入口类（`main` + 平台键）的 `ModInitializer.onLoad`** → 构建数据/资源覆盖层。

- Mixin 配置和入口类均已注册后才执行入口；Mixin 配置或初始化失败会中止带 mod 启动并写日志（不会半加载运行）。
- `mod.json` 的平台筛选使用 `environment`（`"*"` / `"pc"` / `"android"`）；加载器不再按游戏构建版本过滤 Mod，适配器只用于 Hook 选择与字节码适配。

### 1.2 底层 Mixin mod

不需要依赖 `sheep-api`，在 `mod.json` 里声明 `mixins`，jar 根部放 Mixin 配置：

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

支持 SpongePowered Mixin 0.15.5 + Mixin 0.8.7 的注解（`@Inject`、`@Redirect`、`@ModifyArg`、`@ModifyVariable`、`@Overwrite`、`@Accessor`、`@Invoker` 等）。当前构建的 `AA_Game`、`Game_Calendar`、`MenuManager`、`Game` 等类名未混淆，不需要 refmap。

---

## 2. sheep-api 核心

入口类：`sheep.api.SheepApiMod`。初始化后可使用：

| API | 说明 |
|---|---|
| `SheepApi.events()` | 类型化同步事件总线；`on(type, listener)`、`on(type, priority, listener)`、`on(type, Dispatch.MAIN_THREAD, listener)`、`on(type, priority, dispatch, listener)`、`post(event)`；监听器异常隔离（连续 5 次移除） |
| `SheepApi.scheduler()` | `runOnMainThread(task)`、`submit(Callable)` / `callOnMainThread(Callable)` 返回 `Future`、`runLater(frames, task)`、`repeat(delay, interval, task)`、`runLaterSeconds(seconds, task)`、`repeatSeconds(...)`、`Cancellable.cancel()`、`clear()` |
| `SheepApi.configDir()` / `SheepApi.config(file)` | `sheep.api` 自身配置目录/文件（兼容保留） |
| `SheepApi.configDir(modId)` / `SheepApi.config(modId, file)` | **按 mod 隔离**的配置目录/文件：`sheep-mod/.sheep/config/<modId>/<file>`；`modId` 与 `file` 都会校验路径穿越、绝对路径与路径分隔符 |
| `SheepApi.sheepHome()` | 模组根目录（通常为 `<gameDir>/sheep-mod`） |
| `SheepApi.isMainThread()` | 当前是否为主线程 |
| `SheepApi.ui()` | UI 注册表（见下） |
| `SheepApi.calendar()` | 日历：`turn()`、`day()`、`month()`、`year()`、`hour()`、`gameSpeed()`、`nextDays(int)` |
| `SheepApi.game()` | `GameState`：`inMainMenu()`、`inGame()`、`currentViewId()`、`scenarioId()`、`difficultyId()`、`sandbox()`、`spectatorMode()`、`fogOfWar()`、`playerCivId()` |
| `SheepApi.playerCivilization()` / `civilizations()` / `civilization(id)` | 文明句柄；`Civilization.findByTag(tag)` / `findByName(name)` |
| `SheepApi.provinces()` / `province(id)` | 省份句柄；`Province.ownedBy(civId)` / `controlledBy(civId)` |
| `SheepApi.actions()` | 动作 API，全部返回 `ActionResult`（见 2.3） |
| `SheepApi.hooks()` | 原始核心 Hook 订阅：`on(hook, listener)`、`onCancellable(hook, listener)`、`onAny(listener)`；参数数组在传给监听器前复制 |
| `SheepApi.methodHooks()` | 通用方法级 Hook 注册/索引/能力查询（`MethodHooks`，见 §8.1） |
| `SheepApi.saveData(modId)` | 按存档槽与 mod 隔离的旁车 JSON 数据（`SaveData`，见 §8.3） |
| `SheepApi.mapView()` / `MapView` | 地图相机坐标、缩放、可见范围与地图绘制 Hook（见 §8.5） |
| `SheepApi.editor()` / `ScenarioEditor` | 当前剧本编辑对象读取、自定义页面/入口挂载与编辑器旁车数据（见 §8.6） |
| `SheepApi.ufms()` / `Ufms` | 预留的 UFMS 指令、身份/顺序、时间与快照接口（见 §8.7） |
| `SheepApi.content()` | 内容查询/类型化包装（见 2.5） |
| `SheepApi.armies()` / `armiesOf(id)` / `playerArmies()` | 军队查询；`Army.findByKey(key)` |
| `SheepApi.diplomacy(civId)` / `atWar(a,b)` / `allied(a,b)` / `economy(civId)` | 外交/经济读取 |
| `SheepApi.resources()` | classpath / 覆盖层 / **按 mod 隔离**的资源读取：`readModBytes(modId, path)`、`readModUtf8`、`modResourceExists` |
| `SheepApi.mods()` / `modInfo(id)` / `log()` | 已加载 mod 列表/元数据与日志器 |
| `Localization`（`sheep.api.i18n`） | 程序化翻译注册、locale 查找（优先强制值 → `sheep.locale` → 游戏 `SettingsManager.LANGUAGE_TAG`/`LanguageManager` → JVM locale）与 `{0}` 参数格式化 |
| 语言覆盖（数据层） | mod 的 `lang/*.properties` 按 key 合并到游戏 `game/languages/Bundle*.properties`；格式见 `LANGUAGE_FORMAT.md` |

### 2.1 事件

`EventBus` 默认在触发线程同步执行；`Dispatch.MAIN_THREAD` 会在非主线程触发时把监听器投递到主线程队列。事件对象参数会复制，监听器间不会互相污染。

#### 生命周期与时间

| 事件 | 触发方式 | 线程/说明 |
|---|---|---|
| `LoaderReadyEvent` | sheep-api 初始化完成 | 游戏窗口创建前 |
| `GameReadyEvent` | Mixin `AA_Game.create()V` RETURN | 主线程 |
| `FrameEvent(frame)` | Mixin `AA_Game.render()V` RETURN | 主线程，每帧 |
| `GameShutdownEvent` | Mixin `AA_Game.dispose()V` HEAD | 关闭时 |
| `DateChangedEvent(turn, day, month, year)` | Mixin `Game_Calendar.updateDateNextTurn()V` RETURN | 日期推进后 |
| `MonthChangedEvent(turn)` / `YearChangedEvent(turn)` | Mixin `GameThread.updateNewMonth/Year()V` RETURN | 月度/年度更新后 |
| `TurnEndEvent(days, turn, day, month, year)` | 核心 Hook `Game_Calendar.nextDays` HEAD | 游戏线程，回合推进前 |
| `TurnStartEvent(...)` | 核心 Hook `Game_Calendar.nextDays` RETURN | 游戏线程，回合推进后 |
| `EconomyIncomeEvent(civId, income)` | Mixin `Game.getIncomeFromEconomy(I)F` RETURN | **可写**：`setIncome()` / `multiply()` |
| `SaveGameEvent(before)` / `LoadGameEvent(before)` | 核心 Hook `Save_1` / `loadAction` | 存档/读档前后 |
| `ScenarioLoadedEvent(tag)` / `NewGameStartedEvent(tag, playerCivId)` / `SaveLoadedEvent(tag, playerCivId, saveKey)` | 核心 Hook | 剧本/新游戏/读档完成 |

#### 界面事件

| 事件 | 说明 |
|---|---|
| `ScreenOpenEvent(id)` / `ScreenCloseEvent(id)` | 自定义替换界面激活/退出（主线程） |
| `NativeScreenChangedEvent(viewId, screenId)` | 原生 View ID 变化，未映射时 `screenId=null` |
| `MenuOpenEvent(screen, viewId)` / `MenuCloseEvent(screen, viewId)` | 原生界面切换 |
| `NativeElementClickEvent(rawMenu, rawElement, index, text, type)` | **可取消**：`element()` 返回 `NativeElement`；`cancel()` 阻止原版点击逻辑 |
| `NativeElementRightClickEvent(...)` | **可取消**：原版右键动作前 |
| `NativeElementHoverEvent(rawMenuManager, rawElement, text, type)` | 悬停的原版元素变化时（离开时 `element()==null`） |

#### 可取消（before）事件

实现 `Cancellable`（`isCancelled()` / `cancel()`）；客户端调用 `cancel()` 后核心 Hook 提前返回，阻止游戏原方法执行：

| 事件 | 对应 Hook / 游戏方法 | 字段 |
|---|---|---|
| `WarDeclareEvent` | `DiplomacyManager.declareWar(int,int,boolean,List,boolean)` ENTRY | `attackerCivId()`、`defenderCivId()` |
| `BuildingQueueEvent` | `Province.addBuildingConstruction(int,int)` ENTRY | `provinceId()`、`building()`、`buildingId()` |
| `RecruitEvent` | `Civilization.recruitArmy(ArmyRecruit)` ENTRY | `civId()`、`provinceId()`、`unitId()`、`armyId()` |
| `ArmyMoveEvent` | `Civilization.newMove(int,int,String,int,boolean)` ENTRY | `civId()`、`fromProvinceId()`、`toProvinceId()`、`armyKey()`、`arg4()`、`arg5()` |
| `ProvinceOwnerChangeEvent` | `Province.setCivID_RemoveOldAddNewToCiv(int)` ENTRY | `provinceId()`、`oldCivId()`、`newCivId()` |
| `NativeElementClickEvent` | `Menu.actionElement(int)` ENTRY | 同上 |
| `NativeElementRightClickEvent` | `Menu.actionElementPPM(int)` ENTRY | 同上 |
| `AiDecisionEvent` | `AI_Manager.update_BuildInvest/update_RecruitArmy/update_RecruitGenerals/update_CoresReligion/update_MoveUnits/update_ReorganizeArmiesAtPeace(int)` ENTRY | `civId()`、`decision()`；取消后跳过该 AI 步骤 |
| `PeaceTreatyEvent` | `PeaceTreaty.enforceDemands(boolean)` ENTRY | `treaty()`（`PeaceTreatyView`）、`flag()`；取消后不执行条约 |
| `EventOutcomeEvent` | `EventOption.executeOutcome(int)` ENTRY | `civId()`、`optionName()`、`rawOption()`；取消后跳过该选项结果 |

#### 玩法通知事件

| 事件 | 触发方式 | 字段 |
|---|---|---|
| `WarDeclaredEvent` | `declareWar` 返回 true | `attackerCivId()`、`defenderCivId()` |
| `PeaceMadeEvent` | `whitePeace` 返回 true | `warKey()` |
| `DiplomacyActionEvent` | 外交条约/同盟/通行/保证/附庸 | `action()`、`civA()`、`civB()` |
| `BuildingQueuedEvent` / `BuildingCompletedEvent` | 建造入队成功 / 建筑完成 | `provinceId()`、`building()`、`buildingId()` |
| `BuildingCanceledEvent` | `cancelBuildingConstruction` 成功 | `provinceId()`、`arg1()`、`building()`、`buildingId()` |
| `BuildingDestroyedEvent` | `destroyBuilding` 返回 | `provinceId()`、`building()`、`buildingId()` |
| `RecruitQueuedEvent` | `recruitArmy` 成功 | `civId()`、`provinceId()`、`unitId()`、`armyId()` |
| `ArmyMoveOrderedEvent` | `newMove` 成功 | `civId()`、`fromProvinceId()`、`toProvinceId()`、`armyKey()`、`arg4()`、`arg5()` |
| `ProvinceControllerChangedEvent` | `Province.setOccupiedByCivID(int)` ENTRY | `provinceId()`、`oldCivId()`、`newCivId()` |
| `TechnologyResearchedEvent` | `Civilization.setTechnologyResearched(int,boolean)` RETURN | `civId()`、`techId()`、`researched()` |
| `ResearchChangedEvent` | `Civilization.setActiveTechResearch(int)` RETURN | `civId()`、`techId()` |
| `LoanTakenEvent` | `Civilization.takeLoan()` 成功 | `civId()` |
| `LoanRepaidEvent` | `Civilization.repayLoan(int)` 成功 | `civId()`、`loanIndex()` |
| `BattleStartedEvent` / `BattleEndedEvent` | `Province.startBattle()` ENTRY / `updateArmy_BattleSummary(String)` RETURN | `provinceId()`；结束事件另有 `armyKey()` |
| `SiegeStatusEvent` / `SiegeProgressEvent` | `ProvinceData4.setIsUnderSiege_Just(boolean)` ENTRY / `setSiegeProgress(float)` RETURN | `provinceId()`、`underSiege()` / `progress()` |
| `LawAdoptedEvent` | `LawsManager.adoptReform(int,int,int)` 成功 | `civId()`、`lawId()`、`optionId()` |
| `EventDecisionEvent` | `EventsManager.takeEventDecision(int,int,int,int)` ENTRY | `civId()`、`eventType()`、`eventId()`、`optionIndex()` |
| `EventTriggerEvent` | `Event.runTriggers(int)` RETURN | `eventId()`、`civId()`、`passed()`、`rawEvent()` |
| `AiUpdateEvent` | `AI_Manager.updateAll()` ENTRY | `rawAiManager()`（AI 更新批次开始） |
| `BattleCreatedEvent` | `BattleManager.addBattle(Battle)` ENTRY | `battle()`（`BattleView`：`key()/provinceId()/round()/battleWidth()`）、`rawBattle()` |
| `BattleUpdateEvent` | `Battle.updateBattle()` ENTRY | 同上；每次战斗更新 tick 触发 |
| `GameHookEvent(hook, args)` | 每个核心 Hook 广播 | `hook()`、`args()`（副本）、`arg/ intArg/ longArg/ floatArg/ doubleArg/ booleanArg/ stringArg` |

核心 Hook 名称常量同时提供在 `sheep.api.hook.Hooks` 中；`SheepApi.hooks().onAny` 可观察全部 Hook 与原始参数（参数为副本）。

### 2.2 文明/省份/军队/外交/经济访问

`Civilization`：

- 静态：`find(id)`、`findByTag(tag)`、`findByName(name)`、`all()`（按帧快照）、`player()`
- 基础：`id()`、`name()`、`tag()`、`gold()`、`legacy()`、`manpower()`、`maxManpower()`、`monthlyIncome()`、`monthlyExpenses()`、`armyMaintenance()`、`regiments()`、`provinceCount()`、`provinces()`、`capitalProvinceId()`、`stabilityLost()`、`isAlive()`、`governmentId()`、`diplomacyPoints()`、`regimentsLimit()`、`researchPerMonth()`、`balance()`、`capital()`、`diplomacy()`、`economy()`、`atWarWith()`、`allies()`、`isAtWarWith(id)`、`isAlliedWith(id)`
- 0.9.0 科技/贷款/厌战：`researchedTechnologyCount()`、`hasTechnology(techId)`、`activeResearchId()`、`researchProgress(techId)`、`researchLevel()`、`warWeariness()`、`loansCost()`、`loanCount()`、`loans()`、`loan(index)`（`LoanInfo`）
- 修改：`addGold(float)`、`setGold(float)`、`addManpower(double)`、`setManpower(double)`、`addDiplomacyPoints(float)`、`unwrap()`

`Province`：

- 静态：`find(id)`、`all()`（按帧快照）、`ownedBy(civId)`、`controlledBy(civId)`
- 实例：`id()`、`ownerCivId()`、`occupiedByCivId()`、`wastelandLevel()`、`isWasteland()`、`income()`、`maintenance()`、`population()`、`baseDevelopment()`、`baseGrowthRate()`、`isCapital()`、`buildingsCount()`、`constructionCount()`、`devastation()`、`loot()`、`taxEfficiency()`、`manpowerEfficiency()`、`isUnderSiege()`、`siegeProgress()`、`name()`、`terrainId()`、`resourceId()`、`levelOfPort()`、`isSea()`、`isOccupied()`、`controllerCivId()`、`neighbors()`、`armies()`、`unwrapProvince()`
- 0.9.0 完整数据层：`data()`、`data2()` … `data10()`、`populationData()`、`rawData(index)`（1–10，11 为人口数据，对应 `lProvincesData` … `lProvincesData10`、`lProvincesPopulation`）
- 修改：`setTaxEfficiency(float)`、`setDevastation(float)`、`setLoot(float)`

`Army`：`all()`（按帧快照）、`findByKey(key)`、`inProvince(id)`、`ofCiv(civId)`、`playerArmies()`、`key()`、`civId()`、`provinceId()`、`morale()`、`regiments()`、`inMovement()`、`inBattle()`、`inRetreat()`、`unwrap()`。

`Diplomacy`：`of(civId)`、`relationTo(id)`、`isAtWarWith(id)`、`isAlliedWith(id)`、`haveTruce/haveNonAggressionPact/haveMilitaryAccess/haveGuarantee/haveGuaranteeByCivID/haveDefensivePact/isRival(id)`、`atWarWith()`、`allies()`、`truces()`、`nonAggressionPacts()`、`militaryAccessPartners()`、`guarantees()`、`guaranteedBy()`、`defensivePacts()`、`rivals()`、`improvingRelations()`、`damagingRelations()`、`vassals()`（`VassalInfo`：`civId()/tributeLevel()/manpowerLevel()/canDeclareWar()/libertyDesire()`）、`vassalCivIds()`、`overlordCivId()`、`isVassal()`；静态 `atWar(a,b)`、`allied(a,b)`、`relation(a,b)`。

`Economy`：`of(civId)`、`income()`、`expenses()`、`balance()`、`treasury()`、`armyMaintenance()`、`loansCost()`、`loansCount()`、`loans()`。

所有世界查询（`Civilization.all`、`Province.all`、`Army.all`）使用按帧快照缓存，并在生命周期事件（GameReady/Scenario/NewGame/SaveLoad/Shutdown）自动失效；同一帧内重复调用不会重复反射/分配。

### 2.3 动作 API（0.9.0：`ActionResult`）

`SheepApi.actions()` 所有方法返回 `sheep.api.action.ActionResult`：`ok()`/`isSuccess()`、`action()`、`reason()`、`error()`、`toString()`。失败原因（未知 id、不在主线程、游戏拒绝、方法不存在、底层异常）都会记录到 mod 日志；**仅在主线程调用**，否则返回失败而非破坏游戏状态。

已提供动作：

- 时间：`setGameSpeed(float)`（自动限制在 `GAME_SPEED_MIN..MAX`）、`pauseGame()`、`resumeGame()`、`advanceDays(int)`
- 经济/省份：`addGold/setGold/addManpower`、`setTaxEfficiency/setDevastation/setLoot`、`addBuildingConstruction(provinceId, building, buildingId)`、`cancelBuildingConstruction(provinceId, arg1, building, buildingId)`、`completeBuilding`、`destroyBuilding`、`setProvinceOwner`、`setProvinceController`、`setWasteland`
- 外交：`declareWar`、`makePeace`、`addAlliance/removeAlliance`、`addTruce/removeTruce`、`addNonAggressionPact/removeNonAggressionPact`、`addMilitaryAccess/removeMilitaryAccess`、`addGuarantee/removeGuarantee`、`addVassal/removeVassal`、`setRelation`、`setVassalTributeLevel`、`setVassalManpowerLevel`、`setVassalCanDeclareWar`
- 军事：`recruitArmy(provinceId, unitId, armyId, toArmyKey)`、`moveArmy(civId, from, to, armyKey, arg4, arg5)` / `moveArmy(armyKey, toProvinceId)`、`disbandArmy(armyKey)`、`cancelAllRecruits(civId)`、`moveCapital`
- 内政/科技/贷款：`setGovernmentId`、`setStabilityLost`、`setActiveResearch(civId, techId)`、`takeLoan(civId)`、`repayLoan(civId, loanIndex)`、`setWarWeariness(civId, value)`

### 2.4 Raw 任意访问与通用 Hook

```java
Object gameThread = Raw.gameThread();
boolean playing = (Boolean) Raw.get(gameThread, "play");
Raw.set(gameThread, "play", Boolean.FALSE);

Object val = Raw.callStatic(Raw.CALENDAR, "getCurrentDate");
Object recruit = Raw.create("aoc.kingdoms.lukasz.map.army.ArmyRecruit", 1, 2, 3, "");

Hooks.Subscription sub = SheepApi.hooks().onAny((hook, args) -> { ... });
Hooks.Subscription cancel = SheepApi.hooks().onCancellable(Hooks.WAR_DECLARE_BEFORE, (hook, args) -> {
    return true; // 取消宣战
});
```

- `Raw` 失败时抛出带目标/参数的 `IllegalStateException`；容错使用 `getStaticSafe`、`callStaticSafe`、`callSafe`。
- `Raw` 与 `GameReflect` 自动查找父类成员，支持基本类型/包装类型参数匹配。
- `GameHookEvent` 自动广播每个核心 Hook；`args()` 与 `Hooks` 监听器收到的数组均为副本。

### 2.5 类型化内容查询

`SheepApi.content()`（`ContentLookup`）：

- 原始表：`buildings()`、`technologies()`、`events()`、`eventsScenario()`、`eventsGlobal()`、`eventsSiege()`、`eventsGlobalScenario()`、`eventsSiegeScenario()`、`civilizations()`、`provinces()`、`provinceData()`…`provinceData10()`、`provincePopulation()`、`laws()`、`unitTypes()`、`armiesRaw()`、`governmentsRaw()`、`religionsRaw()`、`scenariosRaw()`、通用 `list(className, field)` / `map` / `object` / `field` / `call`。
- 类型化包装与按 id/标签查询：
  - `buildingTypes()` / `buildingById(int)` → `BuildingType`（`id()`, `name()`, `names()`, `groupId()`, `costGold()`, `maintenanceCost()`, `constructionTime()`, `requiredTechIds()`, `requiredGovernmentId()`, `requiredReligionId()`, `raw()`）
  - `technologyTypes()` / `technologyById(int)` → `TechnologyType`（`index()`, `gameId()`, `name()`, `researchCost()`, `requiredTech()`, `requiredTech2()`, `repeatable()`, `unlocksNukes()`）
  - `eventDefinitions()` / `eventById(String)` → `EventDefinition`（`id()`, `title()`, `description()`, `missionDescription()`, `popUp()`, `onceOnly()`, `showInMissions()`, `options()`）
  - `governments()` / `governmentById(int)` → `GovernmentType`（`id()`, `name()`, `extraTag()`, `groupId()`, `requiredTechnology()`, `tribal()`, `cityState()`）
  - `religions()` / `religionById(int)` → `ReligionType`（`id()`, `name()`, `icon()`, `groupId()`, `tribal()`）
  - `lawTypes()` / `lawById(int)` → `LawType`（`id()`, `title()`, `lawNames()`）
  - `unitTypeList()` / `unitTypeById(int)` → `UnitType`；`armyTypes()` / `armyType(group, index)` → `ArmyType`（`name()`, `imageId()`, `unitLevel()`, `attack()`, `defense()`, `movementSpeed()`, `cost()`, `maintenanceCost()`, `recruitmentTime()`, `requiredTechId()`）
  - `scenarios()` / `scenarioByTag(String)` → `ScenarioInfo`（`tag()`, `name()`, `author()`, `civs()`, `age()`, `year()`, `month()`, `day()`, `campaign()`）
- 所有包装类都继承 `ContentObject`：`raw()`、`field(name)`、`intField`、`floatField`、`doubleField`、`booleanField`、`stringField`、`call`、`callSafe`，可用于读取未直接暴露的字段。

---

## 3. UI API（`sheep.api.ui`）

基于游戏自带的 libGDX Scene2D（Steam 构建为 1.10.0，2024 构建为 1.13.0；API 以 1.10.0 为编译基线）；逻辑视口 **1920×1080**（`FitViewport`）。

### 3.1 HUD / 叠加层 / 模态层

- `UiLayer`：`HUD` → `WINDOW` → `MODAL` → `TOOLTIP` → `DEBUG`。
- `addOverlay(id, layer, UiOverlay)`、`removeOverlay(id)`、`hasOverlay(id)`、`overlayIds()`；存在 `MODAL` 层 overlay 时阻断原版输入。
- `UiKit` 控件：`label`、`mutedLabel`、`title`、`button`、`column`、`panel`、`textField`、`checkBox`、`progressBar`、`slider`、`selectBox`、`scrollPane`、`window`、`skin`、`theme`、`color`。
- 对话框：`showModalDialog(title, message, okText, onOk)`、`showConfirmDialog(title, message, okText, cancelText, onOk, onCancel)`、`showInputDialog(title, message, initialText, hint, okText, Consumer<String> onSubmit)`，均返回 overlay id。
- `toast(message)` / `toast(message, frames)` 自动消失提示。
- `UiTheme` 颜色/内边距/字体：`background`、`panel`、`panelBorder`、`text`、`mutedText`、`accent`、`button`、`buttonHover`、`buttonPressed`、`danger`、`pad`、`fontPath`、`fontSize`、`useDefaultCjkFont(size)`、`useFont(path,size)`（在首次 UI 帧前设置生效）。
- `FontManager`：`loadFont`、`loadFontHandle`、`loadDefaultCjkFont`、`loadClasspathFont`（缓存命中不再泄漏流）。

### 3.2 整屏替换与完整 ScreenIds

- `Ui.screens()`：`replace(ScreenId, UiScreenFactory|UiScreen)`、`restore(id)`、`isReplaced(id)`。
- `ScreenIds` 现已映射 **Steam `MenuManager` 的全部 165 个公共 int 视图字段**，并提供 `ScreenIds.byNativeField("FIELD")` 动态查询；旧 2024 构建缺失的新字段在运行时会被安全忽略。
- 替换屏幕激活时 Mixin 压制原版绘制/输入；`UiScreen.captureAllInput()` 控制是否捕获全部输入；取消替换后原版界面恢复。

### 3.3 原版 UI 安全桥接

- `NativeUi.currentScreen()`、`activeMenus()`、`topMenu()`、`allElements()`。
- **安全修改队列（0.9.0）**：`NativeUi.enqueue(Runnable)` 把对原生菜单/元素的修改延迟到下一帧边界（主线程）执行，避免在原版绘制/迭代期间修改列表；`NativeUi.queuedMutations()` 查看待执行数量。建议所有 `NativeMenu.add/remove/clear`、元素文本/布局修改都放进 `enqueue`。
- `NativeMenu`：`unwrap()`、`isVisible()/setVisible()`、`size()`、`element(i)`、`elements()`、`set(i, raw)`、`add(raw)`、`remove(i)`、`clear()`。
- `NativeElement`：`unwrap()`、`type()`、`x/y/width/height`、`setPosition`、`setSize`、`isVisible/setVisible`、`isClickable/setClickable`、`text/setText`、`textToDraw()`、`setText2`、`isHovered`、`current/setCurrent`、`checkboxState/setCheckboxState`、`click()`、`rightClick()`、`value1/value2`、`setMin/setMax/updateSlider`、`updateHovered()`、`rawField/setRawField/hasNativeMethod`。
- 类型化包装：`NativeElement.wrap(raw)` 返回 `NativeButton`（`isCheckboxButton()`, `setCheckbox(boolean)`）、`NativeText`（`textToDraw()`）、`NativeSlider`（`value1/value2`、`setMin/setMax/updateSlider`）。
- 事件：`NativeElementClickEvent`（可取消）、`NativeElementRightClickEvent`（可取消）、`NativeElementHoverEvent`。
- **原生菜单按钮注入（0.9.0）**：
  - 持久注册：`NativeUi.Registration reg = NativeUi.addButton(ScreenIds.MAIN_MENU, "mymod.menu", "My Button", x, y, width, height, () -> { ... });`；该按钮由 ASM 在运行时生成的 `Button` 子类实现，在目标原生界面打开时通过 `NativeUi.enqueue` 注入到顶层原生菜单；`reg.close()` / `NativeUi.removeButton(id)` 取消注册并从当前菜单移除。
  - 手动注入：`NativeMenu menu = NativeUi.topMenu(); menu.addButton("My Button", x, y, width, height, () -> {...});`（主线程调用；或在 `NativeUi.enqueue(...)` 里调用）。
  - 坐标/尺寸使用游戏原生菜单像素空间；默认字体取 `CFG.FONT_BOLD`、高度取 `CFG.BUTTON_HEIGHT`（宽度/高度传 0 或负数时使用默认值）。回调在主线程执行。

### 3.4 快捷键、主菜单按钮与 Mod 设置页（0.9.0）

```java
// 全局快捷键（主线程触发；使用 com.badlogic.gdx.Input.Keys 常量）
Ui.keybindings().bind(Input.Keys.F8, () -> Ui.toast("F8 pressed"));
Keybindings.Binding binding = Ui.keybindings().bind("mymod.toggleHud", Input.Keys.F9, () -> { ... });
binding.close();

// 主菜单工具栏按钮（仅在原版主菜单显示）
Ui.menuButtons().add("mymod.about", "My Mod", () -> Ui.toast("Hello from My Mod"));

// Mod 设置页：自动出现在主菜单工具栏的 “Mod Settings” 中心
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
Ui.settings().open(); // 直接打开设置中心（主线程）
```

- `Keybindings`：`bind(keyCode, action)`、`bind(id, keyCode, action)`、`unbind(keyCode)`、`unbind(id)`、`clear()`、`boundKeys()`。
- `MenuButtons`：`add(id, label, onClick)`、`remove(id)`、`ids()`；返回可关闭订阅。
- `ModSettings`：`register(modId, title, SettingsPage)`、`unregister(modId)`、`modIds()`、`open()`；页面关闭/替换时调用 `SettingsPage.dispose()`。

### 3.5 游戏内 Mod 管理器（0.9.0）

- 按 **F10**，或点击主菜单左下 `Sheep` 工具栏中的 **Mod Manager** 按钮，或调用 `SheepApi.ui().openModManager()` 打开内置管理面板。
- 面板显示加载器/API/适配器版本、`sheep-mod` 路径、当前已安装 mod（id、版本、名称、来源包、loaded 状态）以及 `latest.log` 最近日志。
- 可直接勾选/取消 mod（`sheep.api` 锁定启用）；更改写入 `sheep-mod/config.json` 的 `disabled` 数组并保留 `order` 与其他键，**下次启动生效**。`Ui.closeModManager()` / `Ui.isModManagerOpen()` 可程序化控制。
- 主菜单 `Sheep` 工具栏始终存在内置 Mod Manager 按钮，并附带已注册的 `Ui.menuButtons()` 与 `Ui.settings()` 入口。
- 0.9.0 增强：每个 mod 带 **Up/Dn** 按钮调整加载顺序（写入 `config.json.order`）；日志区带筛选框（按文本过滤 `latest.log`）；**Self-Test** 运行内置自测并写 `.sheep/reports/selftest-report.json`；**Reload Data** / **Reload Scripts** 热重载 overlay 与脚本/规则（开发模式 `SHEEP_DEV=1` 还绑定 F11/F12）。
- `SheepApi` 新增：`runSelfTest()`、`reloadData()`、`reloadScripts()`、`reloadRules()`、`isDevMode()`；`LoaderContext` 新增 `reloadData()` / `isDevMode()`（默认实现，兼容旧加载器）。

---

### 3.6 脚本 Mod（JavaScript，0.9.0）

- 在 `mod.json` 的 `custom.sheep.scripts` 中声明 `["scripts/main.js"]`（路径相对 mod 根目录），脚本文件放在 mod 的 `scripts/` 目录；`sheep-api` 在初始化时（早于 `LoaderReadyEvent`）用 JRE 8 的 Nashorn 加载它们（手机端不支持 scripts）。
- 脚本内绑定 `Sheep` 门面：`Sheep.on(eventName, fn)`、`onHook`、`onCancellableHook`、`scheduleFrames/Seconds`、`repeatFrames/Seconds`、`config`、`actions()`、`content()`、`ui()`、`playerCivilization()` 等；支持全部类型化事件名与取消 `e.cancel()`。
- 脚本 `scripts/` 不计入 overlay 目标；脚本加载/监听器异常写入 `[script:<modId>:<file>]` 日志并禁用该脚本，不影响普通 mod。
- 完整说明、事件名列表与示例见 [SCRIPTING.md](SCRIPTING.md)，源码示例位于仓库 `examples/example-script-mod/`（发布包不包含）。
- 0.9.0：没有脚本 mod 时不启动 JS 引擎（懒加载）；`custom.sheep.scriptSandbox: true` 启用 Nashorn ClassFilter 白名单沙箱；`SheepApi.reloadScripts()` 热重载脚本（旧监听器被释放）。监听器抛异常会禁用该脚本并从 loaded/active 中移除。
- **声明式 JSON 规则（0.9.0）**：`mod.json` 的 `custom.sheep.rules`（如 `["rules/main.json"]`）由 `RuleEngine` 加载，支持事件名、字段条件（`eq/ne/gt/gte/lt/lte/contains/in/truthy`）、`chance`、`cancel` 以及 `addGold/setRelation/declareWar/toast/log` 等动作；格式见 [RULES.md](RULES.md)，源码示例 `examples/example-rules-mod/`。

---

## 4. 配置、资源、本地化

- **每 mod 独立配置**：`SheepApi.config(modId, "config.json")` 或 `ModConfig.load(ctx.configDir(), "config.json")`；`ModConfig` 支持 `getString/getInt/getLong/getDouble/getBoolean/set/save/trySave`。`save()` 现在在 I/O 失败时抛出 `IllegalStateException`（`trySave()` 返回 false），不再静默丢失配置。
- **每 mod 资源**：`ctx.readResource(path)`（`LoaderContext`）或 `SheepApi.resources().readModBytes(modId, path)` / `readModUtf8` / `modResourceExists`；拒绝绝对路径与 `..`。旧的 classpath 读取接口仍保留，但多 mod 同名资源请用按 mod 接口。
- **本地化**：`Localization.currentLocale()` 自动识别游戏当前语言（`SettingsManager.LANGUAGE_TAG` / 游戏 `LanguageManager` 的 bundle locale），可用 `setLocale` 或 `-Dsheep.locale` 覆盖；`register(locale,key,value)`、`registerAll(locale,map)`、`format(key,args...)`。
- **文本格式**：`TextFormat.number(double)` 固定使用 `Locale.ROOT` 与 ThreadLocal `DecimalFormat`；`compact(double)` 保持稳定。

---

## 5. 示例 mod 与文档

- 发布包**不包含**示例/测试 mod，安装器也不会安装它们；以下示例仅位于源码仓库的 `examples/` 模块中，供开发和测试自行构建：
  - `examples/example-code-mod`（依赖 `sheep.api`）：使用每 mod 独立 `config.json`、记录生命周期/经济/可取消宣战事件、添加自定义 HUD overlay；设置 `SHEEP_EXAMPLE_CUSTOM_MENU=1` 时启用实验性自定义主菜单替换。
  - `examples/example-mixin-mod`（不依赖 `sheep.api`）：纯 Mixin mod。
  - `examples/example-data-mod`：覆盖层 JSON 补丁示例。
- 常见任务代码片段见 [API_COOKBOOK.md](API_COOKBOOK.md)。

---

## 6. 离线校验

- `HookTransformerTest` 对三个支持构建（2024-10-21 / 2024-10-25 的 `aoh3.exe` 与 2026-12-19 Steam `game.jar`）的 **22 个目标类**执行 ASM 变换并用 `CheckClassAdapter` 校验。
- `AdapterGeneratorTest` 校验三个构建的 **22 个目标类 / 67 条 Hook** 全部命中。
- `GameContractTest` 使用 ASM 读取三个构建的 class 文件，校验 API 硬编码的所有类/字段/方法签名存在（含 `ScreenIds` 全字段、内容表类、Diplomacy/Vassal、科技/贷款、战斗/围城/法案/事件决策等）。
- 以上为离线静态校验（**不自动启动游戏**）；实机验证记录见 [TESTING.md](TESTING.md)，仍可按详细清单继续回归。
- `sheep-installer.jar report`（或 GUI“导出诊断包”）生成包含环境/状态/doctor/overlay/mod 清单/日志尾部/适配器摘要的诊断 zip；0.9.0 起还包含 `workshop.txt`、恢复状态（`recovery.json`/`recovery-needed`）、备份状态与 `reports/selftest-report.json`。`preflight` 做 overlay 干跑、加载顺序冲突与 JSON 覆盖结果语法检查，并输出 OverlayEngine 诊断。
- 0.9.0 工具链：`new-mod`、`install-mod`、`registry-install`、`import-workshop`、`keygen`、`sign-mod`、`verify-mod`、`portable`、`rollback`。详见 [USAGE.md](USAGE.md) 与 [BUILDING.md](BUILDING.md)。

## 7. 已知限制

- `Actions` 与部分 getter 仍通过反射调用游戏方法；游戏更新导致签名变化时需更新适配器或 API，`GameContractTest` 会提前发现签名漂移。
- 事件目前覆盖生命周期、时间、经济、外交、建造、招兵、移动、省份归属/控制、科技、贷款、战斗创建/更新/起止、围城状态/进度、法案、事件决策/触发/结果、AI 更新与 6 类 AI 决策步骤、和平条约执行前；战斗兵种内部伤害结算、更多 AI 子决策、事件条件逐项求值等仍可通过 Mixin/后续 Hook 扩展。
- 原生 UI 设置页仍是自定义 Scene2D 工具栏/设置中心；原生按钮注入已支持 `Button` 子类（`NativeUi.addButton` / `NativeMenu.addButton`），其他原生控件（复选框/滑块/输入框）仍建议用自定义 Scene2D overlay 或通过 Mixin 扩展。原生元素操作仍建议通过 `NativeUi.enqueue` 在主线程帧边界执行。
- 热重载为数据/语言 overlay、脚本与声明式规则级别（`reloadData`/`reloadScripts`）；Java 类字节码与 Mixin 不支持运行时热替换，需要重启游戏。

---

## 8. 扩展 API（0.9.6）

### 8.1 通用方法级 Hook（`sheep.api.hook`）

`SheepApi.methodHooks()` 返回 `MethodHooks`，用描述符定位游戏方法，不再为每个目标单独写 Mixin：

```java
// 选择器支持 owner#name(descriptor)，也支持索引/注册过的稳定 id
HookRegistration reg =
    SheepApi.methodHooks().on(
        "aoc.kingdoms.lukasz.jakowski.Game_Calendar#nextDays(I)V",
        new MethodHook() {
            @Override public void before(MethodHookContext ctx) {
                int days = ((Number) ctx.arg(0)).intValue();
                ctx.setArg(0, days + 1);              // 修改参数
                if (days < 0) ctx.skipOriginal();      // void 方法跳过原实现
            }
            @Override public void after(MethodHookContext ctx) {
                // ctx.returnValue() / ctx.setReturnValue(...)
            }
        });
reg.close();

// 按稳定 id + 缺失时降级（返回 null 而非抛异常）
MethodHooks.INSTANCE.registerAlias("calendar.nextDays",
        "aoc.kingdoms.lukasz.jakowski.Game_Calendar#nextDays(I)V");
HookRegistration r = MethodHooks.INSTANCE.onIfAvailable("calendar.nextDays",
        ctx -> { /* 参数/返回值修改或观察 */ });
```

- `MethodHooks.registerMethod(MethodInfo)` / `registerMethods` / `loadIndexJson(String)` / `loadIndexFile(Path)` 加载方法索引；`SheepApiRuntime` 启动时自动读取 `sheep-mod/.sheep/method-index.json`。
- `MethodHookContext`：`phase()/isBefore()/isAfter()`、`method()`、`self()`（实例方法接收者）、`args()/arg(i)/setArg(i,v)`（自动按描述符类型转换）、`returnValue()/setReturnValue(v)`、`skipOriginal()`、`skipWith(v)`。
- 优先级高的先执行，同优先级按注册顺序；监听器异常被隔离并计入 `MethodHooks.errorCount()/lastError()/diagnostics()`；`onIfAvailable` 在方法未知或不可 Hook 时返回 null。
- `MethodInfo` / `HookOperation` 提供 `isHookable()`、`capabilities()`、`supports(BEFORE/AFTER/MODIFY_ARGS/MODIFY_RETURN/SKIP_ORIGINAL/SELF_REFERENCE/ERROR_CALLBACK)`；`query()` / `methods()` 可枚举已登记方法。
- **PC**：`GenericMethodHookTransformer` 在 Agent 阶段为已注册 Hook 的方法生成 wrapper（支持 primitive/wide/实例/private/static、改参、改返回值、跳过原方法）；修改了 Hook 集合后需重启游戏。`Save_1` 抛异常时会触发 `GameHooks.SAVE_FAILED`（参数：`Throwable, saveKey`），再映射到 `SaveDataEvent.SAVE_FAILURE`。
- **Android**：ART 不能在运行时修改游戏类，因此通用 Hook 必须在改包阶段把目标方法写入 wrapper。`sheep-mobile-patcher` 支持 `--hook owner#method(descriptor)`（可重复）、`--hook-file hooks.json`、`--hook-all-hookable`；wrapper 生成走 smali 并调用 `MobileHooks.isMethodHooked/beforeMethod/afterMethod`，运行时继续由同一份 `MethodHooks` 分发，无需修改 Loader Java 代码。
- `Save_1` 的异常路径在 PC 字节码和 Android smali wrapper 中均捕获后重新抛出，原异常不会丢失。

### 8.2 原生对象访问（`sheep.api.game`）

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

- `GameObject.of(raw)`：`raw()/unwrap()`、`get/getSafe/set/trySet`、`call/callSafe`、`fieldNames()/methodNames()`、`isValid()`。
- `GameObjects`：`of`、`wrapAll`、`listStatic`、`listField`、`mapValues`、`query`（静态列表/列表过滤）、`find`、`civilizations()`、`provinces()`、`armies()`、`refreshWorld()`。
- `GameTasks`（`sheep.api.core`）：`isMainThread()`、`requireMainThread()`、`runOnMainThread(Runnable)`、`submit(Callable)`、`callOnMainThread(Callable)`、`runLaterSeconds`、`repeatSeconds`；`SheepApi.refreshWorld()` 等价于 `WorldCache.invalidate()`，批量修改世界对象后调用。
- 反射访问仍建议用类型化 API/Raw 写入前校验；Android 侧与 PC 使用同一套类，实际可写字段受游戏/ART 限制。

### 8.3 存档扩展（`sheep.api.save`）

```java
SaveData data = SheepApi.saveData(ctx.mod().id());
int pending = data.getInt("pending_event", 0);
data.set("pending_event", pending + 1).flush();

// 存读档生命周期
SheepApi.events().on(SaveDataEvent.class, e -> {
    if (e.isSaveFailure()) log("save failed: " + e.errorMessage() + " slot=" + e.slotKey());
});
```

- 旁车文件路径：`sheep-mod/.sheep/save-data/<slot>/<modId>.json`，按存档槽 + mod 隔离；不直接改游戏原版存档二进制；mod 禁用后文件保留，重新启用/读档可恢复。
- `SaveData`：`snapshot()/keys()/containsKey/get/getString/getInt/getLong/getDouble/getBoolean/set/remove/clear/isDirty/flush/tryFlush/reload/deleteCurrentSlot/loadedSlot()`；原子写入（临时文件 + rename）。
- 生命周期事件：`SaveDataEvent.Stage.BEFORE_SAVE / SAVE_SUCCESS / SAVE_FAILURE / LOAD_COMPLETE`，字段 `stage()/modId()/slotKey()/error()/errorMessage()` 与 `isSaveFailure()` 等判断。
- 原版 `Save_1` 成功/失败：成功触发 `SAVE_AFTER` 并 flush 旁车；旁车写入失败触发 `SAVE_FAILURE`；原版 `Save_1` 抛异常由 wrapper 捕获触发 `GameHooks.SAVE_FAILED` → `SaveDataEvent.SAVE_FAILURE`，然后继续抛出原异常。
- 当前槽可通过存档事件参数更新；测试/特殊场景可使用 `SaveDataStore.setCurrentSlot(key)`（内部按文件名规则规范化）。

### 8.4 UI 接管：输入拦截（`sheep.api.ui`）

```java
UiInput.Registration reg = SheepApi.ui().input().register(100, new UiInput.InputInterceptor() {
    @Override public boolean keyDown(int keycode) {
        return keycode == Input.Keys.F8; // 消费后不再传给自定义 Stage/游戏
    }
    @Override public boolean touchDown(float screenX, float screenY, int pointer, int button) {
        return false;
    }
});
reg.close();
```

- `SheepApi.ui().input()` / `UiInput.INSTANCE`：`register(priority, interceptor)`、`clear()`，返回可 `close()` 的注册；优先级高先执行，同优先级保持注册顺序。
- 拦截器方法：`keyDown/keyUp/keyTyped/touchDown/touchUp/touchDragged/touchCancelled/mouseMoved/scrolled`；返回 `true` 消费事件并终止后续传播；异常被隔离并记录 `[sheep-ui]`。
- 拦截器运行在自定义 UI Stage 与原版输入之前；原生菜单读写仍通过 `NativeUi`/`NativeMenu`/`NativeElement`（见 §3.3，建议 `NativeUi.enqueue` 帧边界修改）。

### 8.5 地图相机、坐标与缩放（`MapView`）

```java
MapView map = SheepApi.mapView();
float sx = map.provinceCenterToScreenX(42, 1f);
float sy = map.provinceCenterToScreenY(42, 1f);
map.centerOnProvince(42);
map.setZoom(1.25f);
float[] bounds = map.visibleViewBounds(); // [minX, minY, maxX, maxY] 或 null
HookRegistration draw = map.onDrawAfter(() -> { /* 地图绘制后绘制自定义内容 */ });
```

- 读取：`screenToViewX/Y(screenX,screenY[,height])`、`mapToScreenX/Y`、`viewToScreenX/Y`、`provinceCenterToScreenX/Y`、`cameraAngle()`、`cameraHeight()`、`cameraNearMagnification()`、`cameraTilted()`、`cameraMatrix()`（`Matrix4.val` 副本或 null）、`visibleViewBounds()`。
- 地图位置/缩放：`mapX()/mapY()`、`setMapPosition(x,y)`、`centerOnProvince(id)`、`setMapMovementDisabled(bool)`、`isMapMovementDisabled()`、`zoom()`、`setZoom(scale)`、`scrollZoom(steps)`、`isZoomEnabled()/setZoomEnabled(bool)`、`minZoom()/maxZoom()`。
- 绘制 Hook：`onDrawBefore(Runnable)` / `onDrawAfter(Runnable)` 挂在 `Map.drawMap(SpriteBatch)`，`onDrawBorderBefore(Runnable)` 挂在 `Map.drawMapBorder(SpriteBatch)`；通过通用 `MethodHooks`，缺失时返回 null。
- 旧 2024 构建不含 `MapCamera` 时，坐标/相机方法返回 `NaN` / `null` / 安全默认值，不抛异常；新构建（Steam 2026-12-19）完整支持。3D 渲染扩展保留 `cameraMatrix()` 与通用方法 Hook（如 `MapCamera`/`RendererGame` 的 `draw*` 方法）作为接入点。

### 8.6 剧本编辑器接口（`sheep.api.editor`）

```java
ScenarioEditor editor = SheepApi.editor();
if (editor.isEditingScenario()) {
    ScenarioInfo info = editor.scenario();       // Name/Author/Civs/Age/Year/... 读写走 ContentObject
    GameObject details = editor.details();      // 原始 MapScenarios$Details 的通用读写句柄
    String tag = editor.scenarioTag();
    boolean campaign = editor.isCampaign();
}
// 挂自定义页面 + 编辑器画面入口按钮
ScenarioEditor.PageRegistration page = editor.addPage("com.example.mod", "helper", "Helper Page", overlay);
ScenarioEditor.EntryRegistration entry = editor.addEntry("com.example.mod", "helper",
        ScreenIds.SCENARIO_SETTINGS, "Helper", 20, 20, 160, 36);
// 或 editor.addEntryToEditorScreens(...) 挂到所有 editor_/scenario_ 画面
// 需要整屏替换时：editor.replaceScreen(screenId, factory) / editor.restoreScreen(screenId)

// 按 mod + 剧本隔离的编辑器旁车数据
EditorData data = SheepApi.editor().data("com.example.mod"); // 当前 scenarioTag，缺失时为 default
data.set("selectedProvince", 12).save();                     // .sheep/editor-data/<modId>/<scenarioTag>.json
data.copyTo("other_scenario");                               // 复制到另一剧本
data.exportTo(Paths.get("backup.json"));                     // 导出
data.importFrom(Paths.get("backup.json"));                   // 导入（需 save() 写入）

page.close();  // 同时关闭已打开页面并移除入口
```

- 当前编辑对象：`isEditingScenario()`、`isEditorScreenActive()`、`isMapEditor()`、`isEditorScreen(ScreenId)`、`editorScreens()`、`scenarioTag()`、`isCampaign()`、`scenario()`、`details()`、`activeProvinceId()`、`hoveredProvinceId()`。
- `addPage(modId, pageId, title, UiOverlay)` 以 MODAL overlay 打开自定义页；`openPage/closePage/isPageOpen`；`addEntry(...)` 附着到指定原生画面并在点击时打开页面；`replaceScreen/restoreScreen` 转发到 `Ui.screens()`。
- `EditorData` 与 `SaveData` 相同的数据访问方法，另有 `save()/trySave()/reload()/load(tag)/copyTo(tag)/exportTo(Path)/importFrom(Path)/delete()`；路径 `<sheepHome>/.sheep/editor-data/<modId>/<scenarioTag>.json`，自动拒绝路径穿越。
- 编辑器读取依赖真实游戏 `MapScenarios.scenarioEditorDetails`、`sActiveScenarioTag`、`scenarioEditor_isCampaign` 与 `Game` 当前省份字段；无游戏类/非编辑器环境下安全返回 null/空/`-1`。

### 8.7 UFMS 预留接口（`sheep.api.ufms`，仅接口预留）

```java
Ufms ufms = SheepApi.ufms();
UfmsCommands.Registration cmd = ufms.commands().register("sheep.ping", "health check",
        ctx -> { ctx.reply("pong " + ctx.actor().name()); return null; });
UfmsCommands.CommandResult result = ufms.commands().dispatch("/sheep.ping");
UfmsParticipant me = ufms.identity().local();
int order = ufms.identity().orderOf("local");
UfmsResult pause = ufms.time().pause();
UfmsSnapshots.Snapshot snap = ufms.snapshots().capture("before_turn");
// 默认 restore 返回 unsupported；未来协议通过 Ufms.setProvider(...) 接管
```

- 指令：`register(name[, aliases, description], handler)` 返回可关闭注册；`has/unregister/names/description`；`intercept(interceptor)` 注册前置拦截器（返回非 null 结果即消费/取消命令）；`dispatch(line)` / `dispatch(actor, line)` 解析 `/` 前缀与空白参数，未知命令返回 `handled=false`，handler 异常返回 `failure`，每个 `CommandContext` 带 `actor()/command()/args()/rawLine()/reply()`。
- 身份与顺序：`UfmsParticipant(id, name, civId, order, host, local)`；`UfmsIdentity.all()/local()/isHost()/byId/byCivId/byName/orderOf`。默认单机回退为 `id="local"` + 当前玩家文明；安装 `UfmsProvider` 后由会话层提供真实玩家列表与顺序。
- 时间：`UfmsTime.pause()/resume()/setSpeed(float)/advanceDays(int)/advanceTurns(int)/isPaused()/speed()`；本地回退复用 `Actions.pauseGame/resumeGame/setGameSpeed/advanceDays`；`advanceTurns` 需 `UfmsProvider.advanceTurns`（否则 unsupported）。
- 快照：`UfmsSnapshots.capture([label[, metadata]])` 目前仅记录回合/日期/剧本/玩家文明/文明/省份/军队数量与自定义 metadata，并保留 `last()`；`restore(snapshot)` 仅在 `UfmsProvider.supportsSnapshotRestore()` 为 true 时调用 provider，否则返回 unsupported。完整世界状态序列化/恢复留给后续 UFMS 实现。
- `UfmsProvider` 为可替换扩展点：`participants()`、`pause/resume/setSpeed/advanceDays/advanceTurns`（返回 null 则回退本地）、`supportsSnapshotRestore()/restoreSnapshot`。`Ufms.INSTANCE` 可通过 `SheepApi.ufms()` 获取，`setProvider/clearProviderForTests/status()` 可用于接入与诊断。

### 8.8 版本索引与差异工具（Android）

```bash
# 导出完整 class/method/field 与方法能力索引（schema 1）
java -jar sheep-mobile-patcher.jar index-apk game.apk -o index.json
# 比较两个 APK 索引（新增/移除/变更的方法与字段）
java -jar sheep-mobile-patcher.jar diff-index old.json new.json
# 改包时附加通用方法 Hook（定位信息用 owner#method(descriptor)）
java -jar sheep-mobile-patcher.jar patch game.apk -o patched.apk \
  --hook 'aoc.kingdoms.lukasz.jakowski.Game_Calendar#nextDays(I)V' \
  --hook-file hooks.json
```

- 索引 JSON 样例：`{"schema":1,"kind":"android-apk","package":"...","versionName":"...","versionCode":...,"classes":[{"name":"owner/Internal","methods":[{"name":"foo","desc":"(I)V","key":"owner/Internal#foo(I)V","static":false,"hookable":true,"capabilities":["BEFORE",...]}],"fields":[...]}]}`。
- `--hook-file` 接受字符串数组、`{"hooks":["owner#method(desc)"]}`，或索引 JSON；索引模式下默认只选择带 `"hook": true` 的方法，配合 `--hook-all-hookable` 可按索引中的 `"hookable": true` 批量生成 wrapper。
- Android 端通用 wrapper 由 `GenericSmaliPatcher` 在改包时写入，运行时通过 `MobileHooks` → `MethodHookBridge` 分发到 `MethodHooks`；`index-apk` 同时输出 PairIP/包信息、Hook 能力与字段列表，`diff-index` 用于游戏更新后快速发现方法签名漂移。

### 8.9 原生结算 Hook 事件目录（0.9.6 追加，版本号不变）

`SettlementHooks` 在 `SheepApiRuntime` 初始化时把 30 个原生方法入口注册为通用 `MethodHooks`，并将每次调用转换为类型化事件 + 原始 Hook 事件（`args[0]` 即事件对象）。目录可通过 `SheepApi.settlementCatalog()` / `SettlementCatalog.all()` 枚举，每个 `Entry` 提供 `id()/category()/selector()/beforeHook()/afterHook()/eventType()/eventName()/description()/cancellable()`。

| 类别 | 事件类 / 脚本事件名 | 目录 ID | 覆盖的原生入口 |
|---|---|---|---|
| 经济 | `EconomySettlementEvent` / `economysettlement` | `economy.global.total_income`、`economy.global.gold`、`economy.civ.total_income`、`economy.civ.province_income`、`economy.civ.income` | `GameThread.updateTotalIncomePerMonth/updateGold`、`Civilization.updateTotalIncomePerMonth/updateProvincesIncomeAndExpenses/updateIncome` |
| 财政 | `FinanceSettlementEvent` / `financesettlement` | `finance.global.gold_second`、`finance.global.army_maintenance`、`finance.global.loans`、`finance.global.legacy`、`finance.civ.army_maintenance`、`finance.civ.loans`、`finance.civ.legacy`、`finance.civ.manpower`、`finance.civ.diplomacy` | `GameThread.updateGold_2/updateArmyMaintenance/updateLoans/updateLegacyPerMonth`、`Civilization.updateArmyMaintenance/updateLoans/updateLegacyPerMonth/updateManpowerPerMonth/updateDiplomacyPerMonth` |
| 科研 | `ResearchSettlementEvent` / `researchsettlement` | `research.global.update`、`research.global.monthly`、`research.civ.monthly`、`research.civ.progress` | `GameThread.updateResearch/updateResearchPerMonth`、`Civilization.updateResearchPerMonth/addResearchProgress(F)` |
| 建设 | `ConstructionSettlementEvent` / `constructionsettlement` | `construction.global.buildings`、`construction.global.wonders`、`construction.province.building`、`construction.province.wonder` | `GameThread_Turns.updateBuildingsUnderConstruction(I)/updateProvinceWonderConstruction`、`Province.updateBuildingsUnderConstrucion(I)/updateWonderConstruction` |
| 军队到达 | `ArmyArrivalEvent` / `armyarrival` | `army.arrival` | `Game.updateActiveArmy_MoveUnits(String,int,int)` |
| 伤亡 | `CasualtyEvent` / `casualty` | `casualty.battle`、`casualty.army_destroyed`、`casualty.war_tally` | `Battle.updateBattle_SummaryCasualties(Z)`、`Province.armyDestroyed(String)`、`War.addCasualties(int,int)` |
| 灭国 | `CountryEliminatedEvent` / `countryeliminated` | `country.eliminated`、`country.elimination_cleanup` | `Game.removeCivilization(I)`、`DiplomacyManager.updateAfterRemoveCiv(I)` |
| 投降 | `SurrenderEvent` / `surrender` | `surrender.war` | `DiplomacyManager.surrenderWar(String,int)`（`before` 可取消，跳过后返回 `false`） |
| 胜负 | `VictoryDefeatEvent` / `victorydefeat` | `victory_defeat.check` | `GameThread.checkGameOver()` |

- 每个事件都有 `SettlementStage stage()`、`isBefore()`、`isAfter()` 和 `methodId()`；原始 Hook 常量在 `Hooks` 中为 `SETTLEMENT_*_BEFORE/AFTER`（`settlement.economy.*`、`settlement.finance.*`、`settlement.research.*`、`settlement.construction.*`、`settlement.army.arrival.*`、`settlement.casualties.*`、`settlement.country.eliminated.*`、`settlement.surrender.*`、`settlement.victory_defeat.*`）。
- 经济/财政事件字段：`kind()`、`civId()`（全局 `GameThread` 阶段为 `-1`）、`gold()`、`totalIncome()`、`totalExpenses()`、`manpower()`。
- 科研事件字段：`kind()`、`civId()`、`techId()`、`progress()`、`researchPerMonth()`、`researchLevel()`、`delta()`（`addResearchProgress` 的增量参数）。
- 建设事件字段：`kind()`、`civId()`、`provinceId()`、`building()`、`buildingId()`、`constructionTimeLeft()`、`constructionTime()`；`construction.province.building` 的 before 保存原建筑身份，after 读取递减后的剩余时间（完工移除时返回 0）。
- 军队到达字段：`armyKey()`、`fromProvinceId()`、`toProvinceId()`、`civId()`。
- 伤亡字段：`kind()`（`BATTLE_SUMMARY` / `ARMY_DESTROYED` / `WAR_TALLY`）、`provinceId()`、`battleKey()`、`armyKey()`、`civId()`、`casualties()`、`regiments()`、`attackerCivs()/defenderCivs()`、`attackerCasualties()/defenderCasualties()`、`attackerDefeatedArmies()/defenderDefeatedArmies()`、`flag()`；军队被摧毁事件的 `civId/regiments` 从 before 捕获并带到 after。
- 灭国字段：`kind()`（`REMOVED` / `DIPLOMACY_CLEANUP`）、`civId()`、`civName()`、`civTag()`、`provinceCount()`、`capitalProvinceId()`（before 读取，after 复用捕获值）。
- 投降字段：`warKey()`、`civId()`、`accepted()`（after 为原生返回值，before 恒为 `false`）；`SurrenderEvent` 实现 `Cancellable`，before 取消后跳过原方法并返回 `false`，不会触发 after。
- 胜负字段：`outcome()`（`NONE` / `DEFEAT` / `VICTORY`）、`playerCivId()`、`playerProvinceCount()`、`aliveCivCount()`、`spectatorMode()`、`defeat()`、`victory()`、`gameLostScreen()`；`defeat` 对应玩家省份为 0，`victory()` 为“玩家仍有省份且只有 1 个存活文明”的启发式判断，原生 build 只有 `GAME_LOST` 画面（无单独胜利画面）。
- **PC**：`SheepApiRuntime` 启动时在游戏类加载前注册这些 Hook，`GenericMethodHookTransformer` 自动为 Steam/旧构建中存在的入口生成 wrapper；旧构建缺少入口时对应事件不会触发，不影响其他事件。
- **Android**：`ApkPatcher` 会把目录中的 30 个入口作为**可选** generic wrapper 自动加入改包（缺失的方法跳过并记入 notes）；运行时同样由 `SettlementHooks.register()` 注册到 `MethodHooks`。使用旧 0.9.6 补丁 APK 需要重新改包才能获得这些原生结算事件。
- 脚本/规则可用上表的小写事件名订阅；`RuleEngine` 的占位符（如 `{event.civId}`、`{event.kind}`、`{event.warKey}`）通过事件 getter 自动解析，`surrender` 的 `cancel: true` 可阻止投降。
