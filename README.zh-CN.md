# Iris Fullscreen FPS Fix（Iris 全屏掉帧修复）

[![Build](https://github.com/Zetrey/iris-fullscreen-fps-fix/actions/workflows/build.yml/badge.svg)](https://github.com/Zetrey/iris-fullscreen-fps-fix/actions/workflows/build.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-informational)
![NeoForge](https://img.shields.io/badge/NeoForge-21.1.x-informational)

[English](README.md) | **简体中文**

一个很小的客户端 NeoForge 模组，给 **Minecraft 1.21.1** 上的 Iris + Sodium 找回「切换全屏 / 改变窗口
大小之后丢掉的那部分帧率」。

这是一个**规避性修复（workaround）**，不是上游修复：它通过在更合适的时机重建一个渲染资源来消除一个可复现的
退化。哪些是已证明的、哪些是推断、哪些没有测，都写在
[docs/analysis.zh-CN.md](docs/analysis.zh-CN.md#54-本文的局限) 里。

> 对应上游 Issue：[IrisShaders/Iris#3020](https://github.com/IrisShaders/Iris/issues/3020)

---

## 它修的是什么问题

你在 1.21.1 上用 **Sodium + Iris + 光影包**，原本 360 FPS。按一下 F11 进全屏、再切回来，帧率就永久卡在
260 FPS 左右。

几个典型特征：

- 帧率**永远回不来**：再来回切全屏没用，改分辨率没用，重载光影没用，退出世界再进也没用。
- **重启游戏**能恢复，直到你下一次切全屏。
- 只装 Sodium 没事，原版没事，Iris 关掉光影也没事 —— 所以反馈里总是带着「开了光影」。
- 掉幅大约 **25%~30%**，而且**不是「画得更多了」**：draw call 数、三角形数、可见区块数、CPU 耗时前后
  完全相同。

最后这一点是关键，本模组就建立在这上面。

## 它做了什么

它不改 Iris，也不改 Sodium。它只等窗口尺寸稳定下来，然后在某一帧的**最开头**，把 Minecraft 的
**主渲染目标**销毁并重建一次 —— 也就是 `RenderTarget#resize` 本来就在做的事，只是换到一个正常的时机，
而不是在窗口模式切换的过程当中。

代价是每次窗口变化多一次 framebuffer + 两张纹理的分配（亚毫秒级），并且无感：重建完当帧立刻重绘。

## 实测结果

同一世界、同一视角、1600x900，窗口 -> 全屏 -> 窗口，BSL v10.1.8 光影，RTX 5060：

| 配置 | 次数 | 切换前 | 全屏往返后 | 变化 |
|---|---|---|---|---|
| Iris + Sodium + BSL，**不装本模组** | 4 | 358.5 FPS | 262.0 FPS | **-26.9%** |
| Iris + Sodium + BSL，**装本模组** | 7 | 367.4 FPS | 366.5 FPS | **-0.3%** |
| 仅 Sodium（对照） | 1 | 2404.8 | 2393.2 | -0.5% |
| Iris + Sodium 关闭光影（对照） | 1 | 1140.9 | 1142.8 | +0.2% |

逐次的原始数据、完整证据链（GL 状态抓取、GPU 分段计时、定位根因的干预实验）以及复现用的测试环境都在
[`docs/`](docs/) 里。

## 运行要求

| | |
|---|---|
| Minecraft | 1.21.1（模组元数据里写死 `[1.21.1]`） |
| 加载器 | NeoForge 21.1.x（声明范围 `[21.1.0,21.2.0)`，仅客户端） |
| Java | 21 |
| 侧 | 客户端 |
| 依赖 | 无（不强制要求 Iris，只是没有 Iris 时它没有意义） |

只针对 1.21.1 是刻意的：这个退化是 1.21.1 的行为，Mixin 目标也是这个版本的 `Minecraft#resizeDisplay`。

## 安装

1. 给 Minecraft 1.21.1 装 **NeoForge 21.1.x**。
2. 照常装 **Sodium**、**Iris** 和光影包。
3. 把 `iris-fullscreen-fps-fix-1.0.0.jar` 放进 `.minecraft/mods/`。
4. 开玩，随便切全屏。

不需要任何配置。首次启动会生成 `config/iris-fullscreen-fps-fix.properties`：

```properties
enabled=true
# 窗口尺寸稳定多久之后才重建主渲染目标（毫秒）
settleMillis=250
# 记录每一次重建，而不只是前五次
verbose=false
```

把 `enabled=false` 写进去并重启，就能复现原始问题，方便做 A/B 对照。

## 为什么这样能修好

Minecraft 1.21.1 在窗口模式变化时，是在**两次 buffer swap 之间**重建主渲染目标的：
`Window#updateDisplay` 调用 `updateFullscreen` -> `Minecraft#resizeDisplay` -> `RenderTarget#resize`，
然后才做下一次 swap。而重建出来的主渲染目标的深度纹理，被 Iris 的 g-buffer 帧缓冲直接挂载着。

在这个时机重建出来的主目标，之后每一帧都要为「往 g-buffer 写几何」多付出约 50% 的 GPU 时间，
但所有可观测属性（附件、格式、版本号、GL 状态、draw call）都完全一致。

在帧首这个「安静」的时机再重建一次主目标就能清除它；而把 Iris 的整套渲染管线销毁重建则**没有**任何
效果。这个不对称把「卡住的状态」定位到了主渲染目标上，而不是 Iris 自己的对象里 —— 但它并不解释
*为什么* 新重建出来的目标会慢，OpenGL 也查不到这一层。分析的边界见
[docs/analysis.zh-CN.md](docs/analysis.zh-CN.md#54-本文的局限)。

完整分析：[中文](docs/analysis.zh-CN.md) | [English](docs/analysis.md)。

## 兼容性

- 除了在 `Minecraft#resizeDisplay` 尾部注入一个钩子之外，**不修改** Iris、Sodium 或任何 Minecraft 类。
- 没装 Iris 时，多出来的那次重建是无害的。
- [irisscalefix](https://github.com/aimZG/irisscalefix) 修的是同一个触发面上的**另一个**问题（调整窗口后画面错乱），
  本模组修的是**帧率**。两者改的是不同代码，预期可以共存，但**没有实测过**这个组合；两个症状都有就两个都装，
  出问题请开 issue。
- 目前没有已知冲突；如果有，请开 issue。

## 从源码构建

```bash
git clone https://github.com/Zetrey/iris-fullscreen-fps-fix.git
cd iris-fullscreen-fps-fix
./gradlew build          # Windows: gradlew.bat build
```

产物在 `build/libs/`。构建使用 [ModDevGradle](https://github.com/neoforged/ModDevGradle)，首次构建会
自动下载所需的 NeoForge / Minecraft 产物。

开发环境里直接跑游戏：`./gradlew runClient`。

## 仓库结构

```
src/main/java/io/github/zetrey/irisfullscreenfpsfix/          模组入口 + 配置
src/main/java/io/github/zetrey/irisfullscreenfpsfix/mixin/    唯一的 Mixin
docs/                                                        分析报告（中英文）与原始 A/B 数据
.github/workflows/                                           CI 构建与打 tag 自动发版
```

## 许可证

MIT，见 [LICENSE](LICENSE)。构建过程用到的第三方组件（NeoForge、ModDevGradle、GitHub Actions）的
许可证审查记录在 [docs/licensing.md](docs/licensing.md)。jar 内不打包任何第三方源码。
