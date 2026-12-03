# Yeni Arama, Sanatçı Profili ve Albüm Kaydetme — Uygulama Planı

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Arama ekranını yenilemek ("Tümü" özeti, son aramalar, Türkçe metinler). Tam ekran sanatçı profili ve albüm sayfası eklemek. Albümleri Deezer favori albümleriyle senkron olarak kütüphaneye kaydetmek.

**Architecture:** İş mantığı Rust'ta yaşar:
- `provider-deezer`: API ve gw ayrıştırma,
- `core-library`: arama sıralama ve eşleşme kuralları,
- `core-storage`: SQLite,
- `core-settings`: kitaplık bloğu,
- `android-ffi`: FFI yüzeyi.

Deezer `gw-light` oturumu Kotlin'de kalır ve yalnızca bir UniFFI callback interface (`DeezerGwTransport`) üzerinden taşıyıcı olarak kullanılır. Compose yalnızca ekranları çizer.

**Tech Stack:** Rust (tokio, serde, rusqlite, UniFFI), Kotlin + Jetpack Compose.

**Spec:** `docs/superpowers/specs/2026-12-03-search-artist-album-design.md`

## Global Constraints

- Yeni iş mantığı Rust'ta olur. Kotlin yalnızca arayüz ve köprüdür. Kotlin'de JSON ayrıştırma yapılmaz.
- Üretim yollarında `unwrap()`, `expect()`, `panic!()` ve kontrolsüz indeksleme kullanılmaz. Panik FFI sınırını geçmez.
- **Test çalıştırmak kullanıcı onayı ister** (`cargo test` dahil). Testler yazılır, çalıştırma adımları yalnızca onaydan sonra yapılır. `cargo check`, `cargo fmt --check`, `cargo clippy` ve `assembleDebug` onaysız çalışır.
- UniFFI binding elle düzenlenmez. Üretim komutu:
  `cd rust && cargo build -p android-ffi && cargo run -p android-ffi --bin uniffi-bindgen -- generate --library target/debug/libplasmawave_core.so --language kotlin --out-dir ../android/app/src/main/java`
  Bu komut yalnızca `uniffi/plasmawave_core/plasmawave_core.kt` dosyasını değiştirmelidir.
- Native lib komutu:
  `cd rust && cargo ndk -t arm64-v8a -t x86_64 -o ../android/app/src/main/jniLibs build -p android-ffi --release --locked`
  Ardından: `cd android && ./gradlew :app:assembleDebug`.
- DB göçü v9 yalnızca tablo ekler, mevcut tablolara dokunmaz.
- Arayüz metinleri Türkçedir.
- Mevcut async runtime kullanılır: `PlasmaWaveCore.tokio_runtime.block_on` ve paralellik için `tokio::join!`. Yeni runtime veya yeni bağımlılık eklenmez.
- Kayıtlı albüm önbelleği yalnızca başarılı bir Deezer yanıtıyla değiştirilir. Hata ya da ayrıştırılamayan yanıt önbelleği silmez.
- Commit kuralı (AGENTS.md): görevler arasında commit yapılmaz. Tüm doğrulamalar geçtikten sonra Görev 9'da tek bir yerel commit oluşturulur, mesajı Türkçe olur. Push yapılmaz.

## Review Focus

1. **Türkçe ve aksanlı isimler.** "sezen aksu", "SEZEN AKSU" ve "Sezen Aksu" aynı sanatçıyla eşleşmeli; "Şebnem Ferah" ile "sebnem ferah" de öyle. Bu iş `normalize_for_match` ile yapılır. Test: Görev 2.
2. **Hızlı yazma.** Geç gelen eski bir özet yanıtı yeni sorgunun sonucunun üzerine yazılmamalı. ViewModel, sonucu yazmadan önce sorgunun hâlâ güncel olduğunu kontrol eder. Kontrol adımı: Görev 8.
3. **Çevrimdışıyken veya hata alınırken kaydetme.** Kalp ikonu eski hâline döner ve mesaj gösterilir. Önbellek tutarlı kalır. Arka arkaya iki dokunuş kaydı bozmaz (işlem idempotent). Test: Görev 4.
4. **Başarısız veya boş senkron.** Ağ hatası ya da bozuk JSON önbelleği silmez. Gerçekten boş bir liste ise önbelleği boşaltır. Test: Görev 4.
5. **`record_type` alanı eksik veya bilinmeyen.** Bu albümler "Albümler" satırına düşer; `single` ve `ep` olanlar "Single ve EP'ler" satırına gider. Test: Görev 2.

---

### Görev 1: provider-deezer — `record_type`, benzer sanatçılar, gw albüm yardımcıları

**Files:**
- Modify: `rust/crates/core-domain/src/models.rs:26-31`. `Album`'e `#[serde(default)] pub record_type: Option<String>` eklenir.
- Modify: `rust/crates/provider-deezer/src/api.rs`:
  - `DzAlbumSimple` yapısına `#[serde(default)] record_type: Option<String>` eklenir ve `into_album` içinde taşınır.
  - `DzAlbumDetail` yapısına aynı alan eklenir.
  - `get_artist_related` eklenir.
- Create: `rust/crates/provider-deezer/src/gw_albums.rs`. Ardından `lib.rs`'e `pub mod gw_albums;` eklenir.
- Test: `api.rs` ve `gw_albums.rs` içinde `#[cfg(test)]` modülleri.

**Interfaces:**
- Produces:
  - `DeezerClient::get_artist_related(&self, artist_id: u64, page: PageRequest) -> DomainResult<Page<Artist>>`. Uç nokta `/artist/{id}/related`. Eşleme `DzArtistDetail::into_artist` ile yapılır.
  - `gw_albums::GwCall { pub method: &'static str, pub body: serde_json::Value }`
  - `gw_albums::add_favorite_album(album_num_id: u64) -> GwCall`
  - `gw_albums::remove_favorite_album(album_num_id: u64) -> GwCall`
  - `gw_albums::list_favorite_albums(user_id: &str, start: u32, nb: u32) -> GwCall`
  - `gw_albums::parse_favorite_albums(results_json: &str) -> DomainResult<GwAlbumPage>`, burada `GwAlbumPage { pub albums: Vec<GwAlbum>, pub total: Option<u32> }`.
  - `gw_albums::GwAlbum { pub id: String /* "deezer:<n>" */, pub title: String, pub artist_name: String, pub cover_url: Option<String>, pub release_date: Option<String>, pub nb_tracks: u32, pub record_type: Option<String> }`
  - `gw_albums::is_success(results_json: &str) -> bool`. Girdi `{"success":true}` veya `{"value":...}` ise `true` döner.

- [ ] **Step 1: Gerçek gw yanıt biçimini doğrula.**
  - Metot adlarını ve yanıt şeklini belirle. Adaylar: `favorite_album.add` / `favorite_album.remove` (gövde `{"ALB_ID":"<n>"}`); liste için `deezer.pageProfile` (`{"user_id","tab":"albums","nb":<n>,"start":<n>}`, sonuç `TAB.albums.data` ve `TAB.albums.total`).
  - Kaynaklar: açık kaynak Deezer istemcileri (deemix/refreezer `gw` modülleri) ya da kullanıcının cihazında bir debug log çağrısı.
  - Doğrulanan biçimi bir fixture olarak test modülüne yaz. Biçim plandakinden farklıysa ayrıştırıcıyı ona göre uyarla ve bunu raporla.
- [ ] **Step 2: Testleri yaz.**
  - `parse_favorite_albums_maps_fields`: fixture içindeki `ALB_ID: "302127"` → `id == "deezer:302127"`. `ALB_TITLE`, `ART_NAME`, `NUMBER_TRACK` ve `PHYSICAL_RELEASE_DATE` eşlenir. `ALB_PICTURE` hash'i → `cover_url` `https://e-cdns-images.dzcdn.net/images/cover/<hash>/250x250-000000-80-0-0.jpg`.
  - `parse_favorite_albums_rejects_garbage`: girdi `"not json"` → `Err`.
  - `parse_favorite_albums_empty_list_is_ok`: boş `data` → `Ok` ve boş liste.
  - `add_favorite_album_body`: `add_favorite_album(42).body == json!({"ALB_ID":"42"})`.
  - `album_simple_reads_record_type`: `{"id":1,"title":"x","record_type":"single"}` → `into_album().record_type == Some("single")`.
  - `is_success_accepts_flags`: `{"success":true}` → `true`; `{}` → `false`.
- [ ] **Step 3: Uygula.** Kapak hash'inden URL üretilirken `artwork.rs`'de uygun bir yardımcı varsa o kullanılır, yoksa `gw_albums` içinde özel bir `fn` yazılır.
- [ ] **Step 4: Kontrol.** `cd rust && cargo check -p core-domain -p provider-deezer` temiz olmalı. Onay varsa `cargo test -p provider-deezer gw_albums` ve `album_simple` geçmeli.

### Görev 2: core-library — en iyi sonuç, isim eşleşmesi, diskografi ayrımı

**Files:**
- Create: `rust/crates/core-library/src/search.rs`. `lib.rs`'e `pub mod search;` eklenir.
- Gerekirse `core-library/Cargo.toml`'a `provider-deezer` bağımlılığı eklenir (yalnızca `normalize_for_match` için). Döngüsel bağımlılık oluşursa `normalize_for_match` yerine `core-domain`'de aynı davranışta bir yardımcı açılır ve `artwork.rs` onu çağırır.

**Interfaces:**
- Produces:
  - `pub enum TopResult { Artist(Artist), Album(Album), Track(Track) }`
  - `pub fn pick_top_result(query: &str, artists: &[Artist], albums: &[Album], tracks: &[Track]) -> Option<TopResult>`. Kural spec'teki gibidir:
    1. Sanatçı adı normalize edilmiş sorguya eşitse o sanatçı.
    2. Yoksa başlığı eşit olan ilk albüm.
    3. Yoksa ilk şarkı.
    4. Yoksa ilk sanatçı.
  - `pub fn best_name_match<'a, T>(name: &str, items: &'a [T], key: impl Fn(&T) -> &str) -> Option<&'a T>`. Sıra: tam eşleşme (normalize edilmiş), sonra içerme, sonra ilk öğe. Liste boşsa `None` döner.
  - `pub fn split_discography(albums: Vec<Album>) -> (Vec<Album>, Vec<Album>)`. İlk dönen değer albümler, ikincisi single ve EP'ler. `record_type` değeri `single` veya `ep` olanlar ikinci listeye gider (büyük/küçük harf duyarsız). Gerisi ve `None` olanlar birinci listeye gider.

- [ ] **Step 1: Testleri yaz.**
  - `top_result_prefers_exact_artist`: sorgu `"sezen aksu"`, sanatçılar `["Sezen Aksu"]`, şarkı var → `Artist`.
  - `top_result_handles_turkish_letters`: `"sebnem ferah"` ile `"Şebnem Ferah"` → `Artist`.
  - `top_result_falls_back_to_album_then_track`: sanatçı eşleşmiyor, albüm başlığı tam eşleşiyor → `Album`. Albüm de eşleşmiyorsa → ilk `Track`.
  - `top_result_empty_is_none`: hepsi boş → `None`.
  - `best_name_match_order`: `"daft"` ile `["Daft Punk Tribute","Daft"]` → `"Daft"`.
  - `split_discography_buckets`: `album`, `single`, `EP` ve `None` → (2, 2).
- [ ] **Step 2: Uygula.**
- [ ] **Step 3: Kontrol.** `cargo check -p core-library` temiz olmalı. Onay varsa `cargo test -p core-library search` geçmeli.

### Görev 3: core-storage — göç v9, kayıtlı albümler, son aramalar

**Files:**
- Modify: `rust/crates/core-storage/src/db.rs`. v8 bloğunun ardından `if version < 9` bloğu eklenir; v8 ile aynı transaction ve hata deseni kullanılır.
- Create: `rust/crates/core-storage/src/saved_albums_repo.rs`. `lib.rs`'e mod ve `pub use` eklenir.

**Interfaces:**
- Göç v9:
  ```sql
  CREATE TABLE IF NOT EXISTS saved_albums (
      album_id TEXT PRIMARY KEY, title TEXT NOT NULL, artist_name TEXT NOT NULL,
      cover_url TEXT, release_date TEXT, nb_tracks INTEGER NOT NULL DEFAULT 0,
      record_type TEXT, saved_at INTEGER NOT NULL);
  CREATE INDEX IF NOT EXISTS idx_saved_albums_saved_at ON saved_albums(saved_at DESC);
  CREATE TABLE IF NOT EXISTS recent_searches (
      query TEXT PRIMARY KEY, searched_at INTEGER NOT NULL);
  PRAGMA user_version = 9;
  ```
- Produces (`impl Database`):
  - `pub struct StoredSavedAlbum { album_id, title, artist_name, cover_url: Option<String>, release_date: Option<String>, nb_tracks: u32, record_type: Option<String>, saved_at: u64 }`
  - `list_saved_albums(&self) -> DomainResult<Vec<StoredSavedAlbum>>`: `saved_at DESC` sırasıyla.
  - `is_album_saved(&self, album_id: &str) -> DomainResult<bool>`
  - `upsert_saved_album(&self, a: &StoredSavedAlbum) -> DomainResult<()>`
  - `delete_saved_album(&self, album_id: &str) -> DomainResult<()>`
  - `replace_saved_albums(&self, all: &[StoredSavedAlbum]) -> DomainResult<()>`: tek transaction içinde silip ekler.
  - `clear_saved_albums(&self) -> DomainResult<()>`
  - `add_recent_search(&self, query: &str) -> DomainResult<()>`:
    - `query` kırpılır, boşsa hiçbir şey yapmaz.
    - Aynı sorgu varsa `searched_at` güncellenir.
    - Ardından en fazla 20 kayıt kalacak şekilde eskiler silinir.
  - `recent_searches(&self) -> DomainResult<Vec<String>>`: `searched_at DESC`.
  - `remove_recent_search(&self, query: &str) -> DomainResult<()>`
  - `clear_recent_searches(&self) -> DomainResult<()>`

- [ ] **Step 1: Testleri yaz** (mevcut repo testlerindeki bellek içi `Database` kurulum deseniyle).
  - `migration_v9_creates_tables`: `user_version == 9` ve iki tablo da var.
  - `replace_saved_albums_is_atomic_and_ordered`: 3 albüm eklenir, 2'lik bir liste ile değiştirilir → `list` 2 albüm döner ve sıra `saved_at DESC`.
  - `upsert_twice_keeps_one_row`: aynı albüm iki kez eklenir → 1 satır.
  - `recent_searches_dedup_and_cap`: 25 farklı sorgu ve ardından ilk sorgu tekrar eklenir → 20 kayıt, en üstte tekrar eklenen sorgu.
  - `recent_search_blank_ignored`: `"   "` → kayıt yok.
- [ ] **Step 2: Uygula.**
- [ ] **Step 3: Kontrol.** `cargo check -p core-storage` temiz olmalı. Onay varsa `cargo test -p core-storage` geçmeli.

### Görev 4: android-ffi — tipler, taşıyıcı, arama özeti, profil, kayıtlı albümler

**Files:**
- Modify: `rust/crates/android-ffi/src/lib.rs`.
  - Bu dosya çok büyük. Yeni FFI metotları `#[uniffi::export] impl PlasmaWaveCore` bloğunun içinde ayrı bir bölüm başlığı altında toplanır.
  - Saf yardımcılar gerekirse aynı crate'te yeni bir `src/catalog.rs` dosyasına konur.

**Interfaces:**
- Consumes: Görev 1–3'ün tüm `Produces` öğeleri.
- Produces (FFI, Kotlin tarafındaki adlar camelCase olur):
  - `FfiError`'a `NotAuthenticated` varyantı eklenir. Mesajı: `"Deezer oturumu gerekli"`.
  - `FfiAlbum`'a `record_type: Option<String>` eklenir. Bütün `FfiAlbum { .. }` kurulumları güncellenir. `search_deezer_albums` ve `get_deezer_artist_albums` `record_type`'ı artık taşır.
  - Taşıyıcı arayüzü:
    ```rust
    #[uniffi::export(callback_interface)]
    pub trait DeezerGwTransport: Send + Sync {
        /// `body_json` gw gövdesi; dönüş: açılmış `results` JSON metni.
        fn call(&self, method: String, body_json: String) -> Result<String, FfiError>;
    }
    ```
    Kullanılan UniFFI sürümü `callback_interface` yerine `with_foreign` istiyorsa o kullanılır; Kotlin arayüz adı aynı kalır.
  - Arama özeti tipleri:
    - `FfiSearchTopKind { Artist, Album, Track }`
    - `FfiSearchTopResult { kind: FfiSearchTopKind, artist: Option<FfiArtist>, album: Option<FfiAlbum>, track: Option<FfiTrack> }`
    - `FfiSearchOverview { top_result: Option<FfiSearchTopResult>, tracks: Vec<FfiTrack>, artists: Vec<FfiArtist>, albums: Vec<FfiAlbum>, playlists: Vec<FfiPlaylist> }`
  - `FfiArtistProfile { artist: FfiArtist, top_tracks: Vec<FfiTrack>, albums: Vec<FfiAlbum>, singles: Vec<FfiAlbum>, related: Vec<FfiArtist> }`
  - `search_deezer_overview(&self, query: String) -> FfiResult<FfiSearchOverview>`:
    - Şarkılar `search_all` mantığıyla alınır (yerel + dev + Deezer), ilk 4'ü kullanılır.
    - Sanatçı, albüm ve çalma listesi aramaları `tokio::join!` ile paralel çalışır, her biri 10 sonuçla sınırlı.
    - Bir dal hata verirse o dal boş olur ve `log::warn` yazılır (sorgu metni loglanmaz).
    - Sorgu kırpıldıktan sonra boşsa boş özet döner.
  - `get_deezer_artist_profile(&self, artist_id: String) -> FfiResult<FfiArtistProfile>`:
    - Sanatçı detayı başarısızsa `Err` döner.
    - Top 10 şarkı, 100 albüm (`split_discography` ile ayrılır) ve 10 benzer sanatçı paralel çekilir. Bunlardan biri başarısız olursa yalnızca o bölüm boş kalır.
  - `resolve_deezer_artist_by_name(&self, name: String) -> FfiResult<Option<FfiArtist>>`: `search_artists` sonucuna `best_name_match` uygulanır.
  - `resolve_deezer_album_by_name(&self, album: String, artist: String) -> FfiResult<Option<FfiAlbum>>`:
    - Arama `"{artist} {album}"` sorgusuyla yapılır, sonra `best_name_match` başlığa göre uygulanır.
    - Albüm adı boşsa `Ok(None)` döner.
  - Son aramalar: `get_recent_searches() -> FfiResult<Vec<String>>`, `add_recent_search(query: String) -> FfiResult<()>`, `remove_recent_search(query: String) -> FfiResult<()>`, `clear_recent_searches() -> FfiResult<()>`.
  - Kayıtlı albümler:
    - `get_saved_albums() -> FfiResult<Vec<FfiAlbum>>`
    - `is_album_saved(album_id: String) -> FfiResult<bool>`
    - `set_album_saved(album: FfiAlbum, saved: bool, transport: Box<dyn DeezerGwTransport>) -> FfiResult<bool>`, `saved` değerini döner.
    - `sync_saved_albums(transport: Box<dyn DeezerGwTransport>) -> FfiResult<Vec<FfiAlbum>>`
  - `clear_deezer_user` içinde `self.database.clear_saved_albums()` de çağrılır. Hata loglanır ama çıkışı engellemez.

- `set_album_saved` algoritması:
  1. `settings.deezer_user_id` yoksa `Err(NotAuthenticated)` döner.
  2. Albüm kimliği `deezer:` önekinden ayrılır ve sayıya çevrilir; çevrilemezse `OperationFailed`.
  3. Önceki durum okunur (`is_album_saved`), sonra iyimser yazılır: `saved` ise `upsert` (`saved_at = now_epoch_ms()`), değilse `delete`.
  4. Taşıyıcı `add_favorite_album` veya `remove_favorite_album` ile çağrılır.
  5. Hata olursa ya da `is_success` false dönerse önceki durum geri yüklenir ve hata döner. Albüm zaten kayıtlıysa veya zaten kayıtlı değilse işlem başarılı sayılır (Deezer'ın "already" hatası da başarı kabul edilir).
- `sync_saved_albums` algoritması:
  1. `user_id` yoksa `NotAuthenticated`.
  2. `start = 0`, `nb = 100` ile döngü kurulur: `list_favorite_albums` çağrılır, `parse_favorite_albums` ile ayrıştırılır, sonuçlar biriktirilir. Döngü şu koşullardan biriyle biter: sayfa 100'den az sonuç döner, `total`'e ulaşılır ya da 20 sayfa sınırına gelinir.
  3. Herhangi bir sayfa hata verirse `Err` döner ve önbelleğe dokunulmaz.
  4. Başarılıysa `replace_saved_albums` çağrılır. `saved_at` değerleri liste sırasını korumak için `now - index` olarak atanır.

- [ ] **Step 1: Testleri yaz** (`android-ffi` test modülünde, sahte bir `DeezerGwTransport` ile).
  - `set_album_saved_rolls_back_on_transport_error`: taşıyıcı `Err` döner → `is_album_saved` yine `false`, sonuç `Err`.
  - `set_album_saved_twice_is_idempotent`: iki kez `true` → 1 satır.
  - `sync_failure_keeps_cache`: önbellekte 2 albüm var, taşıyıcı bozuk JSON döner → `Err` ve önbellekte hâlâ 2 albüm.
  - `sync_empty_list_clears_cache`: geçerli bir boş liste → önbellek boş.
  - `set_album_saved_requires_login`: `deezer_user_id = None` → `Err(FfiError::NotAuthenticated)`.
  - `overview_blank_query_is_empty`: `"  "` → tüm listeler boş, `top_result` `None`.
- [ ] **Step 2: Uygula.**
- [ ] **Step 3: Kontrol.** `cargo check -p android-ffi`, `cargo fmt --check` ve `cargo clippy -p android-ffi -p provider-deezer -p core-library -p core-storage -p core-domain -- -D warnings` temiz olmalı. Onay varsa `cargo test -p android-ffi saved_album overview` geçmeli.
- [ ] **Step 4: Binding'leri yeniden üret** (Global Constraints'teki komutla). `git status` çıktısında yalnızca `plasmawave_core.kt` değişmiş olmalı.

### Görev 5: core-settings — `lib_saved_albums` bloğu ve tek seferlik ekleme

**Files:**
- Modify: `rust/crates/core-settings/src/library_layout.rs`.

**Interfaces:**
- `canonical_library_widget_kind` içine `"lib_saved_albums"` eklenir.
- Katalog kaydı: `entry("lib_saved_albums", "block", "Albümler", "Kaydettiğin albümler; Deezer ile senkron", HomeWidgetStyle::Minimal, 1, 1, 1)`. Bu kayıt katalogda `lib_playlists`'in hemen önüne konur.
- `default_library_layout` listesinde `("lib_saved_albums", true)` girdisi `lib_playlists`'in önüne eklenir.
- `pub const LIBRARY_SAVED_ALBUMS_INSERTED_KEY: &str = "ui.library_saved_albums_inserted_v1";`
- `load_library_layout_locked` güncellenir. Kayıtlı bir düzen yüklendiğinde ve bu işaret yoksa:
  1. Düzende `lib_saved_albums` yoksa, `lib_playlists`'in indeksine eklenir (o da yoksa sona) ve düzen kaydedilir.
  2. Her durumda işaret `"1"` olarak yazılır.
  - İşaret zaten varsa hiçbir şey yapılmaz.

- [ ] **Step 1: Testleri yaz.**
  - Mevcut `assert_eq!(library_widget_catalog().len(), 9)` değeri 10 yapılır.
  - `saved_albums_inserted_once_into_existing_layout`: `lib_playlists` içeren kayıtlı bir düzen yüklenir → blok `lib_playlists`'in önünde. Blok kaldırılıp düzen tekrar yüklenir → blok geri gelmez.
  - `default_layout_contains_saved_albums_before_playlists`.
- [ ] **Step 2: Uygula.**
- [ ] **Step 3: Kontrol.** `cargo check -p core-settings` temiz olmalı. Onay varsa `cargo test -p core-settings library_layout` geçmeli.

### Görev 6: Kotlin köprüsü — taşıyıcı adaptörü ve ViewModel API'leri

**Files:**
- Modify: `android/app/src/main/java/org/kde/plasmawave/deezer/DeezerGateway.kt`. `fun rawCall(method: String, bodyJson: String): String = callWithRefresh(method, JSONObject(bodyJson)).toString()` eklenir.
- Modify: `deezer/DeezerSession.kt`. `fun gwTransport(): DeezerGwTransport` eklenir. Bu, `activeGateway().rawCall` çağıran bir nesne döndürür. Hatalar `FfiException.OperationFailed(reason = "Deezer isteği başarısız oldu")` olarak sarılır; mesaj bilinçli olarak sabittir, token veya çerez içermez.
- Modify: `ui/MainViewModel.kt`.

**Interfaces:**
- Consumes: Görev 4 FFI'ı.
- Produces (ViewModel):
  - `val savedAlbums: StateFlow<List<FfiAlbum>>`
  - `val savedAlbumIds: StateFlow<Set<String>>`
  - `fun toggleAlbumSaved(album: FfiAlbum)`:
    1. Durum iyimser olarak güncellenir.
    2. `Dispatchers.IO` üzerinde `core.setAlbumSaved(album, !saved, deezerSession.gwTransport())` çağrılır.
    3. Hata olursa `savedAlbums` ve `savedAlbumIds` önbellekten yeniden okunur ve `_statusMessage` ayarlanır. Mesajlar: `NotAuthenticated` için "Albüm kaydetmek için Deezer'a giriş yap", diğer hatalar için "Albüm kaydedilemedi".
    4. Başarılıysa mesaj "Kitaplığa eklendi" veya "Kitaplıktan kaldırıldı" olur.
  - `fun syncSavedAlbums()`: IO üzerinde çalışır, hata yalnızca loglanır. Uygulama açılışında oturum geri yüklendikten sonra ve `login` başarılı olduktan sonra çağrılır.
  - `disconnectDeezer()` içinde `savedAlbums` ve `savedAlbumIds` boşaltılır. Önbelleği Rust `clear_deezer_user` siler.
  - `suspend fun getArtistProfile(artistId: String): FfiArtistProfile?`
  - `suspend fun resolveArtist(name: String): FfiArtist?`
  - `suspend fun resolveAlbum(album: String, artist: String): FfiAlbum?`
  - `val recentSearches: StateFlow<List<String>>`, `fun commitRecentSearch(query: String)`, `fun removeRecentSearch(query: String)`, `fun clearRecentSearches()`.
  - `enum class SearchCategory` içine `ALL` eklenir ve varsayılan yapılır.
  - `val searchOverview: StateFlow<FfiSearchOverview?>`

- [ ] **Step 1: Uygula.**
- [ ] **Step 2: Kontrol.** `cd android && ./gradlew :app:compileDebugKotlin` başarılı olmalı.

### Görev 7: Alt ekran yığını, sanatçı profili ve albüm sayfası

**Files:**
- Modify: `android/app/src/main/java/org/kde/plasmawave/MainActivity.kt`:
  - `SubScreen.ArtistDetail(val artistId: String, val seed: FfiArtist?)` ve `SubScreen.AlbumDetail(val album: FfiAlbum)` eklenir.
  - Yalnızca bu iki tür için `detailStack: SnapshotStateList<SubScreen>` kurulur. Detaydan detaya geçince yığına eklenir; geri tuşu ve `BackHandler` bir öncekine döner; yığın boşalınca `SubScreen.None` olur.
  - Tam oynatıcının `onArtistClick` ve `onAlbumClick` geri çağrıları değişir:
    - `resolveArtist` veya `resolveAlbum` çağrılır.
    - Sonuç varsa ilgili detay ekranı açılır.
    - `null` dönerse mevcut `navigateToSearch` yoluna düşülür.
- Create: `android/app/src/main/java/org/kde/plasmawave/ui/screens/ArtistScreen.kt`
- Create: `android/app/src/main/java/org/kde/plasmawave/ui/screens/AlbumScreen.kt`

**Interfaces:**
- `@Composable fun ArtistScreen(viewModel: MainViewModel, artistId: String, seed: FfiArtist?, onBack: () -> Unit, onAlbumClick: (FfiAlbum) -> Unit, onArtistClick: (FfiArtist) -> Unit)`:
  - Profil yüklenirken `seed` ile başlık hemen gösterilir.
  - Başlık alanında büyük fotoğraf (`upscale_artwork_url` zaten Rust'ta yapılıyorsa ham URL kullanılır), isim ve "`N` hayran" yazısı. Sayı, bin ayracıyla Türkçe biçimlendirilir.
  - Butonlar: "Çal" (`playTrackList(top, 0)`) ve "Karıştır" (karıştırılmış kopya ile `playTrackList`). Mevcut karıştırma API'si varsa o kullanılır.
  - "Popüler" bölümü: 5 `TrackListItem`, altında "Daha fazla" / "Daha az" geçişi.
  - "Albümler", "Single ve EP'ler" ve "Benzer sanatçılar" bölümleri `LazyRow` olarak gösterilir. Boş olan bölüm gizlenir.
  - Yükleme hatasında "Sanatçı yüklenemedi" mesajı ve "Tekrar dene" butonu gösterilir.
- `@Composable fun AlbumScreen(viewModel: MainViewModel, album: FfiAlbum, onBack: () -> Unit, onArtistClick: (String) -> Unit)`:
  - Parçalar `getAlbumTracks` ile alınır. Mevcut `SearchScreen` mantığındaki `album`/`artworkUrl` doldurma burada da uygulanır.
  - Ayrıntılar `getDeezerAlbum` ile çekilir (yıl ve parça sayısı).
  - Başlık alanında kapak, başlık, sanatçı (tıklanabilir) ve "Yıl · N şarkı · X dk" satırı.
  - Butonlar: "Çal", "Karıştır" ve kalp ikonu. Kalbin durumu `savedAlbumIds` ile belirlenir, tıklanınca `toggleAlbumSaved` çağrılır. İçerik açıklamaları "Kitaplığa kaydet" / "Kitaplıktan kaldır".
  - Sanatçı adına tıklanınca `resolveArtist(album.artistName)` çağrılır ve profil açılır.
- Her iki ekran da `LocalPlasmaColors`, `ArtworkImage`, `TrackListItem` ve `bottomBarClearance()` kullanır. Uzun basış `openTrackMenu` açar.

- [ ] **Step 1: Uygula.**
- [ ] **Step 2: Kontrol.** `./gradlew :app:compileDebugKotlin` başarılı olmalı.

### Görev 8: Yeni arama ekranı

**Files:**
- Modify (yeniden yazım): `android/app/src/main/java/org/kde/plasmawave/ui/screens/SearchScreen.kt`. Eski albüm ve sanatçı `ModalBottomSheet`'leri ile `autoOpenArtistForQuery` kaldırılır.
- Modify: `MainActivity.kt`. `SearchScreen`'e `onArtistClick` ve `onAlbumClick` geri çağrıları verilir; bunlar Görev 7'deki yığına ekleme yapar.
- Modify: `ui/MainViewModel.kt`, `search()` fonksiyonu.

**Interfaces:**
- `@Composable fun SearchScreen(viewModel: MainViewModel, onPlaylistClick: (FfiPlaylist) -> Unit, onArtistClick: (FfiArtist) -> Unit, onAlbumClick: (FfiAlbum) -> Unit, modifier: Modifier = Modifier)`
- `search()` değişiklikleri:
  - `ALL` kategorisi `core.searchDeezerOverview(q)` çağırır.
  - Sonuç yazılmadan önce `if (_searchQuery.value.trim() != q) return@launch` kontrolü yapılır. Bu kontrol tüm kategoriler için geçerlidir.
  - Mevcut 250 ms debounce ve iptal davranışı korunur.
- `externalSearchTrigger` ile `ARTISTS` gelirse yalnızca Sanatçılar çipi açılır; otomatik sheet açılmaz. Bu yol artık yalnızca eşleşme bulunamayan durumda kullanılıyor.

Ekran içeriği:
- **Arama alanı:** Placeholder "Şarkı, sanatçı, albüm ara". IME aksiyonu `Search` ve basıldığında `commitRecentSearch(query)` çağrılır. Bir sonuca dokunulduğunda da aynı çağrı yapılır.
- **Sorgu boşken:** "Son aramalar" başlığı ve sağında "Temizle". Her satırda saat ikonu, sorgu ve ✕. Satıra dokunmak sorguyu doldurup arar. Liste boşsa "Şarkı, sanatçı veya albüm ara" ipucu gösterilir.
- **Filtre çipleri:** Tümü · Şarkılar · Sanatçılar · Albümler · Çalma listeleri.
- **Tümü görünümü:**
  - "En iyi sonuç" kartı. Görsel türe göre yuvarlak (sanatçı) veya kare olur. Altında tür etiketi: "Sanatçı", "Albüm · {sanatçı}" ya da "Şarkı · {sanatçı}".
  - "Şarkılar" (4 `TrackListItem`), "Sanatçılar" (yuvarlak `LazyRow`), "Albümler" (kare `LazyRow`) ve "Çalma listeleri" bölümleri. Her bölüm başlığının sağında "Tümünü gör" çipe geçirir. Boş bölüm gizlenir.
- **Çip görünümleri:** Mevcut listeler korunur.
  - Albüm satırına tıklamak `onAlbumClick`, sanatçı satırına tıklamak `onArtistClick` çağırır.
  - Alt metinler: albümde "{sanatçı} · Albüm", sanatçıda "Sanatçı".
- **Sonuç yok:** "\"{query}\" için sonuç bulunamadı".

- [ ] **Step 1: Uygula.**
- [ ] **Step 2: Kontrol.** `./gradlew :app:compileDebugKotlin` başarılı olmalı.

### Görev 9: Kitaplık bloğu, son doğrulama ve commit

**Files:**
- Modify: `android/app/src/main/java/org/kde/plasmawave/ui/screens/LibraryScreen.kt`. `when (widget.kind)` (yaklaşık satır 801) ve edit-mode önizleme `when (item.kind)` (yaklaşık satır 611) dallarına `"lib_saved_albums"` eklenir.

Blok içeriği:
- "Albümler" başlığı ve sayı.
- `savedAlbums` içinden kare kapak ve başlıklarla bir `LazyRow`. Dokununca `onAlbumClick` çağrılır.
- Liste boşsa "Albüm sayfasındaki ♡ ile albümleri buraya kaydet" metni gösterilir.

`LibraryScreen` imzasına `onAlbumClick: (FfiAlbum) -> Unit = {}` eklenir. `MainActivity` bunu yığına bağlar.

- [ ] **Step 1: Uygula.** `./gradlew :app:compileDebugKotlin` başarılı olmalı.
- [ ] **Step 2: Rust doğrulaması.** `cd rust && cargo fmt --check && cargo check --workspace && cargo clippy -p core-domain -p provider-deezer -p core-library -p core-storage -p core-settings -p android-ffi -- -D warnings`
- [ ] **Step 3: Android build.** Native lib ve `./gradlew :app:assembleDebug` (Global Constraints'teki komutlarla). Workspace'te desktop crate'i yok; `cargo check --workspace` yeterli.
- [ ] **Step 4: Test onayı.** Kullanıcıya test çalıştırma onayı sorulur. Onay varsa `cargo test -p provider-deezer -p core-library -p core-storage -p core-settings -p android-ffi`.
- [ ] **Step 5: Diff incelemesi.** `git diff --stat`, `git diff` ve `git status --short` incelenir. İlgisiz bir dosya varsa dur ve kullanıcıya bildir.
- [ ] **Step 6: Commit.** `git add -A`, staged diff incelenir, sonra şu mesajla commit oluşturulur:
  `Arama ekranı yenilendi; sanatçı profili, albüm sayfası ve Deezer senkronlu albüm kaydetme eklendi`
  Push yapılmaz.
- [ ] **Step 7: Elle doğrulama (kullanıcıyla).** Cihazda şu senaryolar denenir:
  - arama → en iyi sonuç → sanatçı profili → albüm → ♡ → kitaplıktaki "Albümler" bloğu,
  - Deezer uygulamasında albümün göründüğü,
  - oynatıcıdan sanatçıya gitme.
  Gerçek gw metot adları ancak bu adımda kesin doğrulanmış olur; rapora yazılır.
