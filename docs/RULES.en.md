[中文](RULES.md) | [English](RULES.en.md)

# Sheep Declarative Rules (JSON, 0.9.7)

If you do not want to write Java or JavaScript, you can still modify gameplay with JSON rules: a rules mod is an ordinary data mod that declares `rules` in `mod.json`; `sheep-api` reuses the event bus and registers listeners before `LoaderReadyEvent`.

For source examples see `examples/example-rules-mod/` (source repository only; example mods are not included in release packages).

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

- `custom.sheep.rules` is an array of rule files or a single string; paths are relative to the mod root and reject absolute paths and `..` (legacy schema 2 top-level `rules`/`ruleFiles` are no longer supported).
- Like script files, rule files never become overlay targets; placing them under `rules/` is recommended.
- Rules load in mod load order; exceptions in a single rule/action are logged only under `[rules:<mod>:<file>]` and do not affect other rules or mods.

## 2. Rule file format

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

Fields:

| Field | Description |
|---|---|
| `id` | Rule name (used in logs) |
| `on` | Event name, matching those in [scripting](SCRIPTING.en.md) (case-insensitive), e.g., `turnStart`, `warDeclare`, `buildingQueue`, `battleCreated`, `aiDecision`, `peaceTreaty` |
| `when` | Optional field conditions on the event object; all fields must match. Fields are read via event getters (such as `civId()`) or same-named fields via reflection |
| `chance` | Optional probability from 0–1 (default 1.0) |
| `cancel` | Optional; when `true` and the event implements `Cancellable`, calls `cancel()` to block the game action (only effective on cancellable events) |
| `do` | Array of actions executed in order (see below) |

### `when` condition syntax

- Scalar: equality (numbers compare numerically, booleans compare as case-insensitive strings, everything else compares as strings).
- Array: the actual value equals any item in the array.
- Object operators: `eq`, `ne`, `gt`, `gte`, `lt`, `lte`, `contains` (string contains or list contains), `in`, `truthy`.
- Examples: `{"turn": {"gte": 10, "lt": 50}}`, `{"decision": "recruit_army"}`, `{"decision": ["recruit_army", "move_units"]}`.

### Value placeholders

Action parameters support:

- numeric/string/boolean constants;
- `$player`: current player civilization id;
- `$event.<getter>`: read from the current event, e.g., `$event.civId`, `$event.provinceId`, `$event.attackerCivId`;
- `{event.<getter>}` in text is replaced (used for `log`/`warn`/`toast` messages).

## 3. Supported actions

All game actions execute through `SheepApi.actions()` (main thread, return `ActionResult`, failures logged as warnings):

- logging/UI: `log`, `warn`, `toast` (parameter `message`)
- economy: `addGold` / `setGold` / `addManpower` (`civ`, `amount`)
- provinces: `setTaxEfficiency` / `setDevastation` / `setLoot` (`province`, `value`), `addBuildingConstruction` (`province`, `building`, `buildingId`)
- diplomacy: `declareWar` (`attacker`, `defender`), `makePeace` (`warKey`), `addAlliance`/`removeAlliance`/`addTruce`/`removeTruce`/`addNonAggressionPact`/`addMilitaryAccess`/`addGuarantee` (`civA`, `civB`), `addVassal` (`lord`, `vassal`), `setRelation` (`civA`, `civB`, `value`)
- technology/loans/war weariness/time: `setActiveResearch` (`civ`, `tech`), `takeLoan` (`civ`), `repayLoan` (`civ`, `index`), `setWarWeariness` (`civ`, `value`), `setGameSpeed` (`value`), `advanceDays` (`days`), `pauseGame`, `resumeGame`

Unknown actions log a warning and are skipped.

## 4. Example: block player war declarations against a tag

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

> Limitation: condition value placeholders only support exact field comparisons with `$player` and `$event.*`; for more complex logic use JavaScript script mods ([scripting](SCRIPTING.en.md)) or the Java API.

## 5. Debugging and hot reload

- `sheep-installer.jar check-mod <rules-mod>` validates `mod.json` and dependencies.
- The startup log prefix `[rules:<modId>:<file>]` shows load counts, errors, and action failures.
- **Reload Scripts** in the in-game Mod Manager (F10) reloads both scripts and rules; `SheepApi.reloadRules()` reloads only rules.
