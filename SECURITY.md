# Security Policy

## Supported versions

Security fixes are provided for the latest published release of `Sheep Mod Loader / Sheep Mobile (Android + PC baseline)`
(see [Releases](https://github.com/sheep-loader/sheep-loader-android/releases)). Older releases may be asked to upgrade before a
fix can be verified.

## Reporting a vulnerability

Please do **not** open a public issue for security vulnerabilities. Use GitHub's
private vulnerability reporting on the **Security** tab of this repository, or
contact the maintainer `@sheep-mc` (QQ: `2138896671`) if private reporting is
unavailable.

Please include:

- affected version, release asset, and platform;
- reproduction steps or a proof of concept;
- impact assessment and any suggested fix.

不要附加 APK、游戏二进制、游戏资源、个人签名 keystore、密码或未脱敏的路径。

The maintainer will acknowledge the report as soon as possible and coordinate
disclosure after a fix or mitigation is available.

## Scope

In scope: Android APK patcher 与重签名流程、DEX 运行时与 Hook 包装点、代码/数据 Mod 加载、PC 共享基线、安装器与更新检查、发布脚本与文档。

Issues in the game itself, unrelated third-party mods, or user-modified release
archives should be reported to their respective maintainers.
