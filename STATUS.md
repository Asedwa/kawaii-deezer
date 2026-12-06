# STATUS

Migration status and change log. Rules: AGENTS.md section 13. Read only the section relevant to the task.

## Migrated to Rust
- Domain models, identifiers, errors: `core-domain`.
- Playback queue (ordering, shuffle, repeat, play-next): `core-queue`; Kotlin `PlaybackManager` drives it through FFI.
- Library (tracks, favorites, local playlists), saved albums, recent searches: `core-library`, `core-storage` (SQLite, migrations up to v9).
- Settings and home/library layout blocks: `core-settings`.
- Theme validation, registry, color helpers: `core-themes`.
- Wasm mod sandbox: `core-mods`.
- Lyrics fetching and LRC parsing: `core-lyrics`.
- Update check, semver comparison, trusted URL validation: `core-updater`.
- Provider registry and capability gating: `core-providers`, `provider-deezer` (public catalog, search summary, artist profile), `provider-local`, `provider-dev`.
- Download queue model: `core-downloads`.
- FFI surface: `android-ffi` (UniFFI, lib `plasmawave_core`).

## Still in Kotlin/Java
- Compose UI, screens, components, theme tokens (`ui/`, `theme/`) — platform UI; stays.
- `MainViewModel` (~3900 lines) — UI state bridge; may still hold movable logic. Not audited.
- Media3 playback, `PlasmaPlaybackService`, `QueueSessionPlayer`, `SleepTimer` (`player/`) — platform: MediaSession, audio focus, notifications.
- Deezer web session, login dialog, cookies, Keystore storage, Media3 data source (`deezer/`) — platform: WebView/Keystore/Media3.
- `DeezerGateway` / `DeezerHttp` — web-player gw API calls over HTTP in Kotlin, no Rust calls. Migration candidate; not yet evaluated.
- Downloads: `DownloadWorker` (WorkManager, HTTP) and `DownloadDatabase` (own SQLite) — WorkManager is platform; the separate Kotlin SQLite store overlaps `core-downloads`. Migration candidate; not yet evaluated.
- Jam (`JamManager`, `MqttRelayClient`) — session sync and MQTT relay in Kotlin. Migration candidate; not yet evaluated.
- `LyricsRepository`, `AppUpdater` — use Rust types; part of their I/O is in Kotlin. Not audited.

## Done
- 2026-12-06 — Graphify removed; AGENTS.md restored to its pre-Graphify version, CLAUDE.md trimmed (`chore: graphify kaldırıldı, eski AGENTS.md geri geldi`).
- 2026-12-04 — Library: saved albums moved from blocks to the widget catalog; shown in the add sheet under widgets, previewed in edit mode and hidden with other widgets while filtering or searching (`android: kitaplık albümleri widget oldu`).
- 2026-12-04 — Library: "Çalma listeleri" header separates the playlist grid from the horizontal saved-albums row; UniFFI bindings regenerated (stale `sync_saved_albums` checksum crashed the debug build at startup) (`android: kitaplıkta albümler ve listeler ayrıldı`).
- 2026-12-04 — Library: saved-albums header in widget layout opens the full-screen albums list (`android: widget albüm başlığı tam listeyi açıyor`). assembleDebug not run (no Android SDK in the cloud session).
- 2026-12-04 — Saved albums: Deezer favorite-album request matches deezer-py (no offset), unparsable rows are an error, an empty remote list no longer wipes the cache (`android: kayıtlı albüm eşitlemesi düzeltildi`). assembleDebug not run (no Android SDK in the cloud session).
- 2026-12-03 — Version 1.1.1.
- 2026-12-03 — `9de6332` Graphify code-only graph set up; AGENTS.md sections 0, 11-13 and STATUS.md added.
- 2026-12-03 — `6ee2ed8` graphify output kept out of git (`.gitignore`, `.graphifyignore`).
- 2026-12-03 — `9447fca` Android: full-list screen for saved albums.
- 2026-12-03 — `0bd4370` version 1.1.0.
- 2026-12-03 — `f229cca` saved albums bound to session id, races fixed.
- 2026-12-03 — `6d9197e`, `4751573` search screen rewrite and search state.
- 2026-12-03 — `ba1e360` artist profile and album screens, detail back stack.
- 2026-12-03 — `0889148` core-storage migration v9 (saved albums, recent searches).

## Needed
- Saved album sync: `deezer.pageProfile` albums request not verified against a live response; confirm on device (logcat `Saved albums sync`). Run assembleDebug for the 2026-12-04 fix.
