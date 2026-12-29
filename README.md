# Sheep Mod Loader / Sheep Mobile

[![CI](https://github.com/sheep-loader/sheep-loader-android/actions/workflows/ci.yml/badge.svg)](https://github.com/sheep-loader/sheep-loader-android/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/sheep-loader/sheep-loader-android)](https://github.com/sheep-loader/sheep-loader-android/releases/latest)
[![License](https://img.shields.io/badge/license-GPL--3.0--or--later%20%7C%20Sheep%20Authorized-blue)](LICENSE)

《文明时代 3 / Age of History 3》Mod 加载器与安卓端工具集（当前版本 **0.9.5**）。

本仓库同时包含两部分：

- **Android 端（Sheep Mobile）**：`sheep-mobile-patcher.jar`（桌面 CLI/GUI 修改工具）+ `sheep-mobile-runtime`（手机运行时 DEX）。工具读取用户自备 APK，在本地注入运行时并重签名；发布包只含工具与运行时，不含 APK、游戏文件或游戏资源。
- **PC 共享基线**：与 PC 主仓库同步的 `sheep-core` / `sheep-loader` / `sheep-api` / `sheep-installer` / 适配器 / 示例与文档，支持 Windows 与 Linux（Wine）。

- **下载**：[GitHub Releases](https://github.com/sheep-loader/sheep-loader-android/releases/latest) 提供安装包、源码包及对应 `.sha256` 校验文件；本地 `release/` 仅用于开发打包，不提交到 git。
- **Android Mod 目录**：`/storage/emulated/0/sheep-mod/`
- **PC Mod 目录**：`sheep-mod/`
- **许可证**：GPL-3.0-or-later 或经书面授权的闭源许可（见文末）
- **实机验证**：0.9.3 基线已由作者本人与多名受邀测试者完成长时间实机运行验证（PC 启动与 Android 改包/运行），未发现问题；0.9.5 版本变更见 [docs/CHANGELOG.md](docs/CHANGELOG.md)，详细记录见 [docs/TESTING.md](docs/TESTING.md)。

## 主要特性

- **手机端改包**：`info` 检查 APK 兼容性（PairIP、33 个 Hook 目标），`patch` 注入 DEX 运行时与 Hook 包装并做 v2 重签名，`pack-mod` 把 JVM 代码 Mod 转为 DEX jar；提供独立 Swing GUI（无参数或 `gui`）与 `sheep-manager` 的“手机端”页签。
- **手机运行时共享基线**：Fabric 风格 `schemaVersion: 3` Mod 清单（`environment: "android"` / `"*"`、`custom.sheep`）、数据/JSON 补丁/语言覆盖、声明式规则、`SelfTest`、overlay 热重载、每 Mod 资源读取、内置 `sheep.api` 依赖；代码 Mod 以 DEX 加载，嵌套 JAR 需 `pack-mod` 合并。
- **PC 基线能力**：Mixin/ASM 字节码（22 个目标类 / 67 条 Hook）、Nashorn JavaScript 脚本、Scene2D UI 与原版菜单桥接、Mod Manager（F10）、安装/回滚/诊断/签名/更新检查。
- **平台限制**：手机端不支持 Mixin/ASM 运行时字节码、Nashorn 脚本、ASM 原生按钮注入；启用 PairIP 的官方 APK 会被拒绝（不绕过 Google 许可）。完整矩阵见 [docs/PLATFORMS.md](docs/PLATFORMS.md)。

## 支持的构建

### PC 构建

| 构建 | 游戏文件 | 适配器 |
|---|---|---|
| 2024-10-21 | `aoh3.exe` | `aoh3-win32-20241021` |
| 2024-10-25 | `aoh3.exe` | `aoh3-win32-20241025` |
| 2026-12-19（Steam） | `game.jar` + `jre/` | `aoh3-win32-20261219` |

安装器会自动识别 `game.jar`（优先）或 `aoh3.exe`；其他 PC 版本会尝试自动生成适配器，必需 Hook 缺失则拒绝安装。精确 SHA-256 见 [docs/USAGE.md](docs/USAGE.md)。

### Android APK

已针对 Age of History 3（`age.of.history3.lukasz.jakowski`，v1.035）验证；0.9.3 基线已由作者本人与多名测试者完成长时间实机运行验证（改包、安装、启动与 Mod 运行未发现问题）。要求 APK 的 PairIP 完整性校验已停用，`info <apk>` 会列出 Hook 命中与缺失项。

## 快速开始

从 [Releases](https://github.com/sheep-loader/sheep-loader-android/releases/latest) 下载最新 `sheep-loader-android-<version>.zip` 与 `.sha256`，校验后再按对应平台安装。发布由 `.github/workflows/release.yml` 在 `v*` tag 或手动触发时自动构建、测试并上传。

### Android（手机端）

1. 检查并修改 APK（原 APK 不会被修改，输出必须另存）：

   ```bash
   java -jar sheep-mobile-patcher.jar gui          # 独立图形界面
   java -jar sheep-mobile-patcher.jar info game.apk
   java -jar sheep-mobile-patcher.jar patch game.apk -o game-sheep.apk
   ```

   安装输出的 APK 前需卸载旧版；首次启动按提示开启“所有文件访问权限”。

2. 把 Mod 放入 `/storage/emulated/0/sheep-mod/`：含 `mod.json` 的文件夹，或严格以 `.jar` 结尾的 DEX 代码 Mod；普通 JVM 代码 Mod 先用 `pack-mod` 转换：

   ```bash
   java -jar sheep-mobile-patcher.jar pack-mod my-mod.jar -o my-mod-android.jar
   ```

3. 完整步骤（签名密钥、Hook 列表、手机日志、限制）见 [docs/MOBILE.md](docs/MOBILE.md)。

   **Termux 本地改包（无电脑时可选）**：patcher 是自包含 fat jar，无需 Android SDK/d8/apksigner；在 Termux 安装 OpenJDK 17 后可直接运行：

   ```bash
   pkg install openjdk-17
   termux-setup-storage
   java -Djava.awt.headless=true -Xmx1g -jar sheep-mobile-patcher.jar info game.apk
   java -Djava.awt.headless=true -Xmx1g -jar sheep-mobile-patcher.jar patch game.apk -o game-sheep.apk
   ```

   临时目录/内存/磁盘要求、keystore 备份与 `termux-open` 安装步骤见 [docs/MOBILE.md](docs/MOBILE.md) 的 Termux 章节。

### Windows（PC 共享基线）

1. 解压发布包，把整个目录放到任意位置。
2. 安装到游戏目录：

   ```bat
   install.bat "D:\SteamLibrary\steamapps\common\Age of History 3"
   ```

   也可以把发布包放到游戏目录内（与 `aoh3.exe` 或 Steam `game.jar` 同级）后双击 `install.bat`。

3. 启动游戏：

   ```bat
   sheep-mod\.sheep\bin\sheep-play.bat
   ```

常用脚本都在 `sheep-mod\.sheep\bin\`：

| 脚本 | 用途 |
|---|---|
| `sheep-play.bat` | 正常启动（无控制台） |
| `sheep-play-debug.bat` | 调试启动（显示控制台/日志） |
| `sheep-doctor.bat` | 体检安装与 Mod 状态 |
| `sheep-safe-mode.bat` | 安全模式：禁用全部 Mod 排查崩溃 |
| `sheep-manager.bat` | 图形管理器（安装/更新、Mod、日志、体检、手机端页签） |

也可以直接双击发布包里的 `sheep-installer.jar` 打开图形管理器；安装后可用 `sheep-cli.jar mobile info|patch|pack-mod` 调用手机端命令。

### Linux（Wine）

```bash
chmod +x install.sh uninstall.sh
./install.sh "/path/to/Age of History 3"
"/path/to/Age of History 3/sheep-mod/.sheep/bin/sheep-play.sh"
```

需要 Wine、`winepath` 与 X11/XWayland；Steam 的“开始游戏”仍启动原版，带 Mod 请使用 `sheep-play`。详细环境变量与命令见 [docs/USAGE.md](docs/USAGE.md)。

### 默认安装内容

安装器只会安装加载器本体、适配器和 `sheep-api.jar`，不会安装或启用任何示例/测试 Mod：

```text
sheep-mod/
├─ sheep-api.jar      # sheep.api（必需）
└─ .sheep/            # 加载器、适配器、运行库、日志、启动脚本
```

PC Mod 放入 `sheep-mod/` 即可：含 `mod.json` 的文件夹，或文件名以 `.jar` 结尾的 JAR。格式见 [docs/MOD_FORMAT.md](docs/MOD_FORMAT.md)。

## 游戏内使用

- PC：按 **F10**，或点击主菜单左下角 `Sheep` 工具栏 → **Mod Manager**，打开 Mod 管理器：查看 Mod、启停/调整加载顺序（下次启动生效）、筛选日志、Self-Test、Reload Data/Scripts。
- PC 启动失败时先用 `sheep-safe-mode`；确认冲突后可设置 `SHEEP_DISABLE_MODS=mod.a,mod.b` 临时禁用指定 Mod。
- PC 日志位于 `sheep-mod/.sheep/logs/latest.log`，未捕获异常/控制台输出位于 `game-output.log`。
- 手机端日志位于 `/storage/emulated/0/sheep-mod/.sheep/logs/latest.log`，也可用 `adb logcat -s SheepMobile` 查看；禁用 Mod / 安全模式在 `sheep-mobile.properties` 中配置。
- PC 生成诊断包：

  ```bash
  java -jar sheep-installer.jar report --game-dir "<游戏目录>" --output sheep-report.zip
  ```

- PC 更新检查默认不联网；配置更新源后可用 `check-update` 检查更新，`versionCode` 为单调递增数值代号（当前 `905`），数值更大即视为更新版本。

完整命令行、更新源、回滚、便携启动、Mod 安装/签名与故障排查见 [docs/USAGE.md](docs/USAGE.md)。

## 文档

完整文档索引见 [docs/README.md](docs/README.md)。

| 文档 | 内容 |
|---|---|
| [docs/MOBILE.md](docs/MOBILE.md) | 安卓端完整指南：APK 改包/签名、Termux 本地改包、公共 Mod 目录、DEX 代码 Mod、Hook 列表、真机排错 |
| [docs/USAGE.md](docs/USAGE.md) | 发布包结构、安装/启动、命令行、安全模式、更新检查、Mod 开发/分发、故障排查 |
| [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | 实现范围、架构、PC/Android 平台边界、已知限制 |
| [docs/BUILDING.md](docs/BUILDING.md) | 从源码构建、模块、Android SDK/DEX、`runtime-libs/`、发布包校验 |
| [docs/API.md](docs/API.md) / [docs/API_COOKBOOK.md](docs/API_COOKBOOK.md) | API 参考 / 常见代码示例 |
| [docs/API_STABILITY.md](docs/API_STABILITY.md) | API 冻结声明、`schemaVersion: 3` 与 `depends` 兼容写法、迁移对照 |
| [docs/MOD_FORMAT.md](docs/MOD_FORMAT.md) | Mod 目录/JAR、`schemaVersion: 3` 的 `mod.json`、依赖/别名/冲突、Android 权限与排序 |
| [docs/PATCH_FORMAT.md](docs/PATCH_FORMAT.md) | 数据覆盖与 JSON 补丁 |
| [docs/LANGUAGE_FORMAT.md](docs/LANGUAGE_FORMAT.md) | 语言覆盖格式 |
| [docs/RULES.md](docs/RULES.md) / [docs/SCRIPTING.md](docs/SCRIPTING.md) | 声明式规则 / JavaScript 脚本 Mod（PC） |
| [docs/PLATFORMS.md](docs/PLATFORMS.md) | PC / Android 平台能力矩阵 |
| [docs/TESTING.md](docs/TESTING.md) | 1.0 验收清单与历史验证记录 |
| [docs/CHANGELOG.md](docs/CHANGELOG.md) | 更新日志与详细版本记录 |
| [docs/THIRD_PARTY.md](docs/THIRD_PARTY.md) | 第三方运行库与许可证 |
| [CONTRIBUTING.md](https://github.com/sheep-loader/sheep-loader-android/blob/main/CONTRIBUTING.md) | 贡献与核心改动通知要求 |
| [CLA.md](https://github.com/sheep-loader/sheep-loader-android/blob/main/CLA.md) | 贡献者许可协议（贡献可用于双许可/闭源授权） |
| [SECURITY.md](https://github.com/sheep-loader/sheep-loader-android/blob/main/SECURITY.md) / [SUPPORT.md](https://github.com/sheep-loader/sheep-loader-android/blob/main/SUPPORT.md) / [CODE_OF_CONDUCT.md](https://github.com/sheep-loader/sheep-loader-android/blob/main/CODE_OF_CONDUCT.md) | 安全漏洞报告 / 支持渠道 / 行为准则 |

源码仓库还包含离线 API 函数表 `site/sheep-api/index.html`（由 `scripts/generate-api-html.py` 生成）。

## 许可证

Copyright (C) 2026 sheep_mc（GitHub: @sheep-mc；版权持有人）。

本项目采用**双重许可证**，使用者可任选其一，但闭源选项必须事先取得版权持有人书面授权：

1. **GPL-3.0-or-later**：完整条款见 [LICENSE](LICENSE)。
2. **Sheep Authorized Closed-Source License**：完整条款见 [LICENSE-CLOSED-SOURCE.md](LICENSE-CLOSED-SOURCE.md)；需事前书面授权、保留版权与署名，授权不自动传给下游；未获授权必须按 GPL-3.0-or-later 开源。

贡献者提交的代码、文档、脚本、适配器、示例、测试等贡献适用 [CLA.md](https://github.com/sheep-loader/sheep-loader-android/blob/main/CLA.md)：贡献者保留其贡献版权，同时授权版权持有人按上述双许可证（含 Sheep Authorized Closed-Source License 闭源授权及再许可）使用、修改和分发；不接受 CLA 的贡献请勿提交。

第三方运行库（SpongePowered Mixin、ASM）与编译期依赖 libGDX 遵循各自许可证，详见 [docs/THIRD_PARTY.md](docs/THIRD_PARTY.md)。
