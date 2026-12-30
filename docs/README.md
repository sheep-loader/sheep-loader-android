[中文](README.md) | [English](README.en.md)

# Sheep Loader / Sheep Mobile 文档索引

| 文档 | 内容 |
|---|---|
| [安卓端指南](MOBILE.md) | 安卓端完整指南：APK 兼容性检查、改包/重签名、Termux 本地改包、公共 Mod 目录、DEX 代码 Mod、Hook 列表、平台限制与真机排错 |
| [使用指南](USAGE.md) | 发布包结构、PC 共享基线安装/启动、命令行、Android 快速命令、安全模式、更新检查、Mod 开发/分发命令、故障排查 |
| [架构说明](ARCHITECTURE.md) | 加载器/API 与手机运行时实现范围、平台边界、共享核心、已知限制 |
| [构建说明](BUILDING.md) | 从源码构建（含 Android SDK/d8/DEX）、打包、模块说明、`runtime-libs/` 获取方式、发布包校验 |
| [API 参考](API.md) | `sheep-api` 完整接口参考（事件/访问器/动作/UI/配置/资源；含 Android 差异说明） |
| [API 稳定性规范](API_STABILITY.md) | API 冻结声明、`schemaVersion: 3` 与 `depends` 兼容写法、迁移对照 |
| [API 示例集](API_COOKBOOK.md) | 常见任务代码示例合集 |
| [Mod 格式](MOD_FORMAT.md) | `mod.json` 字段、目录/JAR Mod 结构、依赖与排序、日志关键字 |
| [补丁格式](PATCH_FORMAT.md) | 数据/资源整文件覆盖与 JSON 补丁格式 |
| [语言格式](LANGUAGE_FORMAT.md) | 语言 properties 覆盖与合并规则 |
| [声明式规则](RULES.md) | 声明式 JSON 规则 |
| [脚本说明](SCRIPTING.md) | JavaScript（Nashorn）脚本 Mod、沙箱与配额（PC） |
| [平台能力矩阵](PLATFORMS.md) | PC / Android 平台能力矩阵 |
| [测试文档](TESTING.md) | 1.0 手动验收清单（PC + 手机端）与历史验证记录 |
| [更新日志](CHANGELOG.md) | 版本更新日志与详细版本记录 |
| [第三方声明](THIRD_PARTY.md) | 第三方运行库与许可证声明 |

其他入口：

- 离线 API 函数表：`../site/sheep-api/index.html`（由 `scripts/generate-api-html.py` 生成）
- 贡献与核心改动要求：[贡献要求](../CONTRIBUTING.md)
- 贡献者许可协议（CLA）：[贡献者许可协议](../CLA.md)
- 安全 / 支持 / 行为准则：[安全策略](../SECURITY.md)、[支持渠道](../SUPPORT.md)、[行为准则](../CODE_OF_CONDUCT.md)
- 许可证：`../LICENSE`、`../LICENSE-CLOSED-SOURCE.md`
