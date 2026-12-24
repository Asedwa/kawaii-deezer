# STATUS

Migration status and change log. Read only the section relevant to the task.

## Migrated to Rust
- Domain models, identifiers, errors: `core-domain`.
- Playback queue (ordering, shuffle, repeat, play-next): `core-queue`; Kotlin `PlaybackManager` drives it through FFI.
- Library (tracks, favorites, local playlists), saved albums, recent searches: `core-library`, `core-storage` (SQLite, migrations up to v9).
- Settings and home/library layout blocks: `core-settings`.
- Theme validation, registry, color helpers, Flow wheel colours: `core-themes`.
- Wasm mod sandbox: `core-mods`.
- Lyrics fetching and LRC parsing: `core-lyrics`.
- Update check, semver comparison, trusted URL validation: `core-updater`.
- Provider registry and capability gating: `core-providers`, `provider-deezer` (public catalog, search summary, artist profile), `provider-local`, `provider-dev`.
- Download queue model: `core-downloads`.
- Flow varieties: request building, parsing and Turkish names in `provider-deezer::flow`; cached list, playing variety and refill rules in `android-ffi::flow`.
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
- 2026-12-24 — Version 1.3.3.
- 2026-12-24 — Design pass over every screen. Roles a theme does not name (selected chips, switches, errors, dividers) and the mini player colours come from `core-themes/src/component_colors.rs`; before, Material's purple leaked in and the light theme was unreadable. Shared chrome lives in `ui/components/AppChrome.kt` (`AppSwitch`, `PageHeader`, `EmptyState`, `fullBleed`, status bar icons). Double system insets removed, one 16dp page edge, queue reordering by drag (`queue_move`), back returns to the first tab, one statistics screen, Turkish texts address the user as "sen". `show_dev_fixtures` is off for new installs. Song start and cold start measured unchanged on the emulator. Dynamic insets checked on Android 15 only.
- 2026-12-24 — Version 1.3.2.
- 2026-12-24 — Ambient backgrounds: per-scene loop tempos, depth layers, rocking/radial-fade/meteor-tail/bokeh visual polish in `core-themes::ambient` & `AmbientSceneRenderer`, 60 FPS shaped rendering, global speed/intensity settings with one-tap default reset in `core-settings`, categorized picker, and edge-to-edge safe bottom spacing in the full-screen preview (`arka plan: sahne bazlı ritim, hız/yoğunluk ayarı ve önizleme alt menüsü düzeltildi`).
- 2026-12-24 — Version 1.3.1.
- 2026-12-24 — Two crashes fixed: the media session no longer throws when ExoPlayer still reports loading after going idle or ending, and scrolling screenshots are disabled because Compose 1.7 crashes when the screen changes during one (`Oynatma sonunda ve uzun ekran görüntüsünde oluşan çökmeler düzeltildi`).
- 2026-12-24 — A track downloaded in several qualities now plays its best copy from every list, and the quality label follows the file that is playing, also after automatic transitions. The ranking lives in `core-downloads` (`İndirilen şarkılarda en iyi kopya seçiliyor ve kalite etiketi düzeltildi`).
- 2026-12-23 — Version 1.3.0.
- 2026-12-23 — Large Deezer playlists open complete and in the right order: the disk cache kept only the first 300 tracks (400 in `core-storage`), so the rest appeared after the network refresh. Cache writes no longer hold the lock the UI thread takes when a playlist opens (`Büyük çalma listeleri önbellekten eksiksiz ve doğru sırayla açılıyor`).
- 2026-12-23 — Eight shaped live backgrounds (`core-themes/src/ambient.rs`, `AmbientSceneRenderer.kt`), 20 in total.
- 2026-12-23 — Flow picker: the wheel (Çark) is the default style; a style already saved in settings is kept.
- 2026-12-23 — Version 1.2.3.
- 2026-12-23 — Flow wheel: discs roll while they are swiped and their items open out of the centre one after another (plain sliding when system animations are off). Disc and backdrop colours come from the theme accent through `core-themes::flow_wheel_colors`, which keeps white labels readable. A selected item near the rim is no longer cut off. The motion itself is Compose drawing code and stays in Kotlin.
- 2026-12-23 — Turning the phone sideways no longer crashes (`Key Ana sayfa was used multiple times`): portrait and landscape share one Scaffold in `MainActivity`, so the tab content is no longer built twice and keeps its scroll position. `DownloadPersistenceTest` looks for the renamed work queue again (`android: ekran döndürünce oluşan çökme düzeltildi`).
- 2026-12-23 — Flow varieties (moods and genres): three pickers (Çark, Alt sayfa, Kart üstünde) chosen in settings, opened from the home card, quick access, library and player; a playing variety refills itself when five tracks remain. Kotlin keeps the token exchange and HTTP (`DeezerPipe`) next to the existing session code, plus Compose UI. Deezer's Pipe API is unofficial (`android: Flow çeşitleri ve üç seçici eklendi`).
- 2026-12-08 — Version 1.1.3.
- 2026-12-08 — Device scan no longer deletes rows of downloads that older builds indexed as device music when a favorite or playlist points at them (the delete cascaded into favorites/playlists); those stay in the device list, unreferenced ones are deleted. New `LibraryRepository::is_track_referenced` (`rust: favori ve listedeki indirmeler cihaz taramasında silinmiyor`).
- 2026-12-08 — Downloads vs device music: device scan passes MediaStore `RELATIVE_PATH`/`DATA` to Rust; downloads list and download lookups keep only files `classify_local_media` marks as app downloads (bracketed device files no longer leak in); UniFFI export `classifyLocalMedia` (`android: cihaz müziği ve indirilenler ortak Rust kuralıyla ayrıldı`).
- 2026-12-08 — Local music: `provider_local::classify_local_media` tells app downloads (`Music/KawaiiDeezer/`, legacy `Music/PlasmaWave/`, or `[id].ext` names without a path) from device music; device sync skips downloads and drops previously indexed ones (`provider-local: indirilen dosyalar cihaz müziğinden ayrıldı`).
- 2026-12-08 — Header logo: transparent version of the Kawaii logo (black launcher square removed), tinted with the theme via Modulate on home and in the customization preview (`android: başlık logosu şeffaf yapıldı ve temaya uyduruldu`).
- 2026-12-08 — Version 1.1.2.
- 2026-12-04 — Library: saved albums moved from blocks to the widget catalog; shown in the add sheet under widgets, previewed in edit mode and hidden with other widgets while filtering or searching (`android: kitaplık albümleri widget oldu`).
- 2026-12-04 — Library: "Çalma listeleri" header separates the playlist grid from the horizontal saved-albums row; UniFFI bindings regenerated (stale `sync_saved_albums` checksum crashed the debug build at startup) (`android: kitaplıkta albümler ve listeler ayrıldı`).
- 2026-12-04 — Library: saved-albums header in widget layout opens the full-screen albums list (`android: widget albüm başlığı tam listeyi açıyor`). assembleDebug not run (no Android SDK in the cloud session).
- 2026-12-04 — Saved albums: Deezer favorite-album request matches deezer-py (no offset), unparsable rows are an error, an empty remote list no longer wipes the cache (`android: kayıtlı albüm eşitlemesi düzeltildi`). assembleDebug not run (no Android SDK in the cloud session).
- 2026-12-03 — Version 1.1.1.
- 2026-12-03 — `9447fca` Android: full-list screen for saved albums.
- 2026-12-03 — `0bd4370` version 1.1.0.
- 2026-12-03 — `f229cca` saved albums bound to session id, races fixed.
- 2026-12-03 — `6d9197e`, `4751573` search screen rewrite and search state.
- 2026-12-03 — `ba1e360` artist profile and album screens, detail back stack.
- 2026-12-03 — `0889148` core-storage migration v9 (saved albums, recent searches).

## Needed
- Downloads vs device music: favorited/playlisted downloads indexed by older builds stay in the device list; moving their references to the download track would remove them.
- `classify_local_media`: folder match is not anchored (`Download/Music/KawaiiDeezer/` counts); the no-path file-name fallback misreads `[2019]` and misses renamed `… [id] (1).flac`. `LocalProvider::upsert` / `ingest_local_tracks` do not classify (no caller today).
- Saved album sync: `deezer.pageProfile` albums request not verified against a live response; confirm on device (logcat `Saved albums sync`). Run assembleDebug for the 2026-12-04 fix.
