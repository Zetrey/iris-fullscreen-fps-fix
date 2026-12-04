# Iris Fullscreen FPS Fix

[![Build](https://github.com/Zetrey/iris-fullscreen-fps-fix/actions/workflows/build.yml/badge.svg)](https://github.com/Zetrey/iris-fullscreen-fps-fix/actions/workflows/build.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-blue.svg)](LICENSE)
![Minecraft](https://img.shields.io/badge/Minecraft-1.21.1-informational)
![NeoForge](https://img.shields.io/badge/NeoForge-21.1.x-informational)

**English** | [简体中文](README.zh-CN.md)

A tiny client-side NeoForge mod for **Minecraft 1.21.1** that gives Iris + Sodium their frame rate
back after you switch to fullscreen or resize the window.

This is a **workaround**, not an upstream fix: it removes a reproducible frame-rate regression by
re-creating one rendering resource at a better moment. What is proven, what is inferred and what was not
tested is spelled out in [docs/analysis.md](docs/analysis.md#53-limits-of-this-analysis).

> Upstream issue: [IrisShaders/Iris#3020](https://github.com/IrisShaders/Iris/issues/3020)

---

## The problem this fixes

You play with **Sodium + Iris + a shader pack** on 1.21.1. Everything runs at, say, 360 FPS. You press
F11 to go fullscreen (or drag the window), come back, and the game is now stuck at ~260 FPS.

What makes it recognisable:

- The frame rate **never recovers**: not by toggling fullscreen again, not by changing the resolution,
  not by reloading the shader pack, not by leaving and re-entering the world.
- **Restarting the game** fixes it, until the next fullscreen toggle.
- Sodium alone is fine, vanilla is fine, and Iris with shaders disabled is fine, which is why the
  report always involves a shader pack.
- The loss is about **25-30%**, and it is *not* caused by more work being done: draw calls, triangles,
  visible chunks and CPU time are identical before and after.

That last point is the interesting one, and it is what this mod is built on.

## What the mod does

It does not patch Iris or Sodium. It waits until the window size has stopped changing, and then, at
the very start of a frame, it destroys and re-creates Minecraft's **main render target** once: the same
rebuild that `RenderTarget#resize` already performs, just at a sane moment instead of in the middle of
the window-mode switch.

The cost is one framebuffer plus two textures per resize (sub-millisecond), and it is invisible: the
frame is redrawn immediately afterwards.

## Measured result

Same world, same camera, 1600x900, windowed -> fullscreen -> windowed, BSL v10.1.8 shaders, RTX 5060:

| Setup | Runs | Before | After fullscreen round-trip | Change |
|---|---|---|---|---|
| Iris + Sodium + BSL, **no fix** | 4 | 358.5 FPS | 262.0 FPS | **-26.9%** |
| Iris + Sodium + BSL, **with this mod** | 7 | 367.4 FPS | 366.5 FPS | **-0.3%** |
| Sodium only (control) | 1 | 2404.8 | 2393.2 | -0.5% |
| Iris + Sodium, shaders off (control) | 1 | 1140.9 | 1142.8 | +0.2% |

Per-run numbers, the full evidence chain (GL state dumps, GPU stage timings, the intervention
experiments that isolated the cause) and the raw A/B data are in [`docs/`](docs/).

## Requirements

| | |
|---|---|
| Minecraft | 1.21.1 exactly (`[1.21.1]` in the mod metadata) |
| Loader | NeoForge 21.1.x (declared range `[21.1.0,21.2.0)`, client only) |
| Java | 21 |
| Side | client |
| Dependencies | none (Iris is not required; the mod is simply useless without it) |

Only 1.21.1 is targeted on purpose: the regression is a 1.21.1 behaviour, and the Mixin targets that
version's `Minecraft#resizeDisplay`.

## Installation

1. Install **NeoForge 21.1.x** for Minecraft 1.21.1.
2. Install **Sodium**, **Iris** and your shader pack as usual.
3. Drop `iris-fullscreen-fps-fix-1.0.0.jar` into `.minecraft/mods/`.
4. Play. Toggle fullscreen as much as you like.

No config is required. On first launch the mod writes `config/iris-fullscreen-fps-fix.properties`:

```properties
enabled=true
# How long the window size has to stay unchanged before the rebuild (ms).
settleMillis=250
# Log every rebuild instead of just the first five.
verbose=false
```

Set `enabled=false` and restart to reproduce the original behaviour for an A/B comparison.

## Why this works

Minecraft 1.21.1 rebuilds the main render target *between two buffer swaps* when the window mode
changes: `Window#updateDisplay` calls `updateFullscreen` -> `Minecraft#resizeDisplay` ->
`RenderTarget#resize`, and only then swaps again. The re-created target's depth texture is mounted
directly into Iris' g-buffer framebuffers, and in that state every later frame pays roughly 50% more
GPU time for the geometry that writes into the g-buffer, while every visible property (attachments,
formats, version counters, GL state, draw calls) stays identical.

Rebuilding the main target again from a quiet point in the frame clears it. Rebuilding Iris' entire
rendering pipeline does not. That asymmetry is what pinned the cause on the render target rather than
on Iris' objects - it does not explain *why* the re-created target is slow, and no OpenGL query exposes
that. The limits of the analysis are listed explicitly in
[docs/analysis.md](docs/analysis.md#53-limits-of-this-analysis).

Read the full analysis: [English](docs/analysis.md) | [中文](docs/analysis.zh-CN.md).

## Compatibility

- Does **not** modify Iris, Sodium or any Minecraft class other than injecting a hook at the tail of
  `Minecraft#resizeDisplay`.
- With Iris absent, the extra rebuild is harmless.
- [irisscalefix](https://github.com/aimZG/irisscalefix) fixes a *different* bug on the same trigger
  (visual corruption after resizing); this one fixes the *frame rate*. The two are expected to coexist -
  they touch different code - but that combination has **not been tested** here. Install both if you see
  both symptoms, and report it if something breaks.
- No conflicting mod is known; if something breaks, please open an issue.

## Building from source

```bash
git clone https://github.com/Zetrey/iris-fullscreen-fps-fix.git
cd iris-fullscreen-fps-fix
./gradlew build          # Windows: gradlew.bat build
```

The jar lands in `build/libs/`. The build uses
[ModDevGradle](https://github.com/neoforged/ModDevGradle) and downloads the NeoForge/Minecraft
artifacts it needs on first run.

Run the game in a dev environment with `./gradlew runClient`.

## Repository layout

```
src/main/java/io/github/zetrey/irisfullscreenfpsfix/          mod entry point + config
src/main/java/io/github/zetrey/irisfullscreenfpsfix/mixin/    the single Mixin
docs/                                                        analysis (EN + 中文) and raw A/B data
.github/workflows/                                           CI build + tag-driven release
```

## License

MIT, see [LICENSE](LICENSE). Third-party components used by the build (NeoForge, ModDevGradle, GitHub
Actions) are audited in [docs/licensing.md](docs/licensing.md). No third-party source code is bundled
in the jar.
