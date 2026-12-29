# API 稳定性与 Mod 兼容规范（0.9.3 / 1.0）

## 1. API 冻结声明

从 **0.9.3** 起，`sheep-loader` 的公开 Mod API 进入**冻结状态**：

- `sheep.api.*` 中已文档化的公开类、方法、事件、动作、UI、配置、资源与本地化接口；
- `sheep.loader.api.*` 的 Mod 入口契约（`ModInitializer`、`LoaderContext`、`ModInfo`、`LoaderInfo`、`SheepLogger`）；
- `mod.json` 的 `schema: 2` 字段、含义与解析规则；
- 已文档化的规则（`rules`）、脚本门面（`Sheep`）、数据/语言覆盖与配置目录约定。

**后续规则：**

1. **1.0.0 不包含破坏性 API 变更**；0.9.0 起已公开且已文档化的接口保持兼容，只能做向后兼容的新增。
2. 不兼容的公共 API 变更只能发生在下一个主版本（**2.0.0** 起）。
3. 如果必须废弃接口，会先在文档/CHANGELOG 标注 deprecated，并至少保留到下一个主版本前。
4. 以下内容**不属于 API 冻结范围**：`sheep.api.core.SheepApiRuntime`、`ui.impl.*` 等内部实现类、游戏内部类/字段反射、适配器内部格式与平台私有实现。依赖它们（包括 Mixin 直接注入游戏类）的 Mod 仍受游戏版本约束，需要用 `game` 字段限定受支持构建。
5. Android 端共享同一套冻结 API 契约，但平台能力仍以 [PLATFORMS.md](PLATFORMS.md) 为准；冻结 API 不会把 PC 独有的 Mixin/脚本能力带到手机端。
6. 向后兼容的新增（不修改既有签名）允许加入冻结 API；例如 `LoaderContext.hasEmbeddedCode()/runEmbeddedCode(...)` 与 `mod.json` 的 `embeddedCode` 声明属于显式 opt-in 新增。使用新 API 的 Mod 应把 `loaderApi` 下限写成实际包含该 API 的版本（如 `>=1.0.0, <2.0.0`），不要对缺少新 API 的旧加载器声明兼容。

## 2. 推荐写法：同时兼容 0.9.0 及 1.0+

**不要写 `^0.9.x`**。按 SemVer：

```text
^0.9.3  =  >=0.9.3, <0.10.0
```

它只覆盖 0.9.x，**1.0.0 会因 `<0.10.0` 上界被拒绝加载**。

### 2.1 推荐：声明覆盖 0.9.0–1.x 的范围

只使用 0.9.0 已存在 API 的新 Mod：

```json
{
  "schema": 2,
  "id": "example.my_mod",
  "name": "My Mod",
  "version": "1.0.0",
  "loaderApi": ">=0.9.0, <2.0.0",
  "game": ["aoh3-win32-*", "aoh3-android-*"],
  "dependencies": {
    "sheep.api": ">=0.9.0, <2.0.0"
  }
}
```

- `loaderApi` 使用 `>=0.9.0, <2.0.0`：**0.9.0、0.9.1、0.9.2、0.9.3 及未来 1.x（含 1.0.0）都能加载**。
- 使用 `sheep-api` 的 Mod，必须把 `dependencies["sheep.api"]` 也写成同一兼容范围；**不要保留 `^0.9.x`**。
- 如果 Mod 使用了 0.9.3 才新增/修复的 API 或行为，把下限提高到实际最低版本，例如 `>=0.9.3, <2.0.0`，不要虚报兼容 0.9.0。
- 只做数据/语言覆盖、不使用 `sheep-api` 的 Mod，可以不写 `dependencies`，但仍建议 `loaderApi` 写明确范围。
- 如果你明确接受未来所有版本（包括 2.x）的兼容风险，可写 `>=0.9.0`；一般推荐带上 `<2.0.0`，给未来主版本留出空间。
- Android 代码 Mod 仍按 [MOBILE.md](MOBILE.md) 使用 `pack-mod` 转成 DEX jar；`game` 按目标平台声明（手机写 `aoh3-android-*`）。

### 2.2 旧 Mod 迁移对照

| 旧写法 | 新写法 | 说明 |
|---|---|---|
| `"loaderApi": "^0.9.0"` | `"loaderApi": ">=0.9.0, <2.0.0"` | 纯 0.9.0 基线 API |
| `"loaderApi": "^0.9.3"` | `"loaderApi": ">=0.9.3, <2.0.0"`（或下限 0.9.0，前提是确实未用 0.9.3 新能力） | 避免 `<0.10.0` 上界 |
| `"dependencies": { "sheep.api": "^0.9.3" }` | `"dependencies": { "sheep.api": ">=0.9.0, <2.0.0" }` | 内置 `sheep.api` 在 1.0.0 也满足该范围 |
| `"loaderApi": "*"` | 可保留，但建议改为显式范围 | 显式声明兼容边界 |

改动只涉及 `mod.json` 的版本范围；`id`、`version`、`schema`、`game`、`entrypoints`、`mixins`、`rules`、`scripts` 等字段不需要改。修改后用 `check-mod` 验证：

```bash
java -jar sheep-cli.jar check-mod <mod-dir-or-jar> --game-dir <游戏目录>
```

### 2.3 仍需注意的边界

- `loaderApi` 只控制加载器 API 兼容；**Mixin/反射直接依赖游戏内部类**的 Mod 仍需按游戏构建限定 `game`（如 `aoh3-win32-20261219`），API 冻结不等于游戏内部签名冻结。
- 规则/脚本/UI 中如果调用了 Android 不支持的 PC 专属能力（Mixin、Nashorn 脚本等），仍按平台能力矩阵处理。
- `loaderApi` 与依赖范围由标准 SemVer 规则解析；本规范不依赖任何隐式兼容特判，作者写出的范围就是实际校验范围。
