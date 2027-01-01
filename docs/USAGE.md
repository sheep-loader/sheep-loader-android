[中文](USAGE.md) | [English](USAGE.en.md)

# 使用与安装指南（1.0.0）

本文覆盖发布包结构、PC 共享基线安装与启动、命令行工具、Android 快速命令、安全模式、更新检查以及 Mod 开发/分发命令。安卓端完整步骤与真机说明见[安卓端指南](MOBILE.md)；日常快速上手请看根目录[自述文档](../README.md)；开发与构建请看[构建说明](BUILDING.md)。

## 0. 支持的游戏构建

### PC（精确哈希）

支持两种目录布局：旧版 fat jar `aoh3.exe`，以及 Steam 新版 `game.jar` + `jre/`。安装器/加载器自动识别 `game.jar`（优先）或 `aoh3.exe`；**22 个 Hook 目标类 / 67 条 Hook** 在三个构建上全部命中。其他版本会自动尝试 `AdapterGenerator`，必需 Hook 缺失则拒绝安装。

| 构建 | 文件 | 大小 | SHA-256 | 适配器 |
|---|---|---|---|---|
| 2024-10-21 | `aoh3.exe` | 31,075,239 | `df18d075d69daa917696dbc1c39152310cd87a961786251dd64d656149af6153` | `aoh3-win32-20241021` |
| 2024-10-25 | `aoh3.exe` | 28,748,676 | `7621b2a7874c507d5e1bd86ef0ff3edf017222e94e33fcd0eb37b94bbec5fecc` | `aoh3-win32-20241025` |
| 2026-12-19（Steam） | `game.jar` | 22,480,739 | `d27fbd4db0c335be1e3ae532d06f1483984f22a9538c735b2d84f4773b5c496d` | `aoh3-win32-20261219` |

### Android（手机端）

安卓端使用 `sheep-mobile-patcher.jar` 处理用户自备的 APK（已针对 v1.035、包名 `age.of.history3.lukasz.jakowski` 验证）；`info` 会检查 33 个 Hook 包装点、PairIP 状态（`absent` / `active` / `neutralized`）与是否已打过补丁。若 APK 含有 PairIP（官方版即如此），必须拥有正版《Age of History 3》并在 `patch` 时传入 `--i-own-the-game`（或用 `pairip` 子命令只停用 PairIP 并重签名）：工具会先停用 PairIP 的完整性 / 许可 / 原生 VM 入口、清理 Manifest 门禁并保留字符串 vault 外壳，再注入运行时与重签名。**仅限正版副本使用，严禁用于盗版、破解付费内容、规避许可或分发修改后的 APK。** 改包、签名、公共 Mod 目录、DEX 代码 Mod 与平台限制见[安卓端指南](MOBILE.md)。

---

## 1. 发布包结构

```text
sheep-loader-1.0.0/
├─ install.bat / uninstall.bat      # Windows 安装/卸载（PC）
├─ install.sh  / uninstall.sh       # Linux（Wine 运行 Windows 版游戏）
├─ sheep-installer.jar              # PC 图形管理器（双击）+ install/status/doctor/launch/check-update/gui/mobile 等命令
├─ sheep-mobile-patcher.jar         # Android 修改工具（CLI + 独立 Swing GUI，内嵌手机运行时 DEX）
├─ payload/
│  ├─ loader/sheep-agent.jar        # 加载器核心（不含游戏文件）
│  ├─ api/sheep-api.jar             # sheep-api mod，安装到 sheep-mod/sheep-api.jar
│  ├─ lib/                          # Mixin/ASM 第三方运行库，安装到 sheep-mod/.sheep/lib/
│  └─ adapters/<exe-sha256>.json    # 版本适配规则
├─ docs/                            # 使用、手机端、API、格式、构建、测试、更新日志等全部文档
├─ README.md
└─ VERSION
```

> 发布包**不包含示例/测试 Mod，也不包含任何 APK、游戏类、游戏资源或 JRE**；安装时也**不会安装**示例 Mod；`sheep-mod/` 中默认只安装 API 必需的 `sheep-api.jar`。示例 Mod 源码仍保留在源码仓库的 `examples/` 模块中，供开发和测试使用。

发布守卫 `scripts/verify-release.py` 会检查所有文件/apk/jar：拒绝游戏目录、`aoc/**`/`com/badlogic/**` 游戏类、图片/音频/字体等游戏资产、未授权的 `.apk`/`.dex`；只允许白名单内的第三方运行库（`org/spongepowered/**`、`org/objectweb/asm/**`）；并校验 `sheep-mobile-patcher.jar` 内嵌 `sheep/mobile/runtime.dex`。

---

## 2. 快速开始

### Android（手机端）

1. 检查并生成修改版 APK（原 APK 永不被修改，输出必须另存；不兼容时阻止继续）：

   ```bash
   java -jar sheep-mobile-patcher.jar gui          # 独立 Swing 图形界面（无桌面环境时回退命令行）
   java -jar sheep-mobile-patcher.jar info game.apk
   java -jar sheep-mobile-patcher.jar patch game.apk -o game-sheep.apk
   ```

2. 卸载手机上旧版游戏后安装输出 APK；首次启动会提示跳转“所有文件访问权限”设置页，授权后返回游戏（若已启动则重启一次）。
3. 把数据 Mod 文件夹（含 `mod.json`）或 DEX 代码 Mod jar 放入 `/storage/emulated/0/sheep-mod/`；普通 JVM 代码 Mod 先转换为 DEX jar：

   ```bash
   java -jar sheep-mobile-patcher.jar pack-mod my-mod.jar -o my-mod-android.jar
   ```

4. 安装 PC 加载器后，也可以用 `sheep-cli.jar` 统一调用手机端命令（安装器会把 `sheep-mobile-patcher.jar` 复制到 `sheep-mod/.sheep/bin/`）：

   ```bash
   java -jar sheep-mod/.sheep/bin/sheep-cli.jar mobile info <游戏.apk>
   java -jar sheep-mod/.sheep/bin/sheep-cli.jar mobile patch <游戏.apk> -o <输出.apk>
   java -jar sheep-mod/.sheep/bin/sheep-cli.jar mobile pack-mod <mod.jar> [-o <输出.jar>]
   ```

手机端完整参数、Hook 列表、签名密钥（默认 `~/.sheep/mobile/keystore.p12`）、禁用方式（`sheep-mobile.properties`）与已知限制见[安卓端指南](MOBILE.md)。

### Windows（PC 共享基线）

```bat
install.bat "D:\SteamLibrary\steamapps\common\Age of History 3"
```

或把发布包放到游戏目录（含 `aoh3.exe` 或 Steam `game.jar` 的层级）后双击 `install.bat`。安装器会把：

- 加载器安装到 `sheep-mod/.sheep/`（`loader/`、`lib/`、`adapters/`、`bin/`、`state.json`、`manifest.sha256`）；
- `sheep-api.jar` 作为普通 Mod 安装到 `sheep-mod/sheep-api.jar`；
- 生成 `sheep-mod/.sheep/bin/` 下的 `sheep-play`、`sheep-play-debug`、`sheep-doctor`、`sheep-safe-mode`、`sheep-manager` 脚本（`.bat` / `.sh`）。

> Steam 新版（`game.jar` + `jre/`，无 `aoh3.exe`）：安装器会自动以 `game.jar` 的 SHA-256 选择适配器并在 `state.json` 记录 `launchFile`；启动脚本自动检测 `game.jar` 并用 `-cp game.jar aoc.kingdoms.lukasz.jakowski.desktop.DesktopLauncher` 启动。
> Linux 下通过 Wine 启动脚本同样支持 `game.jar`；正版 Steam 客户端运行时请保留 Steam 启动，或按需用脚本 + 已登录的 Steam。
> Windows 下也可直接双击 `sheep-installer.jar` 打开图形管理器（含“手机端”页签）；已安装后运行 `sheep-mod/.sheep/bin/sheep-manager.bat`（Linux 为 `.sh`）。

启动：

```bat
sheep-mod\.sheep\bin\sheep-play.bat          :: javaw，无控制台
sheep-mod\.sheep\bin\sheep-play-debug.bat    :: java，显示控制台/调试日志
sheep-mod\.sheep\bin\sheep-doctor.bat        :: 体检
sheep-mod\.sheep\bin\sheep-safe-mode.bat     :: 安全模式：禁用全部 Mod/Mixin，排查启动崩溃
sheep-mod\.sheep\bin\sheep-manager.bat       :: 图形管理器（安装/更新、Mod 启停/排序、日志、体检、启动、手机端）
```

诊断命令（系统 Java 或 `sheep-doctor` 使用的 `sheep-cli.jar` 均可）：

```bash
java -jar sheep-mod/.sheep/bin/sheep-cli.jar check-mod my-mod.jar --game-dir <游戏目录>
java -jar sheep-mod/.sheep/bin/sheep-cli.jar dump-overlay --game-dir <游戏目录> [--json]
java -jar sheep-mod/.sheep/bin/sheep-cli.jar explain-path game/Governments.json --game-dir <游戏目录>
```

安全模式 / 临时禁用单个 Mod：

```bash
SHEEP_SAFE_MODE=1 "<游戏目录>/sheep-mod/.sheep/bin/sheep-play.sh"       # 禁用全部 Mod
SHEEP_DISABLE_MODS=mod.a,mod.b "<游戏目录>/sheep-mod/.sheep/bin/sheep-play.sh"
```

Windows 可设置同名环境变量 `SHEEP_SAFE_MODE=1`、`SHEEP_DISABLE_MODS=mod.a,mod.b` 后运行 `sheep-play.bat`，或直接运行 `sheep-safe-mode.bat`。

`sheep-cli.jar` 还支持统一命令行参数（Linux 下可直接用系统 Java；Windows 用自带 `jre\bin\java.exe`）：

```bash
java -jar sheep-cli.jar launch --debug --game-dir <游戏目录>            # 通过脚本启动（--safe-mode / --disable-mod id / --disable-steam-api 可选）
java -jar sheep-cli.jar gui --lang zh_CN --game-dir <游戏目录>           # 打开图形管理器
java -jar sheep-cli.jar check-update --game-dir <游戏目录> [--force]    # 检查更新源
java -jar sheep-cli.jar gen-adapter <aoh3.exe|game.jar> [--output <adapter.json>] # 为未知/新版游戏自动生成适配器
```

更新检查默认不联网；配置更新源后启用（`-Dsheep.updateUrl=...`、环境变量 `SHEEP_UPDATE_URL` 或 `sheep-mod/.sheep/update-source.txt`），源返回 `{"version":"1.0.0","versionCode":1000,"url":"...","notes":"..."}`，结果缓存 3 天。`versionCode` 是独立的单调递增数值代号（当前 `Adapter.VERSION_CODE = 1000`，写入 `state.json`，`status`/`version` 可见）；有该字段时直接按数值大小判断更新，没有时回退 SemVer 逐段数字比较（`0.9.114514 < 0.10.1`）。

### Linux（Wine 运行 Windows 版游戏）

```bash
chmod +x install.sh uninstall.sh
./install.sh "/path/to/Age of History 3"
"/path/to/Age of History 3/sheep-mod/.sheep/bin/sheep-play.sh"
"/path/to/Age of History 3/sheep-mod/.sheep/bin/sheep-play-debug.sh"
"/path/to/Age of History 3/sheep-mod/.sheep/bin/sheep-doctor.sh"
./uninstall.sh "/path/to/Age of History 3" [--purge]
```

- 需要带 32/64 位支持的 Wine、`winepath`、X11/XWayland。
- 安装/doctor 脚本优先使用系统 Java 8+；没有系统 Java 时自动回退到 Wine 自带 Windows JRE（`SHEEP_INSTALLER_VIA=wine` 可强制）。
- 启动脚本始终通过 Wine 运行自带 `jre/bin/java.exe`；`SHEEP_WINE`、`WINEPREFIX`、`WINEDEBUG`、`SHEEP_DISABLE_STEAM`、`SHEEP_SAFE_MODE`、`SHEEP_DISABLE_MODS` 可覆盖。
- Steam 的“开始游戏”仍启动原版；带 Mod 请走 `sheep-play` 入口。

诊断命令示例：

```bash
java -jar sheep-installer.jar doctor --game-dir "<game>"
java -jar sheep-installer.jar preflight --game-dir "<game>"
java -jar sheep-installer.jar report --game-dir "<game>" --output sheep-report.zip
java -jar sheep-installer.jar rollback --game-dir "<game>"      # 恢复上一版安装备份
java -jar sheep-installer.jar portable --game-dir "<game>" --payload "<release>/payload" [--dry-run]
```

Mod 开发/分发命令示例（详见 `--help`）：

```bash
java -jar sheep-installer.jar new-mod ./my-mod --id example.my_mod --type script
java -jar sheep-installer.jar install-mod ./my-mod.jar --sha256 <hex> [--force]
java -jar sheep-installer.jar registry-install my.mod --index registry-index.json
java -jar sheep-installer.jar import-workshop --game-dir "<game>"
java -jar sheep-installer.jar keygen --output-dir ./keys
java -jar sheep-installer.jar sign-mod ./my-mod.jar --key ./keys/sheep-private.key
java -jar sheep-installer.jar verify-mod ./my-mod.jar
```

游戏内按 **F10**（或主菜单 `Sheep` 工具栏 → **Mod 管理器**）打开 Mod 管理器，可查看 Mod、启停/上下调整加载顺序（下次启动生效）、筛选日志、运行自测、热重载数据/脚本。`SHEEP_DEV=1`（或 `-Dsheep.dev=true`）下 F11/F12 也可触发热重载。

### 默认安装与可选示例 Mod

安装器只安装加载器本体、适配器和 API Mod `sheep-api.jar`，**不会安装任何示例/测试 Mod**，发布包中也不包含它们：

```text
sheep-mod/
├─ sheep-api.jar                  # sheep.api（API Mod，必需）
└─ .sheep/                        # 加载器自身
```

首次启动日志应包含（未安装其他 Mod 时）：

```text
Registered Mixin config sheep-api.mixins.json from sheep.api
Mixin subsystem ready
Mod initializer finished: sheep.api 1.0.0 (sheep.api.SheepApiMod)
Game ready (mods active=1, mixin configs=1)
FrameEvent: frames=1
```

如果确实需要示例 Mod 做开发/调试，可在源码仓库中构建 `examples/` 下的模块并手动复制到 `sheep-mod/`；发布包和安装器不会提供或自动启用它们。手机端范例见源码仓库 `examples/example-mobile-code-mod/` 与 `examples/example-mobile-data-mod/`。

---

## 3. 故障排查

- **启动崩溃 / Mod 导致启动失败**：运行 `sheep-mod/.sheep/bin/sheep-safe-mode`（或设置 `SHEEP_SAFE_MODE=1`）禁用全部 Mod 后启动；确认问题 Mod 后可设置 `SHEEP_DISABLE_MODS=mod.id` 逐个排查。
- **游戏内按钮点不动 / 字体显示方块 / 分辨率提示**：0.9.3 已修复全屏图层拦截点击、默认中文字体加载和桌面分辨率提示；日志搜索 `[sheep-ui]` 可看到字体、点击命中和分辨率判断记录。
- **查看日志**：加载器日志在 `sheep-mod/.sheep/logs/latest.log`，游戏控制台与未捕获 Java 异常在 `sheep-mod/.sheep/logs/game-output.log`，上一次运行日志在 `previous.log`。
- **生成诊断包**：`java -jar sheep-installer.jar report --game-dir "<game>" --output sheep-report.zip`，或在图形管理器点击“导出诊断包”；包内不含游戏文件与签名私钥。
- **启动失败自动恢复**：加载器记录连续启动失败次数；连续 2 次失败后会标记 `recovery-needed`，下次通过 `sheep-play` 启动自动进入安全模式；升级前的 `.sheep` 备份可用 `rollback` 恢复。
- **Mod 未被识别**：`sheep-mod/` 直接子项只识别含 `mod.json` 的文件夹和文件名严格以 `.jar` 结尾的 JAR；`xxx.jar.bak`、`xxx.jar.1` 等不会被识别。
- **检查 Mod / 覆盖冲突**：使用 `check-mod`、`preflight`、`dump-overlay`、`explain-path`，或游戏内 Mod 管理器的自测/重载功能。
- **Linux 图形管理器空白**：`sheep-manager.sh` 已设置 `_JAVA_AWT_WM_NONREPARENTING=1`；手动运行 `java -jar sheep-installer.jar gui` 时可自行设置该环境变量。
- **Android 改包被拒绝**：`info` 显示已打过补丁、缺少必需 Hook，或输入含 PairIP 但未传 `--i-own-the-game` 时工具会阻止继续。输入 `PairIP: active` 并不可怕：确认自己拥有正版《Age of History 3》后传入 `--i-own-the-game`（GUI 勾选复选框），`patch` 会先停用 PairIP 再注入运行时；也可用 `pairip` 子命令只停用 PairIP 并重签名。若提示 PairIP 布局无法识别，说明该变体尚未适配，工具会拒绝而不是输出无法启动的 APK。详见[安卓端指南](MOBILE.md)。
- **Android 安装/启动失败**：需先卸载旧版（签名不同），检查是否已授予“所有文件访问权限”；日志查看 `/storage/emulated/0/sheep-mod/.sheep/logs/latest.log` 或 `adb logcat -s SheepMobile`。
- **Android 代码 Mod 未加载**：手机端只接受 `mod.json` + `classes.dex` 的 DEX jar；普通 JVM jar 先用 `mobile pack-mod` 转换，且不能包含 `mixins`、Nashorn 脚本或 `sheep/api/**` 类。
- **更多验收项**：见[测试文档](TESTING.md)。
