# Mod 格式（0.9.6，schemaVersion 3）

> `mod.json` 自 **0.9.5** 起使用 Fabric 风格的 **`schemaVersion: 3`**。旧版 `schema: 2`（包括 `loaderApi`、`game`、`dependencies` 顶格字段）**不再兼容**：解析阶段会报 `legacy schema 2 mod.json is no longer supported; migrate to schemaVersion 3` 并禁用该 Mod；加载器不会尝试猜测或自动迁移旧清单。迁移对照见本文 §8。
>
> `scripts/` 目录用于 JavaScript 脚本 mod（见 [SCRIPTING.md](SCRIPTING.md)），`rules/` 可用于声明式 JSON 规则（见 [RULES.md](RULES.md)）；它们与 `lib/`、`patches/`、`lang/` 一样不参与 overlay 覆盖。

## 1. 包形式

`sheep-mod/` 的直接子项中，以下两种会被识别为 mod：

1. **目录 mod**：`sheep-mod/<folder>/mod.json`，资源按游戏根目录结构放在同目录的任意相对路径下（如 `game/`、`gfx/`、`ui/`、`audio/`、`map/`、`settings/`、`saves/`、`statistics/`、`jre/` 或根目录文件 `selectedProvinces.txt`）；`patches/`、`lang/` 是保留的补丁/语言入口（见 `PATCH_FORMAT.md`、`LANGUAGE_FORMAT.md`）；代码放在 `lib/*.jar`，其它相对路径的嵌套 JAR 通过 `jars` 声明。
2. **JAR mod**：`sheep-mod/<name>.jar`，根部包含 `mod.json`；资源按游戏根目录结构放在 jar 根部条目；`patches/`、`lang/`、代码类和 Mixin 配置也位于 jar 根部。`META-INF/`、`lib/`、`*.class` 不会作为覆盖内容。
3. 仅识别 **文件夹**（含 `mod.json`）和文件名以 `.jar` 结尾的 **JAR 包**；`xxx.jar.xxx`、`xxx.jar.bak`、`xxx.jar.disabled`、`xxx.jar.old` 等带额外后缀的文件不会被识别为 mod（即使内部含有 `mod.json`）。以 `.` 开头的目录/文件（包括 `.sheep/`）会被忽略；`config.json` 不是 mod。
4. 没有 `mod.json` 的普通目录被忽略；没有 `mod.json` 的 `.jar` 记录 warning 并忽略。
5. `.zip` 资源包不在 0.9.5 支持范围内（嵌套 JAR 使用 `jars` 字段声明，见 §3）。
6. 安装器会自动放入 `sheep-mod/sheep-api.jar`（id `sheep.api`）；它本身是普通 mod，可被禁用或替换。

## 2. `mod.json`

```json
{
  "schemaVersion": 3,
  "id": "example.my_mod",
  "version": "1.0.0",
  "name": "My Mod",
  "description": "Example Fabric-style metadata",
  "authors": ["Example Author"],
  "contributors": [],
  "contact": { "homepage": "https://example.com" },
  "license": "MIT",
  "icon": "assets/icon.png",
  "environment": "pc",
  "entrypoints": {
    "main": ["com.example.MyMod"],
    "pc": ["com.example.MyPcEntrypoint"]
  },
  "mixins": [
    { "config": "example.my_mod.mixins.json", "environment": "pc" }
  ],
  "depends": {
    "sheeploader": ">=0.9.0, <2.0.0",
    "sheep.api": ">=0.9.0, <2.0.0"
  },
  "recommends": {},
  "suggests": {},
  "breaks": {},
  "conflicts": {
    "other.mod": ">=1.0.0"
  },
  "provides": ["example.alias"],
  "jars": [],
  "custom": {
    "sheep": {
      "loadAfter": ["other.mod"],
      "priority": 0,
      "rules": ["rules/main.json"],
      "scripts": ["scripts/main.js"],
      "scriptSandbox": false
    }
  }
}
```

| 顶层字段 | 必填 | 说明 |
|---|---|---|
| `$schema` | 否 | 可选的编辑器 schema 提示字段，加载器忽略。 |
| `schemaVersion` | 是 | 必须为整数 `3`；旧 `schema: 2`、`schemaVersion: 99`、非整数或字符串都会被拒绝。 |
| `id` | 是 | `[a-z0-9][a-z0-9_.-]{1,63}`，不能包含 `..`，全局唯一；保留 id `sheeploader`（虚拟加载器 Mod）。点号是合法且推荐的分隔符（如 `sheep.api`、`sheep.crypto`）。 |
| `version` | 是 | 语义化版本（如 `1.2.3`、`1.0.0-beta`）。 |
| `name` | 否 | 显示名，默认等于 `id`。 |
| `description` | 否 | 描述文本。 |
| `authors` | 否 | 字符串或 `{ "name": "...", "contact": {...} }` 对象数组；显示用 `author` 由作者名拼接而成，防冒名以签名公钥指纹为准。 |
| `contributors` | 否 | 格式同 `authors`。 |
| `contact` | 否 | 字符串到字符串的映射（如 `homepage`、`sources`、`issues`）。 |
| `license` | 否 | 字符串或字符串数组。 |
| `icon` | 否 | 相对路径字符串，或 `{ "64": "assets/icon.png", ... }`（正整数尺寸到相对路径）。 |
| `environment` | 否 | 平台筛选：`"*"`（默认，PC 与 Android 都加载）、`"pc"` 或 `"android"`。仅按平台筛选，不再按游戏构建版本筛选。 |
| `entrypoints` | 否 | 键到入口定义的映射。值可以写成单个类名字符串，或字符串/`{ "value": "类名", "adapter": "default" }` 对象数组；当前仅支持 `adapter: "default"`。运行时按 `main` 再按当前平台键（`pc` 或 `android`）依次执行所有入口类；每个类必须实现 `sheep.loader.api.ModInitializer` 且有无参构造。 |
| `mixins` | 否 | 字符串、字符串数组或 `{ "config": "文件.json", "environment": "*|pc|android" }` 对象数组；Mixin 配置必须位于代码包根部。字符串简写等价于 `environment: "*"`。PC 仅注册环境匹配（`pc` 或 `*`）的配置；Android 遇到生效的 Mixin 配置会拒绝该 Mod。 |
| `depends` | 否 | 必需依赖：`{ "mod.id": "版本范围" }`；值也可为范围数组（数组内为 OR）。详见 §4。 |
| `recommends` / `suggests` | 否 | 可选依赖，语法同 `depends`；只参与排序与日志（`recommends` 版本不符记 warning，`suggests` 记 info），目标缺失或版本不符**不会**禁用声明方。 |
| `breaks` / `conflicts` | 否 | 声明式互斥：`{ "mod.id": "版本范围" }` 或 `{ "mod.id": ["范围1", "范围2"] }`。目标启用且版本满足时禁用**声明方**（`breaks` 先于 `conflicts` 检查，两者规则相同）；详见 §4。 |
| `provides` | 否 | 别名 id 数组（如 `["example.alias"]`）；其它 Mod 可在依赖/冲突等字段中引用别名。 |
| `jars` | 否 | 嵌套 JAR 数组：`{ "file": "相对路径.jar" }`。PC 目录 Mod 按相对路径加载；PC JAR Mod 会提取到 `sheep-mod/.sheep/cache/nested/<modId>/` 后加入类加载。Android 明确拒绝嵌套 JAR（需 `pack-mod` 合并）。详见 §3。 |
| `custom` | 否 | 第三方/加载器自定义元数据对象；sheep 专属字段统一放在 `custom.sheep` 下，详见 §2.1。 |

- 未知顶层字段记录 warning 后忽略（便于向前兼容）；`entrypoints`/`depends` 等已知字段的非法类型、非法 id、非法路径或非法版本范围会拒绝**该 Mod 包**，不会拖垮其他 Mod 的解析。
- 有 `entrypoints`、`mixins`、目录 Mod 的 `lib/*.jar` 或 `jars` 时视为“代码 Mod”并参与校验；纯数据 jar/目录不进入系统类加载器。
- 只写 Mixin、不写入口类的 jar 也是合法 Mod（纯 Mixin Mod）。
- Mixin 或直接反射游戏内部类的 Mod 不再能用 `game` 字段让加载器按构建过滤；请在 README/运行时自行检查支持的构建。加载器的游戏适配器（`aoh3-win32-*` / `aoh3-android-*`）只用于 Hook 选择与字节码适配，不用于过滤 Mod。

### 2.1 `custom.sheep` 专属字段

```json
"custom": {
  "sheep": {
    "loadAfter": ["other.mod"],
    "priority": 0,
    "rules": ["rules/main.json"],
    "scripts": ["scripts/main.js"],
    "scriptSandbox": true,
    "embeddedCode": {
      "jar": "lib/helper.jar",
      "dex": "lib/helper.dex",
      "entry": "com.example.Helper",
      "method": "main"
    },
    "encryptedArchive": {
      "archive": "sheep.cipher/payload.zip",
      "format": "sheep-crypt-v1",
      "keyMode": "offline",
      "keyId": "offline-v1",
      "wrappedKey": "<base64>",
      "ephemeralPublicKey": "<base64>",
      "keySalt": "<base64>"
    },
    "rainfall": false
  }
}
```

| `custom.sheep` 字段 | 类型 | 说明 |
|---|---|---|
| `loadAfter` | 字符串数组 | 仅影响加载顺序，把本 Mod 排在这些 Mod 之后；目标不存在或未启用时忽略。 |
| `priority` | 整数 | 默认 `0`；**越小越早加载**；Kahn 排序平局决胜项（先比 `priority`，再比 id）。非数字会被拒绝。 |
| `rules` | 字符串或数组 | 声明式 JSON 规则文件，相对 Mod 根目录，拒绝绝对路径与 `..`；由 `sheep-api` 的 `RuleEngine` 加载（见 [RULES.md](RULES.md)）。 |
| `scripts` | 字符串或数组 | JavaScript 脚本文件，相对 Mod 根目录；由 `sheep-api` 的 Nashorn 运行时加载（仅 PC，Android 跳过并记录；见 [SCRIPTING.md](SCRIPTING.md)）。脚本监听器抛异常时会禁用并移出该脚本。 |
| `scriptSandbox` | 布尔 | `true` 时为脚本启用 Nashorn ClassFilter 白名单沙箱。 |
| `embeddedCode` | 对象 | 显式声明的按需嵌入代码（PC `.jar` / Android `.dex`），不会自动执行；详见 §5。 |
| `encryptedArchive` | 对象 | 声明整个 Mod 使用 `sheep-crypt-v1` 加密归档，需要 `sheep.crypto` Mod；Android 使用 `sheep-crypto-android.jar`，详见 §6。 |
| `rainfall` | 布尔/真值 | 8218 彩蛋标记（仅当 Mod `name` 为 `8218` 时生效）。 |

`custom` 以及 `custom.sheep` 中未识别的其它键会原样保留供工具读取，不参与加载逻辑。

### 版本范围语法

- `*`（或 `x`）：任意版本；`1.2.3` / `=1.2.3`：精确版本。
- `>=1.0.0`、`>1.0`、`<=2.0.0`、`<2.0.0`；**空格或逗号**表示 AND（如 `>=1.0.0 <2.0.0`、`>=1.0.0, <2.0.0`）。
- `||` 表示 OR（如 `1.2.x || >=2.0.0`）；`depends`/`breaks`/`conflicts` 的值写成数组时，数组元素之间也是 OR。
- `^0.9.5`：`>=0.9.5` 且 `<0.10.0`；`^1.2.3`：`>=1.2.3` 且 `<2.0.0`；`^0.0.3`：`>=0.0.3` 且 `<0.0.4`。
- `~1.2.3`：`>=1.2.3` 且 `<1.3.0`；`~1.2` 同样为 `>=1.2.0` 且 `<1.3.0`。
- 通配符：`1.2.x` = `>=1.2.0 <1.3.0`；`1.x` = `>=1.0.0 <2.0.0`。
- 预发布后缀按 SemVer 比较，`1.0.0-beta < 1.0.0`。
- **API 冻结兼容写法**：`^0.9.x` 只覆盖 0.9.x，不能用于 1.0.0；需同时兼容 0.9.0+ 与 1.0+ 时请写 `>=0.9.0, <2.0.0`（`depends.sheeploader` 与 `depends["sheep.api"]` 同理），详见 [API_STABILITY.md](API_STABILITY.md)。

## 3. 嵌套 JAR（`jars`）

Fabric 风格的 `jars` 用于把额外的 JAR 加入代码类加载路径：

```json
"jars": [
  { "file": "lib/extra.jar" },
  { "file": "embedded/helper.jar" }
]
```

- **PC 目录 Mod**：`file` 是相对 Mod 根目录的路径，必须位于 Mod 目录内且以 `.jar` 结尾；该 JAR 会被加入系统类加载器。目录 Mod 的 `lib/*.jar` 仍会被自动发现；`jars` 用于显式声明其它路径（也可声明 `lib/*.jar`）。
- **PC JAR Mod**：`file` 是外层 JAR 根部条目路径；加载器会提取到 `sheep-mod/.sheep/cache/nested/<modId>/<sha16>-<name>.jar` 并加入类加载器（同一内容复用缓存）。
- 嵌套 JAR 中的类与主代码包一起参与入口类存在性、Mixin 配置、重复类冲突、禁止打包 `sheep/loader/**` 与 `sheep/api/**` 的校验。
- **Android**：不支持嵌套 JAR；解析器会给出 `nested jars are not supported on Android (ART requires DEX); merge them with pack-mod` 并禁用该 Mod。请先用 `pack-mod` 合并为单个 DEX JAR。
- **加密归档 Mod**：第一版不支持嵌套 JAR（`encrypted mods do not support nested jars (sheep-crypt-v1)`）。

## 4. 依赖、别名与冲突语义

### 4.1 必需与可选依赖

- `depends` 中的目标必须存在、未被禁用且版本满足至少一个范围（字符串内的 AND 子句都满足，或数组中任意一个范围满足）；否则该 Mod 被禁用并在日志/`ModResolution.errors` 记录原因；依赖被禁用方声明的其它 Mod 会递归禁用。
- 虚拟 Mod：`sheeploader` 始终存在，版本为当前加载器 API 版本（`Adapter.API_VERSION`，当前 `0.9.6`）。PC 端 `sheep.api` 来自实际的 `sheep-api.jar`；**Android 端**内置 API 自动满足 `sheep.api` 依赖（版本同为 `Adapter.API_VERSION`），无需安装 `sheep-api.jar`。
- `provides` 可以把本 Mod 暴露为多个别名 id；依赖、`recommends`、`suggests`、`breaks`、`conflicts` 引用别名时解析到提供者及其版本。
- `recommends`/`suggests` 只在目标存在时参与加载顺序（提供者先于声明方）并记录版本不符日志，不会禁用声明方。
- 非法版本范围在清单解析阶段就被拒绝，错误归属到该 Mod 包并禁用该 Mod，不会让整个解析过程抛异常。

### 4.2 `breaks` / `conflicts`

```json
"conflicts": {
  "other.mod": ">=1.0.0",
  "legacy.mod": "*"
},
"breaks": {
  "alias.mod": ["<1.0.0", ">=2.0.0"]
}
```

- 只在目标 Mod **处于启用状态**且版本满足范围时触发；目标不存在、被 `config.json`/安全模式禁用、平台不匹配或版本不在范围内时忽略。
- 触发时禁用**声明方**，并在日志/`ModResolution.errors` 中写入原因（如 `conflicts with 'other.mod' version 1.2.0 (declared >=1.0.0)` 或 `breaks with ...`）；依赖被禁用方的 Mod 继续按依赖缺失/被禁用传播。
- 检查采用“先快照、再统一禁用”，双方互相声明冲突时两边都禁用，结果与遍历顺序无关。
- 如果希望保留声明方，可在 `config.json` 的 `disabled` 中禁用冲突目标。
- 这里的“冲突”是 Mod 之间的声明式互斥，不等同于多个 Mod 覆盖同一游戏文件的 load-order conflict（后者由 `preflight`/覆盖顺序处理）。

## 5. Embedded code（显式声明、按需执行）

Mod 可以自带一个 `.jar`（PC）或 `.dex`（Android）作为嵌入代码，但**必须在 `custom.sheep.embeddedCode` 中显式声明**，否则加载器不会识别、不会执行：

```json
"custom": {
  "sheep": {
    "embeddedCode": {
      "jar": "lib/helper.jar",
      "dex": "lib/helper.dex",
      "entry": "com.example.Helper",
      "method": "main"
    }
  }
}
```

- `jar`：PC 用相对路径，必须 `.jar`；`dex`：Android 用相对路径，必须 `.dex`；可同时提供以支持双端。目录 Mod 按 Mod 根目录解析，JAR Mod 按外层 JAR 根部条目解析。
- `entry`：全限定类名；Android `.dex` 必须填写；PC 可省略，此时读取嵌入 JAR 的 `Main-Class`。
- `method`：静态方法名，默认 `main`；支持 `public static <任意返回类型> method(String[] args)` 或 `public static <任意返回类型> method()`，返回值会返回给调用方。
- 加载器只在解析阶段校验声明、路径、平台和文件头，**不会自动执行**；Mod 在入口代码里需要时调用 `ctx.runEmbeddedCode(args...)`（`ctx.hasEmbeddedCode()` 可先判断）。
- 未声明 `embeddedCode` 时调用 API 会抛异常；PC 只声明 `dex` 或 Android 只声明 `jar` 会在解析阶段报错。目录 Mod 中声明为 `embeddedCode.jar` 的 `lib/*.jar` 不会自动加入系统类加载路径，只会通过 API 按需加载。
- **安全提示**：嵌入代码是任意代码执行能力，加载后拥有当前进程权限；只应运行可信 Mod。加载器不会自动执行，也不对其行为做沙箱隔离。

### Android 权限声明（`android-permissions.json`）

声明了 `embeddedCode.dex` 的 Android Mod 可以在 Mod 根目录（目录 Mod 根目录，或 JAR Mod 根部条目）额外放置 `android-permissions.json`，声明自己需要加载器向系统申请的 Android 权限：

```json
{
  "permissions": [
    "android.permission.INTERNET",
    "android.permission.ACCESS_NETWORK_STATE"
  ]
}
```

- 权限名必须是 `android.permission.<大写名称>`；只允许声明了 `embeddedCode.dex` 的 Mod 使用。未声明 `embeddedCode.dex`、文件 JSON 非法或权限名非法时，该 Mod 会在解析阶段被禁用；`android-permissions.json` 属于 Mod 元数据，不会成为 overlay 内容。
- 加载器启动时汇总所有已启用 Mod 的声明，检查改包后 APK 的 `AndroidManifest.xml`：尚未授予且已在 Manifest 声明的权限会通过游戏 Activity 申请（如 `CAMERA`、`RECORD_AUDIO` 等危险权限会弹出系统授权框）；`INTERNET`、`ACCESS_NETWORK_STATE` 属于安装期普通权限，只需 Manifest 声明。未在改包 APK Manifest 声明的权限会记录警告并跳过。
- Patcher 改包时默认在 Manifest 中加入 `INTERNET`、`ACCESS_NETWORK_STATE`（以及存储权限）；若 Mod 声明其它权限，需要用 `sheep-mobile-patcher patch <apk> --permission android.permission.CAMERA` 重新改包并在文件中声明，才能由加载器申请（详见 [MOBILE.md](MOBILE.md)）。
- 权限是应用进程级能力，不会按 Mod 隔离，也无法在运行时单独收回；只应声明实际需要的权限并只运行可信 Mod。声明权限不会让加载器自动执行嵌入代码。

## 6. 加密 Mod（`custom.sheep.encryptedArchive` / `sheep-crypt-v1`）

Mod 可以用 `sheep-encrypt` 工具把整个 Mod（代码、`game/` 资源、`patches/`、`lang/`、`ctx.readResource` 资源等）放入一个加密归档，外层只保留明文 `mod.json` 与 `sheep.cipher/payload.zip`：

```json
{
  "schemaVersion": 3,
  "id": "my.encrypted.mod",
  "version": "1.0.0",
  "environment": "*",
  "entrypoints": { "main": ["com.example.MyMod"] },
  "depends": {
    "sheeploader": ">=0.9.0, <2.0.0",
    "sheep.crypto": ">=0.1.0"
  },
  "custom": {
    "sheep": {
      "encryptedArchive": {
        "archive": "sheep.cipher/payload.zip",
        "format": "sheep-crypt-v1",
        "keyMode": "server",
        "keyId": "<随机 keyId>",
        "serverUrl": "https://keys.example.com",
        "clientToken": "<客户端验证 token>",
        "expectedServerToken": "<期望服务器返回的认证 token>"
      }
    }
  }
}
```

- `keyMode` 可选 `"offline"`（解密 Mod 内置离线私钥解包 `wrappedKey`，不联网）或 `"server"`（从 `serverUrl` 获取密钥，制作组自愿启用）；离线模式使用 `wrappedKey` / `ephemeralPublicKey` / `keySalt` 字段，两种模式底层共用同一套 `ArchiveCrypto` 逐文件解密核心。
- 归档是 **ZIP STORE 纯归档**（不使用 ZIP 自带加密）；每个文件独立 AES-256-GCM 加密，ZIP 条目名为不透明 id，真实路径仅存于加密清单中。
- Android 加载器在解析阶段先加载已安装的 `sheep.crypto` 解密 Mod（把 `sheep-crypto-android.jar` 安装到 `sheep-mod/`，改包 APK 需要 `INTERNET` 权限），请求密钥服务器验证 token、解包每归档随机 DEK、逐文件解密；随后把解密条目用于：
  - DEX 代码校验与 `InMemoryDexClassLoader` 加载解密后的 `classes*.dex`（可同时包含 PC `.class` 以支持双端加密 jar，Android 会忽略 `.class`）；
  - `OverlayEngine`：覆盖文件、JSON 补丁、语言合并与普通 Mod 一致；
  - `MobileLoaderContext.readResource()`：读取原 Mod 加密资源。
- 外层 jar 不包含明文代码或资源；解密后的内容不写回 Mod 包。密钥服务器返回 `serverToken`、nonce、过期时间和客户端临时 ECDH 公钥包装的 DEK；token/归档哈希/密文校验失败时该 Mod 被禁用并记录错误，不影响其他正常 Mod。
- **限制**：第一版不支持加密 Mixin Mod、加密嵌套 JAR、加密 `embeddedCode` 或加密归档内的 `android-permissions.json`（工具/解析器会给出明确错误）；启动时需要能访问密钥服务器（HTTP 请求在后台线程执行但会同步等待结果，默认超时 15 秒），离线时加密 Mod 加载失败。
- **安全提示**：请求 token 存储在外层 `mod.json` 中，可被提取；服务端只能验证持有 token 的请求，不能证明客户端二进制未被修改。该机制提高直接复制/阅读资源的门槛，但内存解密始终可能被调试/转储；生产服务端应部署 HTTPS。
- 加密 Mod 的解密资源只保存在内存 overlay 句柄中，不写入 `.sheep/cache/overlay` 明文文件。

## 7. 可选签名校验（`<mod>.sheep.sig`）

使用 `sheep-cli sign-mod <jar|dir> --key <private.key>` 生成的 detached RSA/SHA-256 签名会在加载阶段自动验证：

- 签名有效：日志显示 `Mod signature OK [id] author=... key=<公钥指纹>`，`ModResolution.signatureFor(id)` 可读取结果；
- 签名存在但文件被篡改/清单哈希不匹配：该 Mod 被禁用并记录 `signature invalid: ...`；
- 没有签名的普通 Mod 仍正常加载，仅标记为未签名（`unsigned`），不影响第三方开发；`authors` 用于显示，防冒名应依赖公钥指纹/可信作者配置。

## 8. 从 schema 2 迁移

0.9.5 硬切 `schemaVersion: 3`，旧格式会得到明确的迁移错误。逐项对照：

| 旧 `schema: 2` 字段 | 新 `schemaVersion: 3` 写法 |
|---|---|
| `"schema": 2` | `"schemaVersion": 3`（必须有） |
| `"loaderApi": ">=0.9.0, <2.0.0"` | 合并进 `"depends": { "sheeploader": ">=0.9.0, <2.0.0" }` |
| `"dependencies": { "mod.id": ">=1.0.0" }` | 合并进 `"depends"`（`depends` 值可为字符串或字符串数组） |
| `"game": ["aoh3-win32-*"]` | 改用 `"environment": "pc"`（或 `"*"` / `"android"`）；构建版本限制已移除，加载器不再按游戏构建过滤 |
| `"author": "Name"` | `"authors": ["Name"]`（或 `{ "name": "Name", "contact": {...} }`） |
| `"loadAfter": [...]`、`"priority": 0` | 移入 `"custom": { "sheep": { "loadAfter": [...], "priority": 0 } }` |
| `"rules": [...]`、`"scripts": [...]`、`"scriptSandbox": true` | 移入 `"custom": { "sheep": { "rules": [...], "scripts": [...], "scriptSandbox": true } }` |
| `"embeddedCode": {...}` | 移入 `"custom": { "sheep": { "embeddedCode": {...} } }` |
| `"encryptedArchive": {...}` | 移入 `"custom": { "sheep": { "encryptedArchive": {...} } }` |
| `"rainfall": true` | 移入 `"custom": { "sheep": { "rainfall": true } }` |
| `"entrypoints": { "main": "com.example.MyMod" }` | `"entrypoints": { "main": ["com.example.MyMod"] }`（或对象数组 `{ "value": "...", "adapter": "default" }`；单字符串简写仍可被 0.9.5 解析，但推荐数组） |
| `"mixins": ["mod.mixins.json"]` | `"mixins": [{ "config": "mod.mixins.json", "environment": "pc" }]`（PC 专属建议显式 `pc`，否则字符串/`*` 在 Android 视为生效并拒绝） |
| `"conflicts": ["other.mod"]`（旧数组简写） | `"conflicts": { "other.mod": "*" }`（`breaks`/`conflicts` 只接受对象映射） |
| `"recommends"` / `"suggests"` / `"breaks"` / `"provides"` | 新顶层字段，语法见 §2/§4 |
| `"jars"`（旧格式无） | `"jars": [{ "file": "lib/extra.jar" }]`（PC；Android 需 `pack-mod` 合并） |

迁移后可用 `check-mod` 验证：

```bash
java -jar sheep-cli.jar check-mod <mod-dir-or-jar> --game-dir <游戏目录>
```

## 9. 解析、依赖与排序

1. 扫描 `sheep-mod/` 直接子项并解析 `mod.json`（`schemaVersion` 必须为 3；旧 schema 2 报迁移错误）；无效清单只影响对应包。
2. 剔除 `config.json` 中 `disabled`、`environment` 与当前平台不匹配的 Mod（平台跳过记录 info，不记为错误）。
3. PC 端准备嵌套 JAR（目录相对路径 / JAR 提取、`lib/*.jar` 自动发现）；Android 遇到 `jars` 报错并禁用该 Mod。
4. 必需依赖（含虚拟 `sheeploader`、Android 内置 `sheep.api`、`provides` 别名）检查；缺失/被禁用/版本不符/非法范围会让该 Mod 被禁用并递归传播。`recommends`/`suggests` 只记录并按目标存在时加排序边。
5. `breaks`/`conflicts` 快照检查：命中后统一禁用声明方并重新解析依赖。
6. 加密归档解密（需要 `sheep.crypto`）、可选签名校验。
7. 构建排序图：依赖边（依赖 → 被依赖）、`recommends`/`suggests`（提供者 → 声明方）、`custom.sheep.loadAfter`（目标 → 声明方）、`config.order`（前 → 后）；Kahn 拓扑排序，`(priority, id)` 最小堆决胜。
8. 环上及受环阻塞的 Mod 全部禁用，重复检查依赖。
9. 代码/能力校验：
   - PC：入口类存在（`main` + `pc`）；Mixin 配置资源存在于代码 jar 根部（仅 `pc`/`*` 生效环境）；不允许打包 `sheep/loader/**` 或（除 `sheep.api` 外）`sheep/api/**`；同一 Mod 内类重复、或与更早加载的 Mod 类名重复 → 该 Mod 禁用并重新排序；
   - Android：入口类使用 `main` + `android`；代码 JAR 必须包含 `classes*.dex`，含 `.class`（JVM 字节码）会提示使用 `sheep mobile pack-mod` 转换并禁用；遇到生效的 Mixin 配置（`environment` 为 `android` 或 `*`）会报 `Mixin configs are not supported on Android (ART)` 并禁用；仅声明 `environment: "pc"` 的 Mixin 在 Android 不生效也不触发拒绝；
   - `embeddedCode` 平台文件存在且文件头合法；Android 权限声明格式合法且仅用于声明了 `embeddedCode.dex` 的 Mod；
   - 加密 Mod 不支持 Mixin/嵌套 JAR/embeddedCode/android-permissions。
10. 最终顺序 `ordered` 从低到高；越靠后优先级越高；覆盖层文件、补丁、Mixin 注册、入口初始化均按此顺序处理。

解析失败不会阻塞其他正常 Mod；错误写入 `latest.log`（`Mod '<id>' disabled: <原因>`），`check-mod` / `doctor` 会列出问题。

## 10. 统一类加载与 Mixin

- 加载器 Agent 在启动时把每个存活代码 Mod 的 jar（含嵌套 JAR）追加到**系统类加载器**（`Instrumentation.appendToSystemClassLoaderSearch`），不再使用独立子类加载器。
- 游戏类、`sheep-api` 类、Mod 类、Mixin 类在同一个类加载器中可见；Mixin 合并进游戏类的方法可以直接引用 Mod 自己的辅助类。
- `.sheep/lib/` 中的 `sponge-mixin-0.15.5.jar` 与 `asm*-9.6.jar` 由 Agent 启动时先追加；加载器 jar 本身不含 Mixin/ASM 类。
- 启动顺序：解析/校验 Mod → 追加 Mod JAR → `MixinBootstrap.init()` → 注册全部生效的 Mixin 配置 → 推进 INIT/DEFAULT → 注册复合 Transformer → **先注册所有已启用 Mod 及其 `LoaderContext`，再按加载顺序执行各 `ModInitializer.onLoad`**（因此 `sheep.api` 初始化加载规则/脚本时能看到所有后续 Mod）→ 构建覆盖层。
- 一个 Mod 可声明多个入口类；按 `main` 后平台键（如 `pc`）依次执行。某个入口类或其 `onLoad` 抛异常时：记录 `Mod initializer failed: ...`，从本次启用集合移除该 Mod 及其依赖者，其他 Mod 继续加载。
- Mixin 配置示例：

```json
{
  "required": true,
  "minVersion": "0.8",
  "package": "com.example.mixin",
  "compatibilityLevel": "JAVA_8",
  "mixins": ["MyGameMixin"],
  "injectors": { "defaultRequire": 1 }
}
```

- 类加载顺序：加载器核心 Hook（文件系统包装、生命周期、Steam 兼容）先执行，然后由 Mixin 变换同一份字节码。
- 初始化/变换失败策略：
  - Mixin 子系统启动失败、Mixin 变换异常：记录错误并中止带 Mod 启动（避免 Mixin 半应用）；
  - Mixin 配置引用缺失、入口类缺失、重复类、依赖问题、非法清单：解析阶段禁用对应 Mod；其他 Mod 继续；
  - `ModInitializer` 异常：记录错误并隔离该 Mod 及依赖者（见上）。
- `onLoad(LoaderContext)` 在游戏窗口创建前、主线程调用；此时不要访问游戏运行状态。

### Android 运行时补充

- ART 不支持运行时 Mixin/ASM 字节码变换，因此 Android 不启动 Mixin 子系统；带生效 Mixin 配置的代码 Mod 在解析阶段被拒绝。
- 启动顺序：解析（`ModResolver.resolveAndroid`）→ 安装 overlay 文件系统包装 → 先初始化内置 `sheep.api`（使规则/脚本/事件总线可见全部 Mod）→ 按加载顺序用 `InMemoryDexClassLoader` 加载代码 Mod 的 `main` 与 `android` 入口类并调用 `onLoad`。单个代码 Mod 初始化失败会记录 `Failed to load code mod ...` 并跳过，不影响其他 Mod 或游戏本体。
- 平台筛选使用 `environment: "android"` 或 `"*"`；`environment: "pc"` 的 Mod 不会在手机加载，也不会记为错误。

## 11. `config.json`

路径：`sheep-mod/config.json`，可选。非法时记录 error 并使用默认空配置。

```json
{
  "disabled": ["example.bad_mod"],
  "order": ["sheep.api", "example.data", "example.hello"]
}
```

## 12. 日志关键字

| 日志/错误 | 含义 |
|---|---|
| `legacy schema 2 mod.json is no longer supported; migrate to schemaVersion 3` | 旧格式清单被拒绝（`invalid mod package` 包裹输出）。 |
| `Mod '<id>' disabled: ...` | 解析/依赖/冲突/代码校验错误导致该 Mod 被禁用。 |
| `Mod skipped on this platform: ...` | `environment` 与当前平台不匹配。 |
| `Mod disabled by config: ...` | 被 `config.json` 的 `disabled` 或环境变量禁用。 |
| `Registered Mixin config ... from ...` | 已注册 Mod 的生效 Mixin 配置。 |
| `Mixin subsystem ready` | Mixin 服务与 Transformer 可用。 |
| `Mod initializer finished: ...` | 入口初始化完成。 |
| `Mod initializer failed: ...` | 入口初始化失败；该 Mod 及依赖者本次被移除。 |
| `Mod disabled: dependency '...' failed to initialize` | 依赖初始化失败而级联禁用。 |
| `Mod signature OK [id] ...` / `Mod unsigned [id] ...` | 可选签名验证结果。 |
| `Decrypted encrypted archive for mod ...` | 加密归档已由 `sheep.crypto` 解密。 |
| `mixin config '...' was not found` | 声明的 Mixin 配置不在代码 jar 根部。 |
| `must not bundle sheep-api classes` | 非 `sheep.api` 的 Mod 打包了 `sheep/api/**`。 |
| `duplicate class ...` | 代码 Mod 之间的类名冲突（先加载者占用）。 |
| `entrypoint class ... was not found` | 入口类缺失。 |
| `Mixin configs are not supported on Android (ART); remove "mixins" from mod.json` | Android 遇到生效的 Mixin 配置。 |
| `contains JVM bytecode ... build an Android DEX mod with 'sheep mobile pack-mod'` | Android 代码包不是 DEX jar。 |
| `Failed to load code mod ...` | Android 单个代码 Mod 初始化失败（已隔离）。 |
| `nested jars are not supported on Android (ART requires DEX); merge them with pack-mod` | Android 遇到 `jars` 声明。 |
| `cycle` | 循环依赖或受其阻塞。 |
