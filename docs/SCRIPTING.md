[中文](SCRIPTING.md) | [English](SCRIPTING.en.md)

# Sheep 脚本 Mod（JavaScript，0.9.7）

不想写 Java 也可以做代码 Mod：脚本 Mod 是普通的数据 Mod（文件夹或 `.jar`），在 `mod.json` 的 `custom.sheep.scripts` 中声明一个或多个 JS 文件，通过游戏自带 JRE 8 中的 Nashorn 引擎运行，无需编译。

> 安全模型：默认脚本与 Java Mod 一样是受信任代码（Nashorn 可完全访问 Java 类）。请只安装可信来源的脚本 Mod。
> 对公共/不可信脚本可在 `mod.json` 的 `custom.sheep` 中设置 `"scriptSandbox": true`：加载器会启用 Nashorn ClassFilter，只允许 `java.lang.String/StringBuilder/Math/Integer/Long/Double/Float/Boolean` 与 `java.util` 基础集合类型通过 `Java.type` 访问，`Sheep` 门面绑定仍可用。沙箱不是强安全边界，仅用于降低误用风险。

## 1. 目录与 mod.json

源码示例见 `examples/example-script-mod/`（仅源码仓库，发布包不包含示例 Mod）。

```text
my-script-mod/
├─ mod.json
└─ scripts/
   └─ main.js
```

```json
{
  "schemaVersion": 3,
  "id": "example.my_script",
  "name": "My Script Mod",
  "version": "1.0.0",
  "environment": "pc",
  "depends": {
    "sheeploader": ">=0.9.0, <2.0.0",
    "sheep.api": ">=0.9.0, <2.0.0"
  },
  "custom": {
    "sheep": {
      "scripts": ["scripts/main.js"]
    }
  }
}
```

- `custom.sheep.scripts` 可以是字符串数组或单个字符串；路径相对 Mod 根目录，不能包含 `..` 或绝对路径（旧 schema 2 顶层 `scripts`/`script`/`scriptSandbox` 不再支持）。
- `scripts/` 目录只用于脚本运行时，**不会成为游戏覆盖层目标**（与 `lib/`、`patches/`、`lang/` 相同）。
- 脚本按 Mod 加载顺序依次执行，每个脚本使用独立 `ScriptEngine` 与独立 `Sheep` 门面。
- 脚本在 `sheep.api` 初始化时加载（**早于** `LoaderReadyEvent`），可监听 `loaderReady` / `gameReady` / 所有类型化事件。
- 某个脚本加载或监听器抛异常时，错误会写入加载器日志（前缀 `[script:<modId>:<file>]`），该脚本被禁用，不会导致游戏崩溃。
- 如果运行环境没有 JavaScript 引擎（非 JRE 8 且无 Nashorn），脚本 Mod 会被跳过并在日志中给出警告，普通 Mod 不受影响；手机端不支持 `scripts` / `scriptSandbox`（会记录错误并跳过脚本，规则/数据/DEX Mod 仍可用）。

### Nashorn / JRE 8 写法注意

- 游戏自带 JRE 8 使用 Nashorn，**建议按 ES5 风格书写**（`var`、`function`，避免依赖 Node/新版 V8 的语法或 API）；用 Node 做的 mock 测试不能替代 Nashorn 实测。
- Nashorn 中 JS 内置全局对象（如 `Boolean`、`String`、`Object`、`Number`）会遮蔽同名 Java 类；需要 Java 静态字段/方法时请显式写 `Java.type('java.lang.Boolean').TRUE`、`java.lang.Boolean.TRUE` 之类，或直接用 JS 的 `true` / `false`。
- 默认脚本可完全访问 Java 类；对不可信脚本请在 `custom.sheep` 设置 `"scriptSandbox": true`（使用 Nashorn ClassFilter 白名单），但它不是强安全边界。

## 2. 内置 `Sheep` 门面

| 方法 | 说明 |
|---|---|
| `Sheep.log(msg)` / `warn(msg)` / `error(msg)` | 带脚本前缀写加载器日志 |
| `Sheep.modId()` / `scriptId()` | 当前 Mod id / 脚本路径 |
| `Sheep.on(eventName, fn)` | 订阅类型化事件；返回可 `.close()` 的 `Subscription`；`eventName` 不区分大小写 |
| `Sheep.onHook(hook, fn)` | 订阅原始核心 Hook，`fn(args)` |
| `Sheep.onCancellableHook(hook, fn)` | 订阅可取消 Hook，`fn(args)` 返回 `true` 表示取消动作 |
| `Sheep.scheduleFrames(frames, fn)` | 主线程延迟帧任务，返回可 `.cancel()` 句柄 |
| `Sheep.scheduleSeconds(seconds, fn)` | 按渲染时间延迟任务 |
| `Sheep.repeatFrames(initial, interval, fn)` / `repeatSeconds(...)` | 重复任务 |
| `Sheep.config("config.json")` | 当前脚本 Mod 的独立配置文件（`sheep-mod/.sheep/config/<modId>/`），返回 `ModConfig`（`getInt/getString/getBoolean/set/save/trySave`） |
| `Sheep.actions()` | `Actions`（所有方法返回 `ActionResult`，如 `Sheep.actions().addGold(civId, 100).ok()`） |
| `Sheep.content()` | `ContentLookup`（类型化内容查询） |
| `Sheep.ui()` | UI API（`toast`、`addOverlay`、`openModManager`、`keybindings`、`menuButtons`、`settings` 等） |
| `Sheep.calendar()` / `Sheep.game()` | 日历 / 游戏状态 |
| `Sheep.playerCivilization()` / `civilizations()` / `civilization(id)` / `provinces()` / `province(id)` / `armies()` / `diplomacy(id)` / `economy(id)` | 世界访问 |
| `Sheep.hooks()` / `Sheep.events()` / `Sheep.resources()` | 底层 API |
| `Sheep.eventNames()` | 返回所有支持的事件名数组 |

绑定变量还有 `modId` 和 `scriptId`。需要未包装的 Java API 时可用 Nashorn 的 `Java.type('sheep.api.SheepApi')`。

## 3. 支持的事件名

`loaderReady`、`gameReady`、`frame`、`shutdown`、`dateChanged`、`monthChanged`、`yearChanged`、`turnStart`、`turnEnd`、`economyIncome`、`saveGame`、`loadGame`、`menuOpen`、`menuClose`、`screenOpen`、`screenClose`、`nativeScreenChanged`、`nativeClick`、`nativeRightClick`、`nativeHover`、`warDeclare`、`warDeclared`、`peaceMade`、`diplomacyAction`、`buildingQueue`、`buildingQueued`、`buildingCompleted`、`buildingCanceled`、`buildingDestroyed`、`recruit`、`recruitQueued`、`armyMove`、`armyMoveOrdered`、`provinceOwnerChange`、`provinceControllerChanged`、`technologyResearched`、`researchChanged`、`loanTaken`、`loanRepaid`、`battleStarted`、`battleEnded`、`battleCreated`、`battleUpdate`、`siegeStatus`、`siegeProgress`、`lawAdopted`、`eventDecision`、`eventTrigger`、`eventOutcome`、`aiUpdate`、`aiDecision`、`peaceTreaty`、`scenarioLoaded`、`newGameStarted`、`saveLoaded`、`gameHook`、`economysettlement`、`financesettlement`、`researchsettlement`、`constructionsettlement`、`armyarrival`、`casualty`、`countryeliminated`、`surrender`、`victorydefeat`。

可取消事件（`warDeclare`、`buildingQueue`、`recruit`、`armyMove`、`provinceOwnerChange`、`nativeClick`、`nativeRightClick`、`aiDecision`、`peaceTreaty`、`eventOutcome`、`surrender`）在回调里调用 `e.cancel()` 即阻止对应游戏动作。

## 4. 示例

```javascript
// 取消玩家向 ZZZ 宣战
Sheep.on("warDeclare", function (e) {
    var player = Sheep.playerCivilization();
    if (player !== null && e.attackerCivId() === player.id()) {
        var target = Sheep.civilization(e.defenderCivId());
        if (target !== null && target.tag() === "ZZZ") e.cancel();
    }
});

// 每回合给玩家提示
Sheep.on("turnStart", function (e) {
    Sheep.ui().toast("Turn " + e.turn() + " year " + e.year());
});

// 启动 3 秒后执行一次
Sheep.scheduleSeconds(3, function () {
    var civ = Sheep.playerCivilization();
    if (civ !== null) Sheep.actions().addGold(civ.id(), 100);
});

// 读取/保存独立配置
var cfg = Sheep.config("config.json");
if (!cfg.getBoolean("greeted", false)) {
    cfg.set("greeted", true).save();
    Sheep.log("first run");
}

// 监听 AI 决策并阻止某文明的扩军步骤
Sheep.on("aiDecision", function (e) {
    if (e.civId() === 5 && e.decision() === "recruit_army") e.cancel();
});
```

## 5. 调试

- 启动后日志（`sheep-mod/.sheep/logs/latest.log`）出现 `Loaded script mod script <modId>:<file>` 表示脚本加载成功；可在游戏内 Mod 管理器（F10）查看日志尾部。
- 发布前建议先用 `sheep-installer.jar check-mod <script-mod>` 验证 `mod.json` 与依赖。
- 脚本源码当前无独立压缩/混淆要求；更新脚本后重启游戏即可。

## 6. 配额、隔离与可观测性

每个脚本 `ScriptFacade` 自带基础资源配额，防止单个脚本无限注册监听器/调度任务/刷日志：

| 配额 | 默认值 | 超限行为 |
|---|---:|---|
| 每个脚本事件/Hook 订阅数 | 512 | 新订阅抛出 `IllegalStateException: script listener quota exceeded (...)`；关闭订阅会释放计数 |
| 每个脚本累计调度任务数 | 512 | 新调度抛出 `IllegalStateException: script scheduled-task quota exceeded (...)` |
| 每个脚本日志条数 | 5000 | 后续日志被抑制，并只写一次 `log quota exceeded (...)` 警告 |
| 失败计数/最后错误 | 自动记录 | `ScriptFacade.errorCount()/lastError()`；`ScriptRuntime.diagnosticsSummary()` 汇总 `loaded/active/loadFailures/runtimeErrors/lastLoadError/lastRuntimeError`，并显示在 `SelfTest` 的 scripts 检查项中 |

- 脚本加载失败（文件不存在、无 Nashorn 引擎、求值失败）会记录到 `loadFailureCount` / `lastLoadError`，并保持单脚本隔离；其他脚本与普通 Mod 不受影响。
- **安全边界说明**：`custom.sheep.scriptSandbox: true` 只是 Nashorn `ClassFilter` 白名单，用于降低误用风险，不是强安全边界；脚本运行在游戏同一 JVM 内，不提供 CPU 时间/堆内存硬隔离，也没有无限循环强制终止。请只运行可信来源或经 `sign-mod`/`verify-mod` 校验的脚本；真正不可信脚本需要独立进程/权限隔离，当前不在支持范围。
