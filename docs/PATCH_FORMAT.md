[中文](PATCH_FORMAT.md) | [English](PATCH_FORMAT.en.md)

# 数据覆盖与补丁格式（0.5.1）

## 1. 整文件覆盖

在 Mod 包中按游戏根目录结构放置任意文件即可（顶层目录和根目录文件都支持）：

```text
game/Governments.json
gfx/flags/custom.png
ui/.../something.png
audio/...
map/...
settings/Settings.txt
saves/...
statistics/...
modsExamples/...
selectedProvinces.txt
steam_appid.txt
jre/...
aoh3.exe
```

- 0.5.1 起，除加载器自身占用的 `sheep-mod/**` 和 `.sheep/**` 外，游戏目录下的**所有相对文件路径**都可作为覆盖目标（包括 `settings/`、`saves/`、`statistics/`、`mods/`、`modsExamples/`、`jre/`、`aoh3.exe` 以及 `selectedProvinces.txt` 这类根目录文件）。
- 禁止的路径：`sheep-mod/**`、`.sheep/**`、绝对路径、带盘符的路径、反斜杠路径、包含 `..` 或重复 `/` 的非规范路径。
- Mod 元数据不会作为覆盖内容：目录 Mod 根部的 `mod.json`、`android-permissions.json`、`lib/`、`patches/`、`lang/`、以 `.` 开头的目录/文件；JAR Mod 的 `META-INF/`、`lib/`、`*.class`、`mod.json`、`android-permissions.json`。`patches/` 和 `lang/` 继续走各自的补丁/语言通道。
- 根目录文件：目录 Mod 直接放在 Mod 根目录（如 `selectedProvinces.txt`）；JAR Mod 放在 jar 根部同名条目。
- 符号链接会被忽略，不会跟随到 Mod 目录之外。
- 整文件覆盖对文本/二进制都适用；同一路径多个 Mod 覆盖时，加载顺序最高者生效。
- 原始文件不被修改；二进制或 JAR 内资源首次需要时写入 `.sheep/cache/overlay/`。

## 2. JSON 补丁文件

需要让多个 Mod 修改同一个 JSON 时，使用补丁文件，放在 Mod 包的 `patches/` 下，文件名以 `.patch.json` 结尾：

```text
patches/game/Governments.json.patch.json
```

内容示例：

```json
{
  "target": "game/Governments.json",
  "ops": [
    {
      "op": "set",
      "path": "$.Government[0].Name",
      "value": "Democracy (Sheep Mod)"
    },
    {
      "op": "append",
      "path": "$.Government",
      "value": {
        "Name": "Custom Government",
        "Extra_Tag": "sg",
        "GOV_GROUP_ID": 0
      }
    }
  ]
}
```

字段：

- `target`：被修改的游戏相对路径；可以是除 `sheep-mod/**`、`.sheep/**` 外的任意游戏文件（包括 `settings/`、`saves/` 和根目录文件）。省略时由文件相对路径推导：`patches/<target>.patch.json` → `<target>`，例如 `patches/selectedProvinces.txt.patch.json` → `selectedProvinces.txt`。
- `ops`：按顺序执行的操作数组；整个补丁文件是原子的（任一操作失败，整份补丁不生效）。
- 配置文件本身使用宽松 JSON，输出为严格 JSON（带引号 key、无注释、无尾逗号）。
- 0.2.1 的宽松解析器已覆盖游戏全部 4638 个 `.json` 数据文件，包括：无引号 key/字符串、单引号、注释、尾逗号、同一行外省略逗号的多成员对象/数组、`0.1f`/`2.0d` 数值后缀、含空格的裸字符串值（如 `Name: Barclay de Tolly,`）。

### 路径语法

- 以 `$` 开头。
- 对象成员：`.Name`、`.Government`；包含特殊字符时用 `["weird key"]`（单引号也可以，但不支持转义引号）。
- 数组下标：`[0]` 或 `.0`。
- 示例：`$`、`$.Government`、`$.Government[0].Name`、`$.Government.0.Name`。

### 操作

| `op` | 语义 |
|---|---|
| `set` | 对象成员：已存在则覆盖，不存在则新增；数组下标：替换已有元素，下标必须有效；`$` 表示替换整个根文档 |
| `remove` | 删除对象成员或数组元素；不允许删除根文档 |
| `merge` | 深合并：对象逐键递归合并；数组拼接到旧数组末尾；其他值直接替换；`$` 表示合并整个根文档 |
| `append` | 目标必须是数组，在末尾追加 `value` 一个元素 |

`remove` 可省略 `value`。未知操作或缺少 `op`/`path` 的补丁文件在注册阶段被整份忽略并记录错误。

## 3. 多 Mod 合成顺序

对每个被覆盖或打补丁的虚拟路径，合成过程如下：

1. 取原版基础文件（若存在）作为初始内容。
2. 按加载顺序从低到高遍历贡献该路径的 Mod。
3. 对每个 Mod：先应用整文件覆盖（如果该 Mod 提供），再按注册顺序应用该 Mod 的补丁文件。
4. 没有补丁时，最高优先级的整文件覆盖直接生效，无需合成。
5. 存在补丁时，结果写入 `.sheep/cache/overlay/merged/<target>`，以文件句柄形式提供给游戏。
6. 单个补丁文件执行失败时，记录来源、目标和失败的操作，保留该补丁前的内容继续；无基础内容且无整文件覆盖时，该目标不生效并记录错误。

注意：高优先级 Mod 的整文件覆盖会**重置**当前内容，因此会丢弃比它更低优先级 Mod 对该文件的补丁和覆盖；这是有意的可预测语义。需要叠加修改时请使用补丁文件而不是整文件复制。

## 4. 读取路径与优先级

- `FileManager.loadFile(String)` 在入口先请求加载器覆盖层；命中（整文件、合并结果）直接返回 `FileHandle`，不进入原版 `mods/`/Workshop 链。
- 非 `FileManager` 加载（图片、音频、字体、直接 `Gdx.files` 调用）走 `SheepFiles` + `SheepFileHandle`：
  - 读取优先覆盖层，其次原版 `Gdx.files`；
  - `list()`/`child()` 等合并原版目录和虚拟目录；
  - `write*`、`delete`、`mkdirs`、`moveTo` 继续指向原版目标。
- 原始 `mods/` 和 Steam Workshop 文件不被改写；如果同一路径在 Sheep Mod 和原版 Mod 中都存在，Sheep Mod 优先。

## 5. 限制

- 仅支持 JSON/宽松 JSON 补丁；纯文本（如 `Settings.txt`、`.csv`、根目录 `selectedProvinces.txt`）和二进制（包括 `aoh3.exe`/`jre/` 内文件）只能整文件覆盖。
- 覆盖层是只读虚拟层：游戏自身对 `settings/`、`saves/` 等文件的写入仍落到原版游戏目录的真实文件；如果某个文件被覆盖/打补丁，后续读取仍优先返回覆盖层结果，不会写回 Mod 包。
- 补丁对数组按位置/下标操作；游戏文件重排后补丁可能失败并原子回退。
- 补丁校验发生在启动时；不会热重载。
- 输出为压缩后的单行严格 JSON；如果某个游戏文件依赖解析器未覆盖的特殊语法导致解析失败，该补丁会回退到上一内容并写错误日志。
- 补丁文件本身也计入普通资源，但不参与代码 Mod 的 jar 冲突检查；不会被解压到游戏目录。
