[中文](CHANGELOG.md) | [English](CHANGELOG.en.md)

# 更新日志

## 1.0.0 — 同步 PC 1.0.0 基线与首个 1.0 正式版

- **1.0 正式发布**：版本号同步到 **1.0.0**（`pom.xml`、`Adapter.LOADER_VERSION/API_VERSION = 1.0.0`、`Adapter.VERSION_CODE = 1000`、`SheepApi.API_VERSION`、安装器与 patcher/runtime 版本、适配器 `loaderApi`、示例与 API `mod.json`、打包脚本、CI 预期文件名与函数表站点 `site/sheep-api`）；共享 PC 基线同步到 PC 主仓库 **1.0.0**，已冻结 Java API 保持兼容。
- **Android 端**：延续 0.9.7 的改包/签名、手机运行时 DEX、通用方法 Hook 与共享基线能力；随仓库 1.0.0 发布包重新构建运行时 DEX，Android 端功能与 0.9.7 保持一致。
- **发布与许可**：仓库按 GPL-3.0-or-later / Sheep Authorized Closed-Source License 双许可公开发布；发布包由 GitHub Actions 自动构建、校验并上传。

## 0.9.7 — PairIP 停用（仅限正版副本）与 `pairip` 子命令

> **免责声明**：PairIP 停用仅用于学习、研究，以及让**已购买正版《Age of History 3》**的玩家在自己合法持有的副本上使用 Mod / Mod 加载器。使用该功能必须传入 `--i-own-the-game`（GUI 勾选正版确认复选框），表示确认自己拥有从 Google Play 等正规渠道购买的正版游戏。严禁用于盗版、破解付费内容、规避许可校验或任何侵犯著作权的行为；请勿分发修改后的 APK、游戏资源或绕过校验的产物。

- **PairIP 停用（Android patcher）**：新增 `PairipPatcher`，在 baksmali/smali 阶段停用 AoH3 PairIP 的完整性 / 许可 / 原生 VM 入口：
  - `VMRunner.<clinit>` 改为 `return-void`（永不加载 `libpairipcore.so`）；`VMRunner.invoke(String, Object[])` 返回 `null`（原生 VM 启动程序、许可校验与虚拟化辅助方法不再执行）；`SignatureCheck.verifyIntegrity(Context)` 空返回、`verifySignatureMatches(String)` 恒为 `true`；`StartupLauncher.launch()` 空返回；
  - `ManifestPatcher` 重写为 AXML 节点树编辑器：清理 `com.android.vending.CHECK_LICENSE` 权限与 `com.pairip.*` 组件 / meta-data；若外壳不含 string vault 则把 `android:name` 还原为父类；含 string vault 时保留 `com.pairip.application.Application` 外壳（其 `<init>/<clinit>` 承担 1500+ 静态字符串初始化，直接删除会让游戏崩溃），其 PairIP 调用均被上述桩截断；
  - 不改动任何游戏代码、不涉及付费内容 / 内购解锁；`libpairipcore.so` 与 IAP 资源保留但不会被加载；输入 APK 永不被修改，输出重新 v2 签名。
- **正版确认门禁与免责声明**：输入含 PairIP 时，`patch` / `pairip` 必须传 `--i-own-the-game`（GUI 需勾选“I own a legitimate copy of Age of History 3”复选框），否则拒绝并打印中英文免责声明；`patch --dry-run` 同样需要该确认。
- **独立 `pairip` 子命令**：`sheep-mobile-patcher pairip <apk> --i-own-the-game [-o out.apk] [--ks ...] [--dry-run]` 只停用 PairIP 并重签名（不注入 sheep 运行时 / 不写 marker）；输出可继续交给 `patch ... --i-own-the-game` 注入运行时。`sheep-installer.jar mobile pairip ...` 与 `--i-own-the-game` 转发同步支持。
- **检测与报告**：`inspect`/`info` 使用 `PairipPatcher` 报告 `absent` / `active`（列出 live gates 与仍启用的 `VMRunner.<clinit>` 原生加载）/ `neutralized`；可处理的 `PairIP: active` 视为兼容（不再直接拒绝），未识别的 PairIP 布局会被拒绝并报告缺失入口；`patch` 完成后报告 `PairIP: neutralized`，marker 增加 `pairipNeutralized` 字段。
- **测试**：新增 `PairipPatcherTest`（4 个入口识别 / 空桩 / string vault 外壳保留 / 薄外壳还原 / 幂等 / 未识别布局）、`ManifestPatcherTest` PairIP 清理与替换用例、`ApkPatcherPairipTest`（合成 PairIP APK 端到端：无确认拒绝、`patch` 停用并注入运行时、`pairip` 仅停用、输出再 `patch`、无 PairIP 拒绝）；更新 `ApkPatcherIntegrationTest`。已在真实 AoH3 v1.035 `classes.dex` 上验证：active 4 入口 → `neutralized`、hooks 33/33、`apksigner verify` v2 通过。
- **版本同步**：版本号同步到 **0.9.7**（`pom.xml`、`Adapter.LOADER_VERSION/API_VERSION = 0.9.7`、`Adapter.VERSION_CODE = 907`、`SheepApi.API_VERSION`、安装器常量、适配器 `loaderApi`、示例与 API `mod.json`、打包脚本、CI 预期文件名与函数表站点 `site/sheep-api`）；文档同步免责声明、`pairip` 命令、Termux 用法、验收清单与平台矩阵。

## 0.9.6 — 通用方法 Hook、对象/存档扩展、UI/地图/编辑器与 UFMS 预留

- **通用方法级 Hook（PC + Android）**：新增 `sheep.api.hook.MethodHooks` / `MethodHook` / `MethodHookContext` / `MethodInfo` / `HookOperation` / `HookRegistration`，支持 `before/after`、修改参数、修改返回值、跳过原方法、`self` 引用、异常隔离、优先级排序、稳定 ID 别名、方法索引 JSON 加载与能力查询；`SheepApi.methodHooks()` 为公开入口，`SheepApiRuntime` 启动时自动读取 `sheep-mod/.sheep/method-index.json`。
  - PC 新增 `GenericMethodHookTransformer` 接入 `SheepTransformer`，按描述符为任意已注册方法生成 ASM 包装器；Android 同步共享 PC `sheep-loader` 模块。
  - Android 新增 `GenericHookSpec` / `GenericSmaliPatcher`，改包阶段支持 `--hook owner#method(descriptor)`、`--hook-file <json>`、`--hook-all-hookable`；包装器调用 `MobileHooks.isMethodHooked/beforeMethod/afterMethod`，运行时统一经 `MethodHookBridge` → `MethodHooks` 分发，新增方法 Hook 无需修改加载器 Java 代码。
  - `Save_1` 抛异常时原异常继续抛出，同时通过 `GameHooks.SAVE_FAILED` 触发 `SaveDataEvent.SAVE_FAILURE`。
- **原生对象访问与主线程任务**：新增 `GameObject`、`GameObjects` 与 `GameTasks`；`SheepApi.refreshWorld()` 刷新按帧世界缓存。
- **存档扩展**：新增 `SaveData`、`SaveDataStore`、`SaveDataEvent`，按存档槽 + modId 隔离为 `sheep-mod/.sheep/save-data/<slot>/<modId>.json` 旁车文件，原子写入，Mod 禁用后保留；`SheepApi.saveData(modId)` 为公开入口。
- **UI 接管 / 输入 / 地图相机**：新增 `UiInput` 与 `Ui.input()` 输入拦截器链；新增 `MapView` / `SheepApi.mapView()` 地图坐标、缩放、相机与绘制 Hook；旧 2024 构建缺少 `MapCamera` 时安全降级。
- **剧本编辑器接口**：新增 `ScenarioEditor` / `EditorData` / `EditorDataStore`；读取当前编辑 Details/tag/campaign，支持自定义页面/入口挂载与按 Mod + 剧本隔离的旁车数据保存/读取/复制/导出/导入。
- **UFMS 预留接口**：新增 `Ufms` 指令注册/拦截/分发、参与者身份/顺序、时间控制、快照采集/恢复占位与 `UfmsProvider` 扩展点。
- **自动化版本索引/差异工具（Android）**：新增 `ApkIndexer`（`index-apk`）与 `IndexDiff`（`diff-index`），补充 `MobilePatcherMain`/`PatchOptions` 通用 Hook 选项。
- **文档与测试**：同步 API、API 示例集、安卓端指南、平台矩阵、测试文档与生成站点；新增方法 Hook、通用 smali、APK 索引、对象访问、存档、输入、编辑器与 UFMS 测试；`GameContractTest` 增加地图/编辑器签名校验。
- **版本同步**：版本号同步到 **0.9.6**（`pom.xml`、`Adapter.VERSION_CODE = 906`、加载器/API/安装器常量、适配器 `loaderApi`、示例、打包脚本与函数表站点）；不移动既有 `v0.9.5` 标签/发布，已冻结 Java API 只做加法。

### 0.9.6 追加 — 原生结算 Hook 事件目录（版本号不变）

- 新增共享 `SettlementHookCatalog`、`SettlementHooks`、`SettlementCatalog` 与 9 类类型化事件（经济/财政/科研/建设/军队到达/伤亡/灭国/投降/胜负），共映射 30 个原生方法入口；`SheepApi.settlementCatalog()` 可枚举目录。
- PC/Android 通过通用方法 Hook 后端自动生成包装器（PC 启动时由 ASM 生成；Android 改包时 `ApkPatcher` 自动附加 30 个可选 smali 包装器，缺失入口跳过并写入 notes）；`SheepApiRuntime` 启动时注册目录并把 before/after 调用转发为类型化事件与 `GameHookEvent`。
- `SurrenderEvent` 的 before 可取消；`CasualtyEvent` 覆盖 `Battle.updateBattle_SummaryCasualties`、`Province.armyDestroyed`、`War.addCasualties`；`CountryEliminatedEvent` 覆盖 `Game.removeCivilization` 与外交清理；`VictoryDefeatEvent` 读取失败判定、存活文明数与 `GAME_LOST` 画面。
- 脚本/规则新增 `economysettlement`、`financesettlement`、`researchsettlement`、`constructionsettlement`、`armyarrival`、`casualty`、`countryeliminated`、`surrender`、`victorydefeat` 事件名；文档与函数表站点同步更新。
- 本追加未修改版本号（仍为 0.9.6 / versionCode 906），未创建新标签或 GitHub 发布；旧 0.9.6 补丁 APK 需用新 patcher 重新改包才能获得原生结算事件。

## 0.9.5 — Fabric 风格 schemaVersion 3 与 Gauntlet 修复

- **Mod 格式升级（硬切 `schemaVersion: 3`）**：共享 `sheep-core`/`sheep-api`/加载器与 Android 运行时同步到 Fabric 风格顶层字段（`schemaVersion`、`id`、`version`、`name`、`description`、`authors`、`contributors`、`contact`、`license`、`icon`、`environment`、`entrypoints`、`mixins`、`depends`、`recommends`、`suggests`、`breaks`、`conflicts`、`provides`、`jars`、`custom`）；旧 `schema: 2` 清单返回明确迁移错误；Sheep 专属字段统一放在 `custom.sheep`（`loadAfter`/`priority`/`rules`/`scripts`/`scriptSandbox`/`embeddedCode`/`encryptedArchive`/`rainfall`）。
- **平台与依赖模型**：删除 `game` 构建版本筛选，改用 `environment: "*" | "pc" | "android"`；`entrypoints` 按 `main` + `android` 执行多个入口类；`depends` 支持字符串/数组“或”、空格/逗号“与”、`||`“或”；`recommends`/`suggests` 可选，`breaks`/`conflicts` 命中禁用声明方，`provides` 别名；虚拟 `sheeploader` 与 Android 内置 `sheep.api` 自动满足依赖；非法 SemVer 范围只禁用对应 Mod。Android 解析器继续拒绝生效的 Mixin 配置（仅 `environment: "pc"` 的 Mixin 不生效也不拒绝），拒绝嵌套 JAR（提示先用 `pack-mod` 合并），代码 Mod 必须是含 `classes*.dex` 的 DEX jar。
- **Gauntlet 修复同步**：`ModResolver` 非法范围隔离；`MobileLoaderContext.readResource`/`ResourceManager` 拒绝前导 `/`；`SheepApi.config`/`ModConfig` 拒绝文件名路径穿越；脚本监听器异常后移出 loaded/active；示例/gauntlet 清单与 `MobileRuntimeTest` 全部迁移到 `schemaVersion: 3`，`custom.sheep` 路径同步到 `ScriptRuntime`/`RuleEngine`/`SheepMobileRuntime`。
- **工具与文档**：Android 模块与 PC 共享基线同步到版本 **0.9.5**（`pom.xml`、`Adapter.VERSION_CODE = 905`、适配器 `loaderApi`、示例、文档、打包脚本与函数表站点）；`MOD_FORMAT.md`、`API_STABILITY.md`、`MOBILE.md` 等补充 `schemaVersion: 3`、`custom.sheep`、Android 权限/嵌套 JAR 说明；`sheep-crypto` 清单与工具同步新格式；冻结的 Java API 签名保持不变。

## 0.9.4 — 工程化与加密 Mod 支持

- **版本同步**：版本号同步到 **0.9.4**（`pom.xml`、加载器/API/安装器常量、`Adapter.VERSION_CODE = 904`、适配器 `loaderApi`、示例、当前版本文档、打包脚本与函数表站点）；Android 共享基线同步到 PC 0.9.4。
- **加密 Mod（`sheep-crypt-v1`）**：新增 `encryptedArchive` 外层声明与 Android 运行时解析前解密流程；配套独立工程 `sheep-crypto`（独立核心 `.jar/.dex`、PC/Android 解密 Mod、加密工具、参考密钥服务端）。归档使用 ZIP STORE 纯归档并对每个文件独立 AES-256-GCM 加密；`game/` 资源、`patches/`、`lang/` 与 `MobileLoaderContext.readResource` 通过解密条目加载，DEX 通过 `InMemoryDexClassLoader` 在内存加载。密钥通过服务端 token 校验 + ECDH/HKDF 包装随机 DEK 下发，支持 `serverUrl`/`clientToken`/`expectedServerToken`；第一版不支持加密 Mixin/embeddedCode/android-permissions。新增 `OverlayEngine` 虚拟条目源、`ModResolution.decryptedEntries`、Android 解密加载端到端测试。
- **加密 Mod 双密钥模式**：`encryptedArchive` 新增 `keyMode: "offline" | "server"`；离线模式用解密 Mod 内置离线公钥包装随机 DEK（`wrappedKey`/`ephemeralPublicKey`/`keySalt`），无需联网、不绑设备；服务器模式仍为制作组可选；两种模式共用同一套 `ArchiveCrypto` 解密核心。`sheep-crypto` 增加 `keygen` 与离线密钥包装/解包测试。
- **保护与签名增强**：加密 Mod 的解密资源改为纯内存 overlay 文件句柄，不再写入 `.sheep/cache/overlay` 明文；加载器自动验证可选的 `<mod>.sheep.sig` 签名（有效则记录作者与公钥指纹，篡改则禁用并报 `signature invalid`，未签名 Mod 仍可加载）；新增 `author` 字段；`sheep-crypto` 全部产物使用 R8 混淆去调试信息（仅保留反射入口），并增加 `loader-api-stub` 编译期接口模块与 CI/Maven Wrapper。
- **工程化与构建修复**：父 `pom.xml` 为 Maven Compiler 显式设置 `<proc>none</proc>`，避免 Sponge Mixin 注解处理器在缺少目标游戏类时导致 `sheep-api`/Mixin 示例干净构建失败；补充 JDK 17 推荐说明、Maven Wrapper（`./mvnw`，Maven 3.9.11）与 GitHub Actions CI（`./mvnw -B clean test`、站点 `--check`）。
- **发布脚本与文档一致**：新增 `scripts/make_release_archive.py`（仅用 Python 标准库），`scripts/package.sh` 在发布守卫后自动生成 `sheep-loader-android-<version>.zip`、源码 zip 及对应 `.sha256`（`--pc-only` 使用独立命名），无需系统 `zip` 命令；更新构建与测试文档。
- **声明式冲突 `conflicts`**：`mod.json` 新增可选 `conflicts`（`mod id -> SemVer 范围` 对象或 mod id 数组）；解析器在冲突目标启用且版本匹配时禁用声明方、传播依赖失败并支持双方互斥（Android 端内置 `sheep.api` 也按当前 API 版本参与判断）；配置禁用目标可解除冲突。新增解析/互斥/配置覆盖测试和格式文档。
- **测试结构补强**：纯 `sheep-core` 测试（`JsonTest`、`SemVerTest`、`LanguagePropertiesTest`、`LoggingTest`、`OverlayEngineTest`、`ModResolverTest`、`SheepFilesTest`）迁入 `sheep-core/src/test`；新增安装/升级备份/回滚/卸载生命周期与 `ModTools` 密钥/签名/验签/篡改/本地安装/脚手架测试；`GameContractTest`/`HookTransformerTest`/`AdapterGeneratorTest` 支持 `SHEEP_TEST_GAME_FIXTURES` 或 `-Dsheep.test.game.fixtures`，显式配置无效时失败而非静默跳过。
- **站点生成确定性**：`generate-api-html.py` 从 `Adapter.java` 读取版本（不再硬编码），移除生成时间/当前提交号等非确定字段，新增 `--check` 模式并在 CI 校验，站点可复现。
- **许可证主体明确**：`LICENSE-CLOSED-SOURCE.md` 与自述文档的版权持有人统一为 `sheep_mc`（GitHub `@sheep-mc`），与 CLA 保持一致。

## 0.9.3 — 界面输入、中文字体与宣战崩溃修复

- 修复自定义界面点击无反应：全屏 `screenLayer` 与 `UiLayer` 组改用 `Touchable.childrenOnly`（此前最上层调试层会吞掉所有舞台点击）；工具栏/Mod 管理器根 Table 不再阻挡下层。界面输入处理器在游戏或其他 Mod 替换 `Gdx.input` 的 `InputProcessor` 时每帧检测并重新挂载（递归检查 `InputMultiplexer` 链以避免重复包装）；指针输入尝试候选坐标映射并保持按下/拖动/抬起期间的指针映射一致，记录候选命中类型；8218 模态框支持任意左键（以及 Esc/Enter/Space）作为顶层兜底关闭方式。
- 8218 模态框文案改为 `团协会-rainfall-8218不出品`，使用游戏自带中文字体，可由确定、背景、任意左键、Esc、Enter 或 Space 关闭。
- 当 `UiTheme.fontPath` 未设置时，自定义界面默认加载游戏自带中文字体（`game/fonts/NotoSansCJKkr-Regular.otf`，回退 `DOSGothic.ttf`），替代仅支持拉丁字符的 libGDX 默认位图字体，使中文 Mod 名称与标签正常显示而非方块；字体选择/失败记录在 `[sheep-ui]` 日志中。
- 界面初始化时，真实窗口与屏幕分辨率不匹配（超出 32x64px 标题栏/边框差异）会记录警告并弹出模态提示（“您当前分辨率与屏幕分辨率不符，是否改到屏幕分辨率”）；选“是”保存屏幕分辨率到游戏桌面设置并切换窗口，选“否”保留当前尺寸并依赖多坐标映射输入。
- 修复宣战时因 `NoSuchMethodError: sheep.loader.hooks.SheepHooks.onDeclareWarBefore(IIZLjava/util/List;Z)Z` 导致游戏崩溃：注入字节码描述符改为匹配 `SheepHooks.onDeclareWarBefore(int, int, boolean, Object, boolean)`，`HookTransformerTest` 全量校验所有注入的 `SheepHooks` 静态调用均解析到实际方法名/描述符。
- 增加单调递增数值版本代号（`Adapter.VERSION_CODE = 903`，同时写入 `state.json`，安装器 `status`/`version` 可见）；更新检查器接受 JSON 更新源中的 `versionCode` 并直接比较数值（更大即更新），否则回退到按数字逐段比较的 SemVer（例如 `0.9.114514 < 0.10.1`）。
- 版本元数据同步到 **0.9.3**（`pom.xml`、加载器/API/安装器常量、适配器 `loaderApi`、示例、当前版本文档、打包脚本与函数表站点）。
- 补充 `GameReady` 自动触发集成测试、元数据标记解析、触发匹配与界面覆盖层测试；既有 `0.9.x` 的 `loaderApi` 兼容性不变。
- **Android 基线同步**：`sheep-loader-android` 共享模块（`sheep-core`、`sheep-loader`、`sheep-api`、`sheep-installer`）、适配器、示例、当前版本文档与函数表站点同步到 PC **0.9.3** 基线（界面输入/中文字体/宣战修复、8218 模态框、`versionCode = 903` 数值更新比较）；`sheep-mobile-*` 模块、手机图形界面页签与 `docs/MOBILE.md` 保持 Android 专属，自述与文档布局同步更新。

### 0.9.3 文档与验证记录（2026-12-28）

- **实机验证**：项目作者本人与多名受邀测试者完成长时间实机运行验证（覆盖 PC 启动/运行与 Android 改包/运行），未发现问题；同步更新自述、平台矩阵、测试文档、架构说明与 API 参考中的实机状态，并重新生成函数表站点平台矩阵。
- **Termux 本地改包文档**：自述增加入口，安卓端指南新增 OpenJDK 17 + `termux-setup-storage` 下运行 `info`/`patch --dry-run`/`patch`、临时目录/内存/磁盘/密钥库备份与 `termux-open` 安装说明。
- **贡献者许可协议**：新增 `CLA.md`（1.0 版，2026-12-28 生效），并更新贡献要求、闭源许可证、自述与文档索引：贡献者保留贡献版权，同时授权项目方将贡献按 GPL-3.0-or-later 与 Sheep Authorized Closed-Source License 双许可使用和分发（含向闭源被许可方再许可）；生效前已提交的贡献不自动追溯。
- **API 冻结与兼容规范**：新增 `docs/API_STABILITY.md`，明确公开 API 自 0.9.3 起冻结、1.0.0 不破坏兼容；推荐 Mod 使用 `>=0.9.0, <2.0.0` 范围覆盖 0.9.0+ 与 1.0+，替代只覆盖 0.9.x 的 `^0.9.x`。
- **显式按需嵌入代码（embeddedCode）**：`mod.json` 新增可选 `embeddedCode` 声明（PC `jar` / Android `dex` + `entry` + `method`）；仅在显式声明且由 Mod 通过 `LoaderContext.hasEmbeddedCode()/runEmbeddedCode(args...)` 调用时执行，加载器从不自动执行；Android 端使用 `InMemoryDexClassLoader` 按需加载嵌入 `.dex`；未声明、路径越界、平台不匹配或文件头无效会在解析阶段报错。
- **Android 权限声明（`android-permissions.json`）**：声明了 `embeddedCode.dex` 的 Android Mod 可在 Mod 根部通过 `android-permissions.json` 声明 `android.permission.*` 权限；解析期校验格式、权限名与 `embeddedCode.dex` 依赖，启动时汇总启用 Mod 的声明，对改包 APK Manifest 中已声明但未授予的权限通过游戏 Activity 请求，未在 Manifest 声明的权限记录警告并跳过；该文件属于元数据，不进入覆盖层。Patcher 默认向 Manifest 加入 `INTERNET`/`ACCESS_NETWORK_STATE`，新增可重复 `--permission` 选项（命令行与 `sheep-cli mobile patch` 均支持）。

## 0.9.2 — 元数据触发的 8218 彩蛋

- 新增隐藏的元数据彩蛋：启用的 Mod 清单满足 `name` 为 `8218` 且带真值 `rainfall` 标记（`"rainfall": true`、嵌套 `metadata.rainfall` 或字面值 `rainfall=true`）时，在 `GameReady` 后打开一次显示 `8218` 的居中模态窗口；标记随 `ModInfo` 传递，被禁用/安全模式 Mod 或其他名称不会触发。
- 版本元数据同步到 **0.9.2**（`pom.xml`、加载器/API/安装器常量、适配器 `loaderApi`、示例、当前版本文档、打包脚本与函数表站点）。
- 新增元数据标记解析、触发匹配与界面覆盖层测试；既有 `0.9.x` 的 `loaderApi` 兼容性不变。

## 0.9.1 — 版本同步与贡献政策

- 将加载器/API/打包元数据提升到 **0.9.1**（`pom.xml`、`Adapter.LOADER_VERSION`/`API_VERSION`、`SheepApi.API_VERSION`、安装器常量、适配器 `loaderApi`、示例、当前版本文档、打包脚本与函数表站点）。
- 新增 `CONTRIBUTING.md`：大幅修改、核心加载器/Hook/Mixin 管线修改或路线/架构修改前必须提前通知 `sheep_mc`。
- 修复 `OverlayEngine.affects()` 对 libGDX `I18NBundle` 无扩展名基础句柄（如 `game/languages/Bundle`）的处理：当覆盖层提供 `Bundle.properties` / `Bundle_*.properties` 同级文件时，基础句柄现在会被包装，使语言查找能看到覆盖内容；并在 `OverlayEngineTest` 增加回归断言。
- 无 API 签名变更；既有声明 `loaderApi: "^0.9.0"` 的 Mod 按 SemVer 仍兼容（`>=0.9.0 <0.10.0`）。

## 0.9.0 — 1.0 就绪：自测/恢复、手机图形界面、热重载与 Mod 分发

- **自测与崩溃恢复**：内置 `SelfTest`（游戏内 Mod 管理器的自测按钮、`SheepApi.runSelfTest()`）写入 `.sheep/reports/selftest-report.json`；加载器统计连续初始化失败次数（`recovery.json`），连续 2 次失败后写入 `recovery-needed`，`sheep-play`/`sheep-play-debug` 脚本下次自动以安全模式启动并在成功后清除；安装器升级前将旧 `.sheep` 备份到 `.sheep/backup` 并新增 `rollback`；`doctor`/`report` 包含恢复与自测数据。
- **手机端产品化**：`sheep-mobile-patcher` 无参数或 `gui` 时打开独立 Swing 图形界面（文件选择、兼容性检查、改包并签名、Mod 打包转换、密钥目录）；版本行同步到 0.9.0；文档更新。
- **手机基线同步**：`sheep-loader-android` 中的 `sheep-core`、`sheep-loader`、`sheep-api`、`sheep-installer`（合并手机页签）、适配器、文档与示例匹配 PC 0.9.0 基线；手机运行时支持内置 `sheep.api` 依赖、声明式 JSON 规则、`SelfTest`、overlay 热重载与每 Mod 资源读取（Nashorn 脚本、Mixin/ASM 与 ASM 原生按钮仍仅桌面端）；手机发布包不再包含 `examples/`。
- **便携启动与开发闭环**：`portable [--dry-run]` 准备缓存的只读便携 Sheep 主目录（不安装到游戏目录），并通过自带 JRE / Wine 启动；游戏内 Mod 管理器新增加载顺序上/下移、日志筛选、自测、重载数据/脚本；`SHEEP_DEV=1` 绑定 F11（数据重载）/F12（脚本与规则重载）；`SheepApi.reloadData/reloadScripts/reloadRules`；加载器 `reloadOverlays()` 在 `SheepFiles` 中切换覆盖层；`new-mod <dir> --type data|script|code|mixin` 生成 Mod 脚手架。
- **Mod 分发与签名**：`install-mod <path|url> [--sha256]`、`registry-install <id> [--index]`、`import-workshop`（导入 Steam 创意工坊 `2772750` 中含 Sheep `mod.json` 的项目；官方 `mod.txt` 项目报告为原生管理）、`keygen`、`sign-mod`、`verify-mod`（RSA-2048/SHA256withRSA 旁车 `.sheep.sig`，含清单哈希与密钥指纹）。
- **声明式规则与脚本沙箱**：JSON 规则（`mod.json` 的 `rules`、`RuleEngine`、条件/操作符/占位符、动作列表、取消标志）记录在 `docs/RULES.md` 并附 `examples/example-rules-mod/`；脚本 Mod 支持 `"scriptSandbox": true`（Nashorn ClassFilter 白名单）；脚本/规则懒加载（没有脚本时不启动 JS 引擎）。
- **性能与预检**：`EventBusImpl.hasListeners` 在无监听器时跳过 `FrameEvent` 分配；`preflight` 校验解析后的 `.json` 覆盖结果；报告包含 `workshop.txt`、恢复标记、备份状态与自测报告。
- 示例仍仅保留在源码仓库 `examples/`；发布包仍不附带示例/测试 Mod。
- 新增界面/脚本/手机功能的实机/真机验证仍需按 `docs/TESTING.md` 执行。

### 0.9.0 修订（2026-12-26/27）

- **脚本路径一致**：`examples/example-script-mod`、`new-mod --type script` 与文档统一声明 `"scripts": ["scripts/main.js"]`（路径相对 Mod 根目录）；脚本缺失时 `ScriptRuntime` 记录具体路径提示；`docs/SCRIPTING.md` 记录 Nashorn/JRE 8 的 ES5 及 Java 名称遮蔽注意事项。
- **`check-mod` 文件校验**：校验声明的 `scripts` / `rules` 文件存在于目录或 JAR Mod 内，拒绝绝对路径与 `..`，并检查规则文件为带 `rules` 数组的合法 JSON。
- **Linux 图形界面空白窗口变通**：Linux 上 `InstallerMain` 在缺少 `_JAVA_AWT_WM_NONREPARENTING=1` 时重新以该环境变量执行图形界面；`sheep-manager.sh` 模板导出该变量；修复 Niri/XWayland 及其他重托管/平铺合成器上的空白 Swing 窗口。
- **API 函数表**：新增独立 HTML/JSON 生成器（`scripts/generate-api-html.py`）并生成 `site/sheep-api/` 参考页（API/函数/事件/规则/Hook 表、搜索与平台筛选）。
- **平台矩阵与构建元数据**：新增 16 行 PC 与 Android 能力矩阵（`docs/PLATFORMS.md`，同步到手机文档与 HTML 站点）、三个构建的适配器元数据（大小/SHA-256/Hook 签名摘要）、Hook/Mixin/反射/缺失分类表，以及 HTML 参考页中的 Java/JS/规则/Android/Mixin 模板；修正自述中过时的“16 个 Hook 类 / 55 条 Hook”为当前 22 类 / 67 条。
- **脚本配额与可观测性**：`ScriptFacade` 强制每脚本监听器（512）、调度任务（512）与日志（5000）配额；跟踪 `errorCount()/lastError()`；`ScriptRuntime.diagnosticsSummary()` 报告 loaded/active/loadFailures/runtimeErrors/last errors 并包含在 `SelfTest` 的 scripts 检查中；`docs/SCRIPTING.md` 记录配额并说明 Nashorn ClassFilter 不是强安全边界。

## 0.8.5 — 数据/脚本工具链与大型玩法 API 补齐

- **脚本 Mod 运行时（JavaScript / Nashorn）**：Mod 可在 `mod.json` 中声明 `scripts`；`sheep-api` 在 `LoaderReadyEvent` 之前加载脚本，绑定 `Sheep` 门面（含可取消前置事件在内的全部类型化事件、Hook、调度、每 Mod 配置、动作、内容、UI、世界访问），按脚本隔离错误，并将 `scripts/` 排除出覆盖层候选。新增 `docs/SCRIPTING.md` 与仅源码仓库的 `examples/example-script-mod/`。
- **覆盖层/JSON 补丁预检加固**：`OverlayEngine` 记录无效补丁、缺失基础文件与补丁应用失败诊断；`preflight` 报告这些诊断与加载顺序冲突；`doctor` 已显示冲突数量；目录/归档覆盖扫描排除 `scripts/`。
- **AI Hook**：`AI_Manager.updateAll()`（`AiUpdateEvent`）与 6 类按文明可取消决策步骤（`AiDecisionEvent`：build_invest、recruit_army、recruit_generals、cores_religion、move_units、reorganize_peace）。
- **战斗内部**：`BattleManager.addBattle(Battle)`（`BattleCreatedEvent`）与 `Battle.updateBattle()`（`BattleUpdateEvent`），附带 `BattleView` 元数据。
- **和平条约条款**：`PeaceTreaty.enforceDemands(boolean)` 前可取消的 `PeaceTreatyEvent`，附带 `PeaceTreatyView`（战争 key、双方 id、索要省份、金币、战争赔款、附庸化、政府/宗教要求、军事通行、羞辱、归还省份、分数）。
- **事件条件/结果 Hook**：`Event.runTriggers(int)`（`EventTriggerEvent`，含事件 id/文明/是否通过）与可取消的 `EventOption.executeOutcome(int)`（`EventOutcomeEvent`）。
- **原生菜单注入**：ASM 生成的 `Button` 子类加 Java 回调注册表；`NativeMenu.addButton(...)` 用于一次性注入，`NativeUi.addButton(ScreenId, ...)` 用于按界面持久注入并在安全帧边界执行；移除时注销回调。
- 核心 Hook 现为 **67 条 / 22 个目标类**（三个支持构建离线校验通过）；`GameContractTest` 扩展新玩法与原生按钮反射契约；新增脚本运行时与原生按钮生成测试。
- 不升级到 0.9/1.0：在实机验证继续期间保持 0.8.5。

## 0.8.0 — 1.0 加固（诊断与游戏内管理器）

- **诊断报告（`report` / `bugreport`）**：新增 `java -jar sheep-installer.jar report [--output <zip>]` 命令与图形界面“导出报告”按钮；写出包含环境、状态、体检、覆盖层诊断、适配器摘要、Mod 清单、状态/配置文件与日志尾部（每个日志最后 512 KB）的 zip 包。不包含游戏文件或签名密钥。
- **预检校验（`preflight`）**：覆盖层干跑验证；报告 Mod 解析错误、未解析覆盖目标与加载顺序冲突（多个 Mod 贡献同一目标）。`doctor` 现在提示加载顺序冲突并指向 `preflight`。
- **游戏内 Mod 管理器**：按 **F10**（或主菜单工具栏按钮 **Mod 管理器**，或 `SheepApi.ui().openModManager()`）打开内置覆盖层，显示加载器/API/适配器信息、已安装 Mod（id/名称/版本/来源包/loaded 状态）、为下次启动勾选启停 Mod（安全写入 `sheep-mod/config.json` 并保留 order 与其他键；`sheep.api` 锁定启用）以及最新日志尾部。主菜单工具栏始终包含内置 Mod 管理器入口。
- **新增 `SheepApi` 辅助方法**：`SheepApi.sheepHome()`、`Ui.openModManager()`、`Ui.closeModManager()`、`Ui.isModManagerOpen()`；新增 `ModManagerData` 工具（含单元测试）。
- **文档**：新增 1.0 手动验收清单 `docs/TESTING.md` 与本更新日志。

## 0.7.1 — 发布包精简

- 从 PC 发布包与安装器安装集合中移除示例/测试 Mod；`sheep-mod/` 默认仅安装 `sheep-api.jar`。
- 发布守卫拒绝包内出现任何 `examples/` 目录或示例 jar。

## 0.7.0 — sheep-api 全面升级

- 每 Mod 独立配置（`SheepApi.config(modId, fileName)`）、`ModConfig.save()` 失败处理与 `trySave()`。
- `Actions` 返回带校验、主线程检查与失败日志的 `ActionResult`；修复 `cancelAllRecruits` 误报成功。
- `EventBus` 支持 `Dispatch.MAIN_THREAD`、监听器参数克隆、`Cancellable` 前置事件。
- 新增 20 条核心 Hook（共 55 条 / 16 个目标类）：可取消的宣战/建造/招兵/军队移动/省份归属/菜单点击/右键，以及建造取消/拆除、贷款、科技/研究、省份控制者、战斗起止、围城状态/进度、法案通过、事件决策、悬停。
- 类型化内容包装（建筑/科技/事件/政府/宗教/法案/单位/军队/剧本）与按 id/tag 查询；`ProvinceData5`–`10` 与人口数据。
- 外交附庸/宗主/宿敌/防御条约/被保证/关系；文明科技/贷款/厌战度；经济贷款。
- `Civilization.all` / `Province.all` / `Army.all` 按帧世界缓存；tag/name/key/owner 查询。
- UI：`ScreenIds` 覆盖 Steam `MenuManager` 全部 165 个视图字段；快捷键、主菜单工具栏按钮、Mod 设置中心/页面、确认/输入对话框；`NativeUi.enqueue` 安全修改队列；类型化 `NativeButton`/`NativeText`/`NativeSlider`。
- 每 Mod 资源读取；`Localization` 读取游戏语言；`Scheduler.submit/callOnMainThread` 与按秒任务；`TextFormat` 与区域设置无关；`FontManager` 流泄漏修复。
- libGDX 编译基线 1.10.0（Steam 运行时；兼容旧版 1.13.0 构建）。
- 针对三个支持构建的离线 `GameContractTest`；16 类 / 55 条 Hook 变换测试；重写 `docs/API.md` 与 `docs/API_COOKBOOK.md`。

## 0.6.1 — Steam game.jar 支持

- `GameTarget` 自动识别 Steam `game.jar`（优先）或旧版 `aoh3.exe`；内置适配器 `aoh3-win32-20261219`。
- 安装器记录 `launchFile`；状态/体检/图形界面/命令行/启动脚本支持 `game.jar`；安装/卸载包装脚本自动识别两种布局。

## 0.6.0 及更早

- PC/手机拆分、`sheep-core` 抽离、Mixin 0.15.5、数据/资源虚拟覆盖层、JSON 补丁、语言覆盖、安装器/管理器图形界面、诊断命令行、0.5.1 API 事件/动作/内容查询、手机 APK 改包工具与运行时。
