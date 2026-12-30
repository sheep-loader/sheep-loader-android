[中文](PLATFORMS.md) | [English](PLATFORMS.en.md)

# 平台能力矩阵（PC vs Android）

本表用于避免按 PC 文档写出手机端无法运行的 Mod。函数表网页 `site/sheep-api/index.html` 的“平台能力矩阵”与此保持同步。

| 能力 / 特性 | PC | Android | 说明 |
|---|---|---|---|
| Mod 格式（`schemaVersion: 3`） | ✅ | ✅ | Fabric 风格顶层字段与 `custom.sheep`；旧 `schema: 2` 硬切拒绝 |
| 平台筛选（`environment`） | ✅ | ✅ | `"*"` / `"pc"` / `"android"`；不再按游戏构建版本过滤（适配器仅用于 Hook 选择） |
| 数据 Mod / JSON 补丁 / 语言覆盖 | ✅ | ✅ | 共享 `sheep-core` overlay 与语言合并管线 |
| 声明式 JSON 规则（`custom.sheep.rules`） | ✅ | ✅ | 手机端仅对已接入 Hook 触发的事件生效；`cancel` 仅部分事件可用 |
| Java API 代码 Mod | ✅ | ✅ | Android 需用 `pack-mod` 转 DEX jar 后加载；支持 `entrypoints.main` + 平台键（`pc`/`android`） |
| 嵌套 JAR（`jars`） | ✅ | ❌ | PC 目录 Mod 用相对路径、JAR Mod 提取到 `.sheep/cache/nested/<modId>`；Android 拒绝嵌套 JAR，需 `pack-mod` 合并 |
| 脚本 Mod（`custom.sheep.scripts` / `scriptSandbox`） | ✅ | ❌ | 仅 PC JVM 的 Nashorn；手机端记录错误并跳过 |
| Mixin / ASM 任意字节码注入 | ✅ | ❌ | PC Agent + Mixin；ART 不支持运行时类转换 |
| ASM 原生按钮注入（`NativeUi.addButton`） | ✅ | ❌ | 手机端可用共享 Scene2D `Ui` API |
| Scene2D 自定义 UI（overlay / screen / 设置页） | ✅ | ✅ | 共享 API；手机端渲染与输入已纳入长时间实机验证 |
| 原生 UI 桥接 / Mod 管理器面板 | ✅ | ✅ | 共享 API；手机端原生 View/菜单映射已纳入长时间实机验证 |
| 可取消事件 `.cancel()` | ✅ | ⚠️ | 手机端 `MobileHooks` 目前未完整接入可取消包装 |
| 核心 Hook 覆盖 | ✅ 67 条 / 22 类 | ⚠️ 固定 33 个 DEX 包装点 | 新增 Hook 需重新打 APK / 更新运行时 DEX |
| 通用方法 Hook（`MethodHooks`） | ✅ 启动时 ASM wrapper | ✅ 改包时 `--hook` / `--hook-file` / 索引生成 smali wrapper | 两端共享 `MethodHooks` 运行时与 `MethodHookBridge` 分发；内置 30 个原生结算入口自动生成 wrapper（Android 为可选，旧补丁 APK 需重新改包） |
| 原生对象访问 / 存档旁车 / UI 输入拦截 / 地图相机 / 编辑器 / UFMS 预留 | ✅ | ✅ | 共享 `sheep-api` 源码；`MapView` 在旧 2024 构建缺少 `MapCamera` 时安全降级 |
| APK 索引与版本差异（`index-apk` / `diff-index`） | — | ✅ | 导出 class/method/field 与 Hook 能力，检测游戏更新签名漂移 |
| PairIP 停用（仅正版副本 + `--i-own-the-game`） | — | ✅ | 停用 AoH3 的 PairIP 完整性 / 许可 / 原生 VM 入口并清理 Manifest 门禁，保留字符串 vault 外壳；`pairip` 可单独执行，`patch` 会自动停用；必须拥有正版 |
| overlay 数据热重载 `reloadData()` | ✅ | ✅ | 手机端可用；DEX 类不支持热重载 |
| 脚本热重载 `reloadScripts()` | ✅ | ❌ | 依赖 Nashorn |
| 规则热重载 `reloadRules()` | ✅ | ✅ | 共享 `RuleEngine` |
| 内置自测 `runSelfTest()` | ✅ | ✅ | 共享 `SelfTest`；已纳入长时间实机验证 |
| 依赖内置 `sheep.api` | ✅ | ✅ | Android 自动满足 `depends.sheep.api`（虚拟内置 API）；PC 使用实际 `sheep-api.jar` |
| PC / Android 实机验收 | ✅ 已实机验证 | ✅ 已实机验证 | 作者本人与多名受邀测试者长时间实机测试未发现问题（2026-12-28 记录） |

> Android 端的修改工具与运行时位于同一仓库 `sheep-loader-android`；PC 发布包只包含桌面端加载器。PairIP 停用仅用于已购买正版《Age of History 3》的玩家在自己合法持有的副本上运行 Mod，严禁用于盗版、破解付费内容、规避许可或分发修改后的 APK。详见[安卓端指南](MOBILE.md)。
