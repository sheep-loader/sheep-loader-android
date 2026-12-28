# 平台能力矩阵（PC vs Android）

本表用于避免按 PC 文档写出手机端无法运行的 mod。函数表网页 `site/sheep-api/index.html` 的「平台能力矩阵」与此保持同步。

| 能力 / 特性 | PC | Android | 说明 |
|---|---|---|---|
| 数据 Mod / JSON 补丁 / 语言覆盖 | ✅ | ✅ | 共享 `sheep-core` overlay 与语言合并管线 |
| 声明式 JSON 规则（`rules`） | ✅ | ✅ | 手机端仅对已接入 Hook 触发的事件生效；`cancel` 仅部分事件可用 |
| Java API 代码 Mod | ✅ | ✅ | Android 需用 `pack-mod` 转 DEX jar 后加载 |
| 脚本 Mod（`scripts` / `scriptSandbox`） | ✅ | ❌ | 仅 PC JVM 的 Nashorn；手机端记录错误并跳过 |
| Mixin / ASM 任意字节码注入 | ✅ | ❌ | PC Agent + Mixin；ART 不支持运行时类转换 |
| ASM 原生按钮注入（`NativeUi.addButton`） | ✅ | ❌ | 手机端可用共享 Scene2D `Ui` API |
| Scene2D 自定义 UI（overlay / screen / 设置页） | ✅ | ✅ | 共享 API；手机端渲染与输入已纳入长时间实机验证 |
| 原生 UI 桥接 / Mod Manager 面板 | ✅ | ✅ | 共享 API；手机端原生 View/菜单映射已纳入长时间实机验证 |
| 可取消事件 `.cancel()` | ✅ | ⚠️ | 手机端 `MobileHooks` 目前未完整接入可取消包装 |
| 核心 Hook 覆盖 | ✅ 67 条 / 22 类 | ⚠️ 固定 33 个 DEX 包装点 | 新增 Hook 需重新打 APK / 更新运行时 DEX |
| overlay 数据热重载 `reloadData()` | ✅ | ✅ | 手机端可用；DEX 类不支持热重载 |
| 脚本热重载 `reloadScripts()` | ✅ | ❌ | 依赖 Nashorn |
| 规则热重载 `reloadRules()` | ✅ | ✅ | 共享 `RuleEngine` |
| 内置自测 `runSelfTest()` | ✅ | ✅ | 共享 `SelfTest`；已纳入长时间实机验证 |
| 依赖内置 `sheep.api` | ✅ | ✅ | Android 自动满足 `dependencies.sheep.api` |
| PC / Android 实机验收 | ✅ 已实机验证 | ✅ 已实机验证 | 作者本人与多名受邀测试者长时间实机测试未发现问题（2026-12-28 记录） |

> Android 端的修改工具与运行时位于独立仓库 `sheep-loader-android`；PC 发布包只包含桌面端加载器。详见手机端仓库的 `docs/MOBILE.md`。
