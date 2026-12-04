# 分析：Iris 在 Minecraft 1.21.1 (NeoForge) 下切换全屏后帧率持续下降

> 对应 Issue：[IrisShaders/Iris#3020](https://github.com/IrisShaders/Iris/issues/3020)
> 环境：Minecraft 1.21.1 + NeoForge 21.1.x + Sodium 0.8.13 + Iris 1.8.14-beta.1 + BSL v10.1.8
> 结论载体：独立 NeoForge Mixin 模组 [Iris Fullscreen FPS Fix](../README.zh-CN.md)，不改动 Iris / Sodium

**定位与边界。** 本文是一份关于**经实验验证的规避性修复（workaround）**的报告：它证明了退化可复现、可测量，
用干预实验把「会卡住的那个状态」缩小到某个对象上，并给出一个能消除它的最小修复。
它**不**声称知道驱动内部的机制；所有证据链没走到「证明」的地方，都在 [5.4 节](#54-本文的局限) 里逐条列出。

---

## 1. 结论摘要

1. **问题稳定复现**：世界加载后把窗口切到全屏再切回原尺寸，帧率从 ~360 fps 掉到 ~264 fps（-27%），
   之后改分辨率、重进世界、重载光影、再次全屏往返都**不能恢复**，只有重启游戏才行 —— 与 Issue 描述一致。
2. **不是「多画了东西」**：掉帧前后每帧的 draw call 数、索引数、可见 chunk section 数、着色器程序、
   FBO 附件、GL 状态、CPU 端渲染耗时**全部逐项相同**。
3. **掉帧发生在 GPU 侧、且只落在「写 g-buffer 的几何」上**：Iris 的 shadow pass、composite/final pass 的
   GPU 耗时前后完全不变；变慢的是 `LevelRenderer.renderLevel` 中的地形/实体部分（2.05 ms -> 3.07 ms）。
   看天空（几乎没有地形片元）不掉帧，看地面掉 ~27%。
4. **病因不在 Iris 可重建的状态里**：把 Iris 的 pipeline 完全销毁重建（新 RenderTargets、新 FBO、新程序、
   `preparePipeline`）后帧率**没有任何恢复**；所有 Iris FBO 都是 `FRAMEBUFFER_COMPLETE`，深度附件正确。
   但 Iris 仍是机制的一部分 —— 正是它的 g-buffer FBO 挂载了主目标的深度纹理；能证明的只是「卡住的状态
   不是 Iris 自己的对象」，不是「Iris 无关」（见 [5.4](#54-本文的局限)）。
5. **真正的「病灶」在 Minecraft 主渲染目标**：窗口模式切换时 Minecraft 在主目标被销毁/重建的瞬间正处在
   `glfwSwapBuffers` 前后，重建出来的主目标（其深度纹理被 Iris 的 g-buffer FBO 直接挂载）进入一种低效状态。
   **把这个主目标在窗口稳定后重新销毁+重建一次，帧率立刻完全恢复**（实验：363.7 -> 265.1 -> 重建 -> 357.7）。
6. 基于此实现了独立 Mixin 修复模组：拦截 `Minecraft#resizeDisplay`，在窗口尺寸稳定 250 ms 后的**帧首**
   对主渲染目标做一次 `destroyBuffers + createBuffers`。A/B 实测（各 4 次 / 7 次）：**无修复 358.5 -> 262.0；
   有修复 367.4 -> 366.5**。

---

## 2. 复现环境

| 项目 | 值 |
|---|---|
| 系统 | Windows 11，2560x1440，显示缩放 125% |
| GPU | NVIDIA GeForce RTX 5060（驱动 616.92），另有 AMD 核显与虚拟显示器 |
| Java | Oracle JDK 21.0.4 |
| 游戏 | Minecraft 1.21.1 正式版（NeoForge 21.1.268） |
| 模组 | Sodium 0.8.13+mc1.21.1、Iris 1.8.14-beta.1+mc1.21.1、自研探针模组 |
| 光影 | BSL v10.1.8（`config/iris.properties` 中 `enableShaders=true`） |
| 世界 | 服务端预生成的普通世界 `testworld`，视距 8 |

启动方式：自写的轻量启动器直接解析版本 JSON 拼装 classpath/natives 参数，
`--quickPlaySingleplayer testworld` 免菜单直接进世界，便于无人值守 A/B。

---

## 3. 测量方法

自研探针模组（NeoForge + Mixin），在被测游戏中按脚本执行「测量 -> 切全屏 -> 测量 -> 干预 -> 测量」，
并通过 Mixin 计数/计时：

* `DefaultChunkRenderer#render`：每帧 chunk render 调用数、渲染列表数、section 数
* `DefaultChunkRenderer#executeDrawBatch`：每帧 draw 数、索引数（三角形数）、CPU 耗时
* `IrisRenderingPipeline#renderShadows / finalizeLevelRendering`、`LevelRenderer#renderLevel`：
  用 `glFinish` 做 GPU 侧分段计时（只用于相对比较）
* `GlStateProbe`：在一次地形绘制时抓取 FBO、program、depth attachment、draw buffers、sRGB、blend、cull、
  depth test/func/mask、viewport，并检查是否有「把自己正在写的附件同时当纹理采样」的反馈回路
* 反射读取 Iris 的 `RenderTargets`（colortex 尺寸/格式、depth 版本号、copyStrategy）、`ShadowRenderTargets`
  分辨率、各 CompositeRenderer 的 pass 数量与尺寸，以及所有 `ownedFramebuffers` 的完整性与深度附件

对照组：只装 Sodium（无 Iris）、以及 Iris+Sodium 但关闭光影（`enableShaders=false`）。

---

## 4. 证据

### 4.1 复现数据（同一会话内）

| 配置 | 全屏往返前 | 全屏往返后 | 结论 |
|---|---|---|---|
| Iris + Sodium + BSL | 361.3 fps | **264.3 fps** | 掉帧 -27% |
| 同上（另一次） | 352.1 | 264.3 | 掉帧 |
| 同上（另一次） | 363.7 | 265.1 | 掉帧 |
| 仅 Sodium（无 Iris） | 2404.8 | 2393.2 | 无掉帧 |
| Iris + Sodium，关闭光影 | 1140.9 | 1142.8 | 无掉帧 |

关闭光影时帧不受 GPU 限制（1100+ fps），所以「GPU 侧退化」被隐藏 —— 这解释了为什么这个 bug 只在开光影时被报告。

### 4.2 实测完全一致的东西

| 指标 | 前 | 后 |
|---|---|---|
| 每帧 draw call | 802 | 802 |
| 每帧索引数（三角形 x 3） | 1.59 M | 1.59 M |
| 每帧 chunk section（shadow/main） | 576 / 567 | 576 / 567 |
| 每帧 Iris 程序切换次数 | 9 | 9 |
| 主目标 GL 颜色/深度格式 | `RGBA16` / `DEPTH24` (id 7) | 同 |
| colortex 尺寸/格式 | 1600x900 / R11F_G11F_B10F ... | 同 |
| shadow map | 2048² | 2048² |
| deferred / composite pass 数 | 2 / 6 | 2 / 6 |
| 地形绘制时 FBO/program/VAO/viewport | fb=2 prog=214/361 | 同 |
| depth attachment / drawBuf / sRGB / blend | 7 / ATTACHMENT0 / false / false | 同 |
| CPU 端 chunk 渲染耗时 | 0.114 ms/帧 | 0.113 ms/帧 |
| 显卡频率/功耗 | 2737 MHz / P0 / ~107 W | 2737 MHz / P0 / ~107 W |

### 4.3 GPU 分段耗时（glFinish 计时，同一次会话）

| 阶段 | 前 | 后 |
|---|---|---|
| Iris shadow pass | 0.75 ms | 0.74 ms |
| Iris composite + final | 0.70 ms | 0.71 ms |
| `LevelRenderer.renderLevel` 其余（地形/实体） | **2.05 ms** | **3.07 ms** |

再看视角：看向天空（无地形片元）470.7 -> 463.2 fps，基本不掉；看向地面 384.9 -> 283.8 fps，掉 -27%。
即：增量与**地形/实体片元写入**成正比。

### 4.4 排除项

* **不是 Iris 的 render target/FBO 状态**：检查所有 `ownedFramebuffers`，全部 `FRAMEBUFFER_COMPLETE`（0x8CD5），
  深度附件都是当前主深度纹理 id 7，`RenderTargets.currentDepthTexture == main.getDepthTextureId()`，
  `cachedDepthBufferVersion == main.iris$getDepthBufferVersion()`（5/5）。
* **不是 Iris 管线可重建状态**：`PipelineManager.destroyPipeline()` + `preparePipeline(dimension)` 完全重建后，
  帧率 202.2 -> 201.3（仍低），说明问题不在 Iris 的对象里。
* **不是显卡降频/功耗**：`nvidia-smi` 全程 2737 MHz / P0 / 72% 利用率。
* **不是几何/剔除**：section 数、draw 数、索引数完全一致；也无帧间增长。
* **不是 CPU**：JFR 显示渲染线程 97% 采样落在 native（GPU/交换），chunk 渲染 CPU 耗时不变。

### 4.5 关键「修复杠杆」实验

| 干预（掉帧后执行） | 结果 |
|---|---|
| 重载光影 | 不恢复 |
| 再次全屏往返 | 不恢复 |
| 改窗口尺寸 | 不恢复 |
| 完全重建 Iris pipeline | 不恢复（202 fps） |
| **对主渲染目标执行 destroyBuffers + createBuffers** | **恢复：265.1 -> 357.7 fps** |
| **对主渲染目标再次 `resize(w, h)`（尺寸不变）** | **恢复：264.3 -> 361.1 fps** |

即：把 Minecraft 的主渲染目标在「平稳时机」重建一次，掉帧立即消失，并且稳定保持。

---

## 5. 根因分析

### 5.1 现象链条

1. Minecraft 1.21.1 中 `Window#updateDisplay()` 先 `flipFrame()`（`glfwSwapBuffers`），
   若发现全屏标记变化就调用 `updateFullscreen()` -> `Window#setMode()` -> `Minecraft#resizeDisplay()`
   -> `RenderTarget#resize()` -> **销毁并重建主目标的 FBO、颜色纹理、深度纹理**，然后 `updateDisplay()` **再交换一次**。
   也就是说，主目标的重建发生在**两次 buffer swap 之间**。
2. 主目标的深度纹理同时被 Iris 的 g-buffer 帧缓冲直接挂载（Iris 的地形/实体 pass 写 colortex，深度用主深度）。
3. 在这个时机重建出来的主目标，之后每帧被写入时的 GPU 效率明显下降（约 +50% 片元成本），
   但所有可观测的东西 —— 采样到的 GL 状态、附件、格式、draw/几何计数 —— 都「看起来正确」，
   常规检查（FBO 完整性、深度版本号、附件 id）都发现不了。（这不等于「GL 命令流逐字节相同」，见 [5.4](#54-本文的局限)。）
4. 该退化只影响「往 g-buffer 写几何」的 pass；shadow 与 composite 的耗时不变。
   关光影时帧受 CPU/驱动限制（1100+ fps），退化被掩盖 —— 这是为什么问题看起来「只在 Iris + 光影下出现」。
5. 重启游戏会重建 GL 上下文与主目标，所以只有重启能恢复；而重载光影只重建 Iris 自己的对象，故无效。

### 5.2 哪些是已确立的，哪些是推断

上面的观测支持的只是一个很窄、但可检验的结论：**主渲染目标上有什么东西在窗口模式切换后留在了「每写一个
g-buffer 片元多花约 50%」的状态里，而重建这个目标能把它清掉。** 推理过程是行为层面的：

* 变慢的是写 g-buffer 的 pass，shadow / composite 不变；增量与地形/实体片元数量成正比（看天空 vs 看地面），
  所以是「每片元」成本，不是「每次 draw」成本；
* 掉帧前后采样到的 GL 状态、附件、格式、program/VAO/viewport、draw/几何计数都一样，说明差异不在 API 层面；
* 重建 Iris 管线无效 -> 不是 Iris 的对象；
* 只重建 Minecraft 主目标就能恢复 -> 状态属于这个目标。

至于**为什么**那个时机重建出来的目标会慢，属于驱动内部。最合理的猜测是 GPU 内存放置、或重建后的深度/颜色
表面失去了帧缓冲压缩（framebuffer compression），但这是**假设**：没有用驱动级工具验证过，OpenGL 也没有查询能读出它。

因此本文把原因表述为：**「窗口模式切换过程中重建主渲染目标，使其进入低效状态」**，
而不是某个具体的 Iris 代码错误。这也是为什么此前的社区修复（重挂 Iris 深度纹理，解决画面错乱）**不能**修掉本问题。

### 5.4 本文的局限

以下几条是证据链没走到「证明」的地方，列出来是为了让这份报告可以被准确地引用和质疑。

1. **「GL 状态一致」≠「GL 命令流一致」。** 状态是在一次地形绘制中采样的，另有 Mixin 统计的每帧 draw/索引/section 计数；
   完整的调用序列没有抓（那需要 API trace）。所以命令的**顺序**差异、或某个没被查询的参数差异，不能仅凭这些数据排除。
   这些数据能排除的是「画的东西变了」以及「Minecraft / Iris 自己设置的可见状态变了」。
2. **「重建 Iris 管线无效」不能给 Iris 脱责。** 它说明退化不存放在 Iris 的可重建对象里。而 Iris 显然参与机制 ——
   是它的 g-buffer FBO 挂载了主深度纹理，这也解释了为什么只装 Sodium 时同样的窗口操作毫无影响。
   至于「不往挂载的主深度纹理写深度的光影包是否免疫」，没有测过。
3. **驱动侧的解释是假设**（内存放置 / 压缩状态），没有 Nsight、没有厂商计数器、没有 GL 查询确认。
   文中任何读起来像「驱动对缓冲区的压缩方式不同」的句子都是推断，不是测量。
4. **数据来自一台机器**（RTX 5060、驱动 616.92、Windows 11）。其他 GPU 是否呈现同样量级未知；
   Issue 里的反馈说明症状常见，但本文的具体百分比只对这套系统成立。
5. **版本范围**：只测了 Minecraft 1.21.1 + NeoForge 21.1.x。据报告更高版本没有这个问题，这与「1.21.1 特有的时序」
   一致，但本文同样没有亲自验证。
6. **与其他模组的交互没有测**。尤其是与 [irisscalefix](https://github.com/aimZG/irisscalefix) 的共存，
   是基于「两者针对不同症状、改的是不同代码」的预期，不是实测结果。

### 5.5 与 Issue 中「先在主菜单前最大化就不会触发」的关系

如果窗口在进入主菜单前就已最大化，之后的全屏往返通常不再改变 framebuffer 尺寸
（`_resize` 里尺寸相同仍会重建，但此时窗口/交换链状态简单，且不会产生「两次 swap 之间重建 + 尺寸来回变化」的组合），
实际观察到触发概率显著降低 —— 与报告者的经验一致，也符合「这是一个与时机/顺序相关的竞态」的判断。

---

## 6. 修复实现

### 6.1 思路

既然「在窗口模式切换过程中重建主目标」会留下低效状态，而「在平稳时机再重建一次」能清除它，
就在窗口尺寸稳定后、于**帧的最开始**（尚未开始渲染）把主目标重建一次。代价是一次纹理/FBO 分配，
实测 1600x900 下 **0.33-1.02 ms**、2560x1440 下 **3.39 ms**（见
[ab-results.md](ab-results.md#cost-of-the-rebuild)），只在窗口尺寸变化后发生一次。

### 6.2 关键代码

`src/main/java/io/github/zetrey/irisfullscreenfpsfix/IrisFullscreenFpsFix.java`

```java
@Mod(value = IrisFullscreenFpsFix.MOD_ID, dist = Dist.CLIENT)
@EventBusSubscriber(modid = IrisFullscreenFpsFix.MOD_ID, value = Dist.CLIENT)
public final class IrisFullscreenFpsFix {
    private static volatile boolean pending;
    private static volatile long lastResizeNanos;

    /** 由 Minecraft#resizeDisplay 的 Mixin 调用 */
    public static void onDisplayResized() {
        lastResizeNanos = System.nanoTime();
        pending = true;
    }

    @SubscribeEvent
    public static void onFrame(RenderFrameEvent.Pre event) {   // 渲染线程、帧首
        if (!pending || !FixConfig.enabled()) return;
        if (System.nanoTime() - lastResizeNanos < FixConfig.settleMillis() * 1_000_000L) return;
        pending = false;

        RenderTarget main = Minecraft.getInstance().getMainRenderTarget();
        if (main == null || main.width <= 0 || main.height <= 0) return;
        main.resize(main.width, main.height, Minecraft.ON_OSX);  // destroy + create
    }
}
```

`src/main/java/io/github/zetrey/irisfullscreenfpsfix/mixin/MinecraftMixin.java`

```java
@Mixin(Minecraft.class)
public class MinecraftMixin {
    @Inject(method = "resizeDisplay", at = @At("TAIL"))
    private void irisFullscreenFpsFix$afterResizeDisplay(CallbackInfo ci) {
        IrisFullscreenFpsFix.onDisplayResized();
    }
}
```

设计要点：

* **只在客户端**（`Dist.CLIENT`），不依赖 Iris/Sodium 的类（缺失时也能加载）。
* **250 ms 防抖**：拖动窗口连续触发 `resizeDisplay` 时只在停下来后重建一次，避免反复分配显存。
* **在帧首重建**：不在 swap 前后、不在渲染中途，避免二次触发同样的竞态；重建后本帧立刻重绘。
  重建耗时实测 0.33-1.02 ms（1600x900）、3.39 ms（2560x1440），大分辨率下会有一帧左右的分配抖动，
  这也是 250 ms 防抖的原因。
* **失败处理**：重建抛 `RuntimeException` 时只记一次 warn 并**在本次会话内停止重试**，
  不在每一帧上反复半重建；`Error`（如 OOM）不捕获，因为那种状态下游戏本来也不该继续跑。
* 可配置：`config/iris-fullscreen-fps-fix.properties` 中的 `enabled`、`settleMillis`、`verbose`，方便对照测试。

---

## 7. A/B 验证

同一套自动化脚本，每次会话：进世界 -> 稳定 -> 测 A（1600x900）-> 全屏 -> 等待 -> 切回 1600x900
-> 等待 -> 测 B。完整逐次数据见 [ab-results.md](ab-results.md) / [ab-results.csv](ab-results.csv)。

| 运行 | 模组 | A (fps) | B (fps) | 变化 |
|---|---|---|---|---|
| nofix-1 | Iris+Sodium+BSL | 361.3 | **264.3** | -26.8% |
| nofix-2 | 同上 | 360.2 | **264.2** | -26.7% |
| nofix-3 | 同上 | 360.5 | **255.3** | -29.2% |
| nofix-4 | 同上 | 352.1 | **264.3** | -24.9% |
| fix-1 | + 本模组 | 369.1 | 364.1 | -1.4% |
| fix-2 | + 本模组 | 349.2 | 348.7 | -0.1% |
| fix-3 | + 本模组 | 363.9 | 365.7 | +0.5% |
| fix-4 | + 本模组 | 364.3 | 363.3 | -0.3% |
| fix-5 | + 本模组 | 363.3 | 360.2 | -0.9% |
| fix-6 | + 本模组（1.0.0 发布 jar） | 387.9 | 387.5 | -0.1% |
| fix-7 | + 本模组（收紧版本范围后） | 374.4 | 376.0 | +0.4% |

修复还顺带验证了恢复干预的有效性：在无修复的会话中，掉帧后调用一次主目标重建即恢复到 ~358-361 fps。

修复组内部 349-388 fps 的离散是**会话间**差异（每次启动的取景/负载略有不同），
所以只用同一会话内的 A -> B 差值作为测量结果。

---

## 8. 与已有社区方案的关系

社区存在针对同一触发面（窗口尺寸变化）的修复：[irisscalefix](https://github.com/aimZG/irisscalefix)（NeoForge）
及其 Fabric 端口 [kaosuran/irisscalefix-fabric](https://github.com/kaosuran/irisscalefix-fabric)。它们解决的是**画面错乱**：
Iris 只在版本计数器变化时重挂主深度纹理，且驱动复用纹理 id 时 FBO 完整性缓存会过期。

本次问题**症状不同（掉帧而非画面错乱）**，且实测在 1.21.1 上：

* Iris 的所有 FBO 都是 COMPLETE，深度附件 = 当前主深度纹理；
* 完全重建 Iris 管线不恢复；
* 恢复只需重建 Minecraft 主目标。

因此两者是**同一触发面下的不同故障**：本模组不是 irisscalefix 的替代品，修的也不是同一处。
两者预期可以共存（改动的是不同代码），但**没有实测过**这个组合（见 [5.4](#54-本文的局限) 第 6 条）。
若用户同时遇到画面错乱，可以两个都装 —— 如果出问题请开 issue。

---

## 9. 给上游的建议

1. **Minecraft/NeoForge 层面**：`Window#updateFullscreen` 在两次 swap 之间调用 `resizeDisplay` 重建主目标，
   时机很差；把主目标重建推迟到下一帧帧首（本模组即用此法绕过）。
2. **Iris**：可以在 `beginLevelRendering` 中检测 `main.width/height` 或主目标纹理 id 的变化，
   主动要求主目标重建/或至少刷新深度挂载与 `TextureInfoCache`。这不改变现有行为，但能规避此类竞态。
3. **Iris 的健壮性**：`RenderTargets.resizeIfNeeded` 依赖「深度纹理版本号」，在纹理 id 复用（`TextureUtil` 池）时
   无法区分「同一个 id 换了对象」。OpenGL 没有可移植的办法问「这还是上次那个对象吗」——
   `glIsTexture` 只能回答「这个 id 是不是一个纹理」，救不了这里。可行的做法是比较「会随分配变化」的东西：
   用 `glGetTexLevelParameteri` 查已挂载纹理的尺寸/格式并与主目标应有的尺寸比对；更干净的做法是让 Minecraft 在
   `RenderTarget#createBuffers` 里维护一个显式的 generation 计数，Iris 直接比较它。
4. **给重新实现这个 workaround 的人**：请把它当 workaround。重建的代价是每次窗口变化一次分配
   （实测见 [ab-results.md](ab-results.md#cost-of-the-rebuild)），交互帧率下可以接受但并非免费；
   上游把时序修好之后它就该被删掉。

---

## 10. 如何自己复现

不装本模组时，在任何 1.21.1 + Sodium + Iris + 光影包的环境里：

1. 进世界，记下 FPS（F3）。
2. 按两次 F11（或把窗口拖成另一个尺寸再拖回来）。
3. 帧率掉大约四分之一并保持；重启游戏才能复位。

装了本模组后第 3 步的帧率应保持不变。把 `config/iris-fullscreen-fps-fix.properties` 里的 `enabled` 设为 `false`
即可复现原始行为做对照。
