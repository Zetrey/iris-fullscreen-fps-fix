# A/B measurements

All numbers below were produced on one machine with the same world, the same camera position and the
same render distance. **Only the A -> B delta within a session is meaningful**: absolute FPS varies
between sessions because the probe stops the player at a slightly different spot in the world.

## Method

Each run is one game session, driven automatically:

1. launch the game with a fixed mod set and `--quickPlaySingleplayer`,
2. let the world load and the frame rate settle,
3. **measure A**: 8 seconds of uncapped rendering at 1600x900 windowed,
4. toggle fullscreen (2560x1440) and return to a 1600x900 window,
5. wait for the window to settle,
6. **measure B**: another 8 seconds,
7. optionally apply an intervention and measure C/D,
8. exit the game.

Frames are counted by a Mixin on `Minecraft#runTick`; "FPS" is frames divided by the measured wall time
of the interval. Instrumented runs that use `glFinish` for stage timings are marked as such and are
**not** used for FPS comparisons.

Raw per-run logs stay on the test machine (they are tens of megabytes and contain absolute paths). The
values below are extracted from them; `source_log` is the file name in the local test instance.

The probe mod itself is not part of this repository: it mixins into Iris internals, is not needed to use
or verify the fix, and would be dead weight for users. Section 3 of the analysis lists exactly what it
measured, so the experiment can be rebuilt, and the manual procedure below is enough to check the fix
by hand.

## Headline result

| Setup | Runs | A (mean) | B (mean) | Delta |
|---|---|---|---|---|
| Iris + Sodium + BSL, no fix | 4 | 358.5 FPS | 262.0 FPS | **-26.9%** |
| Iris + Sodium + BSL, with the fix | 7 | 367.4 FPS | 366.5 FPS | **-0.3%** |
| Sodium only | 1 | 2404.8 | 2393.2 | -0.5% |
| Iris + Sodium, shaders off | 1 | 1140.9 | 1142.8 | +0.2% |

## Per-run data

### Without the fix

| Run | Mods | A | B | Delta |
|---|---|---|---|---|
| nofix-1 | Iris+Sodium+BSL | 361.3 | **264.3** | -26.8% |
| nofix-2 | same | 360.2 | **264.2** | -26.7% |
| nofix-3 | same | 360.5 | **255.3** | -29.2% |
| nofix-4 | same | 352.1 | **264.3** | -24.9% |

### With the fix

| Run | Build | Mods | A | B | Delta |
|---|---|---|---|---|---|
| fix-1 | pre-release | + fix | 369.1 | 364.1 | -1.4% |
| fix-2 | pre-release | + fix | 349.2 | 348.7 | -0.1% |
| fix-3 | pre-release | + fix | 363.9 | 365.7 | +0.5% |
| fix-4 | 1.0.0 | + fix | 364.3 | 363.3 | -0.3% |
| fix-5 | 1.0.0 | + fix | 363.3 | 360.2 | -0.9% |
| fix-6 | **1.0.0 release jar** | + fix | 387.9 | 387.5 | -0.1% |
| fix-7 | 1.0.0, tightened version ranges | + fix | 374.4 | 376.0 | +0.4% |

"pre-release" runs used the same code with the project's original mod id, before the public rename.
The release jar (fix-6) logged its rebuilds at 1600x900, 2560x1440 and back, i.e. the mechanism did
fire in that session.

### Controls

| Run | Mods | A | B | Delta |
|---|---|---|---|---|
| control-sodium | Sodium only | 2404.8 | 2393.2 | -0.5% |
| control-noshader | Iris+Sodium, `enableShaders=false` | 1140.9 | 1142.8 | +0.2% |

These two are what makes the bug specific: without Iris, or without a shader pack, the same fullscreen
round-trip costs nothing. In the shaders-off case the frame is not GPU-bound at all (1140 FPS), so a
GPU-side regression cannot show up.

## Cost of the rebuild

The mod logs how long its own rebuild takes (§System.nanoTime()§ around §RenderTarget#resize§, i.e. CPU
time in the render thread, including the driver's allocation calls). From the fix-7 session:

| Target size | Rebuild time |
|---|---|
| 1600x900 (startup) | 1.02 ms |
| 2560x1440 (after going fullscreen) | 3.39 ms |
| 1600x900 (after returning to windowed) | 0.33 ms |

So it is **not** sub-millisecond at every resolution: it is well under a frame at 1600x900 and around
3 ms - a fifth of a frame at 60 FPS, a full frame at 300 FPS - at 2560x1440. That is why the rebuild is
debounced by 250 ms instead of running on every §resizeDisplay§ call, and why it is worth removing once
the ordering itself is fixed upstream.

## Interventions (what can and cannot undo the drop)

Each was applied after a session had already dropped.

| Intervention | Result | Run |
|---|---|---|
| Reload the shader pack | no recovery | run-reload.log |
| Toggle fullscreen again | no recovery | run-fb2.log |
| Change the window size | no recovery | run-res2.log |
| Rebuild the whole Iris pipeline (`destroyPipeline()` + `preparePipeline()`) | no recovery (202.2 -> 201.3) | run-recreate.log |
| `destroyBuffers()` + `createBuffers(w, h)` on the main target | **recovered 265.1 -> 357.7** | run-rebuild.log |
| `main.resize(w, h)` with the window size unchanged | **recovered 264.3 -> 361.1** | run-resizesame.log |

The last two are the experiment that identified the cause: touching Iris changes nothing, touching
Minecraft's main render target fixes it completely and permanently.

## Stage timings (glFinish, instrumented runs)

Instrumented with `glFinish` around the passes, so absolute FPS in these runs is lower; only the
before/after ratio is meaningful.

| Stage | Before | After |
|---|---|---|
| Iris shadow pass | 0.75 ms | 0.74 ms |
| Iris composite + final | 0.70 ms | 0.71 ms |
| `LevelRenderer.renderLevel` remainder (terrain, entities) | 2.05 ms | 3.07 ms |

Combined with the view-direction experiment (looking at the sky: 470.7 -> 463.2 FPS; looking at the
ground: 384.9 -> 283.8 FPS), the extra cost is proportional to the terrain/entity fragments written into
the g-buffer.

## Checking it by hand (no probe needed)

1. Install 1.21.1 + NeoForge + Sodium + Iris + a shader pack, enter a world, note the FPS.
2. Toggle fullscreen twice.
3. Without the mod: the FPS drops by roughly a quarter and stays there.
4. With the mod: the FPS returns to where it was.

Doing the same on a copy of the instance with `enabled=false` in
`config/iris-fullscreen-fps-fix.properties` gives the two arms of the comparison in a single install.

## Machine-readable data

[ab-results.csv](ab-results.csv) contains every run listed here, including the interventions, with the
name of the log file each row was extracted from.
