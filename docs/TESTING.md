[中文](TESTING.md) | [English](TESTING.en.md)

# Sheep Loader 1.0 验收清单（手动）

自动测试只能证明静态/离线逻辑正确；本清单用于 1.0 发布前的实机验收。**不要自动启动游戏**，由测试者手动执行并记录结果。

## 0. 自动检查（每次发布必跑）

```bash
cd sheep-loader-android
./mvnw -B clean test
bash scripts/package.sh
python3 scripts/verify-release.py release/sheep-loader-<version>
python3 scripts/generate-api-html.py --check
```

通过标准：

- Maven 干净构建与全部测试通过（含 `sheep-core` 模块测试、`GameContractTest` 对三个构建的反射契约检查、`HookTransformerTest` / `AdapterGeneratorTest` 22 类 / 67 Hook、`ModManagerDataTest`、`ScriptRuntimeTest`、`NativeMenuButtonRegistryTest`、`RuleEngineTest`、`SelfTestTest`、`EasterEgg8218Test`、`UpdateCheckerTest`、安装/回滚/卸载与签名/校验测试，以及手机端 `MobileRuntimeTest` / patcher 离线测试，含 `PairipPatcherTest`、`ApkPatcherPairipTest`（合成 PairIP APK 端到端：active → neutralized、`pairip` 子命令、`--i-own-the-game` 门禁、Manifest 清理）与 `ManifestPatcherTest`；`GameContractTest`/`HookTransformerTest`/`AdapterGeneratorTest` 在提供 `SHEEP_TEST_GAME_FIXTURES` 或 `-Dsheep.test.game.fixtures` 时执行，否则跳过；`ApkPatcherIntegrationTest` 需提供 `-Dsheep.test.apk=<path>` 才执行，否则跳过）。
- `bash scripts/package.sh` 全量模式生成运行时 DEX、组装 `release/sheep-loader-<version>/`、自动运行 `verify-release.py` 并生成 `sheep-loader-android-<version>.zip` + `.sha256`、`sheep-loader-android-<version>-src.zip` + `.sha256`；只有指定 `--pc-only` 时才跳过手机端产物。
- `verify-release.py` 输出 `Release verification OK`，且包内**无** `examples/`、无游戏 class/资源，`sheep-mobile-patcher.jar` 内嵌 `sheep/mobile/runtime.dex`。
- `python3 scripts/generate-api-html.py --check` 输出 `[site-check] OK`。
- 对真实 APK 的 patcher 集成测试（`-Dsheep.test.apk=...`）与真机验收由测试者手动执行并记录。

## 1. 环境矩阵

| 环境 | 版本 | 必测 |
|---|---|---|
| Steam 正版 `game.jar` | 2026-12-19 构建（sha256 `d27fbd…c496d`） | 是 |
| 旧版 `aoh3.exe` | 2024-10-25（sha256 `7621b2…fecc`） | 是 |
| 旧版 `aoh3.exe` | 2024-10-21（sha256 `df18d0…6153`） | 建议 |
| Windows 10/11 实机 | — | 是 |
| Linux + Wine（可选） | — | 建议 |
| Android 真机（手机端发布时） | ARM64 Android 8+ | 是（手机端） |

## 2. 安装/升级检查

- [ ] 解压发布包，确认没有 `examples/` 目录；`sheep-mod/` 初始只安装 `sheep-api.jar`（以及 `.sheep/`）。
- [ ] Windows 运行 `install.bat`，或 Linux 运行 `./install.sh <game-dir>`；安装器输出 `Original game files were not modified.`。
- [ ] `java -jar sheep-installer.jar doctor --game-dir <game>` 返回 `Result: OK`；`status` 显示 `Game matches: yes`、`Mods: 1`。
- [ ] 原版游戏文件校验：安装前后 `game.jar` / `aoh3.exe` 的 sha256 不变，游戏目录未新增除 `sheep-mod/` 外的文件。
- [ ] 升级安装覆盖旧版后，旧 `config.json` 与用户 Mod 保留；`sheep-mod/` 中没有被自动加入的示例测试 Mod。
- [ ] 卸载：`uninstall.bat/.sh`（不带 `--purge`）只删除 `.sheep`，保留 Mod 和配置；`--purge` 删除整个 `sheep-mod/`。

## 2.5 0.8.5 新增能力预检（静态/主机侧）

- [ ] 三个构建的 `HookTransformerTest` / `AdapterGeneratorTest` 通过：22 个目标类 / 67 条 Hook。
- [ ] `preflight` 对无效 JSON 补丁输出 `[problem] invalid patch ...`；构造两个 Mod 覆盖同一目标输出 `[conflict]`；`scripts/` 目录不出现在覆盖目标中。
- [ ] 从源码 `examples/example-script-mod/` 复制脚本 Mod 到 `sheep-mod/`（或自写），用 `check-mod` 通过；启动日志出现 `Loaded script mod script <mod>:scripts/main.js`；原生按钮/脚本事件在实机按 3.2 项验证。
- [ ] 原生按钮注入：使用测试 Mod 在 `MAIN_MENU` 注册 `NativeUi.addButton`，实机确认按钮出现并可点击；关闭后按钮从当前菜单移除。

## 2.6 0.9.3 新增能力预检

- [ ] `report` 生成包包含 `state/recovery.json`（存在时）、`reports/selftest-report.json`（运行过自测后）、`workshop.txt`；`doctor` 对 `recovery-needed` 给出提示。
- [ ] 安装升级后 `.sheep/backup/state.json` 存在；`java -jar sheep-installer.jar rollback --game-dir <game>` 能恢复上一版并 `doctor` 通过。
- [ ] 手动在 `.sheep/` 放置 `recovery-needed` 后，用 `sheep-play` 启动应自动进入安全模式（日志有安全模式标记），成功就绪后标记被删除。
- [ ] 游戏内 Mod 管理器：上移/下移调整顺序会写 `config.json.order` 且下次启动生效；日志筛选框可过滤 `latest.log`；自测生成 `selftest-report.json` 且全部通过；重载数据/重载脚本后日志出现重载记录。
- [ ] `version` / `status` 显示 `versionCode 1000`；`state.json` 含 `"versionCode": 1000`；更新源提供 `versionCode` 时按数值判断更新（无 `versionCode` 时按语义化版本数字比较）。
- [ ] `portable --game-dir <game> --payload <release>/payload --dry-run` 打印便携目录与命令，且游戏目录内未新增文件；实际启动（可选）能进入游戏。
- [ ] `new-mod` 四种类型（data/script/code/mixin）生成后可 `check-mod` 通过（code/mixin 需 Maven 构建）。
- [ ] `keygen` → `sign-mod <mod> --key ...` → `verify-mod <mod>` 成功；修改 Mod 文件后 `verify-mod` 失败。
- [ ] `install-mod <local jar/folder>` 成功放入 `sheep-mod/` 且 `doctor` 可见；sha256 不匹配时拒绝；`registry-install` 配合本地 `registry-index.json` 成功；`import-workshop` 在存在 Steam 创意工坊目录时正确识别 Sheep 格式与官方 `mod.txt` 格式。
- [ ] 声明式规则：从源码复制/构建 `examples/example-rules-mod/` 到 `sheep-mod/`，启动日志含 `[rules:sheep.example.rules:rules/main.json] loaded 2 rule(s)`；`turnStart` 日志出现。
- [ ] 脚本沙箱：脚本 Mod 在 `custom.sheep` 中声明 `"scriptSandbox": true` 时 `Java.type('java.io.File')` 被拦截，`Sheep` 门面与白名单类可用；未声明时行为不变。
- [ ] 无效 JSON 覆盖结果（例如整文件覆盖一个 `.json` 为非法内容）时 `preflight` 报 `invalid JSON overlay result`。

## 2.7 0.9.5 schemaVersion 3 与 Gauntlet 修复预检

- [ ] `check-mod` 对旧 `schema: 2` 清单给出 `legacy schema 2 mod.json is no longer supported; migrate to schemaVersion 3`；旧 `loaderApi`/`game`/`dependencies` 清单无法加载。
- [ ] 新格式示例（`schemaVersion: 3`、`environment`、`depends`、`custom.sheep`）通过 `check-mod` 与加载；示例 Mod、gauntlet 清单全部已迁移。
- [ ] `depends` 字符串/数组“或”、空格/逗号“且”、`provides` 别名、`recommends`/`suggests` 仅日志/排序、`breaks`/`conflicts` 命中时禁用声明方；非法版本范围只禁用对应 Mod 而不拖垮解析。
- [ ] `entrypoints` 支持字符串与数组/对象写法，并按 `main` + 当前平台键执行多个入口；`mixins` 对象按 `environment` 生效。
- [ ] PC 目录 Mod 的 `jars` 相对路径与 JAR Mod 的 `jars` 提取到 `sheep-mod/.sheep/cache/nested/<modId>/` 并加入类加载；`check-mod` 对嵌套 JAR 同样校验入口/类。
- [ ] PC 启动时所有已启用 Mod/上下文先注册再执行 `onLoad`，`sheep.api` 首次初始化即可发现并加载后续 Mod 的规则与脚本；入口初始化失败会移除该 Mod 及依赖者，其他 Mod 继续。
- [ ] `LoaderContext.readResource("/...")`、`ResourceManager`、`SheepApi.config(modId, "../x.json")`、`ModConfig.load(dir, "/tmp/x.json")` 均抛 `IllegalArgumentException`。
- [ ] 脚本监听器抛异常后日志记录 `disabled after listener error`，`ScriptRuntime.loadedScripts()` 不再包含该脚本且 active 减少。
- [ ] gauntlet 用例 `manifest.semver.invalid_range`、`resource.read.leading_slash`、`config.filename_traversal`、`script.listener_error_disable_contract`、`rules.manifest_loaded` 均通过（Android 另含 `android.resource.leading_slash` 通过）。

## 2.8 0.9.6 扩展能力预检

- [ ] `SheepApi.methodHooks()`：用描述符注册 `before/after` Hook，能读取/修改参数与返回值、调用 `skipOriginal()`；异常隔离计数增加；`onIfAvailable` 在不存在的方法上返回 null。
- [ ] Android：`index-apk game.apk -o index.json` 与 `diff-index old.json new.json` 可运行；`patch --hook owner#method(desc)` 或 `--hook-file` 生成包装器后，在运行日志中确认对应 `MethodHooks` 回调触发（使用测试 Mod 或日志）。
- [ ] `GameObjects` 读取玩家文明的 `fGold` 并通过 `trySet` 修改；`SheepApi.refreshWorld()` 刷新缓存；`GameTasks.runOnMainThread` 从后台线程回到主线程执行。
- [ ] `SheepApi.saveData(modId)` 按槽写入 `.sheep/save-data/<slot>/<modId>.json`；读档后自动恢复；禁用 Mod 再启用文件仍存在；`SaveDataEvent` 四个阶段按要求触发，`Save_1` 异常触发 `SAVE_FAILURE` 且原异常保留。
- [ ] `SheepApi.ui().input().register(priority, ...)` 拦截 F8/点击并消费事件；关闭注册后事件恢复传递；`NativeUi`/`NativeMenu` 原版元素仍可操作。
- [ ] `SheepApi.mapView()`：在 Steam 构建上相机坐标/缩放/可见范围正常；旧 2024 构建返回 `NaN`/null/默认值不抛异常；`onDrawAfter` 在 `Map.drawMap` 后执行。
- [ ] 编辑器：进入剧本编辑器时 `SheepApi.editor().isEditingScenario()`/`scenario()`/`details()`/`scenarioTag()` 可读；`addPage` + `addEntry` 可在指定编辑器画面显示入口并打开自定义页；`EditorData` 的 `save/copyTo/exportTo/importFrom` 生成/读取 `.sheep/editor-data/<modId>/<scenarioTag>.json`。
- [ ] UFMS 预留：注册测试命令 `ping` 并 `dispatch("/ping")` 返回回复；拦截器可消费命令；`Ufms.time().advanceTurns` 在无 provider 时返回 unsupported；`capture` 返回元数据，`restore` 默认 unsupported；安装测试 `UfmsProvider` 后恢复/时间/参与者接口走 provider。
- [ ] `version`/`status` 显示 `0.9.6` 与 `versionCode 906`；`site/sheep-api/index.html` 与 `api-contract.json` 版本为 0.9.6。

## 2.9 原生结算 Hook 事件目录预检（0.9.6 追加，版本号不变）

- [ ] `SheepApi.settlementCatalog()` 返回 30 个目录项，覆盖 ECONOMY/FINANCE/RESEARCH/CONSTRUCTION/ARMY_ARRIVAL/CASUALTY/COUNTRY_ELIMINATED/SURRENDER/VICTORY_DEFEAT 9 类。
- [ ] Android 重新执行 `patch <apk> -o <out.apk>` 时 notes 列出结算目录包装器的 `generic hook wrapped` 或可选跳过项（缺失方法不导致改包失败）；生成的 APK 在月度结算/战斗/投降/胜负场景触发对应 `EconomySettlementEvent` 等事件（可用测试 Mod 或日志验证）。
- [ ] `SurrenderEvent` before 可取消并阻止投降返回 false；`CasualtyEvent`、`CountryEliminatedEvent`、`ArmyArrivalEvent`、`VictoryDefeatEvent` 字段与原生状态一致。
- [ ] 脚本/规则可用 `economysettlement`/`financesettlement`/`researchsettlement`/`constructionsettlement`/`armyarrival`/`casualty`/`countryeliminated`/`surrender`/`victorydefeat` 订阅。
- [ ] 版本号保持 0.9.6 / versionCode 906，不创建新标签/发布。

## 2.10 0.9.7 PairIP 停用预检（自动 + 手动）

- [ ] `PairipPatcherTest` 通过：active 合成 fixture 的 4 个入口（`SignatureCheck.verifyIntegrity`、`VMRunner.invoke`、`StartupLauncher.launch`、`VMRunner.<clinit>` 加载 `libpairipcore.so`）被识别并全部改写为空桩，带 string vault 的 `Application` 外壳保留、薄外壳还原为父类，重新反汇编后 `info` 为 `neutralized`，重复执行幂等。
- [ ] `ApkPatcherPairipTest` 通过：合成 PairIP APK 不带 `--i-own-the-game` 时 `patch`/`pairip` 拒绝并打印免责声明且不产生输出；带 `--i-own-the-game` 时 `patch` 输出 `PairIP: neutralized`、hooks 命中、v2 签名有效、无 `CHECK_LICENSE`/`com.pairip.*` 组件且保留 `com.pairip.application.Application`；`pairip` 输出无 sheep 标记/`classes2.dex` 且可继续被 `patch` 处理。
- [ ] 真实正版 APK 手动验证（仅限测试者自己合法持有的副本）：`info` 列出 live gates；`patch <apk> --i-own-the-game -o <out.apk>` 后输出 `info` 显示 `PairIP: neutralized`、`hooks: 33/33 found`、`already patched: true`；`apksigner verify` 通过；真机安装启动正常。
- [ ] 未识别的 PairIP 布局（缺少 `SignatureCheck`/`VMRunner` 入口）会被工具拒绝，不会生成输出。

## 2.11 1.0.0 版本同步预检

- [ ] `pom.xml`、`Adapter`、`SheepApi`、安装器与 patcher/runtime 版本、适配器 `loaderApi`、示例与 API `mod.json`、打包脚本均为 `1.0.0`，`versionCode` 为 `1000`。
- [ ] `version`/`status` 输出 `1.0.0 (versionCode 1000, API 1.0.0)`；`sheep-mobile-patcher version` 输出 `1.0.0`；`site/sheep-api/index.html` 与 `api-contract.json` 版本为 `1.0.0`。
- [ ] `./mvnw -B clean test` 通过；`bash scripts/package.sh` 生成 1.0.0 全量包并通过 `verify-release.py`；共享 PC 基线与 PC 主仓库 1.0.0 保持一致。

## 3. PC 实机冒烟测试（每个构建）

启动前清空或备份旧 `latest.log` 便于检查。

### 3.1 启动与生命周期

- [ ] 普通启动（`sheep-play.bat` / `sheep-play.sh`）可进入主菜单，标题/版本正常。
- [ ] `.sheep/logs/latest.log`：`Game ready` 出现；无 `[ERROR]`、无 `required hook was not applied`、无 Mixin 注入失败。
- [ ] `.sheep/state.json` 的 `adapterId` / `launchFile` 与实际游戏构建匹配（Steam 应为 `aoh3-win32-20261219` / `game.jar`）。
- [ ] 新游戏 → 选择剧本 → 进入地图；`ScenarioLoadedEvent`、`NewGameStartedEvent` 正常触发（可看日志或示例测试 Mod）。
- [ ] 存档 → 读档；`SaveGameEvent`、`LoadGameEvent`、`SaveLoadedEvent` 正常。
- [ ] 退出游戏；无残留崩溃窗口；`GameShutdownEvent` 日志正常。
- [ ] 调试启动（`sheep-play-debug`）与控制台日志正常；安全模式（`sheep-safe-mode`）禁用所有 Mod 后仍可进入游戏。
- [ ] 卸载/禁用 `sheep-api.jar` 后，依赖 `sheep.api` 的 Mod 被拒绝且日志给出明确依赖错误。

### 3.2 核心 Hook 与可取消事件

在临时测试 Mod（从源码 `examples/` 构建，或自写 Mixin/API 测试 Mod）中验证：

- [ ] `WarDeclareEvent.cancel()` 阻止宣战且无后续 `WarDeclaredEvent`；不取消时正常宣战并触发事后事件。
- [ ] `BuildingQueueEvent.cancel()` 阻止入队；不取消时触发 `BuildingQueuedEvent` 并正常扣费/排队。
- [ ] `RecruitEvent.cancel()`、`ArmyMoveEvent.cancel()` 同理。
- [ ] `ProvinceOwnerChangeEvent.cancel()` 阻止 `setProvinceOwner`；不取消时省份归属变化且原版行为正常。
- [ ] `NativeElementClickEvent.cancel()` 阻止原版按钮逻辑；`NativeElementRightClickEvent` 可拦截右键；悬停事件只在元素变化时触发，不刷屏。
- [ ] 新通知事件抽测：`BattleStartedEvent`/`BattleEndedEvent`、`BattleCreatedEvent`/`BattleUpdateEvent`、`SiegeStatusEvent`/`SiegeProgressEvent`、`TechnologyResearchedEvent`、`LoanTakenEvent`/`LoanRepaidEvent`、`LawAdoptedEvent`、`EventDecisionEvent`、`EventTriggerEvent`、`AiUpdateEvent`、`ProvinceControllerChangedEvent`（各至少触发 1 次，参数合理）。
- [ ] `AiDecisionEvent.cancel()` 跳过对应 AI 决策步骤（按需测试一项）；`PeaceTreatyEvent.cancel()` 阻止 `enforceDemands`；`EventOutcomeEvent.cancel()` 跳过事件选项结果执行。
- [ ] 脚本 Mod：`Sheep.on(...)`/`onCancellable` 事件、`Sheep.actions()`、`Sheep.ui().toast()`、`Sheep.config()`、`Sheep.scheduleSeconds` 正常；脚本抛异常仅禁用该脚本并写日志，不影响其他 Mod。
- [ ] `TurnEndEvent`/`TurnStartEvent` 游戏线程触发；在监听器里用 `Dispatch.MAIN_THREAD` 或 `scheduler().submit` 修改 UI 不崩溃。

### 3.3 动作与数据访问

- [ ] `addGold` / `setGold` / `addManpower`：状态与 `ActionResult.ok()` 一致；不合法 civId 返回 `ok=false` 且不崩溃。
- [ ] `addBuildingConstruction` / `completeBuilding` / `destroyBuilding` / `cancelBuildingConstruction`。
- [ ] `declareWar` / `makePeace` / `addAlliance` / `addTruce` / `setRelation` / `addVassal` / `setVassalTributeLevel`。
- [ ] `recruitArmy` / `moveArmy` / `disbandArmy` / `moveCapital`。
- [ ] `setActiveResearch` / `takeLoan` / `repayLoan` / `setWarWeariness` / `advanceDays` / `setGameSpeed`（检查速度限制在 MIN/MAX）。
- [ ] 非主线程调用动作返回失败原因 `must be called on the game main thread`。
- [ ] `ContentLookup` 抽测：`buildingById`、`technologyById`、`eventById`、`governmentById`、`religionById`、`lawById`、`armyType`、`scenarioByTag` 字段合理；`Province.data5()`–`data10()`、`populationData()` 非空（如该构建有数据）。
- [ ] `Diplomacy.vassals()`/`overlordCivId()`/`rivals()`/`defensivePacts()`/`guaranteedBy()` 与游戏内检查一致。
- [ ] `Civilization.hasTechnology/researchProgress/loans/warWeariness` 与界面显示一致。
- [ ] `WorldCache`：同一帧重复查询结果一致；跨回合、读档、新剧本后刷新（如省份列表/文明金币变化可见）。

### 3.4 游戏内 Mod 管理器与 UI

- [ ] 主菜单左下出现 `Sheep` 工具栏，点击 **Mod 管理器** 打开面板；按 **F10** 同样能打开/刷新。
- [ ] Mod 管理器显示 loader/API/adapter、`sheep-mod` 路径、已安装 Mod（id/名称/版本/来源/loaded 状态）；`sheep.api` 复选框禁用。
- [ ] 取消勾选某个 Mod（非 `sheep.api`）→ `sheep-mod/config.json` 的 `disabled` 更新且保留 `order`/其他键；重启后该 Mod 不再加载；重新勾选后恢复。
- [ ] Mod 管理器底部显示 `latest.log` 最近约 18 行；无日志时显示占位文字。
- [ ] 主菜单工具栏按钮（`Ui.menuButtons()`）、Mod 设置页（`Ui.settings()`）、确认/输入对话框、toast、快捷键（F10 与自定义键）在主菜单/游戏内均可用；关闭后原版主菜单输入恢复正常。
- [ ] 整屏替换（如示例的 `SHEEP_EXAMPLE_CUSTOM_MENU=1` 测试）：进入替换屏幕，原版绘制/输入被压制；“恢复原版菜单”恢复原版。
- [ ] `NativeUi.enqueue` 在 `GameReadyEvent`/按钮回调中修改原版菜单元素文字/可见性，不抛 `ConcurrentModificationException`。
- [ ] 自定义字体/中文：`UiTheme.useDefaultCjkFont(26)` 渲染中文正常，加载失败时回退默认字体不崩溃。

### 3.5 诊断与发布工具

- [ ] `java -jar sheep-installer.jar preflight --game-dir <game>` 返回 0 并列出覆盖目标；构造两个 Mod 覆盖同一路径时报告加载顺序冲突。
- [ ] `java -jar sheep-installer.jar report --game-dir <game>` 生成 zip；解压检查 `report.txt`、`env.txt`、`status.txt`、`doctor.txt`、`overlay.txt`、`mods.txt`、`state/*`、`logs/*`、`adapters/index.txt` 均存在且内容合理；不应包含游戏 class/资源或密钥。
- [ ] 图形界面诊断页“导出诊断包”按钮成功生成并显示路径。
- [ ] 手动把 `sheep-mod` 中的 `sheep-api.jar` 删除后（或在未安装目录）运行 `report`，报告仍能生成且明确说明缺失状态。
- [ ] `check-mod`、`dump-overlay`、`explain-path` 对用户 Mod 仍正常。
- [ ] 手机端独立图形界面：`java -jar sheep-mobile-patcher.jar gui`（或无参数双击 JAR）打开窗口，可选择 APK/输出/密钥库，执行兼容性检查、改包并签名、`pack-mod` 转换；原 APK 不被修改。
- [ ] `new-mod`、`keygen`、`sign-mod`、`verify-mod`、`install-mod`、`registry-install`、`import-workshop` 命令行按[使用指南](USAGE.md)示例运行通过。

## 4. 手机端验收（手机端随 1.0 发布时必做）

- [ ] `sheep-mobile-patcher.jar info <apk>` 识别 PairIP 状态与目标版本：正版原包显示 `PairIP: active`（附 live gates）且 `compatible`；已停用 PairIP 的包显示 `PairIP: neutralized`。
- [ ] 正版确认门禁：输入含 PairIP 时，不带 `--i-own-the-game` 的 `patch` / `pairip` 被拒绝并显示免责声明、不产生输出；带 `--i-own-the-game` 后才继续（GUI 未勾选正版复选框同样拒绝）。
- [ ] `pairip <apk> --i-own-the-game -o <out.apk>` 成功：输出无 `META-INF/sheep-mobile.json` / `classes2.dex`，`info` 显示 `PairIP: neutralized`、`already patched: false`；Manifest 中 `CHECK_LICENSE` 与 `com.pairip.*` 组件被移除、默认不改权限；带 string vault 的 `com.pairip.application.Application` 外壳保留；输出可再用 `patch ... --i-own-the-game` 注入运行时。
- [ ] `patch <apk> --i-own-the-game -o <out.apk>` 成功（输入可同时为 active 或 neutralized PairIP）；`apksigner verify` 通过（v2）；`zipalign -c` 通过；`classes2.dex` 与 `META-INF/sheep-mobile.json` 存在；`info` 对输出识别 `already patched: true` 且 PairIP 为 `neutralized`。
- [ ] 真机卸载旧版 → 安装输出 APK → 授予“所有文件访问”权限。
- [ ] 把数据 Mod（从源码仓库 `examples/example-mobile-data-mod/` 复制）和 DEX 代码 Mod（`pack-mod` 输出）放入 `/storage/emulated/0/sheep-mod/`，启动游戏确认 Mod 生效；日志写入 `.sheep/logs/latest.log` 或 `adb logcat -s SheepMobile`。
- [ ] 共享 0.9.5 基线：Mod 声明 `schemaVersion: 3`、`environment: "android"` 与 `"depends": {"sheep.api": ">=0.9.0, <2.0.0"}` 可正常加载；`custom.sheep.rules` 触发日志；`SheepApi.runSelfTest()` 生成 `.sheep/reports/selftest-report.json`；修改覆盖文件后 `SheepApi.reloadData()` 能热重载数据；`SheepApi.mods()` 包含内置 `sheep.api`。
- [ ] 脚本 Mod（`custom.sheep.scripts`）在手机端不会被加载，只记录错误并跳过，不崩溃；带生效 `mixins` 的 Mod 被拒绝并给出原因；带 `jars` 嵌套 JAR 的 Mod 被拒绝并提示 `pack-mod`。
- [ ] 手机端 0.9.5 UI 回归：自定义 UI 中文标签正常显示而非方块，按钮/背景可点击；Android 上不出现桌面“分辨率与屏幕分辨率不符”弹窗（`[sheep-ui]` 日志应有 `resolution check: android ... mismatch=false`）。
- [ ] 在未授予权限/目录不存在/空目录时应用不崩溃，并给出可读提示。
- [ ] 手机端工具签名密钥（默认 `~/.sheep/mobile/keystore.p12` + `keystore.properties`）在升级打包后保持不变，可覆盖安装旧版修改包。
- [ ] 手机端不包含任何游戏 class/资源/JRE；发布包不包含示例/测试 Mod（`examples/` 仅源码仓库），确认不分发游戏内容。

## 5. 通过标准

- 所有“必测”环境 + 所有阻断项勾选通过；
- 无新增崩溃/阻断缺陷；`latest.log` 无未知 `[ERROR]`；
- 发布包校验通过且更新日志与本清单已更新；
- 才可将版本标记为 1.0.0（建议先打 1.0.0-rc.1 让社区小范围验证）。

---

## 6. 验证记录（迁移自旧自述文档）

环境：Linux + Wine 11.23 + Xvfb + 自带 Windows JRE（2024-10-25 构建为 amd64 JRE 8u191；2024-10-21 构建为 x86 JRE 8u472）。

已验证：

- **单元测试（Maven）**：loader + sheep-api 全部测试通过（JSON/补丁/依赖/覆盖层/全文件路径覆盖/SheepFiles/适配器/Mixin 配置校验/语言 properties 合并/EventBus 优先级与主线程分发/ModConfig 隔离与失败处理/Scheduler 帧与秒任务/ScreenIds 165 个映射/GameHooks 可取消与参数克隆/SheepCli/Hook 变换/新事件桥接/Localization/ActionResult/按 Mod 资源读取/日志环形缓冲，以及 `GameContractTest` 对三个游戏构建的反射契约校验）。0.8.5 仅做主机侧单元测试与离线字节码校验，未启动游戏。
- **0.5.1 体验功能主机侧验证**：`gui` 编译/打包通过；`check-update` 用本地 HTTP 更新源验证版本比较/URL/备注输出；安装脚本模板 bash 语法检查；未打开图形界面实机交互测试。
- **离线字节码校验（不启动游戏）**：`HookTransformerTest` 对 2024-10-21 / 2024-10-25 两个 `aoh3.exe` 以及 2026-12-19 Steam `game.jar` 中全部 22 个被 Hook 的目标类执行变换，并用 ASM `CheckClassAdapter` 校验通过。`AdapterGeneratorTest` 同时校验三个构建的 22 个目标类 / 67 条 Hook 全部命中。
- **反射契约校验（不启动游戏）**：`GameContractTest` 使用 ASM 直接读取三个构建的 class 文件，检查 `sheep-api` 硬编码的所有类/字段/方法签名（含 165 个 `ScreenIds` 原生字段、内容表、外交/附庸、科技/贷款、战斗/围城/法案/事件决策、AI/和平条约/事件触发与结果、原生按钮构造、地图/编辑器等）；Steam 构建严格校验全部 `ScreenIds`，旧构建对新增视图字段按可选处理。
- **命令行主机侧验证**：在本地游戏目录上执行 `dump-overlay`、`explain-path game/Governments.json`、`check-mod`（示例数据 Mod）、`doctor` 均返回预期结果；未启动游戏。
- **0.8.5 工具主机侧验证**：`report` 成功生成诊断 zip 并核对 `report.txt`/`env.txt`/`status.txt`/`doctor.txt`/`overlay.txt`/`mods.txt`/`state/*`/`adapters/index.txt` 内容；`preflight` 返回 `Result: OK`；`doctor` 继续通过；`ModManagerDataTest` 通过（扫描/启停 config.json/日志尾部/拒绝覆盖损坏配置）；图形界面与报告按钮编译通过但未打开图形界面交互测试；游戏内 Mod 管理器尚未实机显示。
- **语言覆盖主机侧验证（不启动游戏）**：用 `LanguageProperties` 对真实 `Bundle.properties`、`Bundle_cn_sp.properties`、`civilizations/Bundle_cn_sp.properties` 做合并，所有原 key 均保留，覆盖 key 生效，新 key 正确追加。示例语言覆盖未做游戏内实机验证。
- **2024-10-25 构建通过 Wine + 新加载器启动**：适配器 `aoh3-win32-20241025` 校验通过；`.sheep/lib` 的 Mixin/ASM 库加载成功；两个 Mixin 配置（`sheep-api.mixins.json`、`sheep.example.mixin.mixins.json`）注册并完成变换；`sheep.api`、示例 API Mod 初始化完成；无入口的纯 Mixin 示例 Mod 成功注入 `AA_Game.create()` RETURN；事件 `LoaderReadyEvent`/`GameReadyEvent`/`FrameEvent` 由 `sheep-api` Mixin 正常触发；数据补丁应用并被 `FileManager.loadFile` 命中；Steam 未运行时自动跳过原生初始化，未出现 `steamworks4j64.dll` 崩溃；`MixinMenuManager` 注入成功；自定义 HUD 覆盖层经实机截图确认显示在原版界面之上；`EconomyIncomeEvent` 在旧构建场景加载时实际触发；整屏替换/原生菜单压制 API 已实现并通过 Mixin 注入，但完整交互验收仍需后续手动验证，默认示例不启用。
- **2024-10-21 旧构建回归**：加载器 0.2.0 + Mixin 子系统 + 示例 Mod 通过启动验证（0.2.1 仅增加纯数据语言覆盖层，未再次启动游戏）。
- **0.5.1 新增功能**（图形管理器、多语言界面、更新检查、日志捕获、命令行参数、扩展核心 Hook、安全模式与启动恢复、诊断命令行、sheep-api 新事件/访问器/动作/字体等）只做了主机侧单元测试、离线字节码校验、命令行和本地 HTTP 更新源验证，**未启动游戏实机验证**（按约定不再自动启动游戏）。
- **0.5.1 发布包 SHA-256** 见 `release/sheep-loader-0.5.1-windows-linux.zip.sha256`。
- **0.8.5 新能力主机侧验证**：Maven 53 个测试全部通过（新增 `ScriptRuntimeTest`：脚本清单读取、目录/JAR 脚本资源、Nashorn 注册事件并取消宣战；`NativeMenuButtonRegistryTest`：ASM 生成原生按钮子类并执行回调）；`HookTransformerTest`/`AdapterGeneratorTest` 覆盖三个构建的 22 个目标类 / 67 条 Hook；`GameContractTest` 扩充 AI/战斗/和平条约/事件触发与结果/原生按钮构造契约；`preflight` 实测能报告无效 JSON 补丁诊断与多 Mod 加载顺序冲突；`examples/example-script-mod` 通过 `check-mod`；脚本运行时与原生按钮注入尚未实机验证。
- **0.9.0 主机侧验证**：Maven 56 个测试全部通过（新增 `RuleEngineTest`、`SelfTestTest`、脚本沙箱/Nashorn 测试、ModManagerData 排序测试等）；命令行实测 `new-mod` 四类型、`check-mod` 脚本/规则示例（0 覆盖候选）、`install-mod`/`registry-install`（含 sha256 校验拒绝）、`keygen`/`sign-mod`/`verify-mod`（篡改后验签失败）、`portable --dry-run`、安装备份/`rollback` 往返与 `doctor` 均符合预期；`preflight` 对非法 JSON 覆盖结果报错；`report` 包含 `workshop.txt`/恢复/备份/自测条目；手机端 `sheep-mobile-patcher` 测试通过（独立图形界面编译通过，未在桌面/真机上点击验证）。
- **0.9.0 发布包 SHA-256** 见 `release/sheep-loader-0.9.0-windows-linux.zip.sha256`；Steam 正版目录 `Age_of_History_3_steam/` 已完成安装（`launchFile=game.jar`、`adapter=aoh3-win32-20261219`），`doctor` 返回 `Result: OK`；当时未自动启动游戏，这些功能后续已由作者与多名测试者完成长时间实机验证（见文末 0.9.3 记录）。
- **0.9.1 版本同步验证**：Maven 58 个测试全部通过；加载器/API/安装器/适配器/示例/文档/函数表站点版本号统一为 0.9.1；未重新打发布包。
- **0.9.2 彩蛋验证**：Maven 61 个测试全部通过；新增 `name="8218"` + `rainfall=true` 元数据解析、触发条件匹配和 8218 模态窗口覆盖层测试；版本号统一为 0.9.2；未重新打发布包。
- **0.9.3 修复验证**：Maven 65 个测试全部通过；覆盖 UI 输入链修复、中文字体默认加载、分辨率提示、8218 文案/关闭逻辑、`GameReady` 自动触发集成测试，宣战 `NoSuchMethodError` 修复（`HookTransformerTest` 校验转换后字节码里所有 `SheepHooks` 静态调用签名），以及 `versionCode`（903）数值比较与 `0.9.114514 < 0.10.1` 的语义化版本回归测试；已重新打包 0.9.3 并同步到两个工作区游戏目录。
- **0.9.5 验证**：`./mvnw -B clean test` 全量通过（`ApkPatcherIntegrationTest` 因未提供 `-Dsheep.test.apk` 跳过 1 项）；`bash scripts/package.sh` 重建运行时 DEX 并生成 `release/sheep-loader-android-0.9.5.zip` 及 sha256，通过 `verify-release.py`；站点校验通过；`pack-mod` 冒烟产物为 `schemaVersion: 3` + `classes.dex`。
- **0.9.6 原生结算 Hook 追加验证（版本号保持 0.9.6）**：Android `./mvnw -B clean test` 全量通过（`SettlementHooksTest` 4 项；`GenericSmaliPatcherTest` 验证目录 30 个可选选择器解析/去重与缺失跳过；`ApkPatcherIntegrationTest` 仍因无 `-Dsheep.test.apk` 跳过 1 项）；`scripts/generate-api-html.py --check` 通过；PC 侧同步通过 `clean test` 与 30 入口 Steam 构建契约；未升级版本号、未创建新标签/发布。
- **0.9.6 验证**：共享基线 `./mvnw -B clean test` 全量通过（新增 `GenericMethodHookTransformerTest`、`GenericSmaliPatcherTest`、`ApkIndexerTest`、`MobileMethodHookTest`、`UiInputTest`、`EditorDataTest`、`SaveFailureEventTest`、`UfmsReservedTest` 等；`ApkPatcherIntegrationTest` 因未提供 `-Dsheep.test.apk` 跳过 1 项）；`bash scripts/package.sh` 重建运行时 DEX（498140 字节）并生成 `release/sheep-loader-android-0.9.6.zip`、源码 zip 与 sha256，通过 `verify-release.py`；站点校验通过；`sheep-mobile-patcher version` 输出 `0.9.6`，`pack-mod` 冒烟生成含 1 dex / 3 classes 的 DEX JAR；真实 APK 的 `index-apk`/`--hook` 端到端改包测试仍待提供 `-Dsheep.test.apk`。
- **0.9.7 验证**：`./mvnw -B clean test` 全量通过（11 个模块、138 项测试，1 项 `ApkPatcherIntegrationTest` 因未提供 `-Dsheep.test.apk` 跳过；`PairipPatcherTest` 4 项、`ApkPatcherPairipTest` 3 项、`ManifestPatcherTest` 4 项通过）；`bash scripts/package.sh` 重建运行时 DEX（541136 字节）并生成 `release/sheep-loader-android-0.9.7.zip`、源码 zip 与 sha256，`verify-release.py` 输出 `Release verification OK`（56 个文件）；`scripts/generate-api-html.py --check` 通过；`sheep-mobile-patcher version` 输出 `0.9.7`，`sheep-installer version` 输出 `0.9.7 (versionCode 907, API 0.9.7)`；真实 APK 的端到端改包测试仍待提供 `-Dsheep.test.apk`。
- **1.0.0 版本发布验证（2027-01-02）**：`./mvnw -B clean test` 全量通过（11 个模块、138 项测试，1 项 `ApkPatcherIntegrationTest` 因未提供 `-Dsheep.test.apk` 跳过）；`bash scripts/package.sh` 重建运行时 DEX（541136 字节）并生成 `release/sheep-loader-android-1.0.0.zip`、源码 zip 与 sha256，`verify-release.py` 输出 `Release verification OK`（56 个文件）；`scripts/generate-api-html.py --check` 通过；`sheep-mobile-patcher version` 输出 `1.0.0`，`sheep-installer version` 输出 `1.0.0 (versionCode 1000, API 1.0.0)`；共享 PC 基线同步到 1.0.0，未自动启动游戏。
- **安装/启动/doctor 流程**未修改原版 `aoh3.exe`、`jre/`、`game/`、`gfx/`、`ui/`、`audio/`、`map/`、`settings/`；发布包通过 `verify-release.py`（无游戏文件/类/资产）。
- **Android 0.9.3 同步验证**：`mvn test` 79 项中 78 项通过、0 失败、1 项跳过（`ApkPatcherIntegrationTest` 需 `-Dsheep.test.apk` 才执行）；`UiRuntime` 在 Android 上跳过桌面 AWT 分辨率检测并记录 `resolution check: android ... mismatch=false`；`bash scripts/package.sh` 重建运行时 DEX（374468 字节）并生成 `release/sheep-loader-android-0.9.3/`，发布守卫通过（37 个文件，无游戏文件/类/资产），发布包内文档相对链接全部有效，`sheep-mobile-patcher.jar` 内嵌 DEX 与构建产物 SHA-256 一致；冒烟测试确认 `sheep-installer version` 输出 `versionCode 903, API 0.9.3`、patcher `help` 输出 `Sheep Mobile Patcher 0.9.3`；共享源码与 PC 0.9.3 仅保留预期 Android 专属差异（`ModResolver.resolveAndroid`、`InstallerMain` mobile、`SheepManagerGui` 手机端页签、`UiRuntime` AWT 保护）。Android 真机改包/启动/UI 交互已由作者与多名测试者完成长时间实机验证（未发现问题）；两个 PC 工作区游戏目录未改动，`doctor` 均返回 `Result: OK`。
- **0.9.3 实机验证（2026-12-28 记录）**：项目作者本人与多名受邀测试者完成长时间实机测试，覆盖 PC 启动/运行与 Android 改包/运行，未发现问题；此前“待手动验收/待真机验收”状态已更新（见[平台能力矩阵](PLATFORMS.md)）。逐项交互仍可按上方清单继续回归。
