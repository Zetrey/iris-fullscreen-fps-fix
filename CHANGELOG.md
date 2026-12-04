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
- GitHub Actions CI build and a tag-driven release workflow (the release job checks out the tag it
  publishes, and fails if the tag does not match `mod_version`).
- Rebuild duration is logged, and a failed rebuild disables the workaround for the rest of the session
  instead of retrying every frame.

### Notes

- Client side only; the metadata pins Minecraft to exactly 1.21.1 and NeoForge to `[21.1.0,21.2.0)`.
- Measured: without the fix 358.5 -> 262.0 FPS after a fullscreen round-trip, with it 367.4 -> 366.5 FPS
  (4 runs without, 7 runs with).
