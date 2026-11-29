# Home Widgets Redesign Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Redesign all home screen widgets from scratch with a modern, compact, music-first Bento visual language, move widget data/selection logic into Rust, isolate `StateFlow` subscriptions per widget for 120 FPS smoothness, and add a Rust-backed Deezer Trending Charts widget.

**Architecture:** Extract widget rendering out of the 3,200-line `HomeScreen.kt` into a dedicated `HomeWidgets.kt` using a unified `PlasmaWidgetSurface` shell. Each widget subscribes only to its own state slice to eliminate full-screen recompositions. Rust (`core-settings`, `provider-deezer`, `android-ffi`) owns widget catalog definitions, trending chart caching, mood-mix filtering, lucky-pick selection, and listening summary formatting.

**Tech Stack:** Rust (`core-settings`, `provider-deezer`, `core-storage`, `android-ffi`), Kotlin (`Jetpack Compose`, `Material 3`, `Coil`).

## Global Constraints

- Never collect high-frequency or unrelated `StateFlow`s at the `HomeScreen` root; keep widget state local to each widget composable.
- Every `ArtworkImage` inside widgets must pass an explicit `sizeHint`.
- Preserve existing user widget layouts (`home_layout` in SQLite) and backward compatibility with all existing `widget_*` kinds.
- Verify with `cargo test --workspace`, `cargo ndk -t arm64-v8a -t x86_64`, and `./gradlew :app:assembleDebug`.

---

### Task 1: Rust Widget Catalog & Data Helpers (`widget_trending_charts`, Mood Mix, Lucky Pick, Summary)

**Files:**
- Modify: `plasmawave/rust/crates/core-settings/src/home_layout.rs`
- Modify: `plasmawave/rust/crates/android-ffi/src/lib.rs`

**Interfaces:**
- Produces:
  - New catalog entry `widget_trending_charts` in `home_widget_catalog()`
  - `PlasmaWaveCore::get_trending_chart_tracks(force_refresh: bool) -> FfiResult<Vec<FfiTrack>>` (30-min SQLite TTL cache in `app_kv_store`)
  - `PlasmaWaveCore::filter_mood_mix_tracks(tracks: Vec<FfiTrack>, mood_id: String, limit: u32) -> Vec<FfiTrack>`
  - `PlasmaWaveCore::pick_lucky_track(tracks: Vec<FfiTrack>, seed: u64) -> Option<FfiTrack>`

- [ ] **Step 1: Write failing Rust tests in `core-settings/src/home_layout.rs` and `android-ffi/src/lib.rs`**
  Verify `canonical_home_widget_kind("widget_trending_charts")` and `filter_mood_mix_tracks` deterministic behavior.
- [ ] **Step 2: Run tests to verify failure**
  Run: `cargo test --manifest-path plasmawave/rust/Cargo.toml -p core-settings`
- [ ] **Step 3: Implement `widget_trending_charts` catalog entry + Rust FFI helpers (`get_trending_chart_tracks`, `filter_mood_mix_tracks`, `pick_lucky_track`)**
- [ ] **Step 4: Run `cargo test --workspace` and regenerate `plasmawave_core.kt` via `uniffi-bindgen`**
  Expected: PASS
- [ ] **Step 5: Commit**
  ```bash
  git -C plasmawave add -A && git -C plasmawave commit -m "Widget kataloğu ve veri yardımcıları Rust'a eklendi"
  ```

---

### Task 2: Unified `PlasmaWidgetSurface` & Modern Bento Widget System (`HomeWidgets.kt`)

**Files:**
- Create: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/components/HomeWidgets.kt`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/screens/HomeScreen.kt`

**Interfaces:**
- Produces:
  - `PlasmaWidgetSurface` (unified rounded surface, subtle gradient/border support for `GLASS`/`ACCENT`/`MINIMAL`, compact vs normal vs expanded spacing, crisp icon badge + single-line header)
  - Redesigned widgets in `HomeWidgets.kt`:
    - `TrendingChartsWidgetCard` (horizontal artwork cards with rank badge + instant play)
    - `StatsWidgetCard` (podium/ranked compact tracks with play count pill)
    - `QuickArtistWidgetCard` (circular artist avatars with accent ring)
    - `RecentTracksWidgetCard` (horizontal cover strip with quick play overlay)
    - `LuckyPickWidgetCard` (sleek mini-player-style card with artwork, play button, and shuffle/reroll icon)
    - `MoodMixWidgetCard` (scrollable mood pills + instant mix launch)
    - `SleepTimerWidgetCard` (compact pill presets `15d / 30d / 45d / Son` + live countdown badge)
    - `QuickThemeWidgetCard` (color-swatch pill strip for instant 1-tap theme switching)
    - `ListeningSummaryWidgetCard` (3-metric bento row: Süre / Şarkı / Dinlenme)

- [ ] **Step 1: Create `HomeWidgets.kt` with `PlasmaWidgetSurface` and all redesigned widgets**
  Keep all `ArtworkImage`s sized with `sizeHint` and collect widget-specific `StateFlow`s inside each widget leaf.
- [ ] **Step 2: Wire `HomeScreen.kt` to `HomeWidgets.kt` and remove old inline widget implementations**
- [ ] **Step 3: Build & verify (`cargo ndk` + `./gradlew :app:assembleDebug`)**
  Expected: `BUILD SUCCESSFUL`
- [ ] **Step 4: Commit**
  ```bash
  git -C plasmawave add -A && git -C plasmawave commit -m "Ana sayfa widget'ları modern Bento tasarımıyla HomeWidgets.kt içinde yenilendi"
  ```

---

### Task 3: End-to-End Verification & Device/Private Release

- [ ] **Step 1: Run `cargo test --workspace`**
- [ ] **Step 2: Build `cargo ndk -t arm64-v8a -t x86_64` and `assembleDebug` / `assembleRelease`**
- [ ] **Step 3: Install on connected device (`adb`) or upload test APK to `Asedwa/projekt_b-d-private` if requested**
