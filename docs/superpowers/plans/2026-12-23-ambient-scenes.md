# Shaped Ambient Scenes Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add eight shaped live backgrounds whose scenes and palette come from Rust.

**Architecture:** `core_themes::ambient_scene(id)` returns a static recipe (rays, dot grid, staves, clouds, sprites, meteors) whose motion is expressed in whole cycles per loop. `android-ffi` mirrors it as UniFFI records. A Kotlin renderer caches unit paths and evaluates the recipe at the current phase.

**Tech Stack:** Rust (`core-themes`, `android-ffi`/UniFFI), Kotlin Compose Canvas.

**Spec:** `docs/superpowers/specs/2026-12-23-ambient-scenes-design.md`

## Global Constraints

- One loop is 22 s; every cycle, wrap, spin and turn count is an integer.
- No new dependencies. New logic in Rust; Kotlin draws.
- Do not edit generated bindings by hand.
- Tests are written and compiled, but run only after the user approves (AGENTS.md §8).

## Review Focus

1. Light theme: white stars and snow would vanish; the highlight tone must contrast with the background.
2. Loop restart: position at phase 0 and 1 must match for every sprite.
3. Wrapping sprites must enter and leave off screen, never pop at an edge.
4. Unknown or old saved ids still fall back as today.
5. Preview cards are wide and short: clouds must still cover the full width.

### Task 1: Rust scenes and palette

**Files:** Create `rust/crates/core-themes/src/ambient.rs`, `rust/crates/android-ffi/src/ambient.rs`; modify both `lib.rs`.

**Interfaces (produces):** `ambient_scene(style_id: &str) -> Option<AmbientScene>`, `ambient_palette(primary: u32, secondary: u32, background: u32) -> AmbientPalette`; the same names exported over FFI with `Ffi` types.

- [x] Write both modules with unit tests: `every_scene_id_resolves`, `unknown_id_is_none`, `sprites_wrap_off_screen`, `scenes_stay_translucent`, `highlight_contrasts_on_light_and_dark`.
- [x] `cargo check`, `cargo clippy`, `cargo fmt --check`, `cargo test --no-run` on both crates.

### Task 2: Kotlin renderer and picker

**Files:** Create `ui/components/AmbientSceneRenderer.kt`; modify `AmbientBackdrop.kt`, `CustomizationScreen.kt`, generated bindings (regenerate).

- [x] Add the eight enum entries; draw them through the renderer inside `AmbientBackdropLayer`.
- [x] Read the preview phase in the draw phase, so 20 previews do not recompose every frame.
- [x] Fix the loop jumps and the settings text.

### Task 3: Verify

- [x] `cargo ndk` release build, `assembleDebug`, install, screenshot all eight in the emulator in a dark and a light theme.
