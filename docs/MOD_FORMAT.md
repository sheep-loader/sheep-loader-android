# Mod 格式（0.9.3）


> `scripts/` 目录用于 JavaScript 脚本 mod（见 [SCRIPTING.md](SCRIPTING.md)），`rules/` 可用于声明式 JSON 规则（见 [RULES.md](RULES.md)）；它们与 `lib/`、`patches/`、`lang/`、根部的 `mod.json` / `android-permissions.json` 一样不参与 overlay 覆盖。
## 1. 包形式

`sheep-mod/` 的直接子项中，以下两种会被识别为 mod：

1. **目录 mod**：`sheep-mod/<folder>/mod.json`，资源按游戏根目录结构放在同目录的任意相对路径下（如 `game/`、`gfx/`、`ui/`、`audio/`、`map/`、`settings/`、`saves/`、`statistics/`、`jre/` 或根目录文件 `selectedProvinces.txt`）；`patches/`、`lang/` 是保留的补丁/语言入口（见 `PATCH_FORMAT.md`、`LANGUAGE_FORMAT.md`）；代码/Mixin 放在 `lib/*.jar`。
2. **JAR mod**：`sheep-mod/<name>.jar`，根部包含 `mod.json`；资源按游戏根目录结构放在 jar 根部条目；`patches/`、`lang/`、代码类和 Mixin 配置也位于 jar 根部。`META-INF/`、`lib/`、`*.class` 不会作为覆盖内容。
3. 仅识别 **文件夹**（含 `mod.json`）和文件名以 `.jar` 结尾的 **JAR 包**；`xxx.jar.xxx`、`xxx.jar.bak`、`xxx.jar.disabled`、`xxx.jar.old` 等带额外后缀的文件不会被识别为 mod（即使内部含有 `mod.json`）。以 `.` 开头的目录/文件（包括 `.sheep/`）会被忽略；`config.json` 不是 mod。
4. 没有 `mod.json` 的普通目录被忽略；没有 `mod.json` 的 `.jar` 记录 warning 并忽略。
5. `.zip` 资源包不在 0.9.3 支持范围内。
6. 安装器会自动放入 `sheep-mod/sheep-api.jar`（id `sheep.api`）；它本身是普通 mod，可被禁用或替换。

## 2. `mod.json`

```json
{
  "schema": 2,
  "id": "example.my_mod",
  "name": "My Mod",
  "version": "1.0.0",
  "loaderApi": ">=0.9.0, <2.0.0",
  "game": ["aoh3-win32-*"],
  "dependencies": {
    "sheep.api": ">=0.9.0, <2.0.0"
  },
  "loadAfter": ["other.mod"],
  "priority": 0,
  "entrypoints": {
    "main": "com.example.MyMod"
  },
  "mixins": ["example.my_mod.mixins.json"]
}
```

| 字段 | 必填 | 说明 |
|---|---|---|
| `schema` | 否 | 目前为 2，保留字段，解析时忽略未知值 |
| `id` | 是 | `[a-z0-9][a-z0-9_.-]{1,63}`，不能包含 `..`，全局唯一 |
| `name` | 否 | 显示名，默认等于 id |
| `version` | 是 | 语义化版本，例如 `1.2.3`、`1.0.0-beta` |
| `loaderApi` | 否 | 兼容的加载器 API 范围，默认 `*`；当前 API 为 `0.9.3`，推荐 `>=0.9.0, <2.0.0`（覆盖 0.9.0+ 与 1.0+），见 [API_STABILITY.md](API_STABILITY.md) |
| `game` | 否 | 默认 `["*"]`；可写适配器 ID（`aoh3-win32-20241025`）、前缀通配符（`aoh3-win32-*`）或 `*` |
| `dependencies` | 否 | 必需依赖：`{ "mod.id": ">=1.0.0" }`；使用 sheep-api 的 mod 必须写 `"sheep.api": ">=0.9.0, <2.0.0"` |
| `loadAfter` | 否 | 仅影响顺序；目标不存在时忽略 |
| `priority` | 否 | 整数，默认 0；越小越早加载；Kahn 排序平局决胜项 |
| `entrypoints.main` | 否 | 加载器入口类，必须实现 `sheep.loader.api.ModInitializer`，public 无参构造（构造器可访问即可） |
| `mixins` | 否 | Mixin 配置文件名（字符串或字符串数组），必须位于代码 jar 根部，如 `modid.mixins.json` |
| `embeddedCode` | 否 | 显式声明嵌入代码（PC `.jar` / Android `.dex`），由 Mod 通过 `LoaderContext.runEmbeddedCode()` 按需调用；不会自动执行，详见下文 |
| `scripts` | 否 | JavaScript 脚本路径（字符串或数组），相对 mod 根目录，默认放在 `scripts/` 下；由 `sheep-api` 的 Nashorn 运行时加载 |
| `scriptSandbox` | 否 | `true` 时给脚本启用 ClassFilter 白名单沙箱（`Java.type` 仅允许白名单类） |
| `rules` | 否 | 声明式 JSON 规则文件（字符串或数组），相对 mod 根目录；格式见 [RULES.md](RULES.md) |

- 有 `entrypoints`、`mixins` 或目录 mod 的 `lib/*.jar` 时视为“代码 mod”并参与校验；纯数据 jar/目录不进入系统类加载器。
- 只写 Mixin、不写入口类的 jar 也是合法 mod（纯 Mixin mod）。
- `game` 字段对直接使用 Mixin 的 mod 建议精确限定受支持版本；通配符更适合 API 级 mod。

### 版本范围语法

- `*`：任意版本；`1.2.3`/`=1.2.3`：精确版本。
- `>=1.0.0`、`>1.0`、`<=2.0.0`、`<2.0.0`；逗号表示 AND。
- `^0.9.3`：`>=0.9.3` 且 `<0.10.0`；`^1.2.3`：`>=1.2.3` 且 `<2.0.0`。
- `~1.2.3`：`>=1.2.3` 且 `<1.3.0`。
- 预发布后缀按字典序处理，`1.0.0-beta < 1.0.0`。
- **API 冻结兼容写法**：`^0.9.x` 只覆盖 0.9.x，不能用于 1.0.0；需同时兼容 0.9.0+ 与 1.0+ 时请写 `>=0.9.0, <2.0.0`（`dependencies["sheep.api"]` 同理），详见 [API_STABILITY.md](API_STABILITY.md)。

### Embedded code（显式声明、按需执行）

Mod 可以自带一个 `.jar`（PC）或 `.dex`（Android）作为嵌入代码，但**必须在 `mod.json` 中显式声明**，否则加载器不会识别、不会执行：

```json
"embeddedCode": {
  "jar": "lib/helper.jar",
  "dex": "lib/helper.dex",
  "entry": "com.example.Helper",
  "method": "main"
}
```

- `jar`：PC 用相对路径，必须 `.jar`；`dex`：Android 用相对路径，必须 `.dex`；可同时提供以支持双端。目录 Mod 按 `mod` 根目录解析，JAR Mod 按外层 JAR 根部条目解析。
- `entry`：全限定类名；Android `.dex` 必须填写；PC 可省略，此时读取嵌入 JAR 的 `Main-Class`。
- `method`：静态方法名，默认 `main`；支持 `public static <任意返回类型> method(String[] args)` 或 `public static <任意返回类型> method()`，返回值会返回给调用方。
- 加载器只在解析阶段校验声明、路径、平台和文件头，**不会自动执行**；Mod 在入口代码里需要时调用 `ctx.runEmbeddedCode(args...)`（`ctx.hasEmbeddedCode()` 可先判断）。
- 未声明 `embeddedCode` 时调用 API 会抛异常；PC 只声明 `dex` 或 Android 只声明 `jar` 会在解析阶段报错。目录 Mod 中声明为 `embeddedCode.jar` 的 `lib/*.jar` 不会自动加入系统类加载路径，只会通过 API 按需加载。
- **安全提示**：嵌入代码是任意代码执行能力，加载后拥有当前进程权限；只应运行可信 Mod。加载器不会自动执行，也不对其行为做沙箱隔离。

#### Android 权限声明（`android-permissions.json`）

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

## 3. 解析、依赖与排序

规则与 0.1.0 一致，新增 Mixin 校验：

1. 剔除 `config.json` 中 `disabled`、`loaderApi` 不满足、`game` 不匹配的 mod。
2. 必需依赖必须存在、未禁用且版本满足；否则禁用并记录原因。
3. 依赖边（依赖 → 被依赖）、`loadAfter` 边（目标 → 声明方）、`config.order` 边（前 → 后）；Kahn 拓扑排序，`(priority, id)` 最小堆决胜。
4. 环上及受环阻塞的 mod 全部禁用，重复检查依赖。
5. 代码 mod 校验：
   - 入口类存在（有入口时）；
   - Mixin 配置资源存在于代码 jar 根部；
   - 不允许打包 `sheep/loader/**`；除 `sheep.api` 本身外不允许打包 `sheep/api/**`；
   - `embeddedCode` 平台文件存在且文件头合法，`android-permissions.json` 格式合法且仅用于声明了 `embeddedCode.dex` 的 Mod；
   - 同一 mod 内类重复、或与更早加载的 mod 类名重复 → 该 mod 禁用并重新排序。
6. 最终顺序 `ordered` 从低到高；越靠后优先级越高；覆盖层文件、补丁、Mixin/入口初始化均按此顺序处理。

解析失败不会阻塞其他正常 mod；错误写入 `latest.log`，`sheep-doctor` 会列出最近的 `[ERROR]` 行。

## 4. 统一类加载与 Mixin

- 加载器 Agent 在启动时把每个存活代码 mod 的 jar 追加到**系统类加载器**（`Instrumentation.appendToSystemClassLoaderSearch`），不再使用独立子类加载器。
- 游戏类、`sheep-api` 类、mod 类、Mixin 类在同一个类加载器中可见；Mixin 合并进游戏类的方法可以直接引用 mod 自己的辅助类。
- `.sheep/lib/` 中的 `sponge-mixin-0.15.5.jar` 与 `asm*-9.6.jar` 由 Agent 启动时先追加；加载器 jar 本身不含 Mixin/ASM 类。
- 启动顺序：追加 mod jar → `MixinBootstrap.init()` → 注册全部 Mixin 配置 → 推进 INIT/DEFAULT → 注册复合 Transformer → 运行 `ModInitializer.onLoad` → 构建覆盖层。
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
  - Mixin 配置启动失败、Mixin 变换异常、`ModInitializer` 抛异常：记录错误并中止带 mod 启动（避免 Mixin 半应用）；
  - Mixin 配置引用缺失、入口类缺失、重复类、依赖问题：解析阶段禁用对应 mod；其他 mod 继续。
- `onLoad(LoaderContext)` 在游戏窗口创建前、主线程调用；此时不要访问游戏运行状态。

## 5. `config.json`

路径：`sheep-mod/config.json`，可选。非法时记录 error 并使用默认空配置。

```json
{
  "disabled": ["example.bad_mod"],
  "order": ["sheep.api", "example.data", "example.hello"]
}
```

## 6. 日志关键字

| 日志/错误 | 含义 |
|---|---|
| `Registered Mixin config ... from ...` | 已注册 mod 的 Mixin 配置 |
| `Mixin subsystem ready` | Mixin 服务与 Transformer 可用 |
| `Mixin transformation failed for ...` | Mixin 变换异常（会导致启动中止） |
| `Mod initializer finished: ...` | 入口初始化完成 |
| `Mod initializer failed: ...` | 入口初始化失败（中止启动） |
| `requires loader API ...` | `loaderApi` 不满足当前 `0.9.3` |
| `not compatible with game adapter` | `game` 不匹配当前适配器 |
| `mixin config '...' was not found` | 声明的 Mixin 配置不在代码 jar 根部 |
| `must not bundle sheep-api classes` | 非 `sheep.api` 的 mod 打包了 `sheep/api/**` |
| `duplicate class ...` | 代码 mod 之间的类名冲突（先加载者占用） |
| `entrypoint class ... was not found` | 入口类缺失 |
| `cycle` | 循环依赖或受其阻塞 |

