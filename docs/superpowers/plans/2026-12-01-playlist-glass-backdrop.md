# Çalma Listesi Cam Arka Planı — Uygulama Planı

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Kitaplıktan açılan çalma listesi ekranına, Now Playing ekranındaki albüm kapağı rengine göre renklenen yarı saydam cam arka planı ve hareketli ışık hüzmesini (AmbientBackdropLayer) getirmek.

**Architecture:** Now Playing'in kapak → renk → Rust cam paleti zinciri (`DynamicThemeHelper.extractColors` → `computeNowPlayingGlassPalette`) `FullPlayerSheet.kt` içinden yeni `ArtworkGlassTheme.kt` dosyasına taşınır ve iki ekran tarafından paylaşılır. Liste ekranı bu temayla bir arka plan katmanı (taban renk + ışık hüzmesi + perde degradesi) çizer; yerleşim ve düğme konumları değişmez. Renk hesabı zaten Rust'ta (`compute_now_playing_glass_palette`); yeni Rust mantığı gerekmez.

**Tech Stack:** Kotlin, Jetpack Compose (BOM 2024.11.00), Material3, UniFFI (`uniffi.plasmawave_core`), mevcut Rust `android-ffi` crate'i.

**Spec:** Bu oturumdaki kullanıcı istekleri (2026-12-01): "Now Playing'e tıklayınca yarı saydam bir cam geliyor ve rengi albüm kapağına göre değişiyor; arkada hareket eden bir ışık hüzmesi var. Aynısını liste ekranına entegre et." Önceki kararlar: liste tam ekran açılır, sol üstte geri tuşu, telefonun geri hareketi kapatır, alt çubuk ve mini oynatıcı kalır, düğmeler yerinde kalır, sheet/aşağı-kaydır-kapat YOK.

## Global Constraints

- Düğmelerin, arama kutusunun, sıralamanın ve şarkı listesinin konumu/sırası değişmez (portre ve yatay).
- Sayfa davranışı değişmez: tam ekran, `ArrowBack` geri tuşu, sistem geri hareketi `MainActivity` `BackHandler` ile kapatır; alt çubuk + mini oynatıcı görünür kalır. Sheet, sürükleyerek kapatma, kütüphane bulanıklığı eklenmez.
- Renk geçişleri Now Playing ile aynı: `animateColorAsState(tween(500))`.
- Now Playing ekranının görünümü ve davranışı bayt-bayt aynı kalmalı (yalnızca kod taşınır).
- Rust-first: palet hesabı mevcut `computeNowPlayingGlassPalette` ile yapılır; Kotlin'de yeni renk hesabı yazılmaz. Kapaktan renk çıkarma (`DynamicThemeHelper`, Android `Palette`) mevcut haliyle yeniden kullanılır, bu görevde Rust'a taşınmaz.
- Ayarlara uyulur: `dynamicColorEnabled=false` → kapak rengi kullanılmaz (tema renkleri); `ambientBackgroundEnabled=false` → ışık hüzmesi çizilmez (palet bu durumda `beamIntensity = 0` ve opak perde verir).
- Aynı anda iki ambient katman çizilmez: liste açıkken `MainActivity`'deki global `AmbientBackdropLayer` duraklatılır.
- Doğrulama: her görev sonunda `. ~/Android/env.sh && ./gradlew assembleDebug` (android/ içinde). Test çalıştırmak kullanıcı onayı gerektirir (AGENTS.md).
- Commit mesajları Türkçe; push/APK yalnızca kullanıcı isterse.

## Review Focus

1. **Açık tema:** palet taban rengi her zaman koyu (`base_light` 0.055–0.14). Açık temada tema metin renkleri (koyu) koyu cam üzerinde okunamaz → liste ekranı içeriğinde `onBackground/onSurface` ve `LocalPlasmaColors.textSecondary` palet metin renkleriyle değiştirilmeli. Açık temada liste açıp şarkı adlarının okunduğunu kontrol et (Task 2, adım 4).
2. **Kapaksız liste** (boş yerel liste, `artworkUrl == null` ve hiç şarkı yok): çökme yok, tema renkleriyle cam görünür.
3. **Ambient kapalı:** perde opak (alfa ≥ 0.88), hüzme yok, metin okunur.
4. **Dinamik renk kapalı:** kapak rengi devreye girmez; tema vurgu rengiyle cam.
5. **Liste açıkken Now Playing açma/kapama ve hızlı liste değiştirme:** global ambient yalnızca liste kapanınca geri başlar; liste değişince renk 500 ms'de geçer, eski kapağın rengi takılı kalmaz.

---

### Task 1: Cam temasını paylaşılır hale getir (davranış değişmeden)

**Files:**
- Create: `android/app/src/main/java/org/kde/plasmawave/ui/components/ArtworkGlassTheme.kt`
- Modify: `android/app/src/main/java/org/kde/plasmawave/ui/components/FullPlayerSheet.kt:270-379` (renk çıkarma + palet + animasyonlu renkler + `screenBrush`)

**Interfaces:**
- Produces:
  ```kotlin
  @Immutable
  data class ArtworkGlassTheme(
      val accent: Color,              // effectiveAccent
      val baseBackdrop: Color,        // animBaseBackdrop
      val beamPrimary: Color,
      val beamSecondary: Color,
      val beamIntensity: Float,
      val veilBrush: Brush,           // 0f→veilTop, 0.52f→veilMid, 1f→veilBottom
      val glassSurface: Color,
      val glassSurfaceActive: Color,
      val glassBorder: Color,
      val textPrimary: Color,
      val textSecondary: Color
  )

  @Composable
  fun rememberArtworkGlassTheme(
      artworkUrl: String?,
      dynamicColorEnabled: Boolean,
      ambientBackgroundEnabled: Boolean
  ): ArtworkGlassTheme

  @Composable
  fun ArtworkGlassBackdrop(
      theme: ArtworkGlassTheme,
      ambientBackgroundEnabled: Boolean,
      ambientBackdropStyle: AmbientBackdropStyle,
      paused: Boolean,
      pauseDuringScroll: Boolean,
      modifier: Modifier = Modifier
  )
  ```

- [ ] **Step 1: `rememberArtworkGlassTheme` yaz.** `FullPlayerSheet.kt` içindeki şu kısmı aynen taşı: `extractedColors` state + `LaunchedEffect` (`calmMode = !colors.legacyUiMode`), `targetTopColor` (legacy modda `blendARGB(bg, primary, 0.25f)` dahil), `targetBottomColor`, `effectiveAccent`, `targetSecondaryColor`, `remember(...) { computeNowPlayingGlassPalette(...) }`, altı `animateColorAsState(tween(500))` ve `screenBrush`. Girdi URL'si zaten çözülmüş URL'dir (kapak çözümleme `ArtworkResolver` FullPlayerSheet'te kalır). `!!` kullanma; `extractedColors?.let`.
- [ ] **Step 2: `ArtworkGlassBackdrop` yaz.** `Box(modifier.background(theme.baseBackdrop))` içinde: `if (ambientBackgroundEnabled && theme.beamIntensity > 0f) AmbientBackdropLayer(style, paused, pauseDuringScroll, primaryOverride = theme.beamPrimary, secondaryOverride = theme.beamSecondary, backgroundOverride = theme.baseBackdrop, intensityMultiplier = theme.beamIntensity, Modifier.fillMaxSize())`, ardından `Box(Modifier.fillMaxSize().background(theme.veilBrush))`. FullPlayerSheet bu bileşeni KULLANMAZ (onun hüzmesi sheet çevirisine bağlı); yalnızca temayı kullanır.
- [ ] **Step 3: FullPlayerSheet'i `rememberArtworkGlassTheme(resolvedArtworkUrl, dynamicColorEnabled, ambientBackgroundEnabled)` kullanacak şekilde değiştir.** Yerel isimleri koru ki gövde değişmesin: `val effectiveAccent = glass.accent`, `animBaseBackdrop = glass.baseBackdrop`, `animBeamPrimary`, `animBeamSecondary`, `glassSurfaceColor`, `glassSurfaceActiveColor`, `glassBorderColor`, `textPrimaryColor`, `textSecondaryColor`, `screenBrush = glass.veilBrush`; `glassPalette.beamIntensity` → `glass.beamIntensity`. Kullanılmayan import'ları kaldır.
- [ ] **Step 4: Derle.** Run: `cd android && . ~/Android/env.sh && ./gradlew assembleDebug` — Expected: `BUILD SUCCESSFUL`, yeni uyarı yok.
- [ ] **Step 5: Diff incele.** `git diff android/app/src/main/java/org/kde/plasmawave/ui/components/FullPlayerSheet.kt` — yalnızca taşınan blok ve isim bağlamaları değişmiş olmalı; yerleşim kodu dokunulmamış.
- [ ] **Step 6: Commit.**
  ```bash
  git add android/app/src/main/java/org/kde/plasmawave/ui/components/ArtworkGlassTheme.kt android/app/src/main/java/org/kde/plasmawave/ui/components/FullPlayerSheet.kt
  git commit -m "Now Playing cam teması paylaşılan ArtworkGlassTheme bileşenine taşındı"
  ```

### Task 2: Liste ekranına cam arka plan ve ışık hüzmesi

**Files:**
- Modify: `android/app/src/main/java/org/kde/plasmawave/ui/screens/PlaylistDetailScreen.kt` (imza, `Scaffold`, `TopAppBar`, arama kutusu ve düğme renkleri)
- Modify: `android/app/src/main/java/org/kde/plasmawave/MainActivity.kt` (`PlaylistDetailScreen(...)` çağrısı ~satır 204; global `AmbientBackdropLayer` `paused` ~satır 243; `dynamicColorEnabled` collect)

**Interfaces:**
- Consumes: `rememberArtworkGlassTheme`, `ArtworkGlassBackdrop`, `ArtworkGlassTheme` (Task 1).
- Produces: `PlaylistDetailScreen(playlist, viewModel, onBack, onDownloadPlaylist, dynamicColorEnabled: Boolean, ambientBackgroundEnabled: Boolean, ambientBackdropStyle: AmbientBackdropStyle, modifier)`.

- [ ] **Step 1: MainActivity bağlantısı.** `setContent` içinde `val dynamicColorEnabled by viewModel.dynamicColorEnabled.collectAsState()`; `PlaylistDetailScreen` çağrısına üç ayarı geçir. Global katman: `paused = fullPlayerController.isFullyExpanded || currentSubScreen is SubScreen.PlaylistDetail`.
- [ ] **Step 2: Arka plan katmanı.** `val glass = rememberArtworkGlassTheme(playlist.artworkUrl ?: entries.firstOrNull()?.track?.artworkUrl, dynamicColorEnabled, ambientBackgroundEnabled)`. Kök: `Box(modifier.fillMaxSize()) { ArtworkGlassBackdrop(glass, ambientBackgroundEnabled, ambientBackdropStyle, paused = false, pauseDuringScroll = true, Modifier.matchParentSize()); Scaffold(...) }`. `Scaffold.containerColor = Color.Transparent`; `TopAppBar` `containerColor = Color.Transparent`, `scrolledContainerColor = glass.glassSurface`. Mevcut `windowInsets = WindowInsets(top = topBarInsetPx)` ve `onGloballyPositioned` korunur (Scaffold'dan kök Box'a taşınır).
- [ ] **Step 3: Cam yüzeyler (konum değişmeden).** Arama `OutlinedTextField`: `OutlinedTextFieldDefaults.colors(unfocusedContainerColor = glass.glassSurface, focusedContainerColor = glass.glassSurfaceActive, unfocusedBorderColor = glass.glassBorder)`. `OutlinedButton`'lar (Karıştır, İndir/İndiriliyor): `containerColor = glass.glassSurface`, `border = BorderStroke(1.dp, glass.glassBorder)`. "Tümünü çal"/"Çal" `Button`: `containerColor = glass.accent`. Yeşil "İndirildi" düğmesi aynen kalır.
- [ ] **Step 4: Okunabilirlik (Review Focus 1).** Scaffold içeriğini `MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(onBackground = glass.textPrimary, onSurface = glass.textPrimary, onSurfaceVariant = glass.textSecondary))` ve `CompositionLocalProvider(LocalPlasmaColors provides colors.copy(textSecondary = glass.textSecondary))` ile sar. Silme diyaloğu (`AlertDialog`) bu sarmalayıcının DIŞINDA kalır.
- [ ] **Step 5: Derle.** Run: `cd android && . ~/Android/env.sh && ./gradlew assembleDebug` — Expected: `BUILD SUCCESSFUL`.
- [ ] **Step 6: Cihazda elle doğrula** (cihaz bağlıysa `adb install -r app/build/outputs/apk/debug/app-debug.apk`; değilse kullanıcıya bildir): Review Focus 1–5'in her biri + portre/yatay düğme konumları + geri tuşu/sistem geri + alt çubuktan sekme değiştirme + Now Playing görünümü önceki ile aynı.
- [ ] **Step 7: Diff ve durum kontrolü.** `git diff --stat`, `git status --short` — yalnızca bu iki dosya ve plan dosyası.
- [ ] **Step 8: Commit.**
  ```bash
  git add -A
  git commit -m "Çalma listesi ekranına albüm kapağı renkli cam arka plan ve ışık hüzmesi eklendi"
  ```
