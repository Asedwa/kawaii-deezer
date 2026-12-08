# Separate Downloads From Device Music Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Tracks downloaded by the app appear only under "İndirilenler", and music that was already on the device appears only under "Bu cihaz" (`LOCAL_DEVICE_MUSIC_ID`).

**Architecture:**
- **Root cause.** `DownloadWorker` writes into MediaStore under `Music/KawaiiDeezer/`, and `MainViewModel.scanDeviceMusic` imports every `IS_MUSIC` row, so downloads also land in the device list.
- **Reverse leak.** `DownloadStorage.loadAllDownloadedTracks` treats any MediaStore file whose name contains brackets (`%[%]%.%`) as a download. That pulls device files such as `Song [Live].mp3` into "İndirilenler".
- **Fix: one Rust rule.** `provider_local::classify_local_media(relative_path, file_name)` decides whether a file is an app download or device music. Both sides use it: `LocalProvider::sync` skips app downloads, and Kotlin's download listing keeps only app downloads.
- **Cleanup is automatic.** Rows indexed under the old behaviour drop out on the next scan, because `sync` already removes `content://` ids it did not see.

**Tech Stack:**
- Rust: `provider-local`, `android-ffi` (UniFFI).
- Kotlin: `MainViewModel`, `DownloadStorage`, MediaStore.

**Spec:** User request (2026-12-08): "Cihazda önceden yüklü olan müzikler ve yeni indirdiklerimiz birbirine karışıyor."

## Global Constraints

- Download root folders:
  - Current: `Music/KawaiiDeezer/` (from `DownloadWorker.kt:309-311`; playlist subfolders allowed, max depth 2).
  - Legacy, from the old app name: `Music/PlasmaWave/` (referenced at `DownloadWorker.kt:126`). Also counts as an app download.
- Download file names end in `[<digits>].<ext>` (`DownloadStorage.bracketIdRegex = \[(\d+)\]`).
- `minSdk = 26`. Where the path comes from:
  - API 29+: `MediaStore.Audio.Media.RELATIVE_PATH`, e.g. `Music/KawaiiDeezer/Rock/`.
  - API 26-28: the deprecated `MediaStore.Audio.Media.DATA` absolute path, e.g. `/storage/emulated/0/Music/KawaiiDeezer/x.flac`.
- Classification is Rust-only (AGENTS.md §1-2). Kotlin only reads the columns and calls the exported function.
- Do not change the on-disk download location, file naming or `downloads.db`. No data migration.
- AGENTS.md §8/§12 apply to every task:
  - Ask once, at plan start, which test commands may run.
  - Run `cargo check`, `cargo fmt --check` and `cargo clippy` on the touched crates.
  - Rebuild the native libs with `cargo ndk`, then run `assembleDebug`.
  - Run `GRAPHIFY_BACKEND=none graphify update .`.
  - Add a "Done" line to `STATUS.md`.
  - Make one Turkish commit, then `installDebug` on the emulator.

## Classification rule (decided here)

`classify_local_media(relative_path: Option<&str>, file_name: Option<&str>) -> LocalMediaSource`:

1. **Normalize the path.** Replace `\` with `/`, lowercase it, and strip a leading prefix up to and including `/0/` or `/storage/<vol>/` so absolute `DATA` paths compare like `RELATIVE_PATH`. Wrap the result in `/` on both sides.
2. **If the normalized path contains `/music/kawaiideezer/` or `/music/plasmawave/`**, return `AppDownload`.
3. **If a path was given but did not match**, return `Device`. The path is authoritative: a bracket-id name outside our folders is a device file.
4. **If the path is `None` or blank**, return `AppDownload` only if `file_name` matches `\[\d+\]\.[A-Za-z0-9]{1,5}$`. Otherwise return `Device`.

## Review Focus

1. **A device file with brackets in its name.** Example: `Artist - Song [Live].mp3` in `Music/`. It must stay in "Bu cihaz" and must not appear in "İndirilenler" (Task 1 test `bracketed_device_file_is_device`; Task 3 filter).
2. **Downloads already indexed as device music before this fix.** After one scan they must disappear from "Bu cihaz", and the scan must not delete the files or the download records (Task 1 test `sync_drops_previously_indexed_downloads`).
3. **Path case and the legacy folder.** `Music/kawaiideezer/`, `MUSIC/KawaiiDeezer/`, and old `Music/PlasmaWave/` downloads all count as downloads (Task 1 test `download_folders_case_insensitive_and_legacy`).
4. **API 26-28 absolute `DATA` paths and a missing path column.** Both must classify correctly (Task 1 tests `absolute_data_path_is_normalized`, `no_path_falls_back_to_file_name`).
5. **A folder whose name merely contains ours.** `Music/KawaiiDeezerBackup/` or `Downloads/Music/KawaiiDeezer.txt` must stay `Device`. The segment match needs the trailing `/` (Task 1 test `similar_folder_name_is_device`).

---

### Task 1: Rust classifier and sync filtering

**Files:**
- Create: `rust/crates/provider-local/src/source.rs`
- Modify: `rust/crates/provider-local/src/lib.rs` (`LocalTrackInput` lines 21-30, `LocalSyncStats` lines 71-77, `sync` lines 119-164, tests module line 296+)

**Interfaces:**
- Produces:
  - `pub enum LocalMediaSource { Device, AppDownload }`, deriving `Debug, Clone, Copy, PartialEq, Eq`.
  - `pub fn classify_local_media(relative_path: Option<&str>, file_name: Option<&str>) -> LocalMediaSource`.
  - Both are re-exported from `provider_local`.
- Produces: `LocalTrackInput.relative_path: Option<String>`.
  - Add it with `#[serde(default)]`.
  - Every existing struct literal gets `relative_path: None`, both in `provider-local` tests and in `android-ffi/src/lib.rs` (`ingest_local_tracks`).
- Produces: `LocalSyncStats.skipped_downloads: u32`.

- [ ] **Step 1: Write the failing tests** in `source.rs` `#[cfg(test)] mod tests`:

```rust
use LocalMediaSource::*;
#[test] fn download_folders_case_insensitive_and_legacy() {
    assert_eq!(classify_local_media(Some("Music/KawaiiDeezer/"), Some("a [1].flac")), AppDownload);
    assert_eq!(classify_local_media(Some("MUSIC/kawaiideezer/Rock/"), Some("a.flac")), AppDownload);
    assert_eq!(classify_local_media(Some("Music/PlasmaWave/"), Some("a.mp3")), AppDownload);
}
#[test] fn bracketed_device_file_is_device() {
    assert_eq!(classify_local_media(Some("Music/"), Some("Artist - Song [Live].mp3")), Device);
    assert_eq!(classify_local_media(Some("Download/"), Some("x [123].mp3")), Device);
}
#[test] fn absolute_data_path_is_normalized() {
    assert_eq!(classify_local_media(Some("/storage/emulated/0/Music/KawaiiDeezer/x [5].flac"), None), AppDownload);
    assert_eq!(classify_local_media(Some("/storage/1A2B-3C4D/Music/song.mp3"), None), Device);
}
#[test] fn no_path_falls_back_to_file_name() {
    assert_eq!(classify_local_media(None, Some("A - B [3135556].flac")), AppDownload);
    assert_eq!(classify_local_media(Some("  "), Some("A - B [Live].flac")), Device);
    assert_eq!(classify_local_media(None, None), Device);
}
#[test] fn similar_folder_name_is_device() {
    assert_eq!(classify_local_media(Some("Music/KawaiiDeezerBackup/"), Some("a [1].mp3")), Device);
}
```

  In `lib.rs` tests, add `sync_drops_previously_indexed_downloads`:
  - First sync two `content://media/external/audio/media/{1,2}` inputs with `relative_path: None` and plain names. Expect `stats.added == 2`.
  - Then sync the same two, but input 2 now has `relative_path: Some("Music/KawaiiDeezer/")`.
  - Expect:
    - `removed_ids == [id of 2]`
    - `stats.skipped_downloads == 1`
    - `stats.total == 1`
    - `provider.all().len() == 1`

  Also extend `sync_diffs_filters_short_and_preserves_file_tracks`: an app-download input must not count as added.

- [ ] **Step 2: Run the tests and confirm they fail.**
  - Run: `cd rust && cargo test -p provider-local` (only if approved at plan start).
  - Expected: compile error, because `classify_local_media` / `relative_path` are unresolved.

- [ ] **Step 3: Implement.**
  - Implement `classify_local_media` per the "Classification rule" section.
    - Use plain string ops, no new dependency.
    - The file-name check walks back from the extension; no `regex` crate unless the crate already depends on it.
  - In `LocalProvider::sync`, run the check before the short-duration filter:

    ```rust
    if classify_local_media(input.relative_path.as_deref(), input.file_name.as_deref()) == LocalMediaSource::AppDownload {
        stats.skipped_downloads += 1;
        continue;
    }
    ```

  - `upsert` stays unfiltered. It is a manual-import path.

- [ ] **Step 4: Run the tests and confirm they pass.**
  - Run: `cd rust && cargo test -p provider-local`.
  - Expected: all tests pass.

- [ ] **Step 5: Run checks, update STATUS and commit.**
  - Run: `cargo fmt -p provider-local -- --check && cargo clippy -p provider-local && cargo check -p android-ffi`.
    - android-ffi must still compile with the `relative_path: None` literals.
  - Add a `STATUS.md` "Done" line.
  - Commit: `provider-local: indirilen dosyalar cihaz müziğinden ayrıldı`.

### Task 2: FFI surface and bindings

**Files:**
- Modify: `rust/crates/android-ffi/src/lib.rs`:
  - `FfiLocalTrackInput` (~line 1152)
  - `FfiLocalSyncStats` and its `From<LocalSyncStats>`
  - `sync_local_tracks` mapping (~line 1789)
  - `ingest_local_tracks`
  - A new top-level export next to the other `#[uniffi::export] pub fn` items (~line 4281)
- Regenerate: `android/app/src/main/java/uniffi/plasmawave_core/plasmawave_core.kt` (generated; never hand-edit)
- Rebuild: `android/app/src/main/jniLibs/**`

**Interfaces:**
- Consumes: Task 1's `classify_local_media`, `LocalMediaSource`, `relative_path` and `skipped_downloads`.
- Produces:
  - `FfiLocalTrackInput.relative_path: Option<String>`. Kotlin sees `relativePath: String?`; it is required in the constructor, so pass it explicitly.
  - `FfiLocalSyncStats.skipped_downloads: u32`.
  - `#[derive(uniffi::Enum)] pub enum FfiLocalMediaSource { Device, AppDownload }`.
  - `#[uniffi::export] pub fn classify_local_media(relative_path: Option<String>, file_name: Option<String>) -> FfiLocalMediaSource`. Kotlin sees `classifyLocalMedia(relativePath, fileName)`.

- [ ] **Step 1: Add the fields, the enum and the export.** The export just maps the provider-local result. It cannot fail, so it returns no `Result`.
- [ ] **Step 2: Regenerate bindings and native libs** with the AGENTS.md §0 commands:
  - `cargo build -p android-ffi && cargo run -p android-ffi --bin uniffi-bindgen -- generate ...`
  - `cargo ndk -t arm64-v8a -t x86_64 ... --release --locked`
  - Expected: `grep -n "fun classifyLocalMedia" android/app/src/main/java/uniffi/plasmawave_core/plasmawave_core.kt` prints one line.
- [ ] **Step 3: Check** with `cargo fmt -p android-ffi -- --check && cargo clippy -p android-ffi`.
  - Kotlin will not compile until Task 3 passes `relativePath`. That is why Tasks 2 and 3 share one commit (see Task 3 Step 4).

### Task 3: Kotlin callers pass the path and use the shared rule

**Files:**
- Modify: `android/app/src/main/java/com/asedwa/kawaiideezer/ui/MainViewModel.kt` (`scanDeviceMusic`, ~lines 3991-4062)
- Modify: `android/app/src/main/java/com/asedwa/kawaiideezer/download/DownloadStorage.kt`:
  - `findExistingTrack` MediaStore block (~line 49)
  - `scanDownloadedTrackIds` (~line 93)
  - `loadAllDownloadedTracks` step 2 (~line 203)

**Interfaces:**
- Consumes: Task 2's `classifyLocalMedia(relativePath: String?, fileName: String?): FfiLocalMediaSource` and `FfiLocalTrackInput(relativePath = ...)`.
- Produces: `private fun DownloadStorage.pathColumn(): String`.
  - Returns `MediaStore.Audio.Media.RELATIVE_PATH` when `Build.VERSION.SDK_INT >= Q`, otherwise `MediaStore.Audio.Media.DATA` (`@Suppress("DEPRECATION")`).
  - `MainViewModel` uses it too; make it `internal` in `DownloadStorage`.

- [ ] **Step 1: Pass the path from `scanDeviceMusic`.**
  - Add `DownloadStorage.pathColumn()` to the projection.
  - Read it with `getColumnIndex` (not `...OrThrow`). A missing column becomes `null`, which falls back to the file-name rule.
  - Pass it as `relativePath`.
  - The status message stays as is; downloads are now simply not counted.
- [ ] **Step 2: Restrict the three `DownloadStorage` MediaStore queries.**
  - Add the path column to each projection.
  - Inside each cursor loop, `continue` when `classifyLocalMedia(path, displayName) != FfiLocalMediaSource.APP_DOWNLOAD`.
  - Keep the existing `LIKE` selections as a cheap pre-filter.
  - Steps 1 and 3 of `loadAllDownloadedTracks` (the downloads DB and the direct `Music/KawaiiDeezer` walk) are already scoped. Leave them unchanged.
- [ ] **Step 3: Build** with `. ~/Android/env.sh && cd android && ./gradlew :app:assembleDebug`.
  - Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 4: Graph, STATUS and commit.** Covers the Task 2 and Task 3 files together.
  - Run `GRAPHIFY_BACKEND=none graphify update .`.
  - Update `STATUS.md`.
  - Run `git add -A`.
  - Commit: `android: cihaz müziği ve indirilenler ortak Rust kuralıyla ayrıldı`.
  - Then `./gradlew :app:installDebug`.

### Task 4: Verify on the emulator

No code. If something fails here, it goes back to the owning task.

- [ ] **Step 1: Seed both kinds of file.**
  - `adb push` any short mp3 to `/sdcard/Music/Device Song [Live].mp3`.
  - `adb push` a copy to `/sdcard/Music/KawaiiDeezer/Test - Song [3135556].mp3`.
  - Then run `adb shell content call --uri content://media/external --method scan_volume --arg external_primary`, or reboot the emulator, so MediaStore indexes them.
- [ ] **Step 2: Check the app.**
  - Open the app and trigger a device scan from Kitaplık / Ayarlar.
  - Expected: "Bu cihaz" lists `Device Song [Live]` and not `Test - Song`. "İndirilenler" lists `Test - Song` and not `Device Song [Live]`.
  - Take a screenshot of each list as evidence.
- [ ] **Step 3: Check for regressions.** A track already downloaded through the app still plays offline from "İndirilenler". Its download state in `DownloadsScreen` is unchanged.
- [ ] **Step 4: Clean up.** Remove the two seeded files with `adb shell rm`, then rescan.
