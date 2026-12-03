# Yeni Arama, Sanatçı Profili ve Albüm Kaydetme — Tasarım

Tarih: 2026-12-03

## Amaç ve neden

Kullanıcı arama ekranını eski ve kullanışsız buluyor. Ayrıca iki eksik var:

- Bir sanatçıya gidince gerçek bir profil sayfası açılmıyor.
- Albümler kütüphaneye kaydedilemiyor.

Kullanıcı neyin eklenmesi gerektiğine bizim karar vermemizi istedi. Ölçüt, popüler müzik platformlarında ortak olan kullanım desenleri. Hiçbir platformun görünümü birebir kopyalanmayacak.

## Mevcut durum

- `android/.../ui/screens/SearchScreen.kt` dört sekmeli: Tracks, Albums, Artists, Playlists.
  - Aynı anda yalnız bir kategori gösteriliyor. Metinler İngilizce.
  - Kategori sonuçları `MainViewModel.search()` ile tek tek çekiliyor (`searchAll`, `searchDeezerAlbums/Artists/Playlists`).
  - 250 ms gecikme (debounce) var.
- Sanatçıya tıklamak yalnızca "Top Tracks" `ModalBottomSheet`'ini açıyor. Albüme tıklamak yalnızca parça listesi sheet'ini açıyor.
- Rust FFI'da `get_deezer_artist`, `get_deezer_artist_albums` ve `get_deezer_album` var.
  - Sanatçı albümleri hiçbir ekranda kullanılmıyor.
  - `FfiAlbum` ve `DzAlbumSimple` içinde `record_type` alanı yok.
  - Benzer sanatçı uç noktası (`/artist/{id}/related`) da yok.
- Tam oynatıcıdaki sanatçı/albüm tıklaması `navigateToSearch(name, ARTISTS|ALBUMS)` ile isim araması yapıyor. Ardından ilk eşleşen sanatçının sheet'i açılıyor.
  - `FfiTrack` içinde `artist_id` ve `album_id` alanları yok.
- Albüm kaydetme hiç yok. Ne tablo ne de Deezer çağrısı mevcut.
- Deezer oturumu (ARL çerezi, `api_token`, `gw-light.php` çağrıları, yeniden deneme ve oturum yenileme) tamamen Kotlin'de: `deezer/DeezerGateway.kt` ve `DeezerSession.kt`.
  - Favori şarkılar `favorite_song.add/remove/getList` ile Deezer'a senkronize ediliyor.
- Kitaplık ekranı Rust'a ait bir widget düzeniyle çalışıyor: `core-settings/src/library_layout.rs`, katalogda 9 tür.
- Rust SQLite şeması `PRAGMA user_version` ile göç ediyor. Şu an 8. sürümde (`core-storage/src/db.rs`).

## Hedefler

1. **Yeni arama ekranı**
   - Arama boşken son aramalar listelenir. Tek tek silinebilir; "Tümünü temizle" de var.
   - Sorgu varken filtre çipleri görünür: **Tümü** · Şarkılar · Sanatçılar · Albümler · Çalma listeleri. Varsayılan "Tümü".
   - "Tümü" görünümü sırasıyla şunlardan oluşur:
     - "En iyi sonuç" kartı (sanatçı, albüm veya şarkı olabilir),
     - en fazla 4 şarkı,
     - yatay sanatçı satırı (yuvarlak görseller),
     - yatay albüm satırı,
     - çalma listeleri satırı.
   - Her bölümde "Tümünü gör" bağlantısı ilgili çipe geçirir.
   - Kategori çipleri bugünkü tam listeleri gösterir.
   - Tüm metinler Türkçe olur.
2. **Sanatçı profili** (tam ekran alt ekran)
   - Üstte büyük fotoğraf, isim ve hayran sayısı.
   - **Çal** ve **Karıştır** butonları (popüler şarkılar üzerinden).
   - Popüler şarkılar: önce 5 tane, "Daha fazla" ile tüm top listesi (en fazla 10).
   - Diskografi iki yatay satırda: "Albümler" ve "Single ve EP'ler". Ayrım `record_type` ile yapılır.
   - "Benzer sanatçılar" yatay satırı.
   - Albüme dokununca albüm sayfası, sanatçıya dokununca o sanatçının profili açılır.
3. **Albüm sayfası** (tam ekran alt ekran)
   - Kapak, başlık, sanatçı adı, yıl, parça sayısı ve toplam süre gösterilir. Sanatçı adına dokununca profil açılır.
   - **Çal**, **Karıştır** ve **♡ Kaydet/Kaydedildi** butonları.
   - Altında parça listesi. Uzun basınca mevcut şarkı menüsü açılır.
4. **Albüm kaydetme, Deezer hesabıyla senkron**
   - Kaydedilen albüm Deezer favori albümlerine eklenir, kaldırılan albüm silinir.
   - Deezer'da kayıtlı albümler uygulamada da görünür.
5. **Kitaplıkta "Albümler" bloğu**
   - Kayıtlı albümleri ızgara veya satır olarak gösterir. Dokununca albüm sayfası açılır.
6. **Oynatıcıdan gezinme**
   - Tam oynatıcıdaki sanatçı adı arama sekmesine gitmez, sanatçı profilini açar. Eşleştirme hâlâ isimle yapılır.
   - Albüm adı da benzer şekilde albüm sayfasını açar.

## Hedef dışı

- `FfiTrack`'e `artist_id` / `album_id` eklemek. Gerçek kimlikle gezinme ayrı bir iş.
- Deezer oturumunu veya `gw-light` istemcisini Rust'a taşımak.
- Tür/kategori göz atma sayfası, podcast'ler, kullanıcı profilleri araması.
- Sanatçı takip etme (favori sanatçı).
- Masaüstü arayüzü. Ancak Rust tarafı platformdan bağımsız yazılır.

## Anti-hedefler (çalışsa bile başarısızlık sayılır)

- Kayıt durumu ile Deezer'ın farklı kalması ve kullanıcıya hata bildirilmemesi.
- Ağ hatasında kütüphanedeki kayıtlı albümlerin kaybolması. Önbellek boş bir yanıtla silinmemeli.
- Her tuş vuruşunda 4 ayrı istek üst üste yığılması. Eski arama iptal edilmeli.
- Albüm ayrıştırma, eşleme veya senkron mantığının Kotlin'e yazılması.
- Mevcut favori şarkı, çalma listesi, Jam veya oynatma davranışının bozulması.

## Kısıtlar (AGENTS.md)

- Yeni iş mantığı Rust'ta olacak. Kotlin yalnızca arayüz ve platform köprüsü olarak kalacak.
- UniFFI bağlamaları elle düzenlenmeyecek; mevcut üretim akışı kullanılacak.
- Rust/Kotlin sınırında tipli kayıtlar kullanılacak. Tekrarlanan JSON aktarımı en aza indirilecek. Tek istisna aşağıdaki taşıyıcının ham yanıt metni.
- Panik FFI sınırını geçmeyecek. Üretim yollarında `unwrap`/`expect` olmayacak.
- DB göçü yalnızca ekleme yapacak (yeni tablolar). Mevcut veri değişmeyecek.

## Yaklaşımlar

1. **Kotlin gateway'e ekle.** `DeezerGateway.kt`'ye `favorite_album.*` çağrıları ve ayrıştırma eklenir. En hızlı yol bu, ama yeni Kotlin iş mantığı demek; AGENTS.md'ye aykırı.
2. **Deezer oturumunu tamamen Rust'a taşı.** Uzun vadede doğru hedef. Ancak çalışan oturum/akış alt sistemini değiştiren büyük ve ayrı bir göç.
3. **Hibrit (seçilen).** Kotlin yalnızca taşıyıcı olur: mevcut oturumla verilen metodu çağırır ve ham yanıtı döner. Metot ve gövde oluşturma, yanıt ayrıştırma, önbellek ve senkron mantığı Rust'ta yaşar.

**Seçim: 3.** Kullanıcı onayladı.

Gerekçe: mantık Rust'ta kalıyor, çalışan oturuma dokunulmuyor. İleride 2. yaklaşım yapılırsa yalnızca taşıyıcı değişir.

## Kararlaştırılan nasıl

### Rust

**provider-deezer**
- `DzAlbumSimple` ve `DzAlbumDetail` içine `record_type: Option<String>` eklenir (`album` / `single` / `ep` / `compile`).
- `get_artist_related(artist_id, limit)` eklenir; `/artist/{id}/related` uç noktasını çağırır.
- `gw-light` albüm yardımcıları, saf ve test edilebilir fonksiyonlar olarak eklenir:
  - `favorite_album` add/remove/getList için `(method, body)` üreten fonksiyon,
  - `getList` yanıtını `Album` listesine çeviren ayrıştırıcı. Alanlar: `ALB_ID`, `ALB_TITLE`, `ART_NAME`, `ALB_PICTURE` → kapak URL'si, `PHYSICAL_RELEASE_DATE`, `NUMBER_TRACK`.
  - Metot adları uygulama sırasında doğrulanacak (bkz. Builder'a kalanlar).

**android-ffi**
- `FfiAlbum` içine `record_type: Option<String>` eklenir.
- Taşıyıcı bir UniFFI callback interface olur:

  ```rust
  #[uniffi::export(callback_interface)]
  pub trait DeezerGwTransport: Send + Sync {
      fn call(&self, method: String, body_json: String) -> Result<String, FfiError>;
  }
  ```

  Kotlin bunu `DeezerSession` üzerinden uygular. Mevcut `callWithRefresh` yeniden deneme ve oturum yenilemesini zaten yapıyor.

- **Arama özeti:** `search_deezer_overview(query) -> FfiSearchOverview`.
  - Alanlar: `top_result: Option<FfiSearchTopResult>`, `tracks`, `artists`, `albums`, `playlists`.
  - Dört istek Rust'ta paralel çalışır (mevcut async runtime ile). Her birine sınır konur: şarkılar 4, diğerleri 10.
  - Bir kategori hata verirse o kategori boş döner, diğerleri döner.
- **En iyi sonuç kuralı** saf bir fonksiyon olarak Rust'ta yaşar:
  - Sorgu bir sanatçı adıyla tam eşleşiyorsa (büyük/küçük harf ve aksan duyarsız) sanatçı seçilir.
  - Yoksa sorguyla tam eşleşen ilk albüm başlığı seçilir.
  - Yoksa ilk şarkı seçilir.
  - Hiçbiri yoksa ilk sanatçı seçilir.
- **Sanatçı profili:** `get_deezer_artist_profile(artist_id) -> FfiArtistProfile`.
  - Alanlar: `artist`, `top_tracks` (10), `albums`, `singles` (single + ep), `related` (10).
  - Bölümler tek çağrıda, paralel çekilir. Kısmi hata olursa ilgili bölüm boş kalır.
- **Son aramalar:** `get_recent_searches()`, `add_recent_search(query)`, `remove_recent_search(query)`, `clear_recent_searches()`.
  - En fazla 20 kayıt tutulur. Yinelenen arama en üste taşınır.
  - Arama, sonuca dokunulduğunda veya klavyede "ara" tuşuna basıldığında kaydedilir. Her tuş vuruşunda kaydedilmez.
- **Kayıtlı albümler:**
  - `get_saved_albums() -> Vec<FfiAlbum>`: önbellekten, anında döner.
  - `is_album_saved(album_id) -> bool`
  - `set_album_saved(album: FfiAlbum, saved: bool, transport)`: iyimser yazar, Deezer'a gönderir, hata olursa önbelleği geri alır ve hata döner.
  - `sync_saved_albums(transport) -> Vec<FfiAlbum>`: Deezer listesini çeker ve önbelleği atomik olarak değiştirir.
  - Çağrı başarısızsa veya ayrıştırılamazsa önbelleğe dokunulmaz.
- Oturum yokken (giriş yapılmamışsa) kaydet çağrısı tipli bir hata döner. Arayüz bu durumda "Albüm kaydetmek için Deezer'a giriş yap" mesajını gösterir.

**core-storage**
- Göç v9 eklenir:
  - `saved_albums(album_id TEXT PRIMARY KEY, title, artist_name, cover_url, release_date, nb_tracks, record_type, saved_at INTEGER)`
  - `recent_searches(query TEXT PRIMARY KEY, searched_at INTEGER)`
- Kayıtlı albümler varsayılan olarak `saved_at` azalan sırayla listelenir.

**core-settings**
- Kitaplık kataloğuna `lib_saved_albums` bloğu eklenir: "Albümler" / "Kaydettiğin albümler".
- Blok varsayılan düzene, "Çalma Listeleri"nin üstüne eklenir.

### Android (Kotlin/Compose: yalnızca arayüz ve köprü)

- `DeezerGateway`/`DeezerSession` içine genel bir `rawCall(method, bodyJson): String` eklenir; mevcut `callWithRefresh` kullanılır. `DeezerGwTransport`'u uygulayan küçük bir adaptör yazılır. Kotlin'de ayrıştırma yapılmaz.
- `SubScreen.ArtistDetail(artistId: String)` ve `SubScreen.AlbumDetail(album: FfiAlbum)` eklenir.
  - Profilden profile veya albüme geçişlerde geri tuşu bir önceki alt ekrana döner. Bunun için mevcut `currentSubScreen` yerine basit bir alt ekran yığını kurulur; yalnızca bu iki tür için.
- `SearchScreen.kt` yeniden yazılır. Eski albüm/sanatçı `ModalBottomSheet`'leri kaldırılır.
- `MainViewModel.search()` "Tümü" için `searchDeezerOverview`'u, çipler için mevcut kategori çağrılarını kullanır. Mevcut `searchJob` iptal ve debounce davranışı korunur.
- Yeni `ArtistScreen.kt` ve `AlbumScreen.kt` yazılır. Mevcut `TrackListItem`, `ArtworkImage`, `LocalPlasmaColors` ve `bottomBarClearance()` kullanılır. Görsel dil mevcut ekranlarla uyumlu olur.
- Kitaplıkta `lib_saved_albums` bloğu render edilir.
- Uygulama açılışında ve Deezer girişinden sonra `sync_saved_albums` arka planda bir kez çağrılır.
- Tam oynatıcıda `onArtistClick` şunu yapar: isimle `searchDeezerArtists` çağrılır, mevcut eşleşme kuralı uygulanır (tam ad, sonra içerir, sonra ilk sonuç), sonra `SubScreen.ArtistDetail` açılır.
  - Eşleşme kuralı Rust'a taşınır: `resolve_artist_by_name(name) -> Option<FfiArtist>`.
  - Albüm tıklaması da aynı şekilde `resolve_album_by_name(album, artist)` ile çalışır.

## Tasarımcının kararları (builder kontrolü sonrası)

Aşağıdakiler kullanıcıya sorulmadan verilen kararlardır. Kullanıcı itiraz ederse değişir.

- **İptal:** Mevcut senkron FFI deseni (`tokio_runtime.block_on`) korunur.
  - Eski aramalar 250 ms debounce ile ve Kotlin'de `searchJob` iptalinde sonucu atarak elenir.
  - Rust'taki her istek mevcut HTTP zaman aşımına tabi olur.
  - UniFFI async export'a veya iptal token'ına geçilmez. Bu ayrı bir iş.
- **Mevcut kullanıcılar ve `lib_saved_albums`:** Kayıtlı düzeni olan kullanıcılarda blok bir kez otomatik eklenir ("Çalma Listeleri"nin üstüne, yoksa sona).
  - Ekleme bir ayar işaretiyle yapılır: `ui.library_saved_albums_inserted_v1`. Böylece kullanıcı bloğu sonradan kaldırırsa tekrar eklenmez.
  - Bu mantık Rust'ta, `core-settings` içinde yaşar.
- **"Tümü" ve yerel şarkılar:** Özetin şarkı bölümü mevcut `search_all` sonucunun ilk 4 şarkısını kullanır (yerel ve Deezer karışık). Böylece "Tümü" ile "Şarkılar" çipi aynı şarkıları gösterir.
  - En iyi sonuç kuralı yerel bir şarkıyı da şarkı olarak seçebilir.
  - Dev fixture'lar mevcut `show_dev_fixtures` ayarına uyar.
- **Çıkış ve hesap değişimi:** Çıkışta `saved_albums` önbelleği temizlenir, diğer Deezer önbellekleriyle aynı yerde. Bunun için `clear_saved_albums()` eklenir.
  - "Kayıtlı albümler kaybolmamalı" anti-hedefi yalnız ağ ve ayrıştırma hatalarını kapsar.
- **Oynatıcıdan eşleşme bulunamazsa:** `resolve_*_by_name` `None` döndürürse eski davranışa düşülür. Yani isim doldurulmuş arama ekranı açılır (`navigateToSearch` korunur).
- **Taşıyıcı dönüşü:** `callWithRefresh` ham yanıtı değil, açılmış `results` nesnesini döner; boolean sonuç `{"success":true}` olarak gelir. Rust ayrıştırıcıları bu biçime göre yazılır.
- **Hata tipi:** `FfiError`'a `NotAuthenticated` varyantı eklenir. Kotlin tarafında kullanıcıya giriş mesajı gösterilir.
- **Sayfalama:** `favorite_album` listesinin sayfalanması Rust'ta, taşıyıcı çağrıları üzerinden bir döngüyle yapılır.

## Builder'a kalanlar

- Kesin `gw-light` metot adları ve yanıt şekli (`favorite_album.add` / `favorite_album.remove` / `album.getFavorites` veya `deezer.pageProfile` `tab=albums`). Gerçek bir yanıtla doğrulanmalı ve test fixture'ı yazılmalı.
- Kapak URL'si `ALB_PICTURE` hash'inden üretilecek. Mevcut `provider-deezer/src/artwork.rs` yardımcısı kullanılmalı.
- Ekranların ayrıntılı boşluk ve tipografi değerleri. Mevcut ekranlarla tutarlı olmalı.
- `FfiSearchTopResult`'ın biçimi: enum benzeri `kind` ile `artist`, `album` ve `track` alanlarından yalnız birinin dolu olması.
