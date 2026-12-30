[中文](SCRIPTING.md) | [English](SCRIPTING.en.md)

# Sheep Script Mods (JavaScript, 0.9.7)

If you do not want to write Java, you can still make code mods: a script mod is an ordinary data mod (folder or `.jar`) that declares one or more JS files in `custom.sheep.scripts` in `mod.json`; they run through the Nashorn engine in the game's bundled JRE 8 without compilation.

> Security model: by default scripts are trusted code like Java mods (Nashorn has full access to Java classes). Only install script mods from trusted sources.
> For public/untrusted scripts you can set `"scriptSandbox": true` under `custom.sheep` in `mod.json`: the loader enables the Nashorn ClassFilter, allowing only `java.lang.String/StringBuilder/Math/Integer/Long/Double/Float/Boolean` and basic `java.util` collection types through `Java.type`, while the `Sheep` facade bindings remain available. The sandbox is not a strong security boundary; it only reduces misuse risk.

## 1. Directory and mod.json

For source examples see `examples/example-script-mod/` (source repository only; example mods are not included in release packages).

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

- `custom.sheep.scripts` can be an array of strings or a single string; paths are relative to the mod root and must not contain `..` or be absolute (legacy schema 2 top-level `scripts`/`script`/`scriptSandbox` are no longer supported).
- The `scripts/` directory is only for the script runtime and **never becomes a game overlay target** (same as `lib/`, `patches/`, `lang/`).
- Scripts execute in mod load order, each with its own `ScriptEngine` and its own `Sheep` facade.
- Scripts load during `sheep.api` initialization (**before** `LoaderReadyEvent`) and can listen to `loaderReady` / `gameReady` / all typed events.
- If a script fails to load or a listener throws, the error is written to the loader log (prefix `[script:<modId>:<file>]`), that script is disabled, and the game does not crash.
- If the runtime has no JavaScript engine (non-JRE 8 without Nashorn), script mods are skipped with a warning in the log and ordinary mods are unaffected; mobile does not support `scripts` / `scriptSandbox` (errors are logged and scripts skipped, while rules/data/DEX mods still work).

### Nashorn / JRE 8 writing notes

- The game's bundled JRE 8 uses Nashorn; **write in ES5 style** (`var`, `function`; avoid Node/newer V8 syntax or APIs) is recommended; Node-based mock tests cannot replace real Nashorn testing.
- In Nashorn, JS built-in globals (such as `Boolean`, `String`, `Object`, `Number`) shadow same-named Java classes; to access Java static fields/methods, explicitly write `Java.type('java.lang.Boolean').TRUE`, `java.lang.Boolean.TRUE`, etc., or just use JS `true` / `false`.
- By default scripts have full access to Java classes; for untrusted scripts set `"scriptSandbox": true` under `custom.sheep` (Nashorn ClassFilter allow-list), though it is not a strong security boundary.

## 2. Built-in `Sheep` facade

| Method | Description |
|---|---|
| `Sheep.log(msg)` / `warn(msg)` / `error(msg)` | Write to the loader log with script prefix |
| `Sheep.modId()` / `scriptId()` | Current mod id / script path |
| `Sheep.on(eventName, fn)` | Subscribe to typed events; returns a `Subscription` with `.close()`; `eventName` is case-insensitive |
| `Sheep.onHook(hook, fn)` | Subscribe to raw core hooks, `fn(args)` |
| `Sheep.onCancellableHook(hook, fn)` | Subscribe to cancellable hooks; `fn(args)` returning `true` cancels the action |
| `Sheep.scheduleFrames(frames, fn)` | Main-thread delayed frame task; returns a handle with `.cancel()` |
| `Sheep.scheduleSeconds(seconds, fn)` | Delayed task measured in render time |
| `Sheep.repeatFrames(initial, interval, fn)` / `repeatSeconds(...)` | Repeating tasks |
| `Sheep.config("config.json")` | Per-mod config file for the current script mod (`sheep-mod/.sheep/config/<modId>/`), returns `ModConfig` (`getInt/getString/getBoolean/set/save/trySave`) |
| `Sheep.actions()` | `Actions` (all methods return `ActionResult`, e.g., `Sheep.actions().addGold(civId, 100).ok()`) |
| `Sheep.content()` | `ContentLookup` (typed content lookup) |
| `Sheep.ui()` | UI API (`toast`, `addOverlay`, `openModManager`, `keybindings`, `menuButtons`, `settings`, etc.) |
| `Sheep.calendar()` / `Sheep.game()` | Calendar / game state |
| `Sheep.playerCivilization()` / `civilizations()` / `civilization(id)` / `provinces()` / `province(id)` / `armies()` / `diplomacy(id)` / `economy(id)` | World access |
| `Sheep.hooks()` / `Sheep.events()` / `Sheep.resources()` | Low-level APIs |
| `Sheep.eventNames()` | Returns an array of all supported event names |

Bound variables also include `modId` and `scriptId`. For raw Java APIs, use Nashorn's `Java.type('sheep.api.SheepApi')`.

## 3. Supported event names

`loaderReady`, `gameReady`, `frame`, `shutdown`, `dateChanged`, `monthChanged`, `yearChanged`, `turnStart`, `turnEnd`, `economyIncome`, `saveGame`, `loadGame`, `menuOpen`, `menuClose`, `screenOpen`, `screenClose`, `nativeScreenChanged`, `nativeClick`, `nativeRightClick`, `nativeHover`, `warDeclare`, `warDeclared`, `peaceMade`, `diplomacyAction`, `buildingQueue`, `buildingQueued`, `buildingCompleted`, `buildingCanceled`, `buildingDestroyed`, `recruit`, `recruitQueued`, `armyMove`, `armyMoveOrdered`, `provinceOwnerChange`, `provinceControllerChanged`, `technologyResearched`, `researchChanged`, `loanTaken`, `loanRepaid`, `battleStarted`, `battleEnded`, `battleCreated`, `battleUpdate`, `siegeStatus`, `siegeProgress`, `lawAdopted`, `eventDecision`, `eventTrigger`, `eventOutcome`, `aiUpdate`, `aiDecision`, `peaceTreaty`, `scenarioLoaded`, `newGameStarted`, `saveLoaded`, `gameHook`, `economysettlement`, `financesettlement`, `researchsettlement`, `constructionsettlement`, `armyarrival`, `casualty`, `countryeliminated`, `surrender`, `victorydefeat`.

Cancellable events (`warDeclare`, `buildingQueue`, `recruit`, `armyMove`, `provinceOwnerChange`, `nativeClick`, `nativeRightClick`, `aiDecision`, `peaceTreaty`, `eventOutcome`, `surrender`) block the corresponding game action when the callback calls `e.cancel()`.

## 4. Examples

```javascript
// Block player war declarations against ZZZ
Sheep.on("warDeclare", function (e) {
    var player = Sheep.playerCivilization();
    if (player !== null && e.attackerCivId() === player.id()) {
        var target = Sheep.civilization(e.defenderCivId());
        if (target !== null && target.tag() === "ZZZ") e.cancel();
    }
});

// Notify the player each turn
Sheep.on("turnStart", function (e) {
    Sheep.ui().toast("Turn " + e.turn() + " year " + e.year());
});

// Run once 3 seconds after startup
Sheep.scheduleSeconds(3, function () {
    var civ = Sheep.playerCivilization();
    if (civ !== null) Sheep.actions().addGold(civ.id(), 100);
});

// Read/save a per-mod config
var cfg = Sheep.config("config.json");
if (!cfg.getBoolean("greeted", false)) {
    cfg.set("greeted", true).save();
    Sheep.log("first run");
}

// Listen to AI decisions and block a civilization's recruitment step
Sheep.on("aiDecision", function (e) {
    if (e.civId() === 5 && e.decision() === "recruit_army") e.cancel();
});
```

## 5. Debugging

- If the startup log (`sheep-mod/.sheep/logs/latest.log`) shows `Loaded script mod script <modId>:<file>`, the script loaded successfully; view the log tail in the in-game Mod Manager (F10).
- Before release, validate `mod.json` and dependencies with `sheep-installer.jar check-mod <script-mod>`.
- Script source currently has no separate minification/obfuscation requirement; restart the game after updating scripts.

## 6. Quotas, isolation, and observability

Each script's `ScriptFacade` enforces basic resource quotas to prevent a single script from registering unlimited listeners/tasks or flooding logs:

| Quota | Default | Behavior when exceeded |
|---|---:|---|
| Event/hook subscriptions per script | 512 | New subscriptions throw `IllegalStateException: script listener quota exceeded (...)`; closing a subscription releases the count |
| Cumulative scheduled tasks per script | 512 | New scheduling throws `IllegalStateException: script scheduled-task quota exceeded (...)` |
| Log entries per script | 5000 | Further logs are suppressed, with a single `log quota exceeded (...)` warning |
| Failure count/last error | Recorded automatically | `ScriptFacade.errorCount()/lastError()`; `ScriptRuntime.diagnosticsSummary()` summarizes `loaded/active/loadFailures/runtimeErrors/lastLoadError/lastRuntimeError` and displays in `SelfTest`'s scripts check |

- Script load failures (missing file, no Nashorn engine, eval failure) are recorded in `loadFailureCount` / `lastLoadError` with per-script isolation; other scripts and ordinary mods are unaffected.
- **Security boundary note**: `custom.sheep.scriptSandbox: true` is only a Nashorn `ClassFilter` allow-list to reduce misuse risk, not a strong security boundary; scripts run in the same JVM as the game, with no hard CPU-time/heap isolation and no forced termination of infinite loops. Only run scripts from trusted sources or verified with `sign-mod`/`verify-mod`; truly untrusted scripts need separate process/permission isolation, which is currently out of scope.
