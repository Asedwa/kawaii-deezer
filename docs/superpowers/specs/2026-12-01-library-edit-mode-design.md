# Kitaplık Düzenleme Modu ve Kitaplık Widget'ları — Tasarım

Tarih: 2026-12-01

## Amaç ve neden

Ana sayfadaki "basılı tut → düzenleme modu" deneyimi kitaplığa taşınır. Kullanıcı kitaplığını ana sayfa gibi kişiselleştirebilmeli:

- Kitaplık bölümleri widget olur; eklenir, kaldırılır, sıralanır, özelleştirilir.
- Düzenleme modunda bir çalma listesine dokunulunca o listeye özel boyut, şekil ve stil verilir.
- Listenin adı ve kapak fotoğrafı değiştirilebilir.
- Ad değişikliği Deezer listelerinde Deezer'a senkronize edilir.

## Hedefler

1. Kitaplıkta düzenleme modu: başlık alanında basılı tutarak girilir (ana sayfadaki `homeEditHoldTrigger` ve bekleme süresi ayarı yeniden kullanılır). Geri tuşu ve "Bitti" ile çıkılır. Araç çubuğunda ekle, geri al, sıfırla, bitti vardır.
2. Rust'ta kitaplık düzeni modeli: widget listesi, sıra, açık/kapalı, boyut, stil, özel başlık, vurgu rengi, öğe sayısı. Kalıcı. Geçersiz veride güvenli varsayılana döner.
3. Widget kataloğu (hepsi eklenip kaldırılabilir; "Sıfırla" varsayılana döndürür):

   | kind | Başlık | Not |
   |------|--------|-----|
   | `lib_playlists` | Çalma Listeleri | Mevcut ızgara/liste. Tekil. Liste başına görünüm burada uygulanır. Filtre/arama/sıralama çubuğu bu widget'ın parçasıdır. |
   | `lib_flow` | Deezer Flow | Mevcut Flow kartı. Tekil. Mevcut "kitaplığa sabitle" ayarı ile senkron. |
   | `lib_downloads` | İndirilenler | Mevcut kart. Tekil. Mevcut sabitleme ayarıyla senkron. Çal/karıştır. |
   | `lib_device_music` | Cihaz Müziği | Mevcut yerel müzik kartı. Tekil. İzin/tara davranışı korunur. |
   | `lib_summary` | Kitaplık Özeti | Liste sayısı, toplam şarkı, favori sayısı, depolama (indirme + önbellek). |
   | `lib_favorites_shuffle` | Favorilerden Karışık | Deezer + yerel favorileri karıştırıp çalar. |
   | `lib_lucky_playlist` | Şanslı Liste | Rastgele bir listeyi açar/çalar. |
   | `lib_most_played` | En Çok Dinlenenler | `mostPlayedTracks`; öğe sayısı ayarlanabilir. |
   | `lib_recent_playlists` | Son Açılan Listeler | Yeni kayıt gerekir (aşağıda). Öğe sayısı ayarlanabilir. |

4. Liste başına görünüm (düzenleme modunda listeye dokununca açılan sayfa):
   - Boyut: `Normal` (1 sütun) / `Wide` (2 sütun) / `Full` (tam satır). Izgara satır yüksekliğini değil sütun genişliğini değiştirir (`GridItemSpan`).
   - Şekil: mevcut `QuickCardShape` değerleri veya "Varsayılan" (global ayarı kullan).
   - Stil: mevcut `QuickCardStyle` değerleri veya "Varsayılan".
   - Ad: yeniden adlandır.
   - Kapak: galeriden seç → mevcut `ImageCropperDialog` ile kırp → uygulama içinde sakla. "Kapağı kaldır" eski davranışa döner.
   - "Görünümü sıfırla".
5. Ad senkronu:
   - Yerel liste: mevcut Rust `rename_playlist`.
   - Deezer listesi: Deezer'da yeniden adlandırılır, sonra Deezer liste önbelleği yenilenir. Hata olursa ad değişmez ve kullanıcıya mesaj gösterilir.
   - Favoriler (`LOCAL_FAVORITES_ID`, `DEEZER_FAVORITES_ID`) ve Flow yeniden adlandırılamaz, kapak değiştirilemez. Boyut/şekil verilebilir.
6. Son açılan listeler: liste detay ekranı açıldığında Rust'a kaydedilir. En fazla 20 kayıt tutulur, aynı liste tekrar açılınca en üste çıkar. Silinen listeler gösterilmez.

## Hedef dışı

- Kapak fotoğrafını Deezer'a yüklemek. Deezer'ın kapak yükleme ucu belgelenmemiş; kapak yalnızca uygulamada görünür.
- Şekil/boyut/widget ayarlarını Deezer'a senkronize etmek (Deezer'da karşılığı yok).
- Global kitaplık kart ayarlarını (`lib_card_*` SharedPreferences) Rust'a taşımak. Bunlar varsayılan olarak kalır; liste başına ayar bunları geçersiz kılar. Ayrı bir göç işi olarak sonra yapılabilir.
- Çalma listelerini elle sürükleyerek sıralamak (mevcut sıralama seçenekleri kalır).
- Liste açıklaması ve gizlilik ayarı düzenleme.
- Masaüstü arayüzü (Rust modeli paylaşılır, UI yalnızca Android).

## Anti-hedefler (çalışsa bile başarısızlık sayılır)

- Ana sayfa düzenleme modunun davranışının değişmesi veya bozulması.
- Deezer'da yeniden adlandırmanın listenin şarkılarını, açıklamasını veya gizlilik durumunu değiştirmesi.
- Mevcut kitaplık ayarlarının (sabitlemeler, sıralama, global kart ayarları) kaybolması.
- Düzenleme modu dışında kitaplığın kaydırma performansının düşmesi.

## Kısıtlar (AGENTS.md)

- Yeni iş mantığı Rust'ta: düzen modeli, katalog, doğrulama, liste görünümü, son açılanlar, ad doğrulama.
- Kotlin yalnızca Compose UI, `ImageCropperDialog` ile dosya kaydı ve Deezer ağ çağrısı. Deezer gw-light istemcisi (`DeezerGateway.kt`) şu an tamamen Kotlin'de; yeniden adlandırma çağrısı aynı istemciye eklenir. Gateway'i Rust'a taşımak bu işin kapsamı dışında.
- UniFFI bağları elle düzenlenmez; mevcut üretim akışı kullanılır.
- Veri göçü yıkıcı olmamalı: yeni ayar anahtarları ve `CREATE TABLE IF NOT EXISTS`.

## Yaklaşımlar

1. **Seçilen — Ana sayfa modelinin kardeşi Rust'ta.** `core-settings/src/library_layout.rs`, `home_layout.rs` ile aynı yapıda. `HomeWidgetSize`/`HomeWidgetStyle` enum'ları yeniden kullanılır. Ana sayfa düzenleme bileşenleri ortaklaştırılır. Artısı: tek doğruluk kaynağı, kanıtlanmış desen, masaüstüyle paylaşılır. Eksisi: ortaklaştırma sırasında ana sayfaya dokunmak gerekir.
2. **Ana sayfa modelini genelleştirip iki "ekran" için tek model.** Daha az kod ama `home_layout.rs` ve FFI sözleşmesi değişir, ana sayfa riski artar. Reddedildi.
3. **Kotlin'de SharedPreferences ile.** Hızlı ama AGENTS.md'ye aykırı. Reddedildi.

## Kararlaştırılan nasıl

### Rust

- `core-settings/src/library_layout.rs`
  - `LIBRARY_LAYOUT_KEY = "ui.library_layout_v1"` (JSON, `settings` tablosu).
  - `LibraryWidgetItem` = `HomeWidgetItem` ile aynı alanlar. `LibraryWidgetCatalogEntry` aynı alanlar.
  - `library_widget_catalog()`, `canonical_library_widget_kind()`.
  - `SettingsService`: `load_library_layout`, `save_library_layout`, `add_library_widget`, `remove_library_widget`, `move_library_widget`, `reorder_library_widgets`, `customize_library_widget`, `reset_library_layout`.
  - Varsayılan düzen mevcut ayarlardan türetilir: Flow/İndirilenler sabitleme bayrakları açıksa ilgili widget açık; sıra: Flow, İndirilenler, Cihaz Müziği, Çalma Listeleri. Yeni widget'lar varsayılanda kapalı/eklenmemiş.
  - Flow/İndirilenler widget'ı eklenip kaldırılınca mevcut sabitleme ayarı da güncellenir (ana sayfadaki `sync_settings_from_layout` deseni). Bu bayraklar Kotlin'de tutuluyorsa senkron ViewModel'de tek yönlü yapılır: kaynak Rust düzeni.
- `core-settings/src/library_playlist_appearance.rs`
  - `LIBRARY_PLAYLIST_APPEARANCE_KEY = "ui.library_playlist_appearance_v1"`.
  - `PlaylistAppearance { playlist_id, span: Normal|Wide|Full, shape: Option<String>, style: Option<String>, custom_cover_path: Option<String> }`.
  - `shape`/`style` Kotlin enum adları olarak saklanır; Rust bilinen değer listesine karşı doğrular, bilinmeyeni `None` yapar.
  - `custom_cover_path` yalnızca uygulamanın `playlist_covers/` dizini altındaki göreli ad olarak kabul edilir (yol enjeksiyonu yok).
  - Fonksiyonlar: `get_playlist_appearances`, `set_playlist_appearance`, `clear_playlist_appearance`, `prune_playlist_appearances(existing_ids)`.
- `core-library`: `normalize_playlist_title(&str) -> DomainResult<String>` (trim, boş değil, ≤ 100 karakter, kontrol karakteri yok). Yerel `rename_playlist` bunu kullanır; Deezer adı da göndermeden önce bundan geçer.
- `core-storage`: `playlist_open_history (playlist_id TEXT PRIMARY KEY, name TEXT, artwork_url TEXT, opened_at INTEGER)`. `record_playlist_open`, `recent_playlists(limit)`; 20 kayıt sınırı Rust'ta uygulanır.
- `android-ffi`: yukarıdakilerin FFI karşılıkları + `normalize_playlist_title`. Geri alma, ana sayfadaki gibi Kotlin'de anlık görüntü + `restore_library_layout`.

### Android

- `DeezerGateway.renamePlaylist(id, title)`: önce listenin mevcut açıklama ve durumunu okur, `playlist.update` çağrısına aynısını geri gönderir; şarkı listesi gönderilmez. `DeezerSession` üzerinden açılır.
- `MainViewModel`: kitaplık düzeni `StateFlow`'ları, geri alma, liste görünümleri, `renamePlaylist(playlist, newName)`, `setPlaylistCover(...)`, `recordPlaylistOpen(...)`.
- `LibraryScreen.kt`: tek `LazyVerticalGrid`; widget'lar tam satır (`GridItemSpan(maxLineSpan)`), listeler görünüm span'iyle. Liste görünümünde (grid=false) span yok sayılır, şekil/stil/kapak/ad geçerli.
- Ortak düzenleme bileşenleri: `HomeEditableItemShell` `FfiHomeWidgetItem` ve `LazyListState`'e bağlı. İçerik bağımsız bir çekirdeğe ayrılır (başlık, vurgu, sürükleme, yukarı/aşağı, özelleştir, kaldır); ana sayfa davranışı aynı kalır.
- Yeni sayfalar: `AddLibraryWidgetBottomSheet`, `CustomizeLibraryWidgetBottomSheet`, `PlaylistAppearanceSheet` (boyut, şekil, stil, ad, kapak, sıfırla).
- Kapak dosyası: `filesDir/playlist_covers/<güvenli-ad>.png`. Liste silinince veya kapak kaldırılınca dosya silinir.

## Riskler

- `playlist.update` belgelenmemiş bir uç. 2026-12-01'de gizli bir deneme listesiyle doğrulandı (sonra silindi):
  - `{playlist_id, title, description, status}` gönderilince yalnızca ad değişti; açıklama, `STATUS` (1 = gizli) ve şarkılar korundu.
  - Yalnızca `{playlist_id, title}` gönderilince **açıklama boşaldı ve `STATUS` 0'a (herkese açık) döndü**; şarkılar korundu.
  - Bu yüzden `renamePlaylist` önce `deezer.pagePlaylist` (`header: true`, `nb: 1`) ile `DATA.DESCRIPTION` ve `DATA.STATUS` okur; okuma başarısızsa güncelleme **yapılmaz**. `songs` alanı gönderilmez.
- Ortak düzenleme bileşenine ayırma ana sayfaya dokunuyor; ana sayfa elle kontrol edilmeli.
- `LibraryScreen.kt` (1433 satır) iki ayrı grid/liste dalına sahip; yeniden yapı büyük bir fark üretecek.

## Kurucuya bırakılanlar

- Widget kartlarının görsel ayrıntıları (mevcut kitaplık kart dilini izleyerek).
- Düzenleme modunda filtre/arama çubuğunun gizlenip gizlenmeyeceği.
- `lib_summary` metin düzeni.
