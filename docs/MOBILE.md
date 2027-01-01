[中文](MOBILE.md) | [English](MOBILE.en.md)

# Sheep Mobile（安卓端修改工具 + 手机运行时）1.0.0

Sheep Mobile 由两部分组成：

1. **修改工具（对外分发的唯一产物）**：`sheep-mobile-patcher.jar`，在桌面命令行/图形界面中读取**用户自己提供的** APK，在本地生成一个已经注入运行时的新 APK 并重新签名。
2. **手机运行时**：编译为 `sheep-mobile-runtime.dex`，嵌入修改工具并在改包时作为 `classes2.dex`（或下一个 `classesN.dex`）写入输出 APK。

> 发布包**只包含工具和运行时**，不包含任何 APK、游戏类、游戏资源或改好的成品 APK。工具不会修改输入 APK（输出必须另存）；请只对自己合法拥有的游戏 APK 使用。
>
> **免责声明（PairIP 停用）**：PairIP 停用功能仅用于学习、研究，以及让**已经购买正版《Age of History 3》**的玩家在自己合法持有的副本上使用 Mod / Mod 加载器。使用该功能必须传入 `--i-own-the-game`，表示你确认自己拥有从 Google Play 等正规渠道购买的正版游戏。严禁用于盗版、破解付费内容、规避许可校验或任何侵犯著作权的行为；请勿分发修改后的 APK、游戏资源或绕过校验的产物。

---

## 1. 快速开始

### 1.0 独立图形界面（0.9.0）

直接运行（不带参数或 `gui`）会打开独立的 Swing 图形界面；在无桌面环境下自动回退到命令行用法：

```bash
java -jar sheep-mobile-patcher.jar gui
java -jar sheep-mobile-patcher.jar          # 桌面上等价于 gui
```

图形界面功能：

- 选择原始 APK、输出 APK、手机 Mod 目录、可选密钥库/密码/别名（留空使用默认 `~/.sheep/mobile/keystore.p12`）；
- **1. 检查兼容性**：显示包名/版本、PairIP、Hook 命中、缺失项与可修改性；
- **2. 改包并签名**：后台线程执行改包与 v2 签名，完成后列出安装/授权/Mod/日志步骤；
- **转换 Mod JAR -> DEX**：调用 `pack-mod` 将 JVM 代码 Mod 转为 DEX jar；
- **打开密钥目录**：打开默认签名密钥目录；界面提示会显示默认密钥路径；
- 新增 **“I own a legitimate copy of Age of History 3”** 复选框：未勾选时拒绝改包并显示免责声明（正版确认是停用 PairIP 的前提）。
- 原 APK 永不被修改；失败/不兼容（已改过、缺少必需 Hook、PairIP 布局无法识别）会阻止继续并在日志区显示原因；检测到 PairIP 时会在正版确认后自动停用再注入运行时。

### 1.1 检测 APK 兼容性

```bash
java -jar sheep-mobile-patcher.jar info <游戏.apk>
# 或安装后通过命令行：
java -jar sheep-mod/.sheep/bin/sheep-cli.jar mobile info <游戏.apk>
```

检查内容：包名/版本、DEX 数量与类数、PairIP 状态（`absent` / `active`（附带仍启用的校验入口）/ `neutralized`）、33 个 Hook 目标是否齐全、是否已经打过补丁。要修改的 APK 必须满足：

- 是《文明时代 3》（`age.of.history3.lukasz.jakowski`）的完整 APK（v1.035 已验证）；
- 必需 Hook `AA_Game.create()V` 与 `FileManager.loadFile(String)` 存在（可选 Hook 缺失只记录、不阻止修改）；
- 若 APK 含有 PairIP（`PairIP: active` 或 `neutralized`），必须拥有正版游戏并在改包时传入 `--i-own-the-game`（GUI 中勾选对应复选框）。工具会先停用 PairIP 的完整性/许可/原生 VM 校验，再重签名并注入运行时；PairIP 布局无法识别时拒绝改包（详见 1.2 的 PairIP 小节）。

### 1.2 生成修改版 APK

```bash
java -jar sheep-mobile-patcher.jar patch <游戏.apk> -o <输出.apk>
```

可用选项：

| 选项 | 说明 |
|---|---|
| `-o, --output <apk>` | 输出路径；默认 `<输入>-sheep.apk`；不允许与输入相同 |
| `--ks <keystore>` / `--ks-pass <pw>` / `--key-alias <alias>` | 使用已有密钥库；不传则使用工具默认密钥 `~/.sheep/mobile/keystore.p12`（首次运行自动用 `keytool` 生成 RSA 2048 自签名密钥） |
| `--mod-dir <path>` | 手机上的 Mod 目录，默认 `/storage/emulated/0/sheep-mod`；非默认值会写入 APK 的 `assets/sheep-mobile-dir.txt` |
| `--permission <android.permission.NAME>` | 可重复；把 Mod 可能声明的额外权限写入改包后的 `AndroidManifest.xml`（如 `--permission android.permission.CAMERA`）；`sheep-cli mobile patch` 同样支持并转发 |
| `--hook <owner#method(descriptor)>` | 可重复；为任意可 Hook 方法生成通用 smali 包装器（`GenericSmaliPatcher`），运行时走 `MethodHooks` 分发 |
| `--hook-file <json>` | 从 JSON 读取 Hook 目标：字符串数组、`{"hooks":[...]}` 或 `index-apk` 导出的索引（默认选择 `"hook": true` 的方法） |
| `--hook-all-hookable` | 使用索引/文件中的全部 `"hookable": true` 方法生成包装器（不指定 `--hook`/`--hook-file` 时不会启用） |
| `--i-own-the-game` | 确认你拥有正版《Age of History 3》。输入 APK 含有 PairIP 时必须传入（否则拒绝改包）；传入后 `patch` 会自动停用 PairIP 再注入运行时；`pairip` 子命令同样必须传入 |
| `--dry-run` | 只做检查，不写输出（输入含 PairIP 时同样需要 `--i-own-the-game`） |

输出 APK 会：

- 把 33 个目标方法重命名为 `sheep$orig$<方法名>`，追加同名包装方法调用 `sheep.mobile.MobileHooks`；
- 加入运行时 DEX（`classes2.dex` 等）和标记 `META-INF/sheep-mobile.json`；
- 在 `AndroidManifest.xml` 中加入 `MANAGE_EXTERNAL_STORAGE`、`READ_EXTERNAL_STORAGE(maxSdk=32)`、`WRITE_EXTERNAL_STORAGE(maxSdk=29)`、`INTERNET`、`ACCESS_NETWORK_STATE`、可选 `--permission` 权限，以及 `requestLegacyExternalStorage="true"`；
- 若输入含有 PairIP：停用 `SignatureCheck` / `VMRunner` / `StartupLauncher` 校验入口，移除 `com.android.vending.CHECK_LICENSE` 权限与 `com.pairip.*` Manifest 组件；保留带字符串 vault 的 `com.pairip.application.Application` 外壳（见下方 PairIP 小节），`libpairipcore.so` 与 IAP 资源保留但不会被加载；
- 使用 `apksig` 做 APK Signature Scheme v2 重签名（minSdk 26 / Android 8.0+ 不需要 v1；`apksigner verify` 已验证通过）。

#### PairIP 停用（0.9.7，仅限正版副本）

> **免责声明**：此功能仅用于学习、研究，以及让已经购买正版《Age of History 3》的玩家在自己合法持有的副本上使用 Mod / Mod 加载器。必须传入 `--i-own-the-game` 确认自己拥有正版；严禁用于盗版、破解付费内容、规避许可校验或分发修改后的 APK / 游戏资源。

AoH3 的 PairIP 由 `com.pairip.application.Application` 外壳、`StartupLauncher` / `VMRunner` + `libpairipcore.so` 原生 VM、`SignatureCheck` 签名校验、`com.pairip.licensecheck.*` 许可校验，以及 Manifest 中的 `com.android.vending.CHECK_LICENSE` 组成。`Application` 外壳的 `<init>/<clinit>` 还承担 PairIP string vault 初始化（向大量混淆类的静态字段写入字符串常量）；直接删除或替换外壳会让游戏因字符串为空而崩溃。

`pairip` 子命令只做最小停用并重签名，不注入 sheep 运行时：

```bash
java -jar sheep-mobile-patcher.jar pairip <正版游戏.apk> --i-own-the-game -o game-pairip.apk
```

`patch` 子命令在检测到 PairIP 且传入 `--i-own-the-game` 时会自动完成同样的停用，再注入运行时（推荐一步完成）：

```bash
java -jar sheep-mobile-patcher.jar patch <正版游戏.apk> --i-own-the-game -o game-sheep.apk
```

具体行为（`PairipPatcher`）：

- `VMRunner.<clinit>` 改为 `return-void`：永不加载 `libpairipcore.so`；
- `VMRunner.invoke(String, Object[])` 返回 `null`：原生 VM 启动程序、许可校验和虚拟化的辅助方法不再执行；
- `SignatureCheck.verifyIntegrity(Context)` 改为空返回，`verifySignatureMatches(String)` 恒为 `true`；
- `StartupLauncher.launch()` 改为空返回；
- 清理 `AndroidManifest.xml` 中的 `com.android.vending.CHECK_LICENSE` 权限和任何 `com.pairip.*` 组件 / meta-data；若 `Application` 外壳不含 string vault（没有静态字符串写入），则把 `android:name` 还原为它的父类；
- 保留含 string vault 的 `com.pairip.application.Application` 作为 Manifest Application（其内部对 PairIP 的调用都被上述桩截断），不改动任何游戏代码，不涉及付费内容 / 内购解锁；
- `libpairipcore.so` 与 `assets/` 中的 IAP 资源留在 APK 中但不会被加载；输出使用新密钥重新做 v2 签名，原输入 APK 不会被修改。

`info` 的 PairIP 状态：`absent`（无 PairIP）、`active`（发现仍启用的校验入口，`patch`/`pairip` 会停用）、`neutralized`（校验入口均已是空桩）。`pairip` 的输出没有 sheep 标记 / 运行时，之后仍可用 `patch ... --i-own-the-game` 继续注入运行时。目前仅验证过 AoH3 v1.035 及同布局的 2026 重打包版本；其他 / 更新 PairIP 变体如果无法识别或缺少目标方法，工具会拒绝并说明未处理的入口，不会输出可能无法启动的 APK。

#### 通用方法 Hook、APK 索引与版本差异（0.9.6）

```bash
# 导出完整 class/method/field 与方法能力索引（schema 1）
java -jar sheep-mobile-patcher.jar index-apk game.apk -o index.json
# 比较两个 APK 索引（新增/移除/变更的方法与字段）
java -jar sheep-mobile-patcher.jar diff-index old.json new.json
# 改包时附加通用方法 Hook
java -jar sheep-mobile-patcher.jar patch game.apk -o patched.apk \
  --hook 'aoc.kingdoms.lukasz.jakowski.Game_Calendar#nextDays(I)V' \
  --hook-file hooks.json
```

- ART 不能在运行时修改游戏类，因此新增方法 Hook 需要在改包阶段通过 `--hook` / `--hook-file` / 索引批量选项生成包装器；生成的包装器调用 `MobileHooks.isMethodHooked/beforeMethod/afterMethod`，运行时统一由 `MethodHookBridge` → `MethodHooks` 分发，不需要改加载器 Java 代码，也不需要重写 patcher 模板。
- `index-apk` 输出 `schema: 1`、`kind: "android-apk"`、包名/版本、PairIP/包信息、每个类的 `methods`（`name/desc/key/static/abstract/native/constructor/hookable/capabilities`）与 `fields`。`diff-index` 输出新增/移除/变更的方法与字段，用于游戏更新后快速发现签名漂移。
- `--hook-file` 支持：`["owner#method(desc)"]`、`{"hooks":["owner#method(desc)"]}`，或直接传入 `index-apk` 的索引 JSON。索引模式下默认只选择带 `"hook": true` 的方法；配合 `--hook-all-hookable` 会选取所有 `"hookable": true` 的方法。
- 运行时启动时自动读取手机 `sheep-mod/.sheep/method-index.json` 作为 `MethodHooks` 元数据（与方法索引相同格式）；缺失时仅按完整描述符选择器工作。`MobileHooks` 的 `Save_1` 包装器现在在 `.catchall` 中触发 `onSaveFailed` 后重新抛出原异常，对应 `SaveDataEvent.SAVE_FAILURE`。
- 改包时还会自动附加内置**原生结算 Hook 事件目录**（`SettlementHookCatalog` 的 30 个入口：经济/财政/科研/建设/军队到达/伤亡/灭国/投降/胜负）作为**可选**通用包装器；APK 中缺失的入口跳过并写入 notes，不会导致改包失败。脚本/规则/Java 通过 `EconomySettlementEvent`、`FinanceSettlementEvent`、`ResearchSettlementEvent`、`ConstructionSettlementEvent`、`ArmyArrivalEvent`、`CasualtyEvent`、`CountryEliminatedEvent`、`SurrenderEvent`、`VictoryDefeatEvent` 或小写事件名订阅；之前已打好的 0.9.6 补丁 APK 需要重新改包才会包含这些包装器。
- `MapView`、`UiInput`、`GameObject`、`SaveData`、`ScenarioEditor`、`Ufms` 均随共享 `sheep-api` 基线进入手机运行时；其中 `MapCamera` 仅新游戏构建提供，旧 APK 上 `MapView` 安全返回 `NaN/null/默认值`。

**安装前必须卸载旧版**（签名密钥不同；官方版或其它测试密钥改版都不能直接覆盖）。卸载会清空应用内部存档，请先在游戏内备份/导出需要的存档。

### 1.3 安装并授权

1. 把输出 APK 传到手机并安装。
2. 首次启动会弹出提示并跳转到“所有文件访问权限”设置页（Android 11+）；打开《文明时代 3》的开关后返回游戏。Android 8–10 会请求普通存储权限。
3. 如果返回时游戏已经启动，会提示“已获得存储权限，请重新启动游戏以加载 Mod”；重新打开一次即可。
4. 未授权时加载器安静降级：游戏原样运行，不加载任何 Mod，不会崩溃。

### 1.4 公共 Mod 目录

```text
/storage/emulated/0/sheep-mod/
├─ <mod-id>/mod.json                  # 数据 Mod 文件夹
├─ <mod-id>/android-permissions.json  # 可选：embeddedCode.dex Mod 的 Android 权限声明
├─ <mod-id>/patches/...               # JSON 补丁
├─ <mod-id>/game/...  map/...  ui/... # 覆盖文件（游戏内相对路径）
├─ <name>.jar                         # DEX 代码 Mod（内含 mod.json + classes.dex，可选 lib/*.dex）
├─ sheep-mobile.properties            # 可选：safeMode=true / disabledMods=id1,id2
├─ config.json                        # 可选：与桌面相同的 disabled / order（兼容）
└─ .sheep/
   ├─ logs/latest.log                 # 运行日志
   ├─ cache/overlay/                  # 合并后的临时文件
   └─ config/<mod-id>/                # 每个 Mod 的配置目录
```

- 识别规则与桌面一致：`sheep-mod/` 下只识别**含 `mod.json` 的文件夹**和**严格以 `.jar` 结尾的文件**；`xxx.jar.bak`、`xxx.jar.disabled` 等不会被识别。
- 数据 Mod 的 `mod.json` 使用 `schemaVersion: 3`，并通过 `"environment": "android"`（或 `"*"`）声明手机可用；`"environment": "pc"` 的桌面专属 Mod 不会在手机加载（平台跳过不记为错误）。不再使用旧 `game` 构建通配符或 `loaderApi`/`dependencies` 顶层字段。
- 覆盖与补丁同时通过 `Gdx.files.internal(...)` 和 `FileManager.loadFile(...)` 生效；原 APK 内资源只读，不会被写回。

### 1.5 代码 Mod 与 pack-mod

手机上的代码 Mod 必须是 **DEX jar**（`mod.json` + `classes.dex`，可选 `classes2.dex`）。用同一份 `sheep-api` 源码编译出来的普通 JVM Mod jar 可用工具转换：

```bash
java -jar sheep-mobile-patcher.jar pack-mod <mod.jar> [-o <mod-android.jar>]
```

- 使用内置的 R8/D8（`--min-api 26`）把 `.class` 转成 `classes.dex`，保留 `mod.json` 和资源文件，移除 `.class`。
- 手机运行时通过 `InMemoryDexClassLoader` 从内存加载 DEX，按依赖顺序调用 `ModInitializer.onLoad(LoaderContext)`。
- 手机运行时内置 `sheep-api` 1.0.0 共享基线；可以在 `mod.json` 中声明 `"depends": {"sheep.api": ">=0.9.0, <2.0.0"}`（由内置 API 版本自动满足），但**不要**把 `sheep/api/*` 或 `sheep.loader.*` 打进 Mod jar。
- 普通 JVM jar（只有 `.class` 没有 `classes.dex`）会给出 `use 'sheep mobile pack-mod'` 的错误提示并被跳过。
- 单个代码 Mod 初始化失败只记录错误并跳过，不影响其它 Mod 与游戏本体。
- 源码仓库的 `examples/example-mobile-code-mod` 是可转换的代码 Mod 示例（用 `pack-mod` 生成 DEX jar；发布包不包含示例）；`examples/example-mobile-data-mod/` 是数据 Mod 示例（把 `GV_Peace.json` 的 `PEACE_TAKE_PROVINCES_FROM_ALLIES` 设为 `true`）。
- **嵌入 DEX 按需执行（`custom.sheep.embeddedCode.dex`）**：Mod 可在 `mod.json` 的 `custom.sheep` 中显式声明 `"embeddedCode": {"dex":"lib/helper.dex","entry":"com.example.Helper","method":"main"}`，把 `.dex` 放在 Mod 目录/JAR 中；运行时用 `InMemoryDexClassLoader`（父加载器为 Mod 自己的 DEX 加载器）执行，但**只有 Mod 代码调用 `LoaderContext.runEmbeddedCode(args...)` 时才会执行**，不会自动运行。未声明、路径/格式错误或只声明 `jar` 的 Mod 会在解析阶段被拒绝或调用抛异常；详见 [Mod 格式](MOD_FORMAT.md) 的 Embedded code 一节。加载器只检查 `dex\n` 文件头与声明，不沙箱化嵌入代码，只应对可信 Mod 使用。
- **Android 权限声明（`android-permissions.json`）**：声明了 `embeddedCode.dex` 的 Mod 可在 Mod 根目录（目录 Mod 根部或 JAR 根部条目）放置 `android-permissions.json`，例如 `{"permissions":["android.permission.INTERNET","android.permission.ACCESS_NETWORK_STATE"]}`。加载器解析时校验格式与权限名，启动时汇总所有启用 Mod 的声明，对改包 APK Manifest 中已声明但尚未授予的权限通过游戏 Activity 请求；未在 Manifest 声明的权限会警告跳过，未声明 `embeddedCode.dex` 却带该文件的 Mod 会被禁用。`INTERNET`/`ACCESS_NETWORK_STATE` 已由 patcher 默认加入 Manifest；其它危险权限（如 `CAMERA`）需用 `patch --permission android.permission.CAMERA` 对**原始 APK** 重新改包（旧版 patched APK 不含联网等新默认权限，也需要重新改包）。权限是应用级能力，不按 Mod 隔离；详见 [Mod 格式](MOD_FORMAT.md) 的 Android 权限声明一节。
- **归档 Mod（`custom.sheep.encryptedArchive` / `sheep-crypt-v1`）**：把 `sheep-crypto-android.jar` 放入 `sheep-mod/` 后，可由工具生成只含明文 `mod.json`（`custom.sheep.encryptedArchive`、`depends.sheep.crypto`）与 `sheep.cipher/payload.zip` 的归档 Mod；加载器会在 overlay/DEX 加载前通过解密 Mod 向密钥服务器校验 token、获取随机 DEK 并逐文件解密，解密后的资源与 DEX 分别进入 overlay 和 `InMemoryDexClassLoader`。改包 APK 需要 `INTERNET` 权限（当前 patcher 默认已加入），启动时会同步等待密钥服务器响应（默认超时 15 秒）；第一版不支持加密 Mixin/嵌套 JAR/embeddedCode/android-permissions。详见 [Mod 格式](MOD_FORMAT.md) 的加密 Mod 一节与 `sheep-crypto` 工程自述。

0.9.0 共享基线在手机运行时同样可用：声明式规则（`mod.json` 的 `custom.sheep.rules`，无需 JS）、`SheepApi.runSelfTest()`（写 `.sheep/reports/selftest-report.json`）、`SheepApi.reloadData()` / `LoaderContext.reloadData()` 覆盖层热重载、`LoaderContext.readResource()` 每 Mod 资源读取、`SheepApi.mods()` 中包含内置 `sheep.api`。DEX 代码类本身不支持热重载。

0.9.3 同步 PC 共享基线：`Adapter.VERSION_CODE = 903`、`UpdateChecker` 数值版本比较、`UiRuntime` 输入/默认中文字体修复与 `SheepApiRuntime` 8218 彩蛋已随共享源码进入本仓库；`UiRuntime` 在 Android 上跳过桌面 AWT 分辨率检测与提示（手机不显示桌面“分辨率与屏幕分辨率不符”对话框）。`sheep-mobile-*` 模块与 33 个 DEX Hook 包装点保持原有的移动端实现与限制；0.9.5 同步 `schemaVersion: 3` 清单、`custom.sheep`、`environment` 平台筛选与内置 `sheep.api` 虚拟依赖。0.9.6 同步通用方法 Hook（`--hook`/`--hook-file`/`--hook-all-hookable` + `MethodHooks` 运行时）、`index-apk`/`diff-index` 工具、对象读写、存档旁车、`UiInput`/`MapView`、剧本编辑器与 UFMS 预留接口，并补充 `Save_1` 异常回调。0.9.7 新增 PairIP 停用：`pairip` 子命令与 `patch --i-own-the-game`（仅限正版副本）会停用 AoH3 的 PairIP 完整性 / 许可 / 原生 VM 入口、清理 Manifest 门禁并保留字符串 vault 外壳；`PairipPatcher` + `ManifestPatcher` 节点树重写 + 合成 APK 端到端测试；`info` 现在把可处理的 `PairIP: active` 视为可改包并列出 live gates。1.0.0 同步 PC 共享基线到 1.0.0（版本号、文档与函数表站点）；Android 端功能与 0.9.7 保持一致。

### 1.6 图形管理器

`sheep-manager`（`java -jar sheep-installer.jar gui`）新增“手机端”页签：

- 选择游戏 APK、输出 APK、手机公共 Mod 目录、可选密钥库与密码；
- 一键执行“检测兼容性 / 生成修改版 APK / 转换 Mod jar”；
- 修改工具在独立子进程中运行（默认 `-Xmx1g`，可用 `-Dsheep.mobile.heap=2g` 调整），结果显示在页签日志区。

---

## 2. 适配的事件（33 个包装方法）

与桌面 `SheepHooks` 同名同参数，通过 `GameHooks` / `sheep-api` 发布：

- 生命周期：`AA_Game.create/render/dispose`（`GameReadyEvent`、`FrameEvent`、`GameShutdownEvent`）
- 时间：`Game_Calendar.updateDateNextTurn`、`GameThread.updateNewMonth/updateNewYear`、`Game_Calendar.nextDays`（`DateChangedEvent`、`MonthChangedEvent`、`YearChangedEvent`、`TurnEndEvent`、`TurnStartEvent`）
- 存档/读档/剧本：`SaveGameManager.Save_1`、`Menu_LoadSavedGame.loadAction`（并在调用 `NewGame.initNewGame` 前插入读档标记）、`MapScenarios.loadScenario_64`、`NewGame.initNewGame`（`SaveGameEvent`、`LoadGameEvent`、`ScenarioLoadedEvent`、`NewGameStartedEvent`、`SaveLoadedEvent`）
- 界面：`MenuManager.setViewID/setViewIDWithoutAnimation`、`Menu.actionElement`（`MenuOpenEvent`、`MenuCloseEvent`、`NativeElementClickEvent` 及 ScreenId 映射）
- 外交：`DiplomacyManager.declareWar/whitePeace`、10 个 `(II)V` 外交动作、`addMilitaryAccess`（`WarDeclaredEvent`、`PeaceMadeEvent`、`DiplomacyActionEvent`）
- 省份/军队：`Province.addBuildingConstruction/addNewBuilding`、`Civilization.recruitArmy/newMove`（`BuildingQueuedEvent`、`BuildingCompletedEvent`、`RecruitQueuedEvent`、`ArmyMoveOrderedEvent`）
- 文件覆盖：`FileManager.loadFile` 先查覆盖层
- 手机专用：`AndroidLauncher.onCreate` 返回时调用 `MobileHooks.onLauncherCreated(activity)` 做权限引导

运行时还会调用 `SheepApiRuntime.onGameReady/onFrame/onShutdown/onDateChanged/onMonthChanged/onYearChanged`，等价于桌面 Mixin 的对应回调；`Scheduler.runOnMainThread` 在每帧 `render` 回调中排空队列。

**平台能力矩阵（PC vs Android）**

| 能力 / 特性 | PC | Android | 说明 |
|---|---|---|---|
| Mod 格式（`schemaVersion: 3`） | ✅ | ✅ | Fabric 风格顶层字段与 `custom.sheep`；旧 `schema: 2` 硬切拒绝 |
| 平台筛选（`environment`） | ✅ | ✅ | `"*"` / `"pc"` / `"android"`；不再按游戏构建版本过滤（适配器仅用于 Hook 选择） |
| 数据 Mod / JSON 补丁 / 语言覆盖 | ✅ | ✅ | 共享 `sheep-core` overlay 与语言合并管线 |
| 声明式 JSON 规则（`custom.sheep.rules`） | ✅ | ✅ | 手机端仅对已接入 Hook 触发的事件生效；`cancel` 仅部分事件可用 |
| Java API 代码 Mod | ✅ | ✅ | Android 需用 `pack-mod` 转 DEX jar 后加载；支持 `entrypoints.main` + 平台键（`pc`/`android`） |
| 嵌套 JAR（`jars`） | ✅ | ❌ | PC 目录 Mod 用相对路径、JAR Mod 提取到 `.sheep/cache/nested/<modId>`；Android 拒绝嵌套 JAR，需 `pack-mod` 合并 |
| 脚本 Mod（`custom.sheep.scripts` / `scriptSandbox`） | ✅ | ❌ | 仅 PC JVM 的 Nashorn；手机端记录错误并跳过 |
| Mixin / ASM 任意字节码注入 | ✅ | ❌ | PC Agent + Mixin；ART 不支持运行时类转换，Android 遇到生效 Mixin 配置会拒绝该 Mod |
| ASM 原生按钮注入（`NativeUi.addButton`） | ✅ | ❌ | 手机端可用共享 Scene2D `Ui` API |
| Scene2D 自定义 UI（overlay / screen / 设置页） | ✅ | ✅ | 共享 API；手机端渲染与输入已纳入长时间实机验证 |
| 原生 UI 桥接 / Mod 管理器面板 | ✅ | ✅ | 共享 API；手机端原生 View/菜单映射已纳入长时间实机验证 |
| 可取消事件 `.cancel()` | ✅ | ⚠️ | 手机端 `MobileHooks` 目前未完整接入可取消包装 |
| 核心 Hook 覆盖 | ✅ 67 条 / 22 类 | ⚠️ 固定 33 个 DEX 包装点 | 新增 Hook 需重新打 APK / 更新运行时 DEX |
| 通用方法 Hook（`MethodHooks`） | ✅ 启动时 ASM wrapper | ✅ 改包时 `--hook` / `--hook-file` / 索引生成 smali wrapper | 两端共享 `MethodHooks` 运行时与 `MethodHookBridge` 分发；内置 30 个原生结算入口自动生成 wrapper（Android 为可选，旧补丁 APK 需重新改包） |
| 原生对象访问 / 存档旁车 / UI 输入拦截 / 地图相机 / 编辑器 / UFMS 预留 | ✅ | ✅ | 共享 `sheep-api` 源码；`MapView` 在旧 APK 缺少 `MapCamera` 时安全降级 |
| APK 索引与版本差异（`index-apk` / `diff-index`） | — | ✅ | 导出 class/method/field 与 Hook 能力，检测游戏更新签名漂移 |
| overlay 数据热重载 `reloadData()` | ✅ | ✅ | 手机端可用；DEX 类不支持热重载 |
| 脚本热重载 `reloadScripts()` | ✅ | ❌ | 依赖 Nashorn |
| 规则热重载 `reloadRules()` | ✅ | ✅ | 共享 `RuleEngine` |
| 内置自测 `runSelfTest()` | ✅ | ✅ | 共享 `SelfTest`；已纳入长时间实机验证 |
| 依赖内置 `sheep.api` | ✅ | ✅ | Android 自动满足 `depends.sheep.api`（虚拟内置 API）；PC 使用实际 `sheep-api.jar` |
| PC / Android 实机验收 | ✅ 已实机验证 | ✅ 已实机验证 | 作者本人与多名受邀测试者长时间实机测试未发现问题（2026-12-28 记录） |

**不支持**：Mixin / 任意 ASM 字节码 Mod（ART 没有运行时类转换；`mod.json` 带生效 `mixins` 配置的 Mod 会被拒绝并给出原因；仅声明 `environment: "pc"` 的 Mixin 在 Android 不生效）、嵌套 JAR（`jars` 会报 `pack-mod` 提示并禁用）、Nashorn JavaScript 脚本 Mod（`custom.sheep.scripts` / `scriptSandbox` 仅桌面 JVM 可用，缺失脚本引擎时只记录错误并跳过）、ASM 生成的原生按钮注入（`NativeMenuButtonRegistry` 仅桌面可用；普通 Scene2D `Ui` API 仍可用）、桌面 Steam 相关分支（Android 上 `CFG.isDesktop()` 为 false，本来不会执行）。`EconomyIncomeEvent` 依赖的桌面 Mixin 未在手机端接入。

---

## 3. 运行与排错

- 日志：`/storage/emulated/0/sheep-mod/.sheep/logs/latest.log`（上一轮在 `previous.log`），同时可用 `adb logcat -s SheepMobile` 查看关键提示。
- 禁用 Mod：在 `sheep-mobile.properties` 写 `disabledMods=mod.a,mod.b`；安全模式写 `safeMode=true`（仍初始化 API 并写日志，但不加载任何 Mod、不安装覆盖层）。
- 权限未授予：`.sheep/logs` 不会创建（公共目录不可写），看 logcat 或系统设置中的“所有文件访问权限”。
- 修改 APK 后无法启动：
  1. 确认 `info` 对输出 APK 显示 `PairIP: neutralized`（输入 `PairIP: active` 时，`patch` 需配合 `--i-own-the-game` 自动停用；若提示 PairIP 布局无法识别，说明该版本的 PairIP 变体尚未适配）；
  2. 确认已卸载旧版并用新密钥签名后的 APK 安装；
  3. 用 `--dry-run` 查看 Hook 报告；若输出日志都没有 `.sheep/logs`，检查存储权限。
- 提示 `Refusing to patch/re-sign it without --i-own-the-game`：说明 APK 含有 PairIP。只有确认自己拥有正版《Age of History 3》时，才可以加上 `--i-own-the-game`（GUI 中勾选复选框）；工具会先停用 PairIP 再继续。
- 运行时失败不会让游戏崩溃：启动阶段任何异常都会被捕获，记录日志并进入“无 Mod 原版模式”。

---

## 4. 从源码构建（需要 Android SDK 构建工具与平台 android.jar）

更完整的模块表、`runtime-libs/` 获取方式与发布包校验见[构建说明](BUILDING.md)。

环境变量 `ANDROID_HOME`（默认 `/opt/android-sdk`）或直接设置 `D8`、`ANDROID_JAR`、`GDX_JAR`。

```bash
# 限制 CPU 与内存的构建命令示例（2 核、Maven 最大堆 1.5G、单线程）：
taskset -c 0,1 env MAVEN_OPTS="-Xmx1536m -XX:ActiveProcessorCount=2" \
  ./mvnw -q -T1 -pl sheep-core,sheep-api,sheep-mobile-runtime,sheep-mobile-patcher -am package -DskipTests

# 生成运行时 DEX（需要 d8 与 android.jar）：
bash scripts/build-mobile-runtime.sh

# 仅运行手机运行时单元测试：
taskset -c 0,1 env MAVEN_OPTS="-Xmx1g -XX:ActiveProcessorCount=2" \
  ./mvnw -q -T1 -pl sheep-mobile-runtime -am test

# 可选：对真实 APK 的集成测试（较慢，重打包约 780MB）：
taskset -c 0,1 env MAVEN_OPTS="-Xmx2g -XX:ActiveProcessorCount=2" \
  ./mvnw -q -T1 -pl sheep-mobile-patcher -am test \
  -Dsheep.test.apk=/path/to/inner.apk
```

`scripts/package.sh` 会依次编译核心/API/运行时 → 生成运行时 DEX → 打包全部模块 → 复制 `sheep-mobile-patcher.jar` 与文档 → 运行发布守卫 → 生成发布 zip、源码 zip 与 `.sha256`。发布包**不包含任何示例/测试 Mod**（`examples/` 仅保留在源码仓库，供开发调试）；需要示例时可自行用 `pack-mod` 转换源码仓库里的示例。

发布守卫会检查：发布包内没有任何 `.apk`/游戏类/游戏资源，拒绝任何 `examples/`，`sheep-mobile-patcher.jar` 内嵌 `sheep/mobile/runtime.dex`，工具 jar 中不允许出现 `aoc/`、`com/badlogic/` 等游戏/引擎类。

---

## 5. 在 Termux 中改包（手机本地，可选）

不一定需要电脑：`sheep-mobile-patcher.jar` 是自包含 fat jar，已内嵌 dexlib2/baksmali/smali、apksig 与 R8/D8，**不需要 root、Android SDK、d8 或 apksigner**。只要 Termux 有 OpenJDK 11+（推荐 **OpenJDK 17**，已验证）和 `keytool` 即可。

### 5.1 安装依赖与准备目录

```bash
pkg update && pkg upgrade
pkg install openjdk-17          # 若源里没有，pkg search openjdk 选择 17/21
which java keytool
termux-setup-storage
mkdir -p "$HOME/sheep" "$HOME/tmp"
cp ~/storage/downloads/sheep-mobile-patcher.jar "$HOME/sheep/"
cd "$HOME/sheep"
```

- `info`、`patch --dry-run` 与 `pack-mod` 已在桌面以 Java 17 + `-Djava.awt.headless=true -Xmx1g` 验证；完整改包流程需按手机剩余内存/存储执行。
- Termux 纯命令行环境不使用 `gui`；加 `-Djava.awt.headless=true` 避免尝试打开 Swing。
- 输入 APK 放到 Termux 可读位置（例如 `~/storage/downloads/aoh3-anz.apk`，或先 `cp` 到 `$HOME`）。

### 5.2 检查、dry-run 与改包

```bash
INPUT=~/storage/downloads/aoh3.apk   # 你自己购买的正版 APK

java -Djava.awt.headless=true -Xmx1g \
  -jar sheep-mobile-patcher.jar info "$INPUT"

java -Djava.awt.headless=true -Xmx1g \
  -jar sheep-mobile-patcher.jar patch "$INPUT" --dry-run --i-own-the-game

# 可选：只停用 PairIP 并重签名（不注入运行时）
java -Djava.awt.headless=true -Xmx1g \
  -jar sheep-mobile-patcher.jar pairip "$INPUT" --i-own-the-game \
  -o "$HOME/tmp/aoh3-pairip.apk"

java -Djava.awt.headless=true -Xmx1g \
  -Djava.io.tmpdir="$HOME/tmp" \
  -jar sheep-mobile-patcher.jar patch "$INPUT" --i-own-the-game \
  -o "$HOME/tmp/aoh3-sheep.apk"
```

- `info` 对正版原包可能显示 `PairIP: active`（附仍启用的校验入口），这是可处理的：`patch`/`pairip` 加上 `--i-own-the-game` 后会自动停用，输出 APK 的 `info` 应显示 `PairIP: neutralized` 与 `hooks: 33/33 found`。`already patched: false`（原包）方可改包。若提示 PairIP 布局无法识别，工具会拒绝，避免产出无法启动的 APK。
- `--i-own-the-game` 是正版确认：只有拥有正版《Age of History 3》的玩家才可使用；工具不会修改输入 APK，输出路径必须与输入不同。
- 原 APK 永远不会被修改，输出路径必须与输入不同。
- 完成后把输出复制到共享存储并用系统安装器打开：

```bash
cp "$HOME/tmp/aoh3-sheep.apk" ~/storage/downloads/
termux-open ~/storage/downloads/aoh3-sheep.apk
```

安装前需卸载旧版并备份存档（签名密钥不同，不能覆盖安装）；首次启动按提示开启“所有文件访问权限”。

### 5.3 存储、内存与签名注意

- **磁盘空间**：输入 APK 约 742MB，输出约 739MB；改包期间还会产生未签名 APK 与 smali 临时文件，建议 Termux 私有目录（`$HOME`）和共享存储合计留出 **至少 3GB 空闲**。`-Djava.io.tmpdir="$HOME/tmp"` 放在 Termux 私有目录，不要放到 `/sdcard`（FUSE 权限/性能较差）。
- **内存**：先试 `-Xmx1g`；如果出现 `OutOfMemoryError`，在手机内存允许时改为 `-Xmx1536m` 或 `-Xmx2g`，避免设置过大被 Android 后台查杀。
- **签名密钥**：默认会通过 `keytool` 在 `$HOME/.sheep/mobile/keystore.p12` 生成密钥及 `keystore.properties`；**务必备份这两个文件**，否则以后无法覆盖安装同一工具生成的更新包。也可把桌面的密钥库复制过来，或通过 `--ks`/`--ks-pass`/`--key-alias` 指定。
- **安装要求**：v2 重签名方案需要 Android 8.0+；默认密钥与原版不同，必须先卸载旧版并备份应用内存档。
- 完整改包在 Termux 中的耗时取决于手机 CPU/存储（APK 约 742MB）；若失败请保留 `latest.log` 或错误输出并确认 `info` 预检通过。

---

## 6. 已知限制与风险

- 输入 APK 仅验证过 v1.035（玄星汉化/ANZ 改版内层 APK）；新版游戏如类/方法签名变化，`info` 会列出缺失 Hook。
- DEX 包装方法由 baksmali/smali 重写；单元与离线校验覆盖了模板和真实 APK 的重新反汇编，并已由作者与多名测试者完成长时间真机验证（未发现问题）；如特定设备出现 ART 校验错误请反馈 `latest.log`。
- 运行时 DEX 为单 DEX（约 0.37 MB），通过 `classesN.dex` 追加，不改变原 `classes.dex` 的方法数上限之外的约束。
- 重签名默认使用工具自有密钥（`~/.sheep/mobile/keystore.p12`）；请保留该文件与 `keystore.properties`，否则无法覆盖安装以后用同一工具生成的更新版。
- 公共目录方案依赖“所有文件访问”权限；Android 11+ 用户必须在系统设置中手动开启一次。若使用 `--mod-dir` 指向其它公共路径，同样需要该权限。
