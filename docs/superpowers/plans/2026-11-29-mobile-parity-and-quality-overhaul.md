# Mobile Parity & Quality Overhaul Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Bring `projekt_b-d` (`plasmawave`) up to modern mobile music-player quality (official Deezer mobile parity) across playback reliability, home discovery, artist/album navigation, library/playlist management, and search/offline UX.

**Architecture:** All business logic, API aggregation, caching, and sorting live in the Rust workspace (`provider-deezer`, `core-storage`, `core-library`, `android-ffi`) behind UniFFI, while Kotlin (`Jetpack Compose` + `Media3`) remains a thin, responsive UI and platform-playback layer. Every network-backed feature uses SQLite caching with TTL so cold starts and scrolling stay 60/120 FPS.

**Tech Stack:** Rust (`reqwest`, `tokio`, `rusqlite`, `serde`, `uniffi 0.28.3`), Kotlin (`Jetpack Compose`, `Material 3`, `Media3 ExoPlayer`, `Coil`).

## Global Constraints

- Do not block the Android Main Thread with SQLite, JSON, or network FFI calls; run all `PlasmaWaveCore` I/O on `Dispatchers.IO`.
- Keep all `ArtworkImage` calls sized with `sizeHint` to prevent full-resolution bitmap decoding in lists.
- Never run `CompositingStrategy.Offscreen` on full-screen animated layers (`AmbientBackdrop`).
- Keep `cargo test --workspace`, `cargo ndk -t arm64-v8a -t x86_64`, and `./gradlew :app:assembleDebug` green after every task.

## Review Focus

- **Offline playback:** Playing a downloaded track while airplane mode / offline is enabled must resolve to the local file immediately without waiting for `media.deezer.com` timeouts.
- **Empty / unauthenticated states:** Opening Home Discovery, Artist Detail, or Library when Deezer is disconnected or rate-limited must show cached data or a clear retry state without crashing.
- **Large playlists (1,000+ tracks):** Opening, searching, sorting, and downloading a 1,500-track playlist must not freeze the UI or drop tracks beyond index 300.
- **Scroll performance:** Scrolling HomeScreen and SearchScreen with 120Hz enabled must not trigger per-frame offscreen GPU copies or full-screen recompositions.
- **Navigation back stack:** Navigating `Home -> ArtistDetail -> AlbumDetail -> PlaylistDetail` and pressing system Back must pop cleanly one level at a time.

---

### Task 1: Offline-First Playback & MiniPlayer Polish

**Files:**
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/player/PlaybackManager.kt`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/deezer/DeezerDataSource.kt`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/components/MiniPlayer.kt`

**Interfaces:**
- Consumes: `DownloadStorage.findOfflineUri(...)`
- Produces: Instant local URI resolution before network fallback; horizontal swipe gesture on `MiniPlayer` (`onSkipNext`, `onSkipPrevious`).

- [ ] **Step 1: Add unit test for offline-first URI selection in `PlaybackManager` / `DownloadStorage`**
  Verify that when a track has a valid local/downloaded URI, `DeezerDataSource` / `PlaybackManager` selects the local URI without calling `DeezerSession.resolve`.
- [ ] **Step 2: Run existing player unit tests**
  Run: `(cd plasmawave/android && JAVA_HOME=/home/asedwa/Android/jdk-17 ANDROID_HOME=/home/asedwa/Android/Sdk ./gradlew :app:testDebugUnitTest --tests "org.kde.plasmawave.player.*")`
  Expected: PASS
- [ ] **Step 3: Implement offline-first media source resolution in `PlaybackManager.kt` & `DeezerDataSource.kt`**
  Check `DownloadStorage` local file availability first; only invoke `session.resolve(...)` when no valid local file exists.
- [ ] **Step 4: Add horizontal swipe-to-skip gesture to `MiniPlayer.kt`**
  Use `pointerInput` horizontal drag threshold (`> 72.dp`) to call `onSkipNext()` / `onSkipPrevious()` with subtle translation feedback.
- [ ] **Step 5: Build & verify**
  Run: `(cd plasmawave/android && JAVA_HOME=/home/asedwa/Android/jdk-17 ANDROID_HOME=/home/asedwa/Android/Sdk ./gradlew :app:assembleDebug)`
  Expected: `BUILD SUCCESSFUL`
- [ ] **Step 6: Commit**
  ```bash
  git -C plasmawave add -A && git -C plasmawave commit -m "Çevrimdışı öncelikli oynatma ve MiniPlayer kaydırma hareketi eklendi"
  ```

---

### Task 2: Real Home Discovery Feed (Charts, Albums, Editorial Playlists in Rust)

**Files:**
- Modify: `plasmawave/rust/crates/provider-deezer/src/api.rs`
- Modify: `plasmawave/rust/crates/android-ffi/src/lib.rs`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/MainViewModel.kt`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/screens/HomeScreen.kt`

**Interfaces:**
- Produces:
  - Rust `DeezerClient::chart_albums(page)` & `DeezerClient::chart_playlists(page)`
  - UniFFI `FfiHomeDiscoveryFeed { chart_tracks, chart_albums, chart_playlists }`
  - `PlasmaWaveCore::get_home_discovery_feed(force_refresh: bool) -> FfiResult<FfiHomeDiscoveryFeed>` (cached in SQLite `app_kv_store` with 30-min TTL)

- [ ] **Step 1: Write failing Rust test in `provider-deezer/src/api.rs`**
  Test `chart_albums` and `chart_playlists` JSON mapping with `wiremock`.
- [ ] **Step 2: Run test to verify it fails**
  Run: `cargo test --manifest-path plasmawave/rust/Cargo.toml -p provider-deezer chart_`
  Expected: FAIL (`chart_albums` / `chart_playlists` not defined).
- [ ] **Step 3: Implement `chart_albums`, `chart_playlists`, and `get_home_discovery_feed` with SQLite TTL cache**
  Add endpoints `/chart/0/albums` and `/chart/0/playlists` in `provider-deezer/src/api.rs`; expose `get_home_discovery_feed` in `android-ffi/src/lib.rs` backed by `app_kv_store` TTL cache.
- [ ] **Step 4: Run Rust tests & regenerate UniFFI bindings**
  Run: `cargo test --manifest-path plasmawave/rust/Cargo.toml -p provider-deezer && (cd plasmawave/rust && cargo build -p android-ffi && cargo run -p android-ffi --bin uniffi-bindgen -- generate --library target/debug/libplasmawave_core.so --language kotlin --out-dir ../android/app/src/main/java)`
  Expected: PASS
- [ ] **Step 5: Render Discovery carousels in `HomeScreen.kt` (`Trend Şarkılar`, `Öne Çıkan Listeler`, `Popüler Albümler`)**
  Pass `sizeHint` on all card `ArtworkImage`s and keep `MainViewModel` loading off Main Thread.
- [ ] **Step 6: Build `cargo ndk` + `assembleDebug` and commit**
  ```bash
  (cd plasmawave/rust && cargo ndk -t arm64-v8a -t x86_64 -o ../android/app/src/main/jniLibs build -p android-ffi --release --locked)
  (cd plasmawave/android && JAVA_HOME=/home/asedwa/Android/jdk-17 ANDROID_HOME=/home/asedwa/Android/Sdk ./gradlew :app:assembleDebug)
  git -C plasmawave add -A && git -C plasmawave commit -m "Ana sayfa için Rust tabanlı Deezer keşif akışı (listeler, albümler, trendler) eklendi"
  ```

---

### Task 3: Dedicated Artist & Album Detail Screens

**Files:**
- Modify: `plasmawave/rust/crates/provider-deezer/src/api.rs`
- Modify: `plasmawave/rust/crates/android-ffi/src/lib.rs`
- Create: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/screens/ArtistDetailScreen.kt`
- Create: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/screens/AlbumDetailScreen.kt`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/MainActivity.kt`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/screens/SearchScreen.kt`

**Interfaces:**
- Produces:
  - `SubScreen.ArtistDetail(artistName: String, artistId: String?)`
  - `SubScreen.AlbumDetail(albumId: String, albumTitle: String)`
  - `PlasmaWaveCore::get_artist_detail_bundle(artist_id_or_name: String) -> FfiResult<FfiArtistBundle>`
  - `PlasmaWaveCore::get_album_tracks(album_id: String) -> FfiResult<Vec<FfiTrack>>`

- [ ] **Step 1: Write Rust test for `get_artist_detail_bundle` fallback (lookup by name -> top tracks + albums)**
- [ ] **Step 2: Run test to verify failure**
- [ ] **Step 3: Implement `get_artist_detail_bundle` and `get_album_tracks` in `provider-deezer` & `android-ffi`**
- [ ] **Step 4: Build `ArtistDetailScreen.kt` & `AlbumDetailScreen.kt` and wire navigation in `MainActivity.kt`, `SearchScreen.kt`, `FullPlayerSheet.kt`**
  Clicking an artist or album opens the rich detail screen (hero artwork, play all, shuffle, top tracks, discography) instead of redirecting to `SearchScreen`.
- [ ] **Step 5: Build `cargo ndk` + `assembleDebug` and commit**

---

### Task 4: Library Tabs (Artists / Albums) & Local Playlist Drag-Reorder

**Files:**
- Modify: `plasmawave/rust/crates/android-ffi/src/lib.rs`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/screens/LibraryScreen.kt`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/screens/PlaylistDetailScreen.kt`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/MainViewModel.kt`

**Interfaces:**
- Consumes: Existing `LibraryService::move_in_playlist` in Rust `core-library`.
- Produces:
  - `PlasmaWaveCore::group_library_artists_and_albums(tracks: Vec<FfiTrack>) -> FfiLibraryGrouped`
  - `PlasmaWaveCore::move_playlist_track(playlist_id: String, from: u32, to: u32) -> FfiResult<()>`

- [ ] **Step 1: Add Rust unit test for `group_library_artists_and_albums` and `move_playlist_track`**
- [ ] **Step 2: Implement in `android-ffi/src/lib.rs` and regenerate UniFFI bindings**
- [ ] **Step 3: Add `Sanatçılar` and `Albümler` filter tabs to `LibraryScreen.kt` + move up/down/reorder controls for local playlists in `PlaylistDetailScreen.kt`**
- [ ] **Step 4: Build & verify (`cargo test --workspace`, `cargo ndk`, `assembleDebug`) and commit**

---

### Task 5: Search History, Unified Filters & End-to-End Verification

**Files:**
- Modify: `plasmawave/rust/crates/core-storage/src/user_data_repo.rs`
- Modify: `plasmawave/rust/crates/android-ffi/src/lib.rs`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/screens/SearchScreen.kt`

**Interfaces:**
- Produces:
  - `PlasmaWaveCore::get_search_history() -> FfiResult<Vec<String>>`
  - `PlasmaWaveCore::record_search_query(query: String) -> FfiResult<()>`
  - `PlasmaWaveCore::clear_search_history() -> FfiResult<()>`

- [ ] **Step 1: Write Rust test in `core-storage` for bounded search history (max 15 recent queries in `app_kv_store`)**
- [ ] **Step 2: Implement and expose via `android-ffi`**
- [ ] **Step 3: Wire recent search chips + clickable Artist/Album/Playlist navigation into `SearchScreen.kt`**
- [ ] **Step 4: Full verification (`cargo test --workspace`, `cargo ndk`, `assembleDebug`, install on physical phone / emulator) and commit**
