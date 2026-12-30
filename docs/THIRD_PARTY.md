[中文](THIRD_PARTY.md) | [English](THIRD_PARTY.en.md)

# 第三方声明

Sheep 加载器发行包不包含任何游戏文件、游戏资源或 JRE。

## 项目许可证

`sheep-loader`、`sheep-api`、`sheep-installer` 以及随附示例的原创代码采用**双重许可证**：

1. **GPL-3.0-or-later**（GNU 通用公共许可证第 3 版或任何更新版本）——见仓库根目录 `LICENSE` 文件；
2. **Sheep Authorized Closed-Source License**——见 `LICENSE-CLOSED-SOURCE.md`。闭源使用/修改/分发**必须事先取得版权持有人的书面授权**，需要保留署名，且授权不会自动延伸至下游接收者。希望闭源使用或再分发的下游接收者必须另行向版权持有人取得书面授权；否则必须遵守 GPL-3.0-or-later（开源义务）。

未取得上述书面授权时，用户只能依据 GPL-3.0-or-later 使用本项目。以下第三方组件仍遵循各自的许可证，不因本项目的双重许可证而重新授权。

以下第三方组件打包在 `payload/lib/` 中（安装到 `sheep-mod/.sheep/lib/`），由加载器 Agent 在运行时加载：

## SpongePowered Mixin 0.15.5（Fabric 分支，Mixin 0.8.7）

用于 `@Mixin` / `@Inject` / `@Redirect` 等的字节码 Mixin 运行时。文件：`sponge-mixin-0.15.5.jar`。
采用 MIT 许可证——https://github.com/FabricMC/Mixin （见 jar 内的 `LICENSE.txt`）。

## ASM 9.6

文件：`asm-9.6.jar`、`asm-tree-9.6.jar`、`asm-commons-9.6.jar`、`asm-util-9.6.jar`、`asm-analysis-9.6.jar`。
由加载器变换器与 Mixin 运行时使用。

```text
ASM: a very small and fast Java bytecode manipulation framework
Copyright (c) 2000-2011 INRIA, France Telecom
All rights reserved.

Redistribution and use in source and binary forms, with or without
modification, are permitted provided that the following conditions
are met:
1. Redistributions of source code must retain the above copyright
  notice, this list of conditions and the following disclaimer.
2. Redistributions in binary form must reproduce the above copyright
  notice, this list of conditions and the following disclaimer in the
  documentation and/or other materials provided with the distribution.
3. Neither the name of the copyright holders nor the names of its
  contributors may be used to endorse or promote products derived from
  this software without specific prior written permission.

THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE
LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF
THE POSSIBILITY OF SUCH DAMAGE.
```

## libGDX（仅编译期）

`sheep-loader`、`sheep-api` 与示例针对公开的 libGDX 1.10.0 API 编译（最低支持的游戏运行时；兼容 2024 构建自带的 1.13.0 运行时）（`Files`、`FileHandle`、Scene2D/Scene2D.UI；Apache License 2.0）。
libGDX 类**不会**被打包；运行时由用户自己的《文明时代 3》安装提供。
