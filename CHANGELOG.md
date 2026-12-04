# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), and the project adheres to
[Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [1.0.0] - 2026-12-04

First public release.

### Added

- Workaround for the permanent frame-rate drop that Iris + Sodium show on Minecraft 1.21.1 after
  switching to fullscreen or resizing the window (IrisShaders/Iris#3020).
- Mixin hook on `Minecraft#resizeDisplay` plus a debounced rebuild of the main render target at the
  start of the next frame.
- `config/iris-fullscreen-fps-fix.properties` with `enabled`, `settleMillis` and `verbose`.
- Full analysis of the root cause in English and Chinese under `docs/`, together with the raw A/B
  measurement data.
- GitHub Actions CI build and a tag-driven release workflow.

### Notes

- Client side only; Minecraft 1.21.1 and NeoForge 21.1.x.
- Measured: without the fix 358.5 -> 262.0 FPS after a fullscreen round-trip, with it 366.3 -> 364.9 FPS.
