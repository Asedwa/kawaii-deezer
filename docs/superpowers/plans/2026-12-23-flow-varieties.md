# Flow Varieties Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Start Flow in any Deezer mood or genre through one of three pickers chosen in settings, and keep it playing.

**Architecture:** Rust builds and parses the GraphQL calls, caches the list, and owns the Flow session beside the queue. Kotlin exchanges the session cookie for a short-lived token, sends the requests, and draws the pickers. The queue snapshot carries the playing variety, so the UI has one source of truth.

**Tech Stack:** Rust, UniFFI 0.28.3, Kotlin, Jetpack Compose, OkHttp, Media3.

**Spec:** `docs/superpowers/specs/2026-12-23-flow-varieties-design.md`

## Global Constraints

- `flow_picker_style`: key `ui.flow_picker_style`; `SHEET` (default), `WHEEL`, `INLINE`; unknown values become `SHEET`.
- `flow_last_variety`: key `ui.flow_last_variety`; default `mix`.
- Refill at 5 or fewer remaining tracks; stop after 2 batches without a new track until the next track change; none while repeat-one or repeat-all is on.
- Wheel: at most 10 items per disc, targets of at least 48 dp, no opening animation when the system disables animations.
- Failure message: "Mutlu Flow yüklenemedi. Yeniden dene." Empty list: "Çeşitler yüklenemedi" with "Yeniden dene".
- Cookie and token stay in Kotlin memory or Keystore storage and are never logged or passed to Rust.
- No `unwrap`, `expect` or `panic!` on production paths. Generated bindings are never edited by hand.
- UI text Turkish, code and comments English, commit messages Turkish. No push.

## Decisions made while planning

- The variety list is cached as JSON under one key in the settings table. It is about 30 short rows, so it needs no
  schema migration. Owner and list are written together.
- `flow_last_variety` is not part of `FfiSettings`. Kotlin writes that record back whole, so a stale copy would undo it.
- `Karışık` (`mix`) is always the first list entry, added by Rust. A list with one entry means nothing was loaded.
- An earlier unfinished attempt (2026-12-21, uncommitted in the main checkout) is the origin of the parser in Task 1.

## Review Focus

- The person starts another song while a variety is loading: the later choice stays. (Task 5)
- The person signs out while the list or a refill is loading: no list, session or tracks appear afterwards. (Tasks 3, 5)
- Deezer answers with an expired-token error inside HTTP 200: one silent renewal, then a normal result. (Task 4)
- The queue is replaced while a refill is in flight: the late tracks are dropped. (Task 3)
- The saved last variety is gone from Deezer's list: the play button starts "Karışık". (Task 3)

---

### Task 1: Requests and parsing

**Files:** Create `rust/crates/provider-deezer/src/flow.rs`; modify `rust/crates/provider-deezer/src/lib.rs`. Tests inline.

**Interfaces — produces:**
- `MIX_VARIETY_ID: &str = "mix"`, `enum FlowVarietyKind { Mix, Mood, Genre }`
- `struct FlowVariety { id, kind, title, icon_key }` (serde), `FlowVariety::mix()`
- `list_request(cursor: &FlowListCursor) -> Value`, `parse_list(raw: &str) -> DomainResult<FlowListPage>`
- `tracks_request(id: &str) -> DomainResult<Value>`, `parse_tracks(raw: &str) -> DomainResult<Vec<Track>>`

- [ ] Write tests: Deezer order and mood/genre split; `flow_config:happy` becomes "Mutlu" with icon `happy`; unknown id keeps Deezer's title with icon `flow`; duplicates dropped; next-page cursors read; GraphQL error without data is an error that never echoes the response; tracks skip non-numeric ids, use MAIN artists, reject non-Deezer cover hosts; invalid variety ids rejected.
- [ ] Run `cargo test -p provider-deezer flow`, see it fail, implement, see it pass.

### Task 2: Settings

**Files:** Modify `rust/crates/core-settings/src/lib.rs`.

**Interfaces — produces:** `FLOW_PICKER_STYLES`, `normalize_flow_picker_style(&str) -> &'static str`, `Settings.flow_picker_style: String`, `Settings.flow_last_variety: String`.

- [ ] Write tests: defaults `SHEET` and `mix`; both survive save and reload; stored `"??"` loads as `SHEET`; blank last variety loads as `mix`.
- [ ] Fail, implement, pass: `cargo test -p core-settings`.

### Task 3: Flow session and bridge

**Files:** Create `rust/crates/android-ffi/src/flow.rs`; modify `rust/crates/android-ffi/src/lib.rs`; regenerate the bindings.

**Interfaces — produces (UniFFI):**
- `FfiFlowVariety { id, kind, title, icon_key }`, `FfiFlowRefill { session_id: u64, variety_id }`, `FfiFlowRefillResult { appended: u32, fetch_again: bool }`
- `DeezerGwTransport::graphql(body_json) -> Result<String, FfiError>`
- `get_flow_varieties()`, `refresh_flow_varieties(transport)`, `clear_flow_varieties()`, `get_last_flow_variety()`
- `fetch_flow_tracks(variety_id, transport)`, `queue_replace_with_flow(variety_id, tracks)`
- `begin_flow_refill() -> Option<FfiFlowRefill>`, `finish_flow_refill(session_id, tracks)`, `cancel_flow_refill(session_id)`
- `FfiQueueSnapshot.flow: Option<FfiFlowVariety>` (default none), `FfiSettings.flow_picker_style`

- [ ] Write tests for the session rules in `flow.rs`: due at 5, not at 6; not while repeating; one at a time; duplicate-only batch asks once more, then stalls until the current entry changes; failure stalls the same way.
- [ ] Write tests on the core: cache survives failed and empty refresh; another account's cache is dropped; sign-out clears list and session; `queue_replace` ends Flow, `queue_add` and `queue_play_next` do not; late refill for an old session appends nothing; last variety remembered and falls back to `mix`; `update_settings` keeps the last variety; empty Flow batch leaves the queue alone.
- [ ] Fail, implement, pass: `cargo test -p android-ffi`; then regenerate bindings.

### Task 4: Token and GraphQL transport

**Files:** Create `android/app/src/main/java/com/asedwa/kawaiideezer/deezer/DeezerPipe.kt`; modify `DeezerGateway.kt`, `DeezerSession.kt`. Test: `android/app/src/test/java/com/asedwa/kawaiideezer/deezer/DeezerPipeTest.kt`.

**Interfaces — produces:** `DeezerPipe(arl, http, nowMs).query(body: String): String`; `DeezerGateway.graphql(body)`; `DeezerSession.flowTracks(varietyId): List<FfiTrack>`.

- [ ] Write tests: token reused until 30 s before `exp`; `JwtTokenInvalidError` in HTTP 200 and HTTP 401 each renew once; a second rejection fails; cookie goes only to `auth.deezer.com`, bearer only to `pipe.deezer.com`; error messages contain neither.
- [ ] Fail, implement, pass: `./gradlew :app:testDebugUnitTest`.

### Task 5: Playback, view model, and the live check

**Files:** Modify `player/PlaybackManager.kt`, `ui/MainViewModel.kt`.

**Interfaces — produces:** `PlaybackManager.playFlow(varietyId, tracks, expectedReplacement): Boolean`, `PlaybackManager.queueReplacementCount`; `FlowPickerState(varieties, lastVariety, loadingId, refreshing, loadFailed)`; `MainViewModel.startFlow(variety: FfiFlowVariety? = null)`, `openFlowPicker()`, `closeFlowPicker()`, `ensureFlowVarieties()`, `setFlowPickerStyle(style)`.

- [ ] Implement; refill runs from `applySnapshot` and Rust decides whether it is due.
- [ ] **Gate:** build, install, and confirm on the emulator's signed-in app that the list and one variety's tracks load. If Deezer refuses, stop and report.

### Task 6: Pickers and entry points

**Files:** Create `ui/components/FlowVarietyVisuals.kt`, `FlowSheetPicker.kt`, `FlowWheelPicker.kt`, `FlowInlineRail.kt`; modify `MainActivity.kt`, `HomeScreen.kt`, `LibraryScreen.kt`, `FullPlayerSheet.kt`, `CustomizationScreen.kt`. Test: `ui/FlowPickerTest.kt`.

- [ ] Write tests: disc split (10 → 1 disc, 11 → 2, 0 → 0) and `FlowPickerStyle.fromId("??") == SHEET`.
- [ ] Implement sheet, wheel and rails over the one state; home row or rails; player pill or rail under the unchanged header; quick access and library menu item; settings section above "Deezer Flow Konumları".
- [ ] Look at every surface on the emulator in modern and legacy mode, portrait and landscape.

### Task 7: Finish

- [ ] Update `STATUS.md`. Run `cargo fmt --check`, `cargo clippy`, `cargo test`, the native build, unit tests, `assembleDebug`.
- [ ] `./gradlew :app:installDebug`, read the diff, commit locally.
