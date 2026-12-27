# 构建与源码说明（0.9.3）

## 1. 构建与打包

需要 JDK（与各模块 `pom.xml` 目标一致）、Maven 与 Python 3；完整 Android 发布包（含修改工具与手机运行时 DEX）还需要 Android SDK（`d8`、`android.jar`）与 libGDX 1.12.1 核心 jar。

```bash
cd sheep-loader-android
mvn test                         # 单元测试（PC 共享模块 + 手机运行时 + patcher 离线测试）
bash scripts/package.sh          # 编译 core/api/runtime → 生成 runtime.dex → mvn package → 组装 dist/sheep-loader-0.9.3 → 发布守卫
bash scripts/package.sh --pc-only  # 可选：只构建 PC 共享基线模块（不生成 DEX，不包含手机端 jar 与 docs/MOBILE.md）
python3 scripts/generate-api-html.py  # 重新生成 site/sheep-api/ 函数表网页与 api-contract.json
```

`build-mobile-runtime.sh` 依赖的环境变量（可自动探测）：

- `ANDROID_HOME` / `ANDROID_SDK_ROOT`（默认 `/opt/android-sdk`），或直接指定 `D8` 与 `ANDROID_JAR`；
- `GDX_JAR`：默认在 `~/.m2/repository/com/badlogicgames/gdx/gdx` 中查找 `gdx-1.12.1.jar`；
- `D8_XMX`：可选，透传为 `d8 -JXmx...`。

脚本产物 `sheep-mobile-patcher/src/main/resources/sheep/mobile/runtime.dex` 与 `build/` 已在 `.gitignore` 中，不提交源码仓库；`scripts/package.sh` 每次都会重新生成。

模块：

| 模块 | 作用 |
|---|---|
| `sheep-core` | 共享纯 Java 核心：overlay/JSON 补丁/ModResolver/GameHooks/Adapter/日志 |
| `sheep-loader` | Agent、Mixin 集成、核心 Hook、覆盖层、mod 解析、适配器资源 |
| `sheep-api` | API mod（事件/访问器/UI/Mixins；手机运行时复用其非 Mixin 类） |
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

第三方声明见 [THIRD_PARTY.md](THIRD_PARTY.md)。手机端使用与真机测试步骤见 [MOBILE.md](MOBILE.md)。

### 手机端细项构建/测试命令

```bash
# 只编译共享核心/API/运行时并运行手机运行时单元测试
mvn -q -T1 -pl sheep-mobile-runtime -am test

# 单独重新生成运行时 DEX（需先 mvn compile 生成 sheep-core/sheep-api/sheep-mobile-runtime 的 target/classes）
mvn -q -T1 -pl sheep-mobile-runtime -am compile
bash scripts/build-mobile-runtime.sh

# 可选：对真实 APK 运行 patcher 集成测试（较慢，重打包约 780MB；需用户自备内层 APK）
mvn -q -T1 -pl sheep-mobile-patcher -am test -Dsheep.test.apk=/path/to/inner.apk
```

资源受限环境可限制 CPU/堆（示例）：`taskset -c 0,1 env MAVEN_OPTS="-Xmx1536m -XX:ActiveProcessorCount=2" mvn -q -T1 ...`。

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
mvn -q dependency:get -Dartifact=net.fabricmc:sponge-mixin:0.15.5+mixin.0.8.7
cp "$HOME/.m2/repository/net/fabricmc/sponge-mixin/0.15.5+mixin.0.8.7/sponge-mixin-0.15.5+mixin.0.8.7.jar" \
   runtime-libs/sponge-mixin-0.15.5.jar
for a in asm asm-tree asm-commons asm-util asm-analysis; do
  mvn -q dependency:get -Dartifact=org.ow2.asm:$a:9.6
  cp "$HOME/.m2/repository/org/ow2/asm/$a/9.6/$a-9.6.jar" runtime-libs/
done
```

也可以直接从本机已有的 0.9.3 发布包 `payload/lib/` 复制这 6 个 jar 到 `runtime-libs/`。详细依赖与许可证见 [THIRD_PARTY.md](THIRD_PARTY.md)。

---

## 3. 发布包校验

发布守卫 `scripts/verify-release.py` 会检查所有文件/apk/jar：拒绝游戏目录、`aoc/**`/`com/badlogic/**` 游戏类、图片/音频/字体等游戏资产、未授权的 `.apk`/`.dex`；只允许白名单内的第三方运行库（`org/spongepowered/**`、`org/objectweb/asm/**`），并校验 `sheep-mobile-patcher.jar` 内嵌 `sheep/mobile/runtime.dex`。全量打包还要求存在 `docs/MOBILE.md` 与 `sheep-mobile-patcher.jar`；`--pc-only` 模式跳过这两项。发布包不得包含 `examples/`；`docs/*.md` 会被全部复制进发布包，因此文档内链按仓库相对路径编写。

主要产物：

```text
dist/sheep-loader-0.9.3/
├─ sheep-installer.jar / sheep-mobile-patcher.jar
├─ install.bat|sh / uninstall.bat|sh / README.md / LICENSE* / VERSION
├─ payload/{loader,api,lib,adapters}/...
└─ docs/*.md
```
