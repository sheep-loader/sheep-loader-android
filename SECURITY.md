[中文](SECURITY.md) | [English](SECURITY.en.md)

# 安全策略

## 支持的版本

安全修复仅面向 `Sheep Mod Loader / Sheep Mobile（Android + PC 共享基线）` 的最新已发布版本提供（见 [Releases](https://github.com/sheep-loader/sheep-loader-android/releases)）。修复完成前，旧版本可能需要先升级才能验证。

## 报告漏洞

请**不要**为安全漏洞创建公开 Issue。请使用本仓库 **Security** 页签中的 GitHub 私密漏洞报告功能；如果无法使用该功能，可联系维护者 `@sheep-mc`（QQ：`2138896671`）。

请在报告中包含：

- 受影响的版本、发布资产与平台；
- 复现步骤或概念验证；
- 影响评估以及任何建议的修复方案。

不要附加 APK、游戏二进制、游戏资源、个人签名密钥库、密码或未脱敏的路径。

维护者会尽快确认收到报告，并在修复或缓解措施可用后协调披露。

## 范围

范围内：Android APK 改包工具与重签名流程、DEX 运行时与 Hook 包装点、代码/数据 Mod 加载、PC 共享基线、安装器与更新检查、发布脚本与文档。

游戏本体问题、无关的第三方 Mod，或被用户修改过的发布归档，应向各自的维护者报告。
