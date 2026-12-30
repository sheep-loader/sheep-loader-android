[中文](RULES.md) | [English](RULES.en.md)

# Sheep 声明式规则（JSON，0.9.6）

不想写 Java 或 JavaScript 也可以用 JSON 规则做玩法修改：规则 Mod 是普通数据 Mod，在 `mod.json` 中声明 `rules`，`sheep-api` 复用事件总线，在 `LoaderReadyEvent` 之前注册监听器。

源码示例见 `examples/example-rules-mod/`（仅源码仓库，发布包不包含示例 Mod）。

## 1. mod.json

```json
{
  "schemaVersion": 3,
  "id": "example.my_rules",
  "version": "1.0.0",
  "environment": "pc",
  "depends": {
    "sheeploader": ">=0.9.0, <2.0.0",
    "sheep.api": ">=0.9.0, <2.0.0"
  },
  "custom": {
    "sheep": {
      "rules": ["rules/main.json"]
    }
  }
}
```

- `custom.sheep.rules` 为规则文件数组或单个字符串；路径相对 Mod 根目录，拒绝绝对路径与 `..`（旧 schema 2 顶层 `rules`/`ruleFiles` 不再支持）。
- 规则文件与脚本文件一样不会成为 overlay 目标；建议放在 `rules/` 下。
- 规则按 Mod 加载顺序依次加载；单个规则/动作异常只记录 `[rules:<mod>:<file>]` 日志，不影响其他规则与 Mod。

## 2. 规则文件格式

```json
{
  "rules": [
    {
      "id": "reward-player",
      "on": "turnStart",
      "chance": 1.0,
      "cancel": false,
      "when": {
        "turn": { "gte": 10 },
        "civId": [1, 2, 3],
        "decision": { "contains": "recruit" }
      },
      "do": [
        { "action": "log", "message": "turn {event.turn} year {event.year}" },
        { "action": "toast", "message": "Turn {event.turn}: reward!" },
        { "action": "addGold", "civ": "$player", "amount": 100 },
        { "action": "setRelation", "civA": "$event.civA", "civB": "$event.civB", "value": 10 }
      ]
    }
  ]
}
```

字段：

| 字段 | 说明 |
|---|---|
| `id` | 规则名（日志用） |
| `on` | 事件名，与[脚本说明](SCRIPTING.md)中的事件名一致（不区分大小写），例如 `turnStart`、`warDeclare`、`buildingQueue`、`battleCreated`、`aiDecision`、`peaceTreaty` |
| `when` | 可选，事件对象字段条件；所有字段都必须匹配。字段通过事件的 getter（如 `civId()`）或同名字段反射读取 |
| `chance` | 可选，0–1 概率（默认 1.0） |
| `cancel` | 可选，`true` 时若事件实现 `Cancellable` 则调用 `cancel()` 阻止游戏动作（仅对可取消事件有效） |
| `do` | 动作数组，按顺序执行（见下） |

### `when` 条件语法

- 标量：等于（数字按数值比较，布尔按忽略大小写字符串比较，其他按字符串比较）。
- 数组：实际值等于数组中任意一项即可。
- 对象操作符：`eq`、`ne`、`gt`、`gte`、`lt`、`lte`、`contains`（字符串包含或列表包含）、`in`、`truthy`。
- 示例：`{"turn": {"gte": 10, "lt": 50}}`、`{"decision": "recruit_army"}`、`{"decision": ["recruit_army", "move_units"]}`。

### 值占位符

动作参数支持：

- 数字/字符串/布尔常量；
- `$player`：当前玩家文明 id；
- `$event.<getter>`：从当前事件读取，例如 `$event.civId`、`$event.provinceId`、`$event.attackerCivId`；
- 文本中的 `{event.<getter>}` 会被替换（用于 `log`/`warn`/`toast` 消息）。

## 3. 支持的动作

所有游戏动作通过 `SheepApi.actions()` 执行（主线程、返回 `ActionResult`，失败会写警告日志）：

- 日志/UI：`log`、`warn`、`toast`（参数 `message`）
- 经济：`addGold` / `setGold` / `addManpower`（`civ`, `amount`）
- 省份：`setTaxEfficiency` / `setDevastation` / `setLoot`（`province`, `value`）、`addBuildingConstruction`（`province`, `building`, `buildingId`）
- 外交：`declareWar`（`attacker`, `defender`）、`makePeace`（`warKey`）、`addAlliance`/`removeAlliance`/`addTruce`/`removeTruce`/`addNonAggressionPact`/`addMilitaryAccess`/`addGuarantee`（`civA`, `civB`）、`addVassal`（`lord`, `vassal`）、`setRelation`（`civA`, `civB`, `value`）
- 科技/贷款/厌战/时间：`setActiveResearch`（`civ`, `tech`）、`takeLoan`（`civ`）、`repayLoan`（`civ`, `index`）、`setWarWeariness`（`civ`, `value`）、`setGameSpeed`（`value`）、`advanceDays`（`days`）、`pauseGame`、`resumeGame`

未知动作会记录警告并跳过。

## 4. 示例：取消玩家向某标签宣战

```json
{
  "rules": [
    {
      "id": "no-war-on-zzz",
      "on": "warDeclare",
      "when": { "attackerCivId": "$player" },
      "cancel": true,
      "do": [
        { "action": "toast", "message": "Treaty forbids this war" }
      ]
    }
  ]
}
```

> 限制：条件值占位符仅支持 `$player` 与 `$event.*` 的精确字段比较；更复杂的逻辑请使用 JavaScript 脚本 Mod（[脚本说明](SCRIPTING.md)）或 Java API。

## 5. 调试与热重载

- `sheep-installer.jar check-mod <rules-mod>` 可验证 `mod.json` 与依赖。
- 启动日志前缀 `[rules:<modId>:<file>]` 显示加载数量、错误与动作失败。
- 游戏内 Mod 管理器（F10）的 **重载脚本** 会同时重载脚本与规则；`SheepApi.reloadRules()` 可只重载规则。
