[中文](LANGUAGE_FORMAT.md) | [English](LANGUAGE_FORMAT.en.md)

# 语言覆盖格式（0.5.1）

游戏语言由 libGDX `I18NBundle` 从 `game/languages/Bundle*.properties` 读取（UTF-8 的 `key = value` 文本）。0.2.1 增加了**按 key 合并的部分语言覆盖**，Mod 不再需要复制整份语言文件。

## 1. 放置位置

在 Mod 包中建立 `lang/` 目录（目录 Mod 为 `<mod>/lang/`，JAR Mod 为 jar 根部 `lang/`），放入 `.properties` 文件：

```text
<mod>/
├─ mod.json
└─ lang/
   ├─ default.properties          # → game/languages/Bundle.properties（英文基础包）
   ├─ cn_sp.properties            # → game/languages/Bundle_cn_sp.properties
   ├─ de.properties               # → game/languages/Bundle_de.properties
   ├─ civilizations/
   │  ├─ default.properties       # → game/languages/civilizations/Bundle.properties
   │  └─ cn_sp.properties         # → game/languages/civilizations/Bundle_cn_sp.properties
   └─ loading/
      ├─ default.properties       # → game/languages/loading/Bundle.properties
      └─ ja.properties            # → game/languages/loading/Bundle_ja.properties
```

路径映射规则（相对于 `lang/` 的路径）：

| `lang/` 下的文件 | 目标虚拟路径 |
|---|---|
| `default.properties`、`en.properties`、`Bundle.properties` | `game/languages/Bundle.properties` |
| `cn_sp.properties` | `game/languages/Bundle_cn_sp.properties` |
| `Bundle_xx.properties` | `game/languages/Bundle_xx.properties`（同文件名） |
| `civilizations/<代码>.properties` | `game/languages/civilizations/Bundle_<代码>.properties` |
| `loading/<代码>.properties` | `game/languages/loading/Bundle_<代码>.properties` |

- `<代码>` 只允许 `[A-Za-z0-9_]+`；`default`、`en`、`Bundle` 三个名称（在任意上述子目录中）都指向该目录的 `Bundle.properties`。
- 只支持 `lang/` 顶层和 `civilizations/`、`loading/` 两个子目录；其它路径忽略并写警告。
- `lang/` 本身不会暴露到游戏根目录，只是加载器识别的覆盖入口。
- 游戏已有语言代码见 `game/languages/Languages.txt` 与 `Bundle_*.properties`（如 `cn_sp`、`cn_tr`、`de`、`ja`、`ko`、`ru`、`sp`、`ptbr` 等）。
- 要添加一份全新的语言包：提供 `lang/<新代码>.properties`（没有基础文件时会直接生成完整 bundle），并处理游戏语言选择列表（当前需要通过覆盖 `game/languages/Languages.txt` 或后续 API；仅放入 bundle 文件不会自动出现在语言选择菜单）。

## 2. 文件格式

普通 `.properties` 格式（与游戏一致）：

```properties
# 注释行
NewGame = 新的游戏（Sheep 语言覆盖）
SheepLangDemo = 语言覆盖生效了！
```

- 用 `=` 分隔 key 与 value（key 不能为空）。
- UTF-8 直接书写中文等字符，无需 `\uXXXX` 转义（`\uXXXX` 等转义写法也可原样保留）。
- 以 `#` 或 `!` 开头的行是注释，空行忽略。
- 值可以跨行：key 行之后、以空行/注释/下一个 `key =` 行之前、没有 `=` 的行会作为该 key 的续行（与游戏自带 bundle 的写法一致）。
- 未在 Mod 文件中出现的 key 继续使用原版值。
- 只写需要修改或新增的条目，不需要复制整份原版语言文件。

## 3. 合并规则

- 加载顺序按 Mod 加载顺序（低 → 高优先级）；同一目标文件依次应用每个 Mod 的 `lang/` 覆盖。
- 对每个 Mod 的覆盖：
  - 基础文件中已存在的 key：替换其值（包括基础文件中重复出现的同名 key）；该 key 原有的续行一并替换；
  - 基础文件中不存在的 key：追加到文件末尾（带 `# Language overrides (Sheep loader)` 分组注释）；
  - 高优先级 Mod 会覆盖低优先级 Mod 对同一 key 的修改；不同 key 的修改会叠加。
- 未修改的原版行、注释、空行和换行风格（CRLF/LF）会保留。
- `lang/` 覆盖与整文件覆盖/JSON 补丁共用同一合成管线，按 Mod 顺序依次应用；`game/languages/Bundle_*.properties` 的直接整文件覆盖仍然可用（会替换整个文件，不再合并基础语言）。
- 每次启动时按需生成合并结果到 `sheep-mod/.sheep/cache/overlay/merged/game/languages/...`，不修改原版语言文件。
- 这是**数据覆盖**，不需要 Mixin/代码；纯数据 Mod 即可生效。

## 4. 示例

源码仓库示例模块 `examples/example-data-mod`（发布包不包含示例 Mod，需自行构建）内置：

- `lang/default.properties`：覆盖 `NewGame`，新增 `SheepLangDemo`
- `lang/cn_sp.properties`：覆盖 `NewGame` 和新增 `SheepLangDemo` 的中文版本

构建并手动放入 `sheep-mod/` 后启动游戏，英文/简体中文菜单中的“新游戏”按钮文本应分别变为带 `(Sheep Lang Overlay)` / `（Sheep 语言覆盖）` 的文本，且日志包含：

```text
Registered language overlay from sheep.example.data: example-data-mod.jar!lang/default.properties -> game/languages/Bundle.properties
Registered language overlay from sheep.example.data: example-data-mod.jar!lang/cn_sp.properties -> game/languages/Bundle_cn_sp.properties
```

## 5. 与游戏加载流程的关系

- `LanguageManager` 在构造时通过 `FileManager.loadFile("game/languages/Bundle...")` 读取合并后的 bundle；`FileManager.loadFile` 的覆盖层 Hook 会返回合并结果。
- 子 bundle（`game/languages/civilizations/Bundle*`、`game/languages/loading/Bundle*`）使用相同机制。
- `game/languages/Languages.txt` 不是 `.properties`，其修改使用普通整文件覆盖（或后续的文本补丁）。
- 不修改 `settings/`；游戏当前选择的语言仍由原版设置决定。
