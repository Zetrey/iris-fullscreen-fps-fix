# Third-party components and licenses

This project is released under the **MIT license** (see [../LICENSE](../LICENSE)).

## What the published jar contains

```
META-INF/MANIFEST.MF
META-INF/neoforge.mods.toml
irisfullscreenfpsfix.mixins.json
io/github/zetrey/irisfullscreenfpsfix/*.class          (3 classes, written for this project)
```

No third-party source code, binary or asset is bundled. There is no jar-in-jar content, no shaded
library and no copied snippet: the whole mod is fewer than 200 lines under `src/main/java`.

## Build-time components (not redistributed)

| Component | License | How it is used |
|---|---|---|
| Minecraft 1.21.1 | All Rights Reserved (Mojang) | Compile-time API only. No Minecraft code, asset or class is redistributed. The jar only references class names at runtime. |
| [NeoForge](https://github.com/neoforged/NeoForge) 21.1.219 | LGPL-2.1-only | Compile-time API and the runtime it is loaded by. Never bundled. |
| [ModDevGradle](https://github.com/neoforged/ModDevGradle) 2.0.149 | LGPL-2.1-only | Gradle plugin used to resolve the Minecraft/NeoForge artifacts. Never bundled. |
| [SpongePowered Mixin](https://github.com/SpongePowered/Mixin) 0.8.x | MIT | Annotation processor / runtime injected by NeoForge. Never bundled. |
| [Gradle Wrapper](https://github.com/gradle/gradle) 8.14.3 | Apache-2.0 | `gradle/wrapper/gradle-wrapper.jar` is committed, as is standard for Gradle projects. |

## Test-environment components (not redistributed)

These were installed in a throwaway test instance to reproduce and measure the bug. They are **not**
part of this repository or its releases.

| Component | License |
|---|---|
| [Sodium](https://github.com/CaffeineMC/sodium) 0.8.13 | LGPL-3.0-only |
| [Iris](https://github.com/IrisShaders/Iris) 1.8.14-beta.1 | LGPL-3.0-only |
| BSL Shaders v10.1.8 | The shader pack ships its own terms; not redistributed here. |

## GitHub Actions used by CI

| Action | License |
|---|---|
| [actions/checkout](https://github.com/actions/checkout) | MIT |
| [actions/setup-java](https://github.com/actions/setup-java) | MIT |
| [actions/upload-artifact](https://github.com/actions/upload-artifact) | MIT |
| [gradle/actions](https://github.com/gradle/actions) | Apache-2.0 |

## Result of the audit

- No GPL / AGPL / SSPL code is linked, copied or required at runtime.
- The only copyleft components (NeoForge, ModDevGradle, Sodium, Iris) are used as dependencies or as a
  test environment; none of them is redistributed in this repository or in the released jar.
- Everything in `src/` was written for this project. The design of the workaround is described in
  [analysis.md](analysis.md) so that it can be reimplemented independently upstream.
