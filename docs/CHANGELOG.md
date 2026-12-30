# Changelog

## 0.9.6 — 通用方法 Hook、对象/存档扩展、UI/地图/编辑器与 UFMS 预留
- **通用方法级 Hook（PC + Android）**：新增 `sheep.api.hook.MethodHooks` / `MethodHook` / `MethodHookContext` / `MethodInfo` / `HookOperation` / `HookRegistration`，支持 `before/after`、改参数、改返回值、跳过原方法、`self` 引用、异常隔离、优先级排序、稳定 ID 别名、方法索引 JSON 加载与能力查询；`SheepApi.methodHooks()` 为公开入口，`SheepApiRuntime` 启动时自动读取 `sheep-mod/.sheep/method-index.json`。
  - PC 新增 `GenericMethodHookTransformer` 接入 `SheepTransformer`，按描述符为任意已注册方法生成 ASM wrapper；Android 同步共享 PC `sheep-loader` 模块。
  - Android 新增 `GenericHookSpec` / `GenericSmaliPatcher`，改包阶段支持 `--hook owner#method(descriptor)`、`--hook-file <json>`、`--hook-all-hookable`；wrapper 调用 `MobileHooks.isMethodHooked/beforeMethod/afterMethod`，运行时统一走 `MethodHookBridge` → `MethodHooks`，新增方法 Hook 不需要改 Loader Java 代码。
  - `Save_1` 抛异常时原来的异常仍继续抛出，同时通过 `GameHooks.SAVE_FAILED` 触发 `SaveDataEvent.SAVE_FAILURE`。
- **原生对象访问与主线程任务**：新增 `GameObject`、`GameObjects` 与 `GameTasks`；`SheepApi.refreshWorld()` 刷新按帧世界缓存。
- **存档扩展**：新增 `SaveData`、`SaveDataStore`、`SaveDataEvent`，按存档槽 + modId 隔离为 `sheep-mod/.sheep/save-data/<slot>/<modId>.json` 旁车文件，原子写入，mod 禁用后保留；`SheepApi.saveData(modId)` 为公开入口。
- **UI 接管 / 输入 / 地图相机**：新增 `UiInput` 与 `Ui.input()` 输入拦截器链；新增 `MapView` / `SheepApi.mapView()` 地图坐标、缩放、相机与绘制 Hook；旧 2024 构建缺少 `MapCamera` 时安全降级。
- **剧本编辑器接口**：新增 `ScenarioEditor` / `EditorData` / `EditorDataStore`；读取当前编辑 Details/tag/campaign，支持自定义页面/入口挂载与按 mod + 剧本隔离的旁车数据保存/读取/复制/导出/导入。
- **UFMS 预留接口**：新增 `Ufms` 指令注册/拦截/分发、参与者身份/顺序、时间控制、快照采集/恢复占位与 `UfmsProvider` 扩展点。
- **自动化版本索引/差异工具（Android）**：新增 `ApkIndexer`（`index-apk`）与 `IndexDiff`（`diff-index`），补充 `MobilePatcherMain`/`PatchOptions` 通用 Hook 选项。
- **文档与测试**：同步 API/API_COOKBOOK/MOBILE/PLATFORMS/TESTING 等文档与生成站点；新增方法 Hook、通用 smali、APK 索引、对象访问、存档、输入、编辑器与 UFMS 测试；`GameContractTest` 增加地图/编辑器签名校验。
- **版本同步**：版本号同步到 **0.9.6**（`pom.xml`、`Adapter.VERSION_CODE = 906`、加载器/API/安装器常量、适配器 `loaderApi`、示例、打包脚本与函数表站点）；不移动既有 `v0.9.5` tag/Release，已冻结 Java API 只做加法。

### 0.9.6 追加 — 原生结算 Hook 事件目录（版本号不变）
- 新增共享 `SettlementHookCatalog`、`SettlementHooks`、`SettlementCatalog` 与 9 类类型化事件（经济/财政/科研/建设/军队到达/伤亡/灭国/投降/胜负），共映射 30 个原生方法入口；`SheepApi.settlementCatalog()` 可枚举目录。
- PC/Android 通过通用方法 Hook 后端自动生成 wrapper（PC 启动时 ASM；Android 改包时 `ApkPatcher` 自动附加 30 个可选 smali wrapper，缺失入口跳过并写入 notes）；`SheepApiRuntime` 启动时注册目录并把 before/after 调用转发为类型化事件与 `GameHookEvent`。
- `SurrenderEvent` before 可取消；`CasualtyEvent` 覆盖 `Battle.updateBattle_SummaryCasualties`、`Province.armyDestroyed`、`War.addCasualties`；`CountryEliminatedEvent` 覆盖 `Game.removeCivilization` 与外交清理；`VictoryDefeatEvent` 读取失败判定、存活文明数与 `GAME_LOST` 画面。
- 脚本/规则新增 `economysettlement`、`financesettlement`、`researchsettlement`、`constructionsettlement`、`armyarrival`、`casualty`、`countryeliminated`、`surrender`、`victorydefeat` 事件名；文档与函数表站点同步更新。
- 本追加未修改版本号（仍为 0.9.6 / versionCode 906），未创建新 tag 或 GitHub Release；旧 0.9.6 补丁 APK 需用新 patcher 重新改包才能获得原生结算事件。

## 0.9.5 — Fabric 风格 schemaVersion 3 与 Gauntlet 修复
- **Mod 格式升级（硬切 `schemaVersion: 3`）**：共享 `sheep-core`/`sheep-api`/加载器与 Android 运行时同步到 Fabric 风格顶层字段（`schemaVersion`、`id`、`version`、`name`、`description`、`authors`、`contributors`、`contact`、`license`、`icon`、`environment`、`entrypoints`、`mixins`、`depends`、`recommends`、`suggests`、`breaks`、`conflicts`、`provides`、`jars`、`custom`）；旧 `schema: 2` 清单返回明确迁移错误；sheep 专属字段统一放在 `custom.sheep`（`loadAfter`/`priority`/`rules`/`scripts`/`scriptSandbox`/`embeddedCode`/`encryptedArchive`/`rainfall`）。
- **平台与依赖模型**：删除 `game` 构建版本筛选，改用 `environment: "*" | "pc" | "android"`；`entrypoints` 按 `main` + `android` 执行多个入口类；`depends` 支持字符串/数组 OR、空格/逗号 AND、`||` OR；`recommends`/`suggests` 可选、`breaks`/`conflicts` 命中禁用声明方、`provides` 别名；虚拟 `sheeploader` 与 Android 内置 `sheep.api` 自动满足依赖；非法 SemVer 范围只禁用对应 Mod。Android 解析器继续拒绝生效的 Mixin 配置（仅 `environment: "pc"` 的 Mixin 不生效也不拒绝），拒绝嵌套 JAR（提示先用 `pack-mod` 合并），代码 Mod 必须是含 `classes*.dex` 的 DEX jar。
- **Gauntlet 修复同步**：`ModResolver` 非法范围隔离；`MobileLoaderContext.readResource`/`ResourceManager` 拒绝前导 `/`；`SheepApi.config`/`ModConfig` 拒绝文件名路径穿越；脚本监听器异常后移出 loaded/active；示例/gauntlet 清单与 `MobileRuntimeTest` 全部迁移到 `schemaVersion: 3`，`custom.sheep` 路径同步到 `ScriptRuntime`/`RuleEngine`/`SheepMobileRuntime`。
- **工具与文档**：Android 模块与 PC 共享基线同步到版本 **0.9.5**（`pom.xml`、`Adapter.VERSION_CODE = 905`、适配器 `loaderApi`、示例、文档、打包脚本与函数表站点）；`docs/MOD_FORMAT.md`、`API_STABILITY.md`、`MOBILE.md` 等补充 `schemaVersion: 3`、`custom.sheep`、Android 权限/嵌套 JAR 说明；`sheep-crypto` 清单与工具同步新格式；冻结的 Java API 签名保持不变。

## 0.9.4 — 工程化与加密 Mod 支持
- **版本同步**：版本号同步到 **0.9.4**（`pom.xml`、加载器/API/安装器常量、`Adapter.VERSION_CODE = 904`、适配器 `loaderApi`、示例、当前版本文档、打包脚本与函数表站点）；Android 共享基线同步到 PC 0.9.4。
- **加密 Mod（`sheep-crypt-v1`）**：新增 `encryptedArchive` 外层声明与 Android 运行时解析前解密流程；配套独立工程 `sheep-crypto`（独立 core `.jar/.dex`、PC/Android 解密 Mod、加密工具、参考密钥服务端）。归档使用 ZIP STORE 纯归档并对每个文件独立 AES-256-GCM 加密；`game/` 资源、`patches/`、`lang/` 与 `MobileLoaderContext.readResource` 通过解密条目加载，DEX 通过 `InMemoryDexClassLoader` 在内存加载。密钥通过服务端 token 校验 + ECDH/HKDF 包装随机 DEK 下发，支持 `serverUrl`/`clientToken`/`expectedServerToken`；第一版不支持加密 Mixin/embeddedCode/android-permissions。新增 `OverlayEngine` 虚拟条目源、`ModResolution.decryptedEntries`、Android 解密加载端到端测试。
- **加密 Mod 双密钥模式**：`encryptedArchive` 新增 `keyMode: "offline" | "server"`；离线模式用解密 Mod 内置离线公钥包装随机 DEK（`wrappedKey`/`ephemeralPublicKey`/`keySalt`），无需联网/不绑设备；服务器模式仍为制作组可选；两种模式共用同一套 `ArchiveCrypto` 解密核心。`sheep-crypto` 增加 `keygen` 与离线密钥包装/解包测试。
- **保护与签名增强**：加密 Mod 的解密资源改为纯内存 overlay 文件句柄，不再写入 `.sheep/cache/overlay` 明文；加载器自动验证可选的 `<mod>.sheep.sig` 签名（有效的记录作者与公钥指纹，篡改的禁用并报 `signature invalid`，未签名 Mod 仍可加载）；新增 `author` 字段；`sheep-crypto` 全部产物使用 R8 混淆去调试信息（仅保留反射入口），并增加 `loader-api-stub` 编译期接口模块与 CI/Maven Wrapper。
- **工程化与构建修复**
- **干净源码构建修复**：在父 `pom.xml` 中为 Maven Compiler 显式设置 `<proc>none</proc>`，避免 Sponge Mixin 注解处理器在缺少目标游戏类时导致 `sheep-api` / Mixin 示例的干净构建失败；补充 JDK 17 推荐说明、Maven Wrapper（`./mvnw`，Maven 3.9.11）与 GitHub Actions CI（`./mvnw -B clean test`、站点 `--check`）。
- **发布脚本与文档一致**：新增 `scripts/make_release_archive.py`（仅用 Python 标准库），`scripts/package.sh` 在发布守卫后自动生成 `sheep-loader-android-<version>.zip`、源码 zip 及对应 `.sha256`（`--pc-only` 使用独立命名），无需系统 `zip` 命令；更新 `BUILDING.md`/`TESTING.md`。
- **声明式冲突 `conflicts`**：`mod.json` 新增可选 `conflicts`（`mod id -> SemVer 范围` 对象或 mod id 数组）；解析器在冲突目标启用且版本匹配时禁用声明方、传播依赖失败并支持双方互斥（Android 端内置 `sheep.api` 也按当前 API 版本参与判断）；配置禁用目标可解除冲突。新增解析/互斥/配置覆盖测试和 `MOD_FORMAT.md` 文档。
- **测试结构补强**：纯 `sheep-core` 测试（`JsonTest`、`SemVerTest`、`LanguagePropertiesTest`、`LoggingTest`、`OverlayEngineTest`、`ModResolverTest`、`SheepFilesTest`）迁入 `sheep-core/src/test`；新增安装/升级备份/回滚/卸载生命周期与 `ModTools` 密钥/签名/验签/篡改/本地安装/脚手架测试；`GameContractTest`/`HookTransformerTest`/`AdapterGeneratorTest` 支持 `SHEEP_TEST_GAME_FIXTURES` 或 `-Dsheep.test.game.fixtures`，显式配置无效时失败而非静默跳过。
- **站点生成确定性**：`generate-api-html.py` 从 `Adapter.java` 读取版本（不再硬编码），移除生成时间/当前提交号等非确定字段，新增 `--check` 模式并在 CI 校验，站点可复现。
- **许可证主体明确**：`LICENSE-CLOSED-SOURCE.md` 与 README 的版权持有人统一为 `sheep_mc`（GitHub `@sheep-mc`），与 CLA 保持一致。

## 0.9.3 — UI input, CJK font & declareWar crash fixes
- Fixed unclickable custom UI at the root: full-screen `screenLayer` and `UiLayer` groups now use `Touchable.childrenOnly` (the topmost DEBUG layer previously swallowed every Stage hit); toolbar/ModManager root tables no longer block lower layers. The UI input processor also reattaches itself each frame if the game or another mod replaces `Gdx.input`'s `InputProcessor` (recursively checking `InputMultiplexer` chains to avoid double-wrapping), pointer input tries candidate coordinate mappings with a pointer-sticky mapping across down/drag/up and logs candidate hit types, and the 8218 modal accepts any left click (plus Esc/Enter/Space) as a top-level fallback.
- The 8218 modal now displays `团协会-rainfall-8218不出品`, uses the game's bundled CJK font, and closes from OK, backdrop, any left click, Esc, Enter or Space.
- Custom UI now defaults to the game's bundled CJK font (`game/fonts/NotoSansCJKkr-Regular.otf`, falling back to `DOSGothic.ttf`) whenever `UiTheme.fontPath` is not set, instead of the Latin-only libGDX `BitmapFont`, so Chinese mod names and labels render instead of tofu boxes; font selection/failure is logged under `[sheep-ui]`.
- On UI init, a real window-vs-screen resolution mismatch (beyond 32x64px title-bar/border decoration deltas) logs a warning and opens a modal prompt (`您当前分辨率与屏幕分辨率不符，是否改到屏幕分辨率`); choosing 是 saves the screen resolution via the game's desktop settings and calls `setWindowedMode`/`setFullscreenMode`, while 否 keeps the current size and relies on multi-mapping input.
- Fixed declaring war crashing the game with `NoSuchMethodError: sheep.loader.hooks.SheepHooks.onDeclareWarBefore(IIZLjava/util/List;Z)Z`: the injected bytecode descriptor now matches `SheepHooks.onDeclareWarBefore(int, int, boolean, Object, boolean)`, and `HookTransformerTest` now verifies every transformed `INVOKESTATIC` call to `SheepHooks` resolves to an actual method name/descriptor.
- Added a monotonic numeric version code (`Adapter.VERSION_CODE = 903`, also written to `state.json` and shown by installer `status`/`version`); update checker accepts `"versionCode"` in its JSON source and compares it directly (larger = newer), falling back to numeric component-wise SemVer comparison otherwise (e.g. `0.9.114514 < 0.10.1`).
- Version metadata synced to **0.9.3** across `pom.xml`, loader/API/installer constants, adapters' `loaderApi`, examples, current-version docs, packaging scripts and the generated function-table site.
- Added tests for `GameReady` automatic trigger integration, metadata flag parsing, trigger matching and the UI overlay; existing `0.9.x` `loaderApi` compatibility is unchanged.

- **Android baseline sync**: `sheep-loader-android` shared modules (`sheep-core`, `sheep-loader`, `sheep-api`, `sheep-installer`), adapters, examples, current-version docs and the generated API site synced to the PC **0.9.3** baseline (UI input/CJK font/declareWar fixes, 8218 modal, `versionCode = 903` numeric update comparison); `sheep-mobile-*` modules, the mobile GUI tab and `docs/MOBILE.md` remain Android-specific, and the README/docs split follows the new docs layout.

### 0.9.3 文档与验证记录（2026-12-28）
- **实机验证**：项目作者本人与多名受邀测试者完成长时间实机运行验证（覆盖 PC 启动/运行与 Android 改包/运行），未发现问题；同步更新 `README.md`、`docs/PLATFORMS.md`、`docs/TESTING.md`、`docs/ARCHITECTURE.md`、`docs/API.md` 中的实机状态，并重新生成 `site/sheep-api/` 平台矩阵。
- **Termux 本地改包文档**：`README.md` 增加入口，`docs/MOBILE.md` 新增 OpenJDK 17 + `termux-setup-storage` 下运行 `info`/`patch --dry-run`/`patch`、临时目录/内存/磁盘/keystore 备份与 `termux-open` 安装说明。
- **贡献者许可协议（CLA）**：新增 `CLA.md`（v1.0，2026-12-28 生效），并更新 `CONTRIBUTING.md`、`LICENSE-CLOSED-SOURCE.md`、`README.md` 与 `docs/README.md`：贡献者保留贡献版权，同时授权项目方将贡献按 GPL-3.0-or-later 与 Sheep Authorized Closed-Source License 双许可使用和分发（含向闭源被许可方再许可）；CLA 生效前已提交的贡献不自动追溯。
- **API 冻结与兼容规范**：新增 `docs/API_STABILITY.md`，明确公开 API 自 0.9.3 起冻结、1.0.0 不破坏兼容；推荐 Mod 使用 `loaderApi: ">=0.9.0, <2.0.0"` 与 `dependencies["sheep.api"]: ">=0.9.0, <2.0.0"` 覆盖 0.9.0+ 与 1.0+，替代只覆盖 0.9.x 的 `^0.9.x`；同步更新 API/MOD_FORMAT/COOKBOOK/RULES/SCRIPTING/MOBILE/TESTING 示例、示例 `mod.json`、README、文档索引、CHANGELOG 与站点生成器。
- **显式按需嵌入代码（embeddedCode）**：`mod.json` 新增可选 `embeddedCode` 声明（PC `jar` / Android `dex` + `entry` + `method`）；仅在显式声明且由 Mod 通过 `LoaderContext.hasEmbeddedCode()/runEmbeddedCode(args...)` 调用时执行，加载器从不自动执行；Android 端使用 `InMemoryDexClassLoader` 按需加载嵌入 `.dex`；未声明、路径越界、平台不匹配或文件头无效会在解析阶段报错。补充 ModResolver、EmbeddedJarRunner、Android 嵌入 DEX 测试与文档。
- **Android 权限声明（`android-permissions.json`）**：声明了 `embeddedCode.dex` 的 Android Mod 可在 Mod 根部通过 `android-permissions.json` 声明 `android.permission.*` 权限（如 `INTERNET`、`ACCESS_NETWORK_STATE`、`CAMERA`）；解析期校验格式、权限名与 `embeddedCode.dex` 依赖，启动时汇总启用 Mod 的声明，对改包 APK Manifest 中已声明但未授予的权限通过游戏 Activity 请求，未在 Manifest 声明的权限记录警告并跳过；该文件属于元数据，不进入 overlay。Patcher 默认向 Manifest 加入 `INTERNET`/`ACCESS_NETWORK_STATE`，新增可重复 `--permission` 选项（CLI 与 `sheep-cli mobile patch` 均支持）用于其它权限；补充解析、运行时、patcher 与 overlay 测试及文档。

## 0.9.2 — metadata-triggered 8218 easter egg
- Added a hidden metadata-triggered easter egg: when an active mod's manifest has name `8218` and a truthy `rainfall` flag (`"rainfall": true`, nested `metadata.rainfall`, or a literal `rainfall=true` value), a centered modal window showing `8218` opens once after `GameReady`; the flag is carried through `ModInfo`, and disabled/safe-mode mods or other names do not trigger it.
- Version metadata synced to **0.9.2** across `pom.xml`, loader/API/installer constants, adapters' `loaderApi`, examples, current-version docs, packaging scripts and the generated function-table site.
- Added tests for metadata flag parsing, trigger matching and the UI overlay; existing `0.9.x` `loaderApi` compatibility is unchanged.

## 0.9.1 — version sync & contribution policy
- Bumped loader/API/packaging metadata to **0.9.1** across `pom.xml`, `Adapter.LOADER_VERSION`/`API_VERSION`, `SheepApi.API_VERSION`, installer constants, adapters' `loaderApi`, examples, current-version docs, packaging scripts and the generated function-table site.
- Added `CONTRIBUTING.md`: advance notice to `sheep_mc` is required before major modifications, core loader/Hook/Mixin pipeline changes, or route/architecture changes.
- Fixed `OverlayEngine.affects()` for libGDX `I18NBundle` extension-less base handles (e.g. `game/languages/Bundle`): when an overlay contributes `Bundle.properties` / `Bundle_*.properties` siblings, the base handle is now wrapped so locale lookups see the overlay; regression assertions added in `OverlayEngineTest`.
- No API signature changes. Existing mods declaring `loaderApi: "^0.9.0"` remain compatible under SemVer (`>=0.9.0 <0.10.0`).

## 0.9.0 — 1.0 readiness: selftest/recovery, mobile GUI, hot reload & mod distribution
- **Self-test & crash recovery**: built-in `SelfTest` (`SelfTest` button in in-game Mod Manager, `SheepApi.runSelfTest()`) writes `.sheep/reports/selftest-report.json`; loader counts consecutive init failures (`recovery.json`), writes `recovery-needed` after 2 failures and `sheep-play`/`sheep-play-debug` scripts automatically launch in safe mode for that run; installer backs up previous `.sheep` to `.sheep/backup` before upgrades and adds `rollback`; `doctor`/`report` include recovery/selftest data.
- **Mobile productization**: `sheep-mobile-patcher` now opens a standalone Swing GUI with no args or `gui` (file pickers, compatibility check, patch+sign, mod pack conversion, keystore/key folder); version line synced to 0.9.0; docs updated.
- **Mobile baseline sync**: `sheep-core`, `sheep-loader`, `sheep-api`, `sheep-installer` (merged with the mobile tab), adapters, docs and examples in `sheep-loader-android` now match the PC 0.9.0 baseline; the mobile runtime supports built-in `sheep.api` dependencies, declarative JSON rules, `SelfTest`, overlay hot reload and per-mod resource reads (Nashorn scripts, Mixin/ASM and ASM native buttons remain desktop-only); mobile release packages no longer contain `examples/`.
- **Portable launch & dev loop**: `portable [--dry-run]` prepares a cached read-only portable sheep home (no installation in game dir) and launches via bundled JRE / Wine; in-game Mod Manager adds load-order Up/Dn, log filter, Self-Test, Reload Data/Scripts; `SHEEP_DEV=1` binds F11 (data reload) / F12 (scripts+rules reload); `SheepApi.reloadData/reloadScripts/reloadRules`; loader `reloadOverlays()` swaps overlay in `SheepFiles`; `new-mod <dir> --type data|script|code|mixin` scaffolds mods.
- **Mod distribution & signing**: `install-mod <path|url> [--sha256]`, `registry-install <id> [--index]`, `import-workshop` (Steam Workshop `2772750` items with sheep `mod.json`; reports official `mod.txt` items as natively managed), `keygen`, `sign-mod`, `verify-mod` (RSA-2048/SHA256withRSA sidecar `.sheep.sig`, manifest hash + key fingerprint).
- **Declarative rules & script sandbox**: JSON rules (`mod.json` `rules`, `RuleEngine`, conditions/operators/placeholders, action list, cancel flag) documented in `docs/RULES.md` with `examples/example-rules-mod/`; script mods support `"scriptSandbox": true` (Nashorn ClassFilter allow-list); script/rules load lazily (no JS engine if no scripts).
- **Performance & preflight**: `EventBusImpl.hasListeners` skips `FrameEvent` allocation when unused; `preflight` validates resolved `.json` overlay results; report includes `workshop.txt`, recovery markers, backup state and selftest report.
- Samples remain source-repository-only (`examples/`); release package still ships no example/test mods.
- Real-game/on-device validation for new UI/script/mobile features still required (see `docs/TESTING.md`).

### 0.9.0 修订（2026-12-26/27）
- **Script path consistency**: `examples/example-script-mod`, `new-mod --type script`, and docs now declare `"scripts": ["scripts/main.js"]` (paths are relative to the mod root); `ScriptRuntime` logs a concrete path hint when a script is missing; `docs/SCRIPTING.md` documents Nashorn/JRE 8 ES5 and Java-name shadowing caveats (`Boolean.TRUE` etc.).
- **`check-mod` file validation**: validates that declared `scripts` / `rules` files exist inside directory or jar mods, rejects absolute/`..` paths, and checks rule files are valid JSON with a `rules` array.
- **Linux GUI blank-window workaround**: `InstallerMain` re-executes GUI launches with `_JAVA_AWT_WM_NONREPARENTING=1` when missing on Linux; `sheep-manager.sh` template exports it; fixes blank Swing windows on Niri/XWayland and other reparenting/tiling compositors.
- **API function table**: added standalone HTML/JSON generator (`scripts/generate-api-html.py`) and generated `site/sheep-api/` reference (API/functions/events/rules/Hook tables, search & platform filters).
- **Platform matrix & build metadata**: added 16-row PC vs Android capability matrix (`docs/PLATFORMS.md`, synced to mobile docs and HTML site), three-build adapter metadata (size/SHA-256/Hook signature digest), Hook/Mixin/reflection/missing classification table, and Java/JS/rules/Android/Mixin templates in the HTML reference; corrected README stale "16 Hook classes / 55 hooks" text to current 22 classes / 67 hooks.
- **Script quotas & observability**: `ScriptFacade` now enforces per-script listener (512), scheduled-task (512) and log (5000) quotas; tracks `errorCount()/lastError()`; `ScriptRuntime.diagnosticsSummary()` reports loaded/active/loadFailures/runtimeErrors/last errors and is included in `SelfTest`'s scripts check; `docs/SCRIPTING.md` documents quotas and clarifies Nashorn ClassFilter is not a hard security boundary.

## 0.8.5 — data/script tooling & large-gameplay API completion
- **Script mod runtime (JavaScript / Nashorn)**: mods can declare `scripts` in `mod.json`; `sheep-api` loads scripts before `LoaderReadyEvent`, binds a `Sheep` facade (events incl. cancellable before-events, hooks, scheduling, per-mod config, actions, content, UI, world access), isolates errors per script, and excludes `scripts/` from overlay candidates. New `docs/SCRIPTING.md` + source-only `examples/example-script-mod/`.
- **Overlay/JSON-patch preflight hardening**: `OverlayEngine` now records diagnostics for invalid patches, missing bases and failed patch applications; `preflight` reports them and load-order conflicts; `doctor` already surfaces conflict counts; `scripts/` excluded from directory/archive overlay scans.
- **AI hooks**: `AI_Manager.updateAll()` (`AiUpdateEvent`) and 6 per-civ cancellable decision steps (`AiDecisionEvent`: build_invest, recruit_army, recruit_generals, cores_religion, move_units, reorganize_peace).
- **Battle internals**: `BattleManager.addBattle(Battle)` (`BattleCreatedEvent`) and `Battle.updateBattle()` (`BattleUpdateEvent`) with `BattleView` metadata.
- **Peace treaty terms**: cancellable `PeaceTreatyEvent` before `PeaceTreaty.enforceDemands(boolean)` with `PeaceTreatyView` (war key, civ ids, demanded provinces, gold, war reparations, vassalization, government/religion demands, military access, humiliate, return provinces, scores).
- **Event condition/outcome hooks**: `Event.runTriggers(int)` (`EventTriggerEvent` with event id/civ/passed) and cancellable `EventOption.executeOutcome(int)` (`EventOutcomeEvent`).
- **Native menu injection**: ASM-generated `Button` subclass with Java callback registry; `NativeMenu.addButton(...)` for one-off injection and `NativeUi.addButton(ScreenId, ...)` persistent per-screen buttons injected at safe frame boundaries; callbacks unregistered on removal.
- Core hooks now **67 hooks / 22 target classes** (all three supported builds offline-verified); `GameContractTest` extended for the new gameplay and native-button reflection contracts; new script runtime and native button generation tests.
- No version bump to 0.9/1.0: kept as 0.8.5 while real-game validation continues.

## 0.8.0 — 1.0 hardening (diagnostics & in-game manager)
- **Diagnostic report (`report` / `bugreport`)**: new `java -jar sheep-installer.jar report [--output <zip>]` command and GUI "Export report" button; writes a zip bundle with environment, status, doctor, overlay diagnostics, adapter summary, mod inventory, state/config files and log tails (last 512 KB per log). No game files or signing keys are included.
- **Preflight validation (`preflight`)**: dry-run overlay validation; reports mod resolution errors, unresolved overlay targets and load-order conflicts (targets with contributions from multiple mods). `doctor` now mentions load-order conflicts and points to `preflight`.
- **In-game Mod Manager**: press **F10** (or use main-menu toolbar button **Mod Manager**, or `SheepApi.ui().openModManager()`) to open the built-in overlay showing loader/API/adapter info, installed mods (id/name/version/package/loaded state), toggle mods for the next launch (safely writes `sheep-mod/config.json` while preserving order/extra keys; `sheep.api` is locked enabled), and the latest log tail. Main-menu toolbar now always includes a built-in Mod Manager entry.
- **New `SheepApi` helpers**: `SheepApi.sheepHome()`, `Ui.openModManager()`, `Ui.closeModManager()`, `Ui.isModManagerOpen()`; new `ModManagerData` utility (unit tested).
- **Docs**: added `docs/TESTING.md` manual acceptance checklist for 1.0 and this changelog.

## 0.7.1 — release package cleanup
- Removed example/test mods from the PC release package and installer install set; `sheep-mod/` defaults to only `sheep-api.jar`.
- Release guard rejects any `examples/` directory or example jar in the package.

## 0.7.0 — sheep-api overhaul
- Per-mod config (`SheepApi.config(modId, fileName)`), `ModConfig.save()` failure handling + `trySave()`.
- `Actions` return `ActionResult` with validation, main-thread guard and failure logging; fixed `cancelAllRecruits` false success.
- `EventBus` `Dispatch.MAIN_THREAD`, listener argument cloning, `Cancellable` before-events.
- 20 new core hooks (55 total / 16 target classes): cancellable war/building/recruit/army-move/province-owner/menu-click/right-click, plus building cancel/destroy, loans, tech/research, province controller, battle start/end, siege status/progress, law adoption, event decision, hover.
- Typed content wrappers (buildings/tech/events/governments/religions/laws/units/armies/scenarios) with by-id/tag lookups; `ProvinceData5`–`10` + population data.
- Diplomacy vassals/overlord/rivals/defensive pacts/guaranteedBy/relations; Civilization tech/loans/war weariness; Economy loans.
- Per-frame world cache for `Civilization.all` / `Province.all` / `Army.all`; tag/name/key/owner lookups.
- UI: `ScreenIds` covers all 165 Steam `MenuManager` view fields; keybindings, main-menu toolbar buttons, Mod Settings hub/pages, confirm/input dialogs; `NativeUi.enqueue` safe mutation queue; typed `NativeButton`/`NativeText`/`NativeSlider`.
- Per-mod resource reading; `Localization` reads game language; `Scheduler.submit/callOnMainThread` and seconds-based tasks; `TextFormat` locale-stable; `FontManager` stream leak fix.
- libGDX compile baseline 1.10.0 (Steam runtime; compatible with 1.13.0 old builds).
- Offline `GameContractTest` against all three supported builds; 16-class / 55-hook transform tests; `docs/API.md` rewrite and `docs/API_COOKBOOK.md`.

## 0.6.1 — Steam game.jar support
- `GameTarget` auto-detects Steam `game.jar` (preferred) or legacy `aoh3.exe`; bundled adapter `aoh3-win32-20261219`.
- Installer records `launchFile`; status/doctor/GUI/CLI/launch scripts support `game.jar`; install/uninstall wrappers auto-detect both layouts.

## 0.6.0 and earlier
- PC/mobile split, sheep-core extraction, Mixin 0.15.5, data/asset virtual overlay, JSON patches, language overlay, installer/manager GUI, diagnostics CLI, 0.5.1 API events/actions/content lookup, mobile APK patcher/runtime.

---

## 附：详细版本记录（迁移自旧 README）

以下为旧 README 中保留的中文详细版本说明，与上方英文条目对应，便于查阅完整历史。

- **0.6.1（Steam 正版支持）**：新增 `GameTarget` 自动识别 Steam `game.jar`（优先）或旧版 `aoh3.exe`；内置 `aoh3-win32-20261219` 适配器；安装器状态记录 `launchFile`；启动脚本/安装脚本自动适配 `game.jar`。
- **0.9.3（UI 输入、中文字体与宣战修复）**：修复自定义 UI 点击无反应（全屏图层 `Group` 改为 `Touchable.childrenOnly`，输入处理器每帧保活、多坐标映射兜底）；`UiTheme.fontPath` 未指定时默认加载游戏自带 CJK 字体，修复 Mod Manager 中文显示为方块；分辨率与屏幕分辨率明显不符时弹出模态确认框，选“是”保存配置并切换窗口分辨率，标题栏/边框小偏差不再误报；8218 窗口文案改为 `团协会-rainfall-8218不出品` 并支持任意左键/背景/OK/Esc/Enter/Space 关闭；修复宣战闪退（`onDeclareWarBefore` 注入描述符与 `SheepHooks` 不一致）并新增 Hook 调用签名回归校验。版本号、适配器、示例、文档、打包脚本与函数表站点同步到 **0.9.3**。
- **Android 端同步（0.9.3）**：`sheep-loader-android` 的共享模块（`sheep-core`/`sheep-loader`/`sheep-api`/`sheep-installer`）、适配器、示例、当前版本文档与函数表站点同步到 PC 0.9.3 基线（UI 输入/CJK 字体/宣战描述符修复、8218 彩蛋、单调 `versionCode=903`）；保留 `sheep-mobile-*` 模块、`sheep-manager` 手机端页签与 `docs/MOBILE.md`，新增 Android 版 README 及 `docs/README.md`/`USAGE.md`/`ARCHITECTURE.md`/`BUILDING.md`；`UiRuntime` 在 Android 上跳过桌面 AWT 分辨率检测；重新生成运行时 DEX 并通过发布守卫。
- **0.9.2（8218 彩蛋）**：新增隐藏元数据彩蛋：启用的 Mod 满足 `name` 为 `8218` 且带 `rainfall=true` 标记（支持布尔 `true`、字符串 `"true"`/`"1"`/`"yes"`、嵌套 `metadata.rainfall` 或任意字段值 `rainfall=true`）时，在 `GameReady` 后打开一个显示 `8218` 的居中模态窗口；安全模式/被禁用 Mod/其他名字不触发。版本号、适配器、示例、文档、打包脚本与函数表站点同步到 **0.9.2**。
- **0.9.1（版本同步、贡献要求与语言覆盖修复）**：PC 主仓库版本号从 0.9.0 同步到 0.9.1（`pom.xml`、加载器/API/安装器常量、适配器 `loaderApi`、示例、当前版本文档、打包脚本与函数表站点）；新增 `CONTRIBUTING.md`，明确大幅修改、核心加载器/Hook/Mixin 管线修改、路线修改前需通知 `sheep_mc`；修复 `OverlayEngine.affects()` 对 libGDX `I18NBundle` 无扩展名基础句柄（如 `game/languages/Bundle`）的覆盖检测，使 `Bundle.properties` / `Bundle_*.properties` 语言覆盖能被 locale 查找命中；无 API 签名变更，已有 `loaderApi: "^0.9.0"` mod 仍兼容。
- **0.9.0（1.0 就绪：自测/恢复、手机端 GUI、热重载与 mod 分发）**：
  - **自测与崩溃恢复**：内置 `SelfTest`（游戏内 Mod Manager 的 Self-Test 按钮或 `SheepApi.runSelfTest()`）写 `.sheep/reports/selftest-report.json`；加载器记录连续启动失败次数（`recovery.json`），连续 2 次失败后写 `recovery-needed`，`sheep-play`/`sheep-play-debug` 下次自动以安全模式启动并在成功后清除；安装升级前备份旧 `.sheep` 到 `.sheep/backup`，新增 `rollback` 命令恢复上一版；`doctor`/`report` 包含恢复与自测信息。
  - **手机端产品化**：`sheep-mobile-patcher` 新增独立 Swing GUI（无参数或 `gui` 启动）：选 APK/输出/keystore、检测兼容性、改包并签名、`pack-mod` 转换、打开密钥目录；手机端仓库版本线同步到 0.9.0。
  - **便携启动与开发闭环**：新增 `portable [--dry-run]`（缓存目录 `~/.sheep/portable/<sha12>/` 临时启动，不写入游戏目录，支持 Windows JRE / Linux Wine）；游戏内 Mod Manager 增加 Up/Dn 加载顺序调整、日志筛选、Self-Test、Reload Data/Scripts；`SHEEP_DEV=1`/`-Dsheep.dev=true` 绑定 F11/F12 热重载；新增 `SheepApi.reloadData/reloadScripts/reloadRules`；加载器支持 overlay 热替换；新增 `new-mod <dir> --type data|script|code|mixin` 脚手架。
  - **Mod 分发与签名**：`install-mod <path|url> [--sha256]`、`registry-install <id> [--index]`、`import-workshop`（Steam Workshop 2772750 中 sheep `mod.json` 项导入，官方 `mod.txt` 项报告由游戏原生管理）、`keygen` / `sign-mod` / `verify-mod`（RSA-2048 SHA256withRSA sidecar `.sheep.sig`，含文件清单哈希与密钥指纹）。
  - **声明式规则与脚本沙箱**：`mod.json` 的 `"rules": [...]` 由 `RuleEngine` 加载（事件、字段条件/操作符、概率、`cancel`、内置动作），详见 `docs/RULES.md` 与源码示例 `examples/example-rules-mod/`；脚本支持 `"scriptSandbox": true`（Nashorn ClassFilter 白名单）；无脚本时不创建 JS 引擎。
  - **性能与预检**：`EventBusImpl.hasListeners` 让无监听器时不再每帧分配 `FrameEvent`；`preflight` 校验解析后的 `.json` overlay 结果；`report` 新增 `workshop.txt`、恢复/备份/自测文件。
  - 发布包仍不包含、不安装任何示例/测试 mod；版本号 **0.9.0**。
- **0.8.5（数据/脚本工具链与大型玩法 API 补齐）**：
  - **脚本 mod（JavaScript / Nashorn）**：`mod.json` 可声明 `"scripts": ["scripts/main.js"]`（路径相对 mod 根目录），`sheep-api` 在 `LoaderReadyEvent` 前加载；提供 `Sheep` 门面（全部类型化事件/可取消事件、Hook、调度、独立配置、Actions、ContentLookup、UI、世界访问）；脚本错误隔离并写入 `[script:mod:file]` 日志；`scripts/` 不计入 overlay；新增 `docs/SCRIPTING.md` 与源码示例 `examples/example-script-mod/`（发布包不包含示例）。
  - **Overlay/补丁预检增强**：`OverlayEngine` 记录无效补丁/缺失基础文件/补丁应用失败诊断；`preflight` 输出诊断与多 mod 覆盖冲突；`doctor` 提示冲突数。
  - **大型玩法 Hook（67 条 / 22 个目标类）**：
    - AI：`AiUpdateEvent`（`AI_Manager.updateAll`）与 6 类可取消 `AiDecisionEvent`（建造/招兵/将领/核心宗教/移动/和平整编）；
    - 战斗：`BattleCreatedEvent`（`BattleManager.addBattle`）、`BattleUpdateEvent`（`Battle.updateBattle`）及 `BattleView`；
    - 和平条约：可取消 `PeaceTreatyEvent`（`PeaceTreaty.enforceDemands` 前）与 `PeaceTreatyView`（战争 key、双方、索要省份、赔款/附庸/改政府/改宗教/军通/羞辱/归还省份、分数等）；
    - 事件：`EventTriggerEvent`（`Event.runTriggers` 条件结果）、可取消 `EventOutcomeEvent`（`EventOption.executeOutcome` 前）。
  - **原生菜单按钮注入**：`NativeMenu.addButton(...)` 一次性注入、`NativeUi.addButton(ScreenId, ...)` 按界面持久注入（ASM 运行时生成 `Button` 子类 + 安全帧边界注入 + 回调注销）；新增生成器测试。
  - 版本保持 **0.8.5**（不升 1.0，等待实机验收）。
- **0.8.0（1.0 加固：诊断与游戏内管理器）**：
  - 新增 `sheep-installer.jar report [--output <zip>]`（别名 `bugreport`）与 GUI“导出诊断包”按钮：打包环境、status、doctor、overlay、mod 清单、state/config、日志尾部与适配器摘要，不含游戏文件/密钥；
  - 新增 `preflight` 命令：mod 解析/overlay 干跑校验与多 mod 覆盖同一目标的加载顺序冲突报告；`doctor` 也会提示冲突数；
  - 内置**游戏内 Mod 管理器**：主菜单 `Sheep` 工具栏 **Mod Manager** 或快捷键 **F10** 打开；查看 loader/API/adapter、已安装 mod、日志尾部；可勾选启停 mod（写入 `sheep-mod/config.json`，下次启动生效，`sheep.api` 锁定启用）；新增 `Ui.openModManager()/closeModManager()/isModManagerOpen()` 与 `SheepApi.sheepHome()`；
  - 新增 `docs/TESTING.md` 1.0 手动验收清单与 `docs/CHANGELOG.md`；`ModManagerData` 带单元测试。
- **0.7.1（发布包精简）**：安装器与发布包不再包含/安装默认示例测试 mod（发布包移除 `examples/`，`sheep-mod/` 默认仅安装 `sheep-api.jar`）；发布守卫拒绝出现 `examples/`。
- **0.7.0（sheep-api 全面增强）**：
  - 每 mod 独立配置 `SheepApi.config(modId, file)` / `configDir(modId)`；`ModConfig.save()` 失败抛出异常，新增 `trySave()`；
  - `ActionResult`：所有 `Actions` 返回结果对象（`ok/reason/error`），带参数校验、主线程检查与失败日志；修复 `cancelAllRecruits` 误报成功；
  - 事件总线支持 `Dispatch.MAIN_THREAD`、参数数组克隆、`Cancellable` 可取消事件；`Hooks.onCancellable`；
  - 新增 14 类玩法 Hook（宣战前/建造前/取消/拆除/招兵前/移动前/贷款/科技/省份归属与占领/右键/悬停/战斗起止/围城状态与进度/法案/事件决策），核心 Hook 总数 55；类型化事件覆盖战斗、围城、科技、贷款、法案、事件决策、省份归属/控制等；
  - 新增 `Hooks` 参数克隆、`GameHookEvent` 类型化读取器（long/float/double/boolean）；
  - `ContentLookup` 类型化包装与按 id/tag 查询：建筑/科技/事件/政府/宗教/法案/单位/军队/剧本；`Province` 补齐 `ProvinceData5`–`10` 与人口数据；
  - `Diplomacy` 补齐附庸/宗主/宿敌/防御条约/被保证/关系改善列表；`Civilization` 补齐科技、贷款（`LoanInfo`）与厌战度；`Economy` 增加贷款列表；
  - 性能：`Civilization.all`/`Province.all`/`Army.all` 按帧快照缓存，新增 `findByTag/findByName/findByKey/ownedBy/controlledBy`；
  - UI：`ScreenIds` 覆盖 Steam `MenuManager` 全部 165 个视图字段；新增快捷键 `Ui.keybindings()`、主菜单工具栏按钮 `Ui.menuButtons()`、Mod 设置页中心 `Ui.settings()`、确认/输入对话框；`NativeUi.enqueue()` 安全修改队列；原生元素右键/悬停与可取消点击事件；`NativeButton/NativeText/NativeSlider` 补全类型化方法；
  - 每 mod 资源读取 `LoaderContext.readResource` / `ResourceManager.readModBytes/readModUtf8/modResourceExists`；`Localization.currentLocale()` 读取游戏当前语言；`Scheduler` 新增 `submit`/`callOnMainThread`/按秒任务；修复 `ModConfig` 静默失败、`FontManager` 流泄漏、`TextFormat` 本地化格式；
  - libGDX 编译基线降到 1.10.0（Steam 运行时版本），兼容旧版 1.13.0；新增 `GameContractTest` 对三个游戏构建做反射契约校验；`HookTransformerTest`/`AdapterGeneratorTest` 在 0.7.0 时覆盖 16 个目标类 / 55 条 Hook（0.8.5 起已扩展到当前 22 个目标类 / 67 条 Hook）；详细说明见 `docs/API.md` 与 `docs/API_COOKBOOK.md`。

