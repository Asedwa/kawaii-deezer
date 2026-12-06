# Müzik İndirme ve Depolama Yönetimi Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Ayarlara indirilen müzik miktarını ve liste bazlı kullanımını gösteren bir Depolama bölümü eklemek, her çalma listesini ayrı kalitede indirebilmek, indirilen listeleri disk dosyalarıyla birlikte tek tek silebilmek ve kitaplık/indirmeler üzerinden doğrudan liste halinde indirme başlatabilmek.

**Architecture:** Mevcut tam-şarkı indirme altyapısı (`Downloads`, `DownloadDatabase`, `DownloadStorage`, `DownloadWorker`) Android `MediaStore`, `WorkManager` ve `downloads.db` üzerine kurulu tek otorite durum makinesidir (`AGENTS.md` Kural 2 uyarınca Rust ve Kotlin arasında çift durum makinesi oluşturulmaz). Kalite-bazlı tekilleştirme, referans sayımlı güvenli dosya silme ve depolama dökümü doğrudan `org.kde.plasmawave.download` paketinde genişletilir; UI tarafında `SettingsScreen`, `DownloadsScreen`, `PlaylistDetailScreen` ve `LibraryScreen` aynı kalite seçici ve silme onay bileşenlerini paylaşır.

**Tech Stack:** Kotlin, Jetpack Compose (Material 3), Android WorkManager, MediaStore / SQLite (`downloads.db`), JUnit 4 + Robolectric (`DownloadQueueTest`, `DownloadPersistenceTest`).

**Spec:** Kullanıcı talebi (2026-12-06):
1. Ayarlara Depolama kısmı eklenmeli ve ne kadar müzik indirildiği (boyut, şarkı sayısı, liste bazlı dağılım) görülebilmeli.
2. Farklı listeler farklı kalitelerde (`MP3 128`, `MP3 320`, `FLAC`) indirilebilmeli.
3. İndirilen listeler tek tek (diskteki ses dosyalarıyla birlikte) silinebilmeli.
4. Çalma listeleri liste halinde (kitaplık uzun basma menüsünden, liste detayından ve İndirmeler ekranından) seçilen kalitede indirilebilmeli.

## Global Constraints

- Git deposu `plasmawave/` altındadır; tüm `git` komutları `git -C plasmawave ...` ile çalıştırılır.
- `AGENTS.md` Kural 8: Testleri (`testDebugUnitTest`) çalıştırmadan önce kullanıcıdan onay alınır; `./gradlew assembleDebug` onay gerektirmez.
- Android `compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`; `MediaStore` (`API 29+`) ve doğrudan dosya (`API 26-28`) yollarının ikisi de desteklenmelidir.
- Aynı şarkı birden fazla indirilen listede ortak URI ile yer alıyorsa, bir liste silindiğinde diğer listenin kullandığı fiziksel dosya silinmemelidir.
- Türkçe kullanıcı arayüzü metinleri tutarlı ve kısa olmalıdır.

## Review Focus

1. **Aynı şarkının farklı kalitelerde iki farklı listede indirilmesi:** Liste A `MP3_128`, Liste B `FLAC` istendiğinde Liste B'nin `MP3_128` dosyasını bağlayıp atlamaması, gerçekten `FLAC` indirmesi gerekir (Task 1 & Task 2 testleriyle sabitlenir).
2. **Ortak dosya referans sayımı ile güvenli silme:** Aynı URI'yi paylaşan iki listeden biri silindiğinde diğer listenin çevrimdışı oynatması bozulmamalı; yalnızca başka hiçbir listede referansı kalmayan fiziksel dosyalar silinmelidir (Task 2 testiyle sabitlenir).
3. **Aktif (indiriliyor/sırada) bir listenin silinmesi:** İndirme sürerken liste silinirse önce `cancelGroup` çalışmalı, kısmi dosya (`.partial`) ve tamamlanan dosyalar temizlenmeli, DB satırları kaldırılmalıdır (Task 2 testiyle sabitlenir).
4. **Silinen fiziksel dosya sonrası depolama dökümü ve `downloadedTracks` güncellenmesi:** Bir liste veya şarkı silindiğinde `storageBreakdown` ve `downloadedTracks` akışları hemen yenilenmeli; eski boyut veya hayalet şarkı kalmamalıdır (Task 3).
5. **Çevrimdışı veya Deezer oturumu kapalıyken liste indirme denemesi:** Deezer oturumu yoksa indirme kalite seçicisi açılmadan önce kullanıcı uyarılmalı; indirilemeyen/yerel listelerde indirme butonu gizli olmalıdır (Task 4 & Task 5).

---

### Task 1: Kalite-Duyarlı İndirme Kuyruğu ve Worker Düzeltmesi

**Files:**
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/download/Downloads.kt:34-160`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/download/DownloadWorker.kt:110-145`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/download/DownloadStorage.kt:18-96`
- Test: `plasmawave/android/app/src/test/java/org/kde/plasmawave/download/DownloadQueueTest.kt`

**Interfaces:**
- Consumes: `DownloadQuality`, `SavedDownload`, `DownloadStorage.normalizeTrackId`
- Produces:
  - `selectTracksToEnqueue(tracks: List<FfiTrack>, quality: DownloadQuality, existing: List<SavedDownload>, onDiskIds: Set<String> = emptySet()): List<FfiTrack>` — yalnızca aynı `quality` ile mevcut kayıtları veya istenen kaliteye uygun disk dosyalarını atlar.
  - `DownloadStorage.scanDownloadedTrackIds(context: Context, quality: DownloadQuality? = null): Set<String>` — `quality` verildiğinde yalnızca o uzantıya (`.flac` vs `.mp3`) uyan dosyaları döndürür; `FLAC` istenirken diskteki `.mp3` dosyası yüzünden indirme atlanmaz.
  - `DownloadStorage.findExistingTrack(context: Context, trackId: String, quality: DownloadQuality? = null): Uri?` — `quality` verildiğinde uzantı eşleşmesi arar.
  - `Downloads.findCompletedTrack(trackId: String, quality: DownloadQuality? = null): SavedDownload?` — `quality` verilirse yalnızca eşleşen kalitedeki tamamlanmış kaydı döndürür.

- [ ] **Step 1: Write failing unit tests in `DownloadQueueTest.kt`**

```kotlin
@Test fun sameTrackCanBeEnqueuedInDifferentQualityForAnotherPlaylist() {
    val track = deezerTrack("101")
    val existing = listOf(
        SavedDownload(
            id = "d1",
            track = track,
            quality = DownloadQuality.MP3_128,
            state = "completed",
            progress = 100,
            uri = "file:///music/101.mp3",
            playlistId = "pl1",
            playlistName = "Liste A"
        )
    )
    val flacQueue = selectTracksToEnqueue(listOf(track), DownloadQuality.FLAC, existing, onDiskIds = emptySet())
    assertEquals(listOf(track), flacQueue)

    val sameQualityQueue = selectTracksToEnqueue(listOf(track), DownloadQuality.MP3_128, existing, onDiskIds = emptySet())
    assertTrue(sameQualityQueue.isEmpty())
}
```

- [ ] **Step 2: Run test (with user approval) to verify failure or inspect compilation**

Run: `source /home/asedwa/Android/env.sh && cd plasmawave/android && ./gradlew testDebugUnitTest --tests "org.kde.plasmawave.download.DownloadQueueTest"`
Expected: PASS/FAIL check for new quality-scoped behavior.

- [ ] **Step 3: Update `DownloadStorage.kt`, `Downloads.kt`, and `DownloadWorker.kt`**

1. In `DownloadStorage.kt`, add optional `quality: DownloadQuality? = null` to `findExistingTrack` and `scanDownloadedTrackIds`:
   - When `quality == DownloadQuality.FLAC`, only match `.flac` files.
   - When `quality == DownloadQuality.MP3_320` or `MP3_128`, return empty for `scanDownloadedTrackIds` unless matched in `downloads.db` (since `.mp3` filename alone cannot distinguish 128 vs 320 kbps), preventing false skips when upgrading 128 → 320 kbps.
2. In `Downloads.kt`:
   - Update `findCompletedTrack(trackId: String, quality: DownloadQuality? = null): SavedDownload?` to filter by `quality == null || it.quality == quality`.
   - In `enqueueAll(...)`, pass `quality` into `DownloadStorage.scanDownloadedTrackIds(context, quality)` and `findCompletedTrack(track.id, quality)` / `DownloadStorage.findExistingTrack(context, cleanId, quality)` so `linkedExisting` only links tracks that match the requested `quality`.
3. In `DownloadWorker.kt`:
   - Line 114-120 fast-skip 1: require `it.quality == task.quality` before reusing `existingRecord.uri`!
   - Line 122 fast-skip 2 (disk check): pass `task.quality` into `DownloadStorage.findExistingTrack(applicationContext, cleanId, task.quality)`.

- [ ] **Step 4: Verify with `./gradlew assembleDebug` (and unit tests if approved)**

Run: `source /home/asedwa/Android/env.sh && cd plasmawave/android && ./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 5: Commit**

```bash
git -C plasmawave add android/app/src/main/java/org/kde/plasmawave/download/ android/app/src/test/java/org/kde/plasmawave/download/DownloadQueueTest.kt
git -C plasmawave commit -m "android: liste bazlı farklı kalitede indirme desteği eklendi"
```

---

### Task 2: Güvenli Dosya Silme ve Liste Bazlı Depolama Hesaplama (`Downloads` & `DownloadStorage`)

**Files:**
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/download/Downloads.kt:220-282`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/download/DownloadStorage.kt`
- Test: `plasmawave/android/app/src/test/java/org/kde/plasmawave/download/DownloadQueueTest.kt`

**Interfaces:**
- Consumes: `Downloads`, `DownloadDatabase`, `SavedDownload`
- Produces:
  - `data class DownloadedPlaylistSummary(val key: String, val playlistId: String?, val name: String, val trackCount: Int, val completedCount: Int, val activeCount: Int, val sizeBytes: Long, val qualities: Set<DownloadQuality>, val taskIds: List<String>)`
  - `internal fun selectUrisSafeToDelete(deletingIds: Set<String>, allItems: List<SavedDownload>): Set<String>` — silinecek satırların URI'lerinden, kalan satırlar tarafından hâlâ referans verilenleri çıkarır.
  - `DownloadStorage.resolveUriSizeBytes(context: Context, uriStr: String?): Long`
  - `DownloadStorage.deleteDownloadedUri(context: Context, uriStr: String?): Boolean`
  - `DownloadStorage.pruneEmptyPlaylistDir(playlistName: String?)`
  - `Downloads.deleteSingle(id: String): Int` — aktifse iptal eder, başka referans yoksa dosyayı siler, DB'den kaldırır.
  - `Downloads.deleteGroup(ids: List<String>, playlistName: String? = null): Int` — aktif görevleri iptal eder, yalnızca referansı kalmayan dosyaları siler, boş liste klasörünü temizler, DB'den kaldırır.
  - `Downloads.deleteAllDownloaded(): Int` — tüm aktifleri iptal eder, tüm indirilen dosyaları ve DB kayıtlarını siler.

- [ ] **Step 1: Write failing unit tests for `selectUrisSafeToDelete` in `DownloadQueueTest.kt`**

```kotlin
@Test fun deleteGroupPreservesSharedUriReferencedByAnotherPlaylist() {
    val t1 = deezerTrack("1")
    val t2 = deezerTrack("2")
    val items = listOf(
        SavedDownload("a1", t1, DownloadQuality.MP3_320, "completed", 100, "file:///shared.mp3", playlistId = "p1", playlistName = "A"),
        SavedDownload("a2", t2, DownloadQuality.MP3_320, "completed", 100, "file:///only_a.mp3", playlistId = "p1", playlistName = "A"),
        SavedDownload("b1", t1, DownloadQuality.MP3_320, "completed", 100, "file:///shared.mp3", playlistId = "p2", playlistName = "B")
    )
    val safeToDelete = selectUrisSafeToDelete(setOf("a1", "a2"), items)
    assertEquals(setOf("file:///only_a.mp3"), safeToDelete)
}
```

- [ ] **Step 2: Implement `selectUrisSafeToDelete`, URI size/delete helpers in `DownloadStorage.kt`, and `deleteSingle`/`deleteGroup`/`deleteAllDownloaded` in `Downloads.kt`**

1. In `DownloadStorage.kt`:
   - `resolveUriSizeBytes(context, uriStr)`: handles `file://` via `File.length()` and `content://` via `openAssetFileDescriptor(..., "r")?.use { it.length.coerceAtLeast(0L) }`.
   - `deleteDownloadedUri(context, uriStr)`: handles `file://` via `File.delete()` and `content://` via `context.contentResolver.delete(uri, null, null) > 0`.
   - `pruneEmptyPlaylistDir(playlistName)`: safely resolves under `Music/PlasmaWave` (using `DownloadWorker.resolveSafeDownloadDirectory`) and deletes directory if empty.
2. In `Downloads.kt`:
   - Add `selectUrisSafeToDelete(deletingIds, allItems)`.
   - Add `@Synchronized fun deleteSingle(id: String): Int`, `@Synchronized fun deleteGroup(ids: List<String>, playlistName: String? = null): Int`, `@Synchronized fun deleteAllDownloaded(): Int`.
   - Each cancels any `queued`/`running` targets first, computes `selectUrisSafeToDelete`, deletes those files + any `partialUri`, removes DB rows, updates `_items`, and prunes empty playlist subfolder if applicable.

- [ ] **Step 3: Verify with `./gradlew assembleDebug`**

Run: `source /home/asedwa/Android/env.sh && cd plasmawave/android && ./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 4: Commit**

```bash
git -C plasmawave add android/app/src/main/java/org/kde/plasmawave/download/ android/app/src/test/java/org/kde/plasmawave/download/DownloadQueueTest.kt
git -C plasmawave commit -m "android: indirilen listeleri dosyalariyla güvenli silme eklendi"
```

---

### Task 3: `MainViewModel` Depolama Özeti, Kalite Parametreli İndirme ve Silme Aksiyonları

**Files:**
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/MainViewModel.kt:1655-1810, 3130-3180`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/MainActivity.kt:160-195, 290-300, 535-545`

**Interfaces:**
- Consumes: `Downloads.enqueueAll`, `Downloads.deleteSingle`, `Downloads.deleteGroup`, `Downloads.deleteAllDownloaded`, `DownloadStorage.resolveUriSizeBytes`, `DownloadedPlaylistSummary`
- Produces:
  - `StorageBreakdown` extended with: `downloadedTrackCount: Int = 0`, `downloadedPlaylistCount: Int = 0`, `downloadedPlaylists: List<DownloadedPlaylistSummary> = emptyList()`, `singleDownloadedCount: Int = 0`, `singleDownloadedBytes: Long = 0L`.
  - `MainViewModel.downloadFullTracks(tracks: List<FfiTrack>, playlistId: String? = null, playlistName: String? = null, quality: DownloadQuality = downloadQuality.value)`
  - `MainViewModel.downloadDeezerPlaylistById(playlist: FfiPlaylist, quality: DownloadQuality = downloadQuality.value)` — liste parçalarını arka planda çekip `downloadFullTracks` ile kuyruğa ekler (Kitaplık ve İndirmeler ekranından liste halinde indirmek için).
  - `MainViewModel.deleteDownloadedPlaylist(taskIds: List<String>, playlistName: String?)`
  - `MainViewModel.deleteSingleDownload(taskId: String)`
  - `MainViewModel.deleteAllDownloadedMusic()`

- [ ] **Step 1: Extend `StorageBreakdown` and `refreshStorageBreakdown()` in `MainViewModel.kt`**

Compute:
- Unique completed downloaded track count (from `downloadedTracks.value.size` / `fullDownloads.value`).
- Per-playlist `DownloadedPlaylistSummary` list (grouped by `playlistId ?: playlistName`, summing unique URI sizes via `DownloadStorage.resolveUriSizeBytes`).
- Single-track downloaded count & bytes.
- Total `downloadsBytes` as `maxOf(dirSizeBytes(downloadsDir), sumOfUniqueCompletedUriBytes)` so MediaStore files on Android 10+ are always counted accurately even if direct directory traversal is restricted.

- [ ] **Step 2: Add `quality` parameter to `downloadFullTracks`, add `downloadDeezerPlaylistById`, and add `deleteDownloadedPlaylist` / `deleteSingleDownload` / `deleteAllDownloadedMusic`**

After any delete operation, immediately call `refreshDownloadedTracks()` and `refreshStorageBreakdown()` and emit a clear Turkish `_statusMessage` (e.g. `"\"$playlistName\" indirilenleri silindi"`).

- [ ] **Step 3: Update `MainActivity.kt` `requestDownload` callback signature**

Change `requestDownload` from `(List<FfiTrack>, String?, String?) -> Unit` to `(List<FfiTrack>, String?, String?, DownloadQuality?) -> Unit` (passing `quality ?: viewModel.downloadQuality.value` to `viewModel.downloadFullTracks(...)`).

- [ ] **Step 4: Verify with `./gradlew assembleDebug`**

Run: `source /home/asedwa/Android/env.sh && cd plasmawave/android && ./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 5: Commit**

```bash
git -C plasmawave add android/app/src/main/java/org/kde/plasmawave/ui/MainViewModel.kt android/app/src/main/java/org/kde/plasmawave/MainActivity.kt
git -C plasmawave commit -m "android: ViewModel depolama özeti, kalite bazlı indirme ve liste silme eklendi"
```

---

### Task 4: Kalite Seçici Sheet + Ayarlar > Depolama Bölümü

**Files:**
- Create: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/components/DownloadQualitySheet.kt`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/screens/SettingsScreen.kt:969-1025`

**Interfaces:**
- Consumes: `DownloadQuality`, `StorageBreakdown`, `DownloadedPlaylistSummary`, `MainViewModel`
- Produces:
  - `@Composable fun DownloadQualityPickerSheet(title: String, trackCount: Int?, defaultQuality: DownloadQuality, onConfirm: (DownloadQuality) -> Unit, onDismiss: () -> Unit)` — `MP3 • 128 kbps`, `MP3 • 320 kbps`, `FLAC • Kayıpsız` seçenekleri ve tahmini boyut ipucuyla tek dokunuşta kalite seçtirir.
  - `@Composable fun formatStorageSizeTr(bytes: Long): String` — `0 MB`, `42,5 MB`, `1,24 GB` biçiminde Türkçe boyut formatlayıcı.

- [ ] **Step 1: Create `DownloadQualitySheet.kt`**

Implement `DownloadQualityPickerSheet` (Material 3 `ModalBottomSheet`) with radio-style cards for each `DownloadQuality` (showing label + bitrate/lossless hint, pre-selecting `defaultQuality`, and primary `"İndirmeyi Başlat"` button) plus `formatStorageSizeTr(bytes: Long)`.

- [ ] **Step 2: Add full Depolama section to `SettingsCategory.DOWNLOADS_AND_STORAGE` in `SettingsScreen.kt`**

Inside `SettingsCategory.DOWNLOADS_AND_STORAGE`:
1. Add `LaunchedEffect(Unit) { viewModel.refreshStorageBreakdown() }` so numbers refresh every time the user opens the section.
2. Add a prominent **"DEPOLAMA KULLANIMI"** card at the top showing:
   - Toplam indirilen müzik boyutu (`formatStorageSizeTr(storageBreakdown.downloadsBytes)`) + toplam indirilen şarkı sayısı + indirilen liste sayısı.
   - Görsel kullanım çubuğu (İndirilen Müzikler / Medya & Kapak Önbelleği / Veritabanı).
   - `"Önbelleği temizle"` satırı.
3. Add **"İNDİRİLEN LİSTELER"** kartı (when `storageBreakdown.downloadedPlaylists.isNotEmpty()`):
   - Lists each `DownloadedPlaylistSummary` with name, `"$completedCount şarkı • ${qualitiesLabel} • ${formatStorageSizeTr(sizeBytes)}"`, and a delete icon button (`Icons.Default.DeleteOutline`) that opens a confirmation `AlertDialog` and calls `viewModel.deleteDownloadedPlaylist(summary.taskIds, summary.name)`.
   - Bottom destructive action `"Tüm indirilen müzikleri sil"` with confirmation `AlertDialog` calling `viewModel.deleteAllDownloadedMusic()`.

- [ ] **Step 3: Verify with `./gradlew assembleDebug`**

Run: `source /home/asedwa/Android/env.sh && cd plasmawave/android && ./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 4: Commit**

```bash
git -C plasmawave add android/app/src/main/java/org/kde/plasmawave/ui/components/DownloadQualitySheet.kt android/app/src/main/java/org/kde/plasmawave/ui/screens/SettingsScreen.kt
git -C plasmawave commit -m "android: ayarlara depolama özeti ve indirme kalite seçici eklendi"
```

---

### Task 5: Liste Halinde İndirme ve Tekil Liste Silme UI (`PlaylistDetailScreen`, `DownloadsScreen`, `LibraryScreen`)

**Files:**
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/screens/PlaylistDetailScreen.kt:110-125, 410-465`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/screens/DownloadsScreen.kt:1-378`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/screens/LibraryScreen.kt:370-385`
- Modify: `plasmawave/android/app/src/main/java/org/kde/plasmawave/ui/components/LibraryViewControls.kt:270-319`

**Interfaces:**
- Consumes: `DownloadQualityPickerSheet`, `formatStorageSizeTr`, `MainViewModel.downloadDeezerPlaylistById`, `MainViewModel.deleteDownloadedPlaylist`, `MainViewModel.deleteSingleDownload`, `MainViewModel.storageBreakdown`
- Produces: Complete end-to-end user flows across Playlist Detail, Library, and Downloads screens.

- [ ] **Step 1: Update `PlaylistDetailScreen.kt`**

1. Update `onDownloadPlaylist` parameter to `(List<FfiTrack>, String?, String?, DownloadQuality?) -> Unit`.
2. Tapping **"İndir"** opens `DownloadQualityPickerSheet` so the user picks the quality for this playlist before calling `onDownloadPlaylist(tracks, playlist.id, playlist.name, selectedQuality)`.
3. Tapping **"İndirildi"** opens a small action dialog/sheet with two choices:
   - **"Farklı kalitede indir"** → opens `DownloadQualityPickerSheet`.
   - **"İndirilenleri cihazdan sil"** → confirms and calls `viewModel.deleteDownloadedPlaylist(...)`.

- [ ] **Step 2: Update `DownloadsScreen.kt`**

1. Add a top **Depolama özeti** chip/strip showing total downloaded track count and total size (`formatStorageSizeTr(storageBreakdown.downloadsBytes)`) + a **"Liste İndir"** button (`FilledTonalButton`).
2. Tapping **"Liste İndir"** opens a `ModalBottomSheet` listing the user's Deezer playlists (with multi-select checkboxes or single-tap selection + quality picker) so the user can download one or multiple playlists in bulk at the chosen quality via `viewModel.downloadDeezerPlaylistById(playlist, quality)`.
3. On each `PlaylistDownloadCard`:
   - Display the playlist's quality badge (e.g. `FLAC`, `MP3 320`, `MP3 128`) and size in MB.
   - Replace history-only `forgetDownloadGroup` trash icon with a real **"Cihazdan sil"** button (with confirmation dialog) calling `viewModel.deleteDownloadedPlaylist(group.tasks.map { it.id }, group.name)`.
4. On single `DownloadCard`:
   - Add a real delete option (with confirmation) calling `viewModel.deleteSingleDownload(task.id)` in addition to cancelling active downloads.

- [ ] **Step 3: Add "Listeyi indir" to `LibraryPlaylistActionsSheet` (`LibraryViewControls.kt` & `LibraryScreen.kt`)**

1. Add optional `onDownload: (() -> Unit)? = null` to `LibraryPlaylistActionsSheet` (shown for Deezer playlists when `deezerUser != null`).
2. In `LibraryScreen.kt`, selecting `"Listeyi indir"` opens `DownloadQualityPickerSheet` and calls `viewModel.downloadDeezerPlaylistById(playlist, selectedQuality)`.

- [ ] **Step 4: Verify with `./gradlew assembleDebug`**

Run: `source /home/asedwa/Android/env.sh && cd plasmawave/android && ./gradlew assembleDebug`
Expected: `BUILD SUCCESSFUL`

- [ ] **Step 5: Commit**

```bash
git -C plasmawave add android/app/src/main/java/org/kde/plasmawave/ui/
git -C plasmawave commit -m "android: liste halinde indirme, kalite seçimi ve tekil liste silme UI eklendi"
```

---

## Self-Review Summary

- **Spec coverage:** Ayarlar > Depolama (Task 3 + Task 4), farklı listeleri farklı kalitelerde indirme (Task 1 + Task 3 + Task 4 + Task 5), tek tek liste silme (Task 2 + Task 3 + Task 4 + Task 5), liste halinde indirme (Task 3 + Task 5) — tüm gereksinimler kapsandı.
- **Type consistency:** `DownloadedPlaylistSummary`, `selectUrisSafeToDelete`, `DownloadQualityPickerSheet`, `formatStorageSizeTr`, `downloadFullTracks(..., quality)`, `downloadDeezerPlaylistById`, `deleteDownloadedPlaylist` imzaları tüm görevler arasında birebir eşleşiyor.
- **Review Focus:** 5 kritik senaryonun tamamı (farklı kalitede aynı şarkı, ortak dosya referans sayımı, aktif indirme silme, depolama/liste yenileme, oturum kapalı durumu) ilgili görevlere bağlandı.
