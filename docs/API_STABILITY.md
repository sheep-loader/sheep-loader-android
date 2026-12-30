[中文](API_STABILITY.md) | [English](API_STABILITY.en.md)

# API 稳定性与 Mod 兼容规范（0.9.7 / 1.0）

## 1. API 冻结声明

从 **0.9.3** 起，`sheep-loader` 的公开 Java Mod API 进入**冻结状态**：

- `sheep.api.*` 中已文档化的公开类、方法、事件、动作、UI、配置、资源与本地化接口；
- `sheep.loader.api.*` 的 Mod 入口契约（`ModInitializer`、`LoaderContext`、`ModInfo`、`LoaderInfo`、`SheepLogger`）；
- 已文档化的规则（`rules`）、脚本门面（`Sheep`）、数据/语言覆盖与配置目录约定。

**后续规则：**

1. **1.0.0 不包含破坏性 Java API 变更**；0.9.0 起已公开且已文档化的接口保持兼容，只能做向后兼容的新增。
2. 不兼容的公共 Java API 变更只能发生在下一个主版本（**2.0.0** 起）。
3. 如果必须废弃接口，会先在文档/更新日志标注为已废弃，并至少保留到下一个主版本前。
4. 以下内容**不属于 API 冻结范围**：`sheep.api.core.SheepApiRuntime`、`ui.impl.*` 等内部实现类、游戏内部类/字段反射、适配器内部格式与平台私有实现。依赖它们（包括 Mixin 直接注入游戏类）的 Mod 仍受游戏版本影响，但不再通过 `mod.json` 的 `game` 字段由加载器过滤（适配器只用于 Hook 选择/字节码适配）。
5. Android 端共享同一套冻结 API 契约，但平台能力仍以[平台能力矩阵](PLATFORMS.md)为准；冻结 API 不会把 PC 独有的 Mixin/脚本能力带到手机端。
6. 向后兼容的新增（不修改既有签名）允许加入冻结 API；例如 `LoaderContext.hasEmbeddedCode()/runEmbeddedCode(...)` 属于显式选择使用的新增接口。使用新 API 的 Mod 应把 `depends.sheeploader` 下限写成实际包含该 API 的版本（如 `>=1.0.0, <2.0.0`），不要对缺少新 API 的旧加载器声明兼容。

> **0.9.5 格式变更说明**：`mod.json` 从 `schema: 2` **硬切**为 Fabric 风格的 `schemaVersion: 3`，不改动已冻结的 Java API 签名。旧 schema 2 清单会被明确拒绝并提示迁移，不再兼容；新格式字段见 [Mod 格式](MOD_FORMAT.md)。这是 1.0 前的清单格式破坏性变更，因此加载器版本单独进入 **0.9.5**。
>
> **0.9.6 扩展说明**：方法级 Hook、原生对象访问、存档旁车、UI 输入/地图相机、剧本编辑器与 UFMS 预留均以**新增 API** 形式加入，不修改 0.9.5 已冻结签名。使用这些 API 的 Mod 应把 `depends.sheep.api` 下限提高到 `>=0.9.6, <2.0.0`（Android 内置 API 同理），仅使用旧 API 的 Mod 可继续使用 `>=0.9.0, <2.0.0`。

## 2. 推荐写法：同时兼容 0.9.0 及 1.0+

`mod.json` 使用 `schemaVersion: 3`。**不要对 `sheep.api` / `sheeploader` 写 `^0.9.x`**：按语义化版本规则，`^0.9.5` = `>=0.9.5, <0.10.0`，只覆盖 0.9.x，**1.0.0 会因 `<0.10.0` 上界被拒绝加载**。

### 2.1 推荐：声明覆盖 0.9.0–1.x 的范围

只使用 0.9.0 已存在 API 的新 Mod：

```json
{
  "schemaVersion": 3,
  "id": "example.my_mod",
  "name": "My Mod",
  "version": "1.0.0",
  "environment": "android",
  "entrypoints": {
    "main": ["com.example.MyMod"]
  },
  "depends": {
    "sheeploader": ">=0.9.0, <2.0.0",
    "sheep.api": ">=0.9.0, <2.0.0"
  }
}
```

- `depends.sheeploader` 使用 `>=0.9.0, <2.0.0`：**0.9.0 及未来 1.x（含 1.0.0）都能加载**（0.9.0–0.9.4 使用旧 schema 2，清单格式本身不同，需按版本使用对应格式）。
- 使用 `sheep-api` 的 Mod，必须把 `depends["sheep.api"]` 也写成同一兼容范围；**不要保留 `^0.9.x`**。Android 端内置 `sheep.api` 会以当前 API 版本自动满足该依赖。
- 如果 Mod 使用了 0.9.5 才新增/修复的 API 或行为，把下限提高到实际最低版本，例如 `>=0.9.5, <2.0.0`，不要虚报兼容 0.9.0。
- 只做数据/语言覆盖、不使用 `sheep-api` 的 Mod，可以不写 `sheep.api` 依赖，但仍建议 `sheeploader` 写明确范围。
- Android 代码 Mod 仍按[安卓端指南](MOBILE.md)使用 `pack-mod` 转成 DEX jar；`environment` 按目标平台声明（手机写 `"android"`，双端写 `"*"`，仅桌面写 `"pc"`）。
- 如果你明确接受未来所有版本（包括 2.x）的兼容风险，可写 `>=0.9.0`；一般推荐带上 `<2.0.0`，给未来主版本留出空间。

### 2.2 旧 Mod 迁移对照

0.9.5 同时是 `mod.json` 格式升级，旧 schema 2 Mod 需要按 [Mod 格式](MOD_FORMAT.md) §8 迁移。常见版本范围写法对照：

| 旧写法（schema 2） | 新写法（schemaVersion 3） | 说明 |
|---|---|---|
| `"schema": 2` | `"schemaVersion": 3` | 硬切；旧格式会被拒绝并提示迁移 |
| `"loaderApi": "^0.9.0"` | `"depends": { "sheeploader": ">=0.9.0, <2.0.0" }` | 纯 0.9.0 基线 API |
| `"loaderApi": "^0.9.3"` | `"depends": { "sheeploader": ">=0.9.3, <2.0.0" }`（或下限 0.9.0，前提是确实未用 0.9.3 新能力） | 避免 `<0.10.0` 上界 |
| `"dependencies": { "sheep.api": "^0.9.3" }` | `"depends": { "sheep.api": ">=0.9.0, <2.0.0" }` | 内置 `sheep.api` 在 1.0.0 也满足该范围 |
| `"loaderApi": "*"` | `"depends": { "sheeploader": "*" }`（建议改为显式范围） | 显式声明兼容边界 |
| `"game": ["aoh3-win32-*"]` | `"environment": "pc"`（或 `"*"` / `"android"`） | 不再按游戏构建版本过滤；Mixin/反射兼容需自行检查 |

修改后用 `check-mod` 验证：

```bash
java -jar sheep-cli.jar check-mod <mod-dir-or-jar> --game-dir <游戏目录>
```

### 2.3 仍需注意的边界

- `depends.sheeploader` 只控制加载器 API 兼容；**Mixin/反射直接依赖游戏内部类**的 Mod 不再能在清单中限定游戏构建（`game` 字段已移除），应在 README/运行时自行检查，并确保 Mixin 目标与当前游戏版本兼容。API 冻结不等于游戏内部签名冻结。
- 规则/脚本/UI 中如果调用了 Android 不支持的 PC 专属能力（Mixin、Nashorn 脚本等），仍按平台能力矩阵处理；`environment` 只做 PC/Android 平台筛选。
- `depends` / `breaks` / `conflicts` 的版本范围由 Fabric 风格语义化版本规则解析（空格/逗号表示“且”、`||` 表示“或”、数组表示“或”）；本规范不依赖任何隐式兼容特判，作者写出的范围就是实际校验范围。
