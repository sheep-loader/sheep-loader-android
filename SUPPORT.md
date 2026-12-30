[中文](SUPPORT.md) | [English](SUPPORT.en.md)

# 支持

## 获取帮助

1. 阅读[自述文档](README.md)以及 `docs/` 下的文档（如有）。
2. 查看 [GitHub Releases](https://github.com/sheep-loader/sheep-loader-android/releases) 上的最新发布资产与 `.sha256` 文件。
3. 创建新 Issue 前，先搜索已有的 [Issues](https://github.com/sheep-loader/sheep-loader-android/issues)。
4. 使用 Issue 模板提交缺陷报告或功能请求，并包含：
   - 项目版本、发布资产名称与相关环境信息；
   - 精确的复现步骤以及期望行为/实际行为；
   - 移除个人路径和敏感信息后的相关日志。
5. 安全报告请按[安全策略](SECURITY.md)处理，不要创建公开 Issue。

## 不在支持范围

- 再分发游戏文件、修改后的游戏二进制或付费内容。
- 本仓库内置流程（见下方“PairIP 停用”）之外的绕过许可证校验、第三方数字版权管理或必需的署名声明的改动或问题。
- 由无关第三方 Mod 或经过编辑的发布归档导致的问题。

## PairIP 停用

- 0.9.7 起，`sheep-mobile-patcher` 的 `patch` / `pairip` 提供 PairIP 停用流程，仅用于已购买正版《Age of History 3》的玩家在自己合法持有的副本上运行 Mod。
- 输入 APK 含有 PairIP 时，必须在命令行传入 `--i-own-the-game`（GUI 中勾选对应复选框）确认正版身份，否则工具拒绝改包。
- 严禁用于盗版、破解付费内容、规避许可校验，或再分发修改后的 APK、游戏资源及绕过校验的产物。
- 使用该功能产生的问题请提供版本、APK 来源、`info`/改包日志和复现步骤；项目不提供、不协助获取游戏 APK 或破解包。
