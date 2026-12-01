# Kitaplık Düzenleme Modu ve Widget'lar — Uygulama Planı

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Kitaplığa basılı-tut düzenleme modu, 9 eklenip kaldırılabilir widget, liste başına boyut/şekil/stil/kapak ve Deezer'a senkron yeniden adlandırma eklemek.

**Architecture:** Düzen, liste görünümü, ad doğrulama ve son açılanlar Rust'ta (`core-settings`, `core-library`, `core-storage`) ve `android-ffi` ile açılır. Compose tarafı ana sayfadaki düzenleme bileşenlerini ortak bir çekirdekten yeniden kullanır. Deezer ad değişikliği mevcut Kotlin gw-light istemcisine tek metot olarak eklenir.

**Tech Stack:** Rust (serde, rusqlite, UniFFI), Kotlin + Jetpack Compose.

**Spec:** `docs/superpowers/specs/2026-12-01-library-edit-mode-design.md`

## Global Constraints

- AGENTS.md geçerli: yeni iş mantığı Rust'ta; Kotlin yalnızca UI, dosya kaydı ve Deezer ağ çağrısı.
- **Test çalıştırmak kullanıcı onayı ister** (`cargo test` dahil). Testler yazılır; çalıştırma adımları onay alındıktan sonra yapılır. `cargo check`, `cargo fmt --check`, `cargo clippy` ve `assembleDebug` onaysız çalışır.
- Commit: görev sonunda **tek** yerel commit, Türkçe mesaj, `git add -A` öncesi diff incelemesi. Ara commit yok. Push yok.
- UniFFI binding elle düzenlenmez. Üretim: `cd rust && cargo build -p android-ffi && cargo run -p android-ffi --bin uniffi-bindgen -- generate --library target/debug/libplasmawave_core.so --language kotlin --out-dir ../android/app/src/main/java` (yalnızca `uniffi/plasmawave_core/plasmawave_core.kt` değişmeli).
- Native lib: `cd rust && cargo ndk -t arm64-v8a -t x86_64 -o ../android/app/src/main/jniLibs build -p android-ffi --release --locked`, sonra `cd android && ./gradlew :app:assembleDebug`.
- Ayar anahtarları: `ui.library_layout_v1`, `ui.library_playlist_appearance_v1`. DB: `PRAGMA user_version = 8`.
- Son açılanlar sınırı: 20. Liste adı: trim, 1–100 karakter, kontrol karakteri yok.
- Yeniden adlandırılamaz/kapak değiştirilemez kimlikler: `LOCAL_FAVORITES_ID`, `DEEZER_FAVORITES_ID`, Flow.
- Deezer `playlist.update` her zaman `{playlist_id, title, description, status}` ile çağrılır; `description`/`status` önce `deezer.pagePlaylist` ile okunur; okuma başarısızsa çağrı yapılmaz; `songs` gönderilmez.
- Ana sayfa düzenleme davranışı değişmemeli.

## Review Focus

1. Bozuk/eski JSON (`ui.library_layout_v1` bilinmeyen kind, tekrarlanan tekil widget, eksik alan) → güvenli normalize, çökme yok. Test: Task 1 `normalizes_unknown_and_duplicate_kinds`.
2. Silinmiş liste için kalan görünüm/kapak kaydı → `prune_playlist_appearances` temizler, UI göstermez. Test: Task 2 `prune_removes_missing_ids`.
3. Kapak yolu olarak `../x` veya mutlak yol → reddedilir. Test: Task 2 `rejects_cover_path_traversal`.
4. Deezer ad değişikliği sırasında ağ hatası → yerel ad/önbellek değişmez, kullanıcıya mesaj. Elle doğrulama: Task 6 adım 4.
5. Silinmiş listenin son-açılan kaydı → `recent_playlists` sonucu UI'da mevcut listelerle filtrelenir; Rust tarafı 20 sınırını korur. Test: Task 3 `recent_playlists_capped_and_reordered`.

---

### Task 1: Rust kitaplık düzeni modeli

**Files:**
- Create: `rust/crates/core-settings/src/library_layout.rs`
- Modify: `rust/crates/core-settings/src/lib.rs` (mod + re-export)

**Interfaces:**
- Produces:
  - `pub const LIBRARY_LAYOUT_KEY: &str = "ui.library_layout_v1";`
  - `pub type LibraryWidgetItem = HomeWidgetItem;` `pub type LibraryWidgetCatalogEntry = HomeWidgetCatalogEntry;` `pub type LibraryWidgetPatch = HomeWidgetPatch;` (aynı alanlar; tip tekrarı yok)
  - `pub fn library_widget_catalog() -> Vec<LibraryWidgetCatalogEntry>` — kinds: `lib_flow`, `lib_downloads`, `lib_device_music`, `lib_playlists`, `lib_summary`, `lib_favorites_shuffle`, `lib_lucky_playlist`, `lib_most_played`, `lib_recent_playlists`. Kategori `"block"` ilk dördü, `"widget"` diğerleri. `allow_multiple` hepsinde `false`. `supports_item_count`: `lib_most_played` (min 3, max 20, default 5), `lib_recent_playlists` (min 3, max 20, default 6).
  - `pub fn canonical_library_widget_kind(raw: &str) -> Option<&'static str>`
  - `pub fn default_library_layout(flow_pinned: bool, downloads_pinned: bool) -> Vec<LibraryWidgetItem>` — sıra Flow, İndirilenler, Cihaz Müziği, Çalma Listeleri; Flow/İndirilenler `enabled` = ilgili bayrak.
  - `impl SettingsService`: `load_library_layout(&self, flow_pinned: bool, downloads_pinned: bool) -> DomainResult<Vec<LibraryWidgetItem>>`, `save_library_layout(Vec<_>) -> DomainResult<Vec<_>>`, `add_library_widget(&str, Option<u32>)`, `remove_library_widget(&str)`, `move_library_widget(&str, u32)`, `reorder_library_widgets(Vec<String>)`, `customize_library_widget(&str, LibraryWidgetPatch)`, `reset_library_layout(flow_pinned, downloads_pinned)` — hepsi `DomainResult<Vec<LibraryWidgetItem>>`.
  - Pinned bayraklar Kotlin'de olduğu için ilk yükleme parametre alır; anahtar varsa parametreler yok sayılır.

- [ ] **Step 1: Testleri yaz** (`library_layout.rs` içinde `#[cfg(test)]`, `home_layout.rs` testlerindeki `make_service()` deseni)
  - `default_layout_respects_pins`: `default_library_layout(false, true)` → kinds sırası `["lib_flow","lib_downloads","lib_device_music","lib_playlists"]`, `lib_flow.enabled == false`, `lib_downloads.enabled == true`.
  - `normalizes_unknown_and_duplicate_kinds`: JSON'a `{"kind":"bogus"}` ve iki `lib_playlists` yaz → yükleme sonrası `bogus` yok, `lib_playlists` sayısı 1, `order` 0..n ardışık.
  - `add_remove_customize_reset`: `lib_summary` ekle (index 0) → ilk eleman; tekrar eklemek hata/no-op (sayı 1 kalır); `customize` ile `max_items = 99` `lib_most_played` için 20'ye kırpılır; `remove` sonrası yok; `reset` varsayılana döner.
- [ ] **Step 2: Kullanıcıdan test onayı al; onay varsa `cargo test -p core-settings library_layout` → FAIL**
- [ ] **Step 3: Uygula.** `home_layout.rs`'deki `normalize_items`, `allocate_instance_id`, `sanitize_custom_title` mantığı katalog parametreli hale getirilip paylaşılır (davranış ana sayfa için aynı kalır); kopyalama yok.
- [ ] **Step 4: `cargo check -p core-settings`, onay varsa testler → PASS** (ana sayfa testleri dahil)

### Task 2: Rust liste görünümü

**Files:**
- Create: `rust/crates/core-settings/src/library_playlist_appearance.rs`
- Modify: `rust/crates/core-settings/src/lib.rs`

**Interfaces:**
- Produces:
  - `pub const LIBRARY_PLAYLIST_APPEARANCE_KEY: &str = "ui.library_playlist_appearance_v1";`
  - `#[serde(rename_all="snake_case")] pub enum PlaylistCardSpan { #[default] Normal, Wide, Full }`
  - `pub struct PlaylistAppearance { pub playlist_id: String, pub span: PlaylistCardSpan, pub shape: Option<String>, pub style: Option<String>, pub custom_cover_file: Option<String> }`
  - `pub const PLAYLIST_CARD_SHAPES: &[&str] = &["ROUNDED", "SQUIRCLE", "CIRCLE", "SHARP"];` `pub const PLAYLIST_CARD_STYLES: &[&str] = &["THEME_ADAPTIVE", "VIBRANT_GRADIENT"];` (Kotlin `QuickCardShape`/`QuickCardStyle` adları).
  - `impl SettingsService`: `playlist_appearances() -> DomainResult<Vec<PlaylistAppearance>>`, `set_playlist_appearance(PlaylistAppearance) -> DomainResult<Vec<PlaylistAppearance>>`, `clear_playlist_appearance(&str) -> DomainResult<Vec<_>>`, `prune_playlist_appearances(existing_ids: &[String]) -> DomainResult<Vec<_>>`.
  - Doğrulama: bilinmeyen shape/style → `None`; `custom_cover_file` yalnızca `^[A-Za-z0-9_-]{1,80}\.png$` (regex yerine elle karakter kontrolü), aksi `None`. Varsayılan değerli kayıt (Normal, None, None, None) saklanmaz.

- [ ] **Step 1: Testleri yaz**
  - `set_get_and_clear`: Wide + `"ROUNDED"` kaydet → geri okunur; `clear` → boş.
  - `rejects_cover_path_traversal`: `"../x.png"`, `"/a.png"`, `"a.jpg"` → `custom_cover_file == None`; `"deezer_123.png"` kabul.
  - `unknown_shape_style_dropped`: `"BLOB"` → `None`.
  - `prune_removes_missing_ids`: iki kayıt, `prune(&["a"])` → yalnızca `a`.
- [ ] **Step 2: Onaylıysa çalıştır → FAIL**
- [ ] **Step 3: Uygula**
- [ ] **Step 4: `cargo check -p core-settings`; onaylıysa testler → PASS**

### Task 3: Ad doğrulama ve son açılan listeler

**Files:**
- Modify: `rust/crates/core-library/src/lib.rs`
- Modify: `rust/crates/core-storage/src/db.rs` (v8 migration + versiyon testini 8 yap)
- Modify: `rust/crates/core-storage/src/user_data_repo.rs`

**Interfaces:**
- Produces:
  - `pub fn normalize_playlist_title(raw: &str) -> DomainResult<String>` (core-library). `LibraryService::rename_playlist` ve `create_playlist` bunu kullanır.
  - v8: `CREATE TABLE IF NOT EXISTS playlist_open_history (playlist_id TEXT PRIMARY KEY, name TEXT NOT NULL, artwork_url TEXT, opened_at INTEGER NOT NULL); PRAGMA user_version = 8;`
  - `pub struct StoredRecentPlaylist { pub playlist_id: String, pub name: String, pub artwork_url: Option<String>, pub opened_at: i64 }`
  - `impl Database`: `record_playlist_open(&self, playlist_id: &str, name: &str, artwork_url: Option<&str>, opened_at: i64) -> DomainResult<()>` (upsert + en eski kayıtları 20'ye kadar sil, tek transaction), `recent_playlists(&self, limit: u32) -> DomainResult<Vec<StoredRecentPlaylist>>` (opened_at DESC), `forget_playlist_open(&self, playlist_id: &str) -> DomainResult<()>`.
  - `clear_all_collected_user_data` `playlist_open_history`'yi de siler.

- [ ] **Step 1: Testleri yaz**
  - `normalize_title_rules`: `"  Yaz  "` → `"Yaz"`; `""`, `"   "`, `"a\u{0007}"`, 101 karakter → `Err`; 100 karakter → `Ok`.
  - `recent_playlists_capped_and_reordered`: 25 kayıt → `recent_playlists(50).len() == 20`; ilk kaydı tekrar aç → en üstte.
  - `in_memory_database_initializes` → `assert_eq!(version, 8)`.
- [ ] **Step 2: Onaylıysa çalıştır → FAIL**
- [ ] **Step 3: Uygula**
- [ ] **Step 4: `cargo check -p core-library -p core-storage`; onaylıysa testler → PASS**

### Task 4: FFI ve binding

**Files:**
- Modify: `rust/crates/android-ffi/src/lib.rs`
- Regenerate: `android/app/src/main/java/uniffi/plasmawave_core/plasmawave_core.kt`

**Interfaces:**
- Consumes: Task 1–3.
- Produces (mevcut `FfiHomeWidgetItem`/`FfiHomeWidgetCatalogEntry`/`FfiHomeWidgetPatch` yeniden kullanılır):
  - `get_library_layout(flow_pinned: bool, downloads_pinned: bool) -> FfiResult<Vec<FfiHomeWidgetItem>>`, `get_library_widget_catalog() -> Vec<FfiHomeWidgetCatalogEntry>`, `add_library_widget(kind: String, insert_at: Option<u32>)`, `remove_library_widget(instance_id: String)`, `move_library_widget(instance_id: String, to_index: u32)`, `reorder_library_widgets(ordered_instance_ids: Vec<String>)`, `customize_library_widget(instance_id: String, patch: FfiHomeWidgetPatch)`, `restore_library_layout(items: Vec<FfiHomeWidgetItem>)`, `reset_library_layout(flow_pinned: bool, downloads_pinned: bool)` — hepsi `FfiResult<Vec<FfiHomeWidgetItem>>`.
  - `enum FfiPlaylistCardSpan { Normal, Wide, Full }`; `record FfiPlaylistAppearance { playlist_id, span, shape: Option<String>, style: Option<String>, custom_cover_file: Option<String> }`; `get_playlist_appearances()`, `set_playlist_appearance(FfiPlaylistAppearance)`, `clear_playlist_appearance(playlist_id: String)`, `prune_playlist_appearances(existing_ids: Vec<String>)` — `FfiResult<Vec<FfiPlaylistAppearance>>`.
  - `normalize_playlist_title(raw: String) -> FfiResult<String>`.
  - `record FfiRecentPlaylist { playlist_id, name, artwork_url: Option<String>, opened_at: i64 }`; `record_playlist_open(playlist_id: String, name: String, artwork_url: Option<String>) -> FfiResult<()>` (zaman Rust'ta alınır), `get_recent_playlists(limit: u32) -> FfiResult<Vec<FfiRecentPlaylist>>`, `forget_playlist_open(playlist_id: String) -> FfiResult<()>`.

- [ ] **Step 1: FFI testi** (`lib.rs` sonundaki mevcut home layout testi deseniyle): `library_layout_roundtrip` — catalog 9 kind; `add_library_widget("lib_summary", Some(0))`; reload ilk eleman `lib_summary`; `set_playlist_appearance` sonra `get_playlist_appearances().len() == 1`.
- [ ] **Step 2: Uygula; `cargo check -p android-ffi`, `cargo fmt --check`, `cargo clippy -p android-ffi -p core-settings -p core-library -p core-storage -- -D warnings`** → temiz.
- [ ] **Step 3: Binding'i Global Constraints'teki komutla üret; `git status` yalnızca `plasmawave_core.kt` gösterir (Kotlin tarafında).**

### Task 5: Ortak düzenleme çekirdeği (ana sayfa davranışı aynı)

**Files:**
- Modify: `android/app/src/main/java/org/kde/plasmawave/ui/components/HomeEditSheets.kt`

**Interfaces:**
- Produces:
  - `@Composable fun EditableItemShell(title: String, accentHex: String?, indexInLayout: Int, totalCount: Int, isEditMode: Boolean, holdDurationMs: Long, allowHoldOnShell: Boolean, isDraggingThis: Boolean, dragOffsetY: Float, onAutoScroll: suspend (Float) -> Unit, onHoldProgress, onEnterEditMode, onDragStart, onDragDeltaY, onDragEnd, onMoveUp, onMoveDown, onCustomize, onRemove, modifier, content)` — `HomeEditableItemShell` bunun üstüne ince sarmalayıcı olur (`LazyListState.scrollBy` → `onAutoScroll`).
  - `AddWidgetBottomSheet(catalog: List<FfiHomeWidgetCatalogEntry>, layout: List<FfiHomeWidgetItem>, iconFor: (String) -> ImageVector, onAdd: (String) -> Unit, onDismiss)` ve `CustomizeWidgetBottomSheet(...)` — mevcut ana sayfa sayfaları bunları çağırır.
  - `HomeEditToolbar` değişmeden kitaplıkta da kullanılır.
- [ ] **Step 1: Ayır; ana sayfa çağrıları aynı parametrelerle çalışır.**
- [ ] **Step 2: `cd android && ./gradlew :app:compileDebugKotlin` → başarılı.**

### Task 6: ViewModel ve Deezer yeniden adlandırma

**Files:**
- Modify: `android/app/src/main/java/org/kde/plasmawave/deezer/DeezerGateway.kt`, `deezer/DeezerSession.kt`
- Modify: `android/app/src/main/java/org/kde/plasmawave/ui/MainViewModel.kt`

**Interfaces:**
- Produces:
  - `DeezerGateway.renamePlaylist(playlistId: String, title: String)`: `requireNumericId`; `callWithRefresh("deezer.pagePlaylist", {playlist_id, lang:"en", nb:1, start:0, tab:0, header:true})` → `DATA.DESCRIPTION` (yoksa `""`), `DATA.STATUS` (Int; yoksa **istisna fırlat**); sonra `callWithRefresh("playlist.update", {playlist_id, title, description, status})`; `results != true` ise istisna.
  - `DeezerSession.renamePlaylist(id: String, title: String) = activeGateway().renamePlaylist(id.removePrefix("deezer:"), title)`.
  - ViewModel: `libraryLayout: StateFlow<List<FfiHomeWidgetItem>>`, `libraryWidgetCatalog`, `canUndoLibraryLayout`, `addLibraryWidget/removeLibraryWidget/moveLibraryWidget/reorderLibraryWidgets/customizeLibraryWidget/undoLibraryLayoutChange/resetLibraryLayout` (ana sayfadaki undo deseni); Flow/İndirilenler widget'ı eklenince/kaldırılınca `setFlowLibraryPinned`/`setDownloadsLibraryPinned` çağrılır.
  - `playlistAppearances: StateFlow<Map<String, FfiPlaylistAppearance>>`, `setPlaylistAppearance(...)`, `resetPlaylistAppearance(id)` (kapak dosyasını da siler); liste yüklemelerinden sonra `prunePlaylistAppearances`.
  - `renamePlaylist(playlist: FfiPlaylist, newName: String)`: `core.normalizePlaylistTitle` → Deezer ise `deezerSession.renamePlaylist` + `deezerSession.playlists()` ile önbelleği yenile; yerel ise `core.renamePlaylist` + `refreshPlaylists()`. Hata → `_statusMessage` "Liste adı değiştirilemedi", state değişmez. Favoriler/Flow için çağrı reddedilir.
  - `setPlaylistCover(playlistId: String, fileName: String)` ve `playlistCoverFile(id): File` (`filesDir/playlist_covers/`). Dosya adı: `id`'deki `[^A-Za-z0-9_-]` → `_`, + `.png`.
  - `recordPlaylistOpen(playlist: FfiPlaylist)`, `recentPlaylists: StateFlow<List<FfiRecentPlaylist>>`; `deletePlaylist` sonunda `forgetPlaylistOpen`.
- [ ] **Step 1: Uygula; `./gradlew :app:compileDebugKotlin` → başarılı.**
- [ ] **Step 2: `PlaylistDetailScreen` açılışında `recordPlaylistOpen` çağır.**
- [ ] **Step 3 (elle, cihazda — kullanıcı):** gizli bir Deezer listesini uygulamadan yeniden adlandır → Deezer web'de ad değişmiş, gizli kalmış, şarkılar aynı.
- [ ] **Step 4 (elle):** uçak modunda yeniden adlandır → hata mesajı, ad değişmemiş.

### Task 7: Kitaplık ekranı düzenleme modu ve widget'lar

**Files:**
- Modify: `android/app/src/main/java/org/kde/plasmawave/ui/screens/LibraryScreen.kt`
- Create: `android/app/src/main/java/org/kde/plasmawave/ui/components/LibraryWidgets.kt` (yeni 5 widget'ın composable'ları)
- Create: `android/app/src/main/java/org/kde/plasmawave/ui/components/PlaylistAppearanceSheet.kt`

**Interfaces:**
- Consumes: Task 5, Task 6.
- Produces:
  - `LibraryScreen` tek `LazyVerticalGrid`; her widget `span = { GridItemSpan(maxLineSpan) }`; `lib_playlists` içindeki listeler `Normal → 1`, `Wide → min(2, maxLineSpan)`, `Full → maxLineSpan`. Liste modu (grid=false) span'i yok sayar.
  - Düzenleme modu: başlık alanında `homeEditHoldTrigger` (ana sayfa bekleme süresi ayarı); `BackHandler`; `HomeEditToolbar`; widget'lar `EditableItemShell` içinde; sona "Widget Ekle" butonu. Düzenleme modunda liste kartına dokunmak `PlaylistAppearanceSheet` açar (listeyi açmaz).
  - `PlaylistAppearanceSheet(playlist, appearance, canRename: Boolean, canChangeCover: Boolean, onSave(FfiPlaylistAppearance), onRename(String), onPickCover(), onRemoveCover(), onReset(), onDismiss)`. Kapak: `PickVisualMedia` → `ImageCropperDialog(targetFileName = "playlist_covers/<ad>.png")`; `ImageCropperDialog` alt dizini desteklemiyorsa hedef dizin parametresi eklenir.
  - `PlaylistCell`: `appearance.shape/style` varsa global yerine kullanılır; `custom_cover_file` varsa `ArtworkImage` dosyayı gösterir.
  - Widget'lar: `LibrarySummaryWidget` (liste/şarkı/favori sayısı + `StorageBreakdown.totalBytes`), `FavoritesShuffleWidget` (`deezerFavorites + favorites` karışık `playTrackList`), `LuckyPlaylistWidget` (görünen listelerden rastgele → `onPlaylistClick`), `MostPlayedWidget` (`mostPlayedTracks.take(maxItems)`), `RecentPlaylistsWidget` (`recentPlaylists` mevcut listelerle eşlenir, `take(maxItems)`). Boşken düzenleme dışında gizli, düzenlemede `EditModeEmptyPlaceholder` deseni.
- [ ] **Step 1: Uygula; `./gradlew :app:compileDebugKotlin` → başarılı.**

### Task 8: Doğrulama ve commit

- [ ] `cd rust && cargo fmt --check && cargo check --workspace && cargo clippy -p core-settings -p core-library -p core-storage -p android-ffi -- -D warnings`
- [ ] Desktop etkileniyorsa (workspace'te desktop crate yok; `cargo check --workspace` yeterli).
- [ ] Native lib + `./gradlew :app:assembleDebug` (Global Constraints).
- [ ] Kullanıcıya test onayı sor; onay varsa `cargo test -p core-settings -p core-library -p core-storage -p android-ffi`.
- [ ] `git diff --stat`, diff, `git status --short` incele; ilgisiz dosya yok.
- [ ] `git add -A`; staged diff incele; tek commit: `Kitaplığa düzenleme modu, widget'lar ve liste görünümü eklendi`.
- [ ] Elle kontrol listesi kullanıcıya: ana sayfa düzenleme aynı; kitaplıkta basılı tut, widget ekle/kaldır/sırala/geri al/sıfırla; liste boyut/şekil/stil/kapak/ad; Deezer adı (Task 6 adım 3–4).
