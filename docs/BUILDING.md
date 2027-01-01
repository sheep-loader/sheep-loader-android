[中文](BUILDING.md) | [English](BUILDING.en.md)

# 构建与源码说明（1.0.0）

## 1. 构建与打包

- **JDK**：推荐 **JDK 17 LTS**（CI 使用 Temurin 17）；项目字节码目标为 Java 8（`maven.compiler.release=8`），更新的 JDK 通常也可构建。
- **Maven**：使用仓库自带的 Maven Wrapper（`./mvnw`，Maven 3.9.11），无需系统预装 Maven。
- **Python 3**：用于发布守卫、发布包 zip/校验文件生成和 API 函数表生成。
- **Android 工具（仅完整手机包/Maven 编译）**：Android SDK（`d8`、`android.jar`）与 libGDX 1.12.1 核心 jar。`sheep-mobile-runtime/pom.xml` 默认使用 `/opt/android-sdk/platforms/android-36/android.jar`，SDK 在其它路径时可用 `-Dandroid.jar=/path/to/android.jar`（或 CI 工作流自动探测）覆盖。
- 不需要预装游戏文件或游戏类即可执行 `./mvnw clean test`。`sheep-api` 与 Mixin 示例通过 Maven Compiler 的 `<proc>none</proc>` 关闭了 Sponge Mixin 注解处理器（该处理器会自动发现并要求目标游戏类，仅用于混淆映射）；运行时 Mixin 不受影响，目标/契约校验由可选的离线 fixture 测试负责。

```bash
cd sheep-loader-android
./mvnw clean test                # 干净构建 + 全部单元测试（PC 共享模块 + 手机运行时 + patcher 离线测试）
bash scripts/package.sh          # 编译 core/api/runtime → 生成 runtime.dex → mvn package → 组装 release/sheep-loader-1.0.0 → 发布守卫 → 生成 zip/校验文件
bash scripts/package.sh --pc-only  # 可选：只构建 PC 共享基线模块（不生成 DEX，不包含手机端 jar 与 docs/MOBILE.md）
python3 scripts/generate-api-html.py          # 重新生成 site/sheep-api/ 函数表网页与 api-contract.json
python3 scripts/generate-api-html.py --check  # 校验已提交站点与源码一致（CI 会运行）
```

### 离线游戏 fixture 测试（可选）

`HookTransformerTest`、`AdapterGeneratorTest` 与 `GameContractTest` 在默认路径存在游戏构建时会自动执行；否则 JUnit 会标记为跳过。其他环境可用环境变量 `SHEEP_TEST_GAME_FIXTURES` 或系统属性 `-Dsheep.test.game.fixtures=<路径1>:<路径2>`（Windows 用 `;`，也支持逗号分隔）指定合法持有的 `aoh3.exe` / `game.jar`。若显式设置了该变量但没有任何可读文件，测试会失败而不是静默跳过。**不要将游戏文件提交到仓库。**

站点版本号从 `sheep-core/.../Adapter.java` 的 `API_VERSION`（回退 `LOADER_VERSION`/pom）读取，生成内容不包含当前时间或 git 提交号，因此可复现；新增 API/修改平台矩阵后请重新生成并提交站点。

`build-mobile-runtime.sh` 依赖的环境变量（可自动探测）：

- `ANDROID_HOME` / `ANDROID_SDK_ROOT`（默认 `/opt/android-sdk`），或直接指定 `D8` 与 `ANDROID_JAR`；
- `GDX_JAR`：默认在 `~/.m2/repository/com/badlogicgames/gdx/gdx` 中查找 `gdx-1.12.1.jar`；
- `D8_XMX`：可选，透传为 `d8 -JXmx...`。

脚本产物 `sheep-mobile-patcher/src/main/resources/sheep/mobile/runtime.dex` 与 `build/` 已在 `.gitignore` 中，不提交源码仓库；`scripts/package.sh` 每次都会重新生成。

模块：

| 模块 | 作用 |
|---|---|
| `sheep-core` | 共享纯 Java 核心：overlay/JSON 补丁/ModResolver/GameHooks/Adapter/日志 |
| `sheep-loader` | Agent、Mixin 集成、核心 Hook、覆盖层、Mod 解析、适配器资源 |
| `sheep-api` | API Mod（事件/访问器/UI/Mixins；手机运行时复用其非 Mixin 类） |
| `sheep-installer` | 安装/体检/卸载 + 启动脚本模板 + PC 图形管理器（含手机端页签） |
| `sheep-mobile-runtime` | 手机运行时（Android 权限/公共目录/DEX 加载/Hook 桥接），编译为 DEX |
| `sheep-mobile-patcher` | 桌面修改工具（CLI + Swing GUI + APK 重打包/签名 + `pack-mod`），内嵌运行时 DEX |
| `examples/example-code-mod` | 依赖 sheep-api 的 PC API 示例（仅源码仓库，不随发布包分发） |
| `examples/example-mixin-mod` | 纯 Mixin 示例（仅源码仓库） |
| `examples/example-data-mod` | 数据补丁示例（仅源码仓库） |
| `examples/example-rules-mod` | 声明式 JSON 规则示例（仅源码仓库） |
| `examples/example-script-mod` | Nashorn 脚本示例（仅源码仓库，PC） |
| `examples/example-mobile-code-mod` | 手机 DEX 代码 Mod 示例（仅源码仓库，需 `mobile pack-mod` 转换） |
| `examples/example-mobile-data-mod` | 手机数据 Mod 示例（仅源码仓库） |
| `runtime-libs/` | 打包进 `payload/lib/` 的 Mixin/ASM 运行库 |
| `adapters/` | 版本适配器 JSON |
| `site/sheep-api/` | 由生成器输出的离线 API 函数表网页与契约 JSON |

第三方声明见[第三方声明](THIRD_PARTY.md)。手机端使用与真机测试步骤见[安卓端指南](MOBILE.md)。

### 手机端细项构建/测试命令

```bash
# 只编译共享核心/API/运行时并运行手机运行时单元测试
./mvnw -q -T1 -pl sheep-mobile-runtime -am test

# 单独重新生成运行时 DEX（需先 compile 生成 sheep-core/sheep-api/sheep-mobile-runtime 的 target/classes）
./mvnw -q -T1 -pl sheep-mobile-runtime -am compile
bash scripts/build-mobile-runtime.sh

# 可选：对真实 APK 运行 patcher 集成测试（较慢，重打包约 780MB；需用户自备内层 APK）
./mvnw -q -T1 -pl sheep-mobile-patcher -am test -Dsheep.test.apk=/path/to/inner.apk
```

资源受限环境可限制 CPU/堆（示例）：`taskset -c 0,1 env MAVEN_OPTS="-Xmx1536m -XX:ActiveProcessorCount=2" ./mvnw -q -T1 ...`。

---

## 2. 获取 `runtime-libs/`（不随源码仓库提交）

`runtime-libs/` 中是第三方 Mixin/ASM jar，受各自许可证约束，不纳入源码仓库。运行 `scripts/package.sh` 前需先放入以下 6 个文件（脚本会检查完整性并提示缺失项）：

```text
runtime-libs/
├─ sponge-mixin-0.15.5.jar      # net.fabricmc:sponge-mixin:0.15.5+mixin.0.8.7
├─ asm-9.6.jar                  # org.ow2.asm:asm:9.6
├─ asm-tree-9.6.jar
├─ asm-commons-9.6.jar
├─ asm-util-9.6.jar
└─ asm-analysis-9.6.jar
```

获取方式（需要可访问 Maven Central 与 FabricMC Maven）：

```bash
cd sheep-loader-android   # 仓库根目录
mkdir -p runtime-libs
./mvnw -q dependency:get -Dartifact=net.fabricmc:sponge-mixin:0.15.5+mixin.0.8.7
cp "$HOME/.m2/repository/net/fabricmc/sponge-mixin/0.15.5+mixin.0.8.7/sponge-mixin-0.15.5+mixin.0.8.7.jar" \
   runtime-libs/sponge-mixin-0.15.5.jar
for a in asm asm-tree asm-commons asm-util asm-analysis; do
  ./mvnw -q dependency:get -Dartifact=org.ow2.asm:$a:9.6
  cp "$HOME/.m2/repository/org/ow2/asm/$a/9.6/$a-9.6.jar" runtime-libs/
done
```

也可以直接从本机已有的 1.0.0 发布包 `payload/lib/` 复制这 6 个 jar 到 `runtime-libs/`。详细依赖与许可证见[第三方声明](THIRD_PARTY.md)。

---

## 3. 发布包校验

发布守卫 `scripts/verify-release.py` 会检查所有文件/apk/jar：拒绝游戏目录、`aoc/**`/`com/badlogic/**` 游戏类、图片/音频/字体等游戏资产、未授权的 `.apk`/`.dex`；只允许白名单内的第三方运行库（`org/spongepowered/**`、`org/objectweb/asm/**`），并校验 `sheep-mobile-patcher.jar` 内嵌 `sheep/mobile/runtime.dex`。全量打包还要求存在 `docs/MOBILE.md` 与 `sheep-mobile-patcher.jar`；`--pc-only` 模式跳过这两项。发布包不得包含 `examples/`；`docs/*.md` 会被全部复制进发布包，因此文档内链按仓库相对路径编写。

`scripts/package.sh` 在守卫通过后会自动调用 `scripts/make_release_archive.py`（仅依赖 Python 标准库，不要求系统安装 `zip` 命令），在 `release/` 生成：

- 全量模式：`sheep-loader-android-1.0.0.zip` + `.sha256` 与 `sheep-loader-android-1.0.0-src.zip` + `.sha256`
- `--pc-only` 模式：`sheep-loader-1.0.0-pc-only.zip` + `.sha256` 与 `sheep-loader-1.0.0-pc-only-src.zip` + `.sha256`

主要目录：

```text
release/sheep-loader-1.0.0/
├─ sheep-installer.jar / sheep-mobile-patcher.jar
├─ install.bat|sh / uninstall.bat|sh / README.md / LICENSE* / VERSION
├─ payload/{loader,api,lib,adapters}/...
└─ docs/*.md
```

## 4. 持续集成

GitHub Actions 工作流位于 `.github/workflows/ci.yml`，在 JDK 17 上运行 `./mvnw -B clean test`、站点 `--check` 与完整发布包构建验证，确保干净源码目录可构建且生成内容不漂移。

## 5. 发布流程（GitHub Releases）

`release/` 仅作为本地与 CI 的打包输出目录（已被 `.gitignore` 忽略），正式资产通过 GitHub Releases 分发。`.github/workflows/release.yml` 会在推送 `v*` 标签或手动触发（填写已有标签）时：

1. 校验标签与 Maven 版本一致；
2. 在 JDK 17 + Android SDK 环境运行 `./mvnw -B clean test` 与站点 `--check`；
3. 准备 `runtime-libs/` 与 libGDX 依赖，执行 `scripts/package.sh` 并校验 `.sha256`；
4. 创建/更新 GitHub Release，上传 `sheep-loader-android-<version>.zip`（含 `.sha256`）与 `sheep-loader-android-<version>-src.zip`（含 `.sha256`）。

不要将 `dist/` 或 `release/` 中的归档提交到 git 仓库。
