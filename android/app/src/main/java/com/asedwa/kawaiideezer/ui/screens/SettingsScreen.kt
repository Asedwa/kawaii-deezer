package com.asedwa.kawaiideezer.ui.screens

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.asedwa.kawaiideezer.ui.components.bottomBarClearance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.asedwa.kawaiideezer.BuildConfig
import com.asedwa.kawaiideezer.deezer.DeezerLoginDialog
import com.asedwa.kawaiideezer.deezer.StreamingQuality
import com.asedwa.kawaiideezer.download.DownloadQuality
import com.asedwa.kawaiideezer.download.DownloadedPlaylistSummary
import com.asedwa.kawaiideezer.theme.LocalPlasmaColors
import com.asedwa.kawaiideezer.ui.MainViewModel
import com.asedwa.kawaiideezer.ui.components.HomeWidgetType
import com.asedwa.kawaiideezer.ui.components.NavBarStyle
import com.asedwa.kawaiideezer.ui.components.ScreenTransition
import com.asedwa.kawaiideezer.ui.components.formatStorageSizeTr
import com.asedwa.kawaiideezer.ui.components.shortLabel
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.filled.ViewDay
import com.asedwa.kawaiideezer.ui.components.ListeningStatsDialog
import com.asedwa.kawaiideezer.update.UpdateState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp

private enum class DataDeleteAction(
    val title: String,
    val step1Message: String,
    val doneMessage: String
) {
    LAST_24H(
        title = "Son 24 Saati Temizle",
        step1Message = "Son 24 saatteki dinleme geçmişiniz ve bugüne ait günlük kayıtlar silinecek.",
        doneMessage = "Son 24 saatin verileri temizlendi."
    ),
    HISTORY_ONLY(
        title = "Son Çalınanlar Geçmişini Sil",
        step1Message = "Yalnızca son çalınanlar geçmişiniz silinecek; şarkı sayaçları ve toplam süreniz korunacak.",
        doneMessage = "Son çalınanlar geçmişi silindi."
    ),
    STATS_ONLY(
        title = "Dinleme Sayaçlarını Sıfırla",
        step1Message = "Tüm şarkı sayaçları, grafikler ve toplam dinleme süreniz sıfırlanacak.",
        doneMessage = "Dinleme sayaçları sıfırlandı."
    ),
    ALL_DATA(
        title = "Toplanan Tüm Verileri Sil",
        step1Message = "Dinleme istatistikleri, grafikler, şarkı sayaçları, toplam dinleme süresi, geçmiş ve kaldığın yerden devam et kayıtları kalıcı olarak silinecek.",
        doneMessage = "Toplanan tüm veriler silindi."
    )
}

private enum class SettingsCategory(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val badgeColor: Color
) {
    HOME_AND_WIDGETS(
        title = "Ana Sayfa ve Widget'lar",
        subtitle = "Widget ekle/düzenle, Kaldığın yerden devam et, hızlı erişim",
        icon = Icons.Default.Widgets,
        badgeColor = Color(0xFF8B5CF6)
    ),
    DISPLAY_AND_NAVIGATION(
        title = "Ekran ve gezinme",
        subtitle = "Eski Mod, alt gezinme stili, geçiş animasyonu ve ekran",
        icon = Icons.Default.ViewDay,
        badgeColor = Color(0xFF14B8A6)
    ),
    AUDIO_AND_PLAYBACK(
        title = "Ses Kalitesi ve Oynatma",
        subtitle = "Wi-Fi ve mobil yayın kalitesi, indirme kalitesi, oynatma",
        icon = Icons.Default.GraphicEq,
        badgeColor = Color(0xFF10B981)
    ),
    DOWNLOADS_AND_STORAGE(
        title = "İndirmeler ve Depolama",
        subtitle = "İndirme sırası, çevrimdışı müzik sabitleme ve mobil veri",
        icon = Icons.Default.Download,
        badgeColor = Color(0xFF3B82F6)
    ),
    DATA_AND_PRIVACY(
        title = "Veri, İstatistikler ve Gizlilik",
        subtitle = "Dinleme süresi, şarkı sayaçları, veri indirme ve gizlilik izinleri",
        icon = Icons.Default.BarChart,
        badgeColor = Color(0xFFF59E0B)
    ),
    PLUGINS_AND_ABOUT(
        title = "Eklentiler ve Hakkında",
        subtitle = "Mod yöneticisi, geliştirici seçenekleri ve sürüm bilgisi",
        icon = Icons.Default.Info,
        badgeColor = Color(0xFF06B6D4)
    )
}

@Composable
fun SettingsScreen(
    viewModel: MainViewModel,
    onNavigateThemes: () -> Unit,
    onNavigateMods: () -> Unit,
    onNavigateDownloads: () -> Unit = {},
    onNavigateCustomization: (CustomizationCategory?) -> Unit = {},
    onNavigateStats: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val user by viewModel.deezerUser.collectAsState()
    val busy by viewModel.deezerBusy.collectAsState()
    val loginError by viewModel.deezerLoginError.collectAsState()
    val wifiQuality by viewModel.wifiQuality.collectAsState()
    val mobileQuality by viewModel.mobileQuality.collectAsState()
    val downloadQuality by viewModel.downloadQuality.collectAsState()
    val mobileDownloads by viewModel.mobileDownloadsAllowed.collectAsState()
    val downloadsQuickAccessPinned by viewModel.downloadsQuickAccessPinned.collectAsState()
    val downloadsLibraryPinned by viewModel.downloadsLibraryPinned.collectAsState()
    val flowHeroCardEnabled by viewModel.flowHeroCardEnabled.collectAsState()
    val flowQuickAccessPinned by viewModel.flowQuickAccessPinned.collectAsState()
    val collectStats by viewModel.collectListeningStatsEnabled.collectAsState()
    val collectHistory by viewModel.collectListeningHistoryEnabled.collectAsState()
    val saveResumePos by viewModel.saveResumePositionEnabled.collectAsState()
    val localFilterShortTracks by viewModel.localFilterShortTracks.collectAsState()
    val soundBoostEnabled by viewModel.playbackManager.soundBoostEnabled.collectAsState()
    val soundBoostPercent by viewModel.playbackManager.soundBoostPercent.collectAsState()
    val resumeCardEnabled by viewModel.resumePlaybackEnabled.collectAsState()
    val enabledWidgets by viewModel.enabledHomeWidgets.collectAsState()
    val homeEditHoldSeconds by viewModel.homeEditHoldSeconds.collectAsState()
    val trackStats by viewModel.trackListeningStats.collectAsState()
    val totalListeningMs by viewModel.totalListeningTimeMs.collectAsState()
    val privateSession by viewModel.privateSessionStatus.collectAsState()
    val storageBreakdown by viewModel.storageBreakdown.collectAsState()
    val highRefresh by viewModel.highRefreshRate.collectAsState()
    val dynamicColor by viewModel.dynamicColorEnabled.collectAsState()
    val legacyUiMode by viewModel.legacyUiMode.collectAsState()
    val seekbarStyle by viewModel.seekbarStyle.collectAsState()
    val navBarStyle by viewModel.navBarStyle.collectAsState()
    val screenTransition by viewModel.screenTransition.collectAsState()
    val pinnedPlayerActions by viewModel.pinnedPlayerActions.collectAsState()
    val downloads by viewModel.fullDownloads.collectAsState()
    val theme by viewModel.activeTheme.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val autoUpdateCheck by viewModel.autoUpdateCheckEnabled.collectAsState()
    val updateState by viewModel.updateState.collectAsState()
    val colors = LocalPlasmaColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeCategoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val activeCategory = activeCategoryName?.let { name ->
        SettingsCategory.entries.find { it.name == name }
    }
    var showLogin by remember { mutableStateOf(false) }
    var showArl by remember { mutableStateOf(false) }
    var showStatsDialog by remember { mutableStateOf(false) }
    var pendingDeleteAction by remember { mutableStateOf<DataDeleteAction?>(null) }
    var deleteConfirmStep by remember { mutableIntStateOf(1) }
    var pendingImportJson by remember { mutableStateOf<String?>(null) }
    var arl by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }

    val csvExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val csv = viewModel.buildListeningStatsCsv()
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray(Charsets.UTF_8)) }
                        true
                    }.getOrDefault(false)
                }
                Toast.makeText(
                    context,
                    if (ok) "CSV istatistik dosyası kaydedildi." else "CSV kaydedilemedi.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    val jsonImportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val raw = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    }.getOrNull()
                }
                if (raw.isNullOrBlank()) {
                    Toast.makeText(context, "Yedek dosyası okunamadı.", Toast.LENGTH_LONG).show()
                } else {
                    pendingImportJson = raw
                }
            }
        }
    }

    pendingImportJson?.let { rawJson ->
        AlertDialog(
            onDismissRequest = { pendingImportJson = null },
            title = { Text("Yedekten Geri Yükle") },
            text = {
                Text("Seçtiğiniz JSON yedeği mevcut verilerle birleştirilsin mi yoksa mevcut verilerin üzerine mi yazılsın?")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingImportJson = null
                        scope.launch {
                            val res = viewModel.importUserDataFromJson(rawJson, merge = true)
                            res.onSuccess { r ->
                                Toast.makeText(
                                    context,
                                    "Birleştirildi: ${r.importedTracks} şarkı, ${r.importedDays} gün, ${r.importedThemes} tema",
                                    Toast.LENGTH_LONG
                                ).show()
                            }.onFailure { err ->
                                Toast.makeText(context, "Geri yükleme hatası: ${err.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                ) { Text("Birleştir") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            pendingImportJson = null
                            scope.launch {
                                val res = viewModel.importUserDataFromJson(rawJson, merge = false)
                                res.onSuccess { r ->
                                    Toast.makeText(
                                        context,
                                        "Geri yüklendi: ${r.importedTracks} şarkı, ${r.importedDays} gün",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }.onFailure { err ->
                                    Toast.makeText(context, "Geri yükleme hatası: ${err.message}", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    ) { Text("Üzerine Yaz", color = Color(0xFFEF4444)) }
                    TextButton(onClick = { pendingImportJson = null }) { Text("İptal") }
                }
            }
        )
    }

    BackHandler(enabled = activeCategory != null) {
        activeCategoryName = null
    }

    if (showLogin) {
        LaunchedEffect(user) { if (user != null) showLogin = false }
        DeezerLoginDialog(
            busy = busy,
            error = loginError,
            onDismiss = { showLogin = false },
            onLogin = viewModel::connectDeezerArl
        )
    }

    if (showStatsDialog) {
        ListeningStatsDialog(
            viewModel = viewModel,
            onDismiss = { showStatsDialog = false }
        )
    }

    pendingDeleteAction?.let { action ->
        AlertDialog(
            onDismissRequest = {
                pendingDeleteAction = null
                deleteConfirmStep = 1
            },
            title = {
                Text(
                    if (deleteConfirmStep == 1) "${action.title}?" else "Emin misiniz? (Son Onay)",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Text(
                    if (deleteConfirmStep == 1) {
                        action.step1Message
                    } else {
                        "Bu işlem geri alınamaz. \"${action.title}\" işlemini kalıcı olarak uygulamak istediğinize emin misiniz?"
                    }
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (deleteConfirmStep == 1) {
                            deleteConfirmStep = 2
                        } else {
                            when (action) {
                                DataDeleteAction.LAST_24H -> viewModel.clearLast24hData()
                                DataDeleteAction.HISTORY_ONLY -> viewModel.clearListeningHistoryOnly()
                                DataDeleteAction.STATS_ONLY -> viewModel.clearListeningStatsOnly()
                                DataDeleteAction.ALL_DATA -> viewModel.clearAllCollectedUserData()
                            }
                            Toast.makeText(context, action.doneMessage, Toast.LENGTH_SHORT).show()
                            pendingDeleteAction = null
                            deleteConfirmStep = 1
                        }
                    }
                ) {
                    Text(
                        if (deleteConfirmStep == 1) "Devam Et (1/2)" else "Kalıcı Olarak Sil (2/2)",
                        color = Color(0xFFEF4444),
                        fontWeight = FontWeight.Bold
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingDeleteAction = null
                        deleteConfirmStep = 1
                    }
                ) {
                    Text("Vazgeç")
                }
            }
        )
    }

    val totalPlays = remember(trackStats) { trackStats.sumOf { it.playCount } }
    val activeDownloadsCount = remember(downloads) {
        downloads.count { it.state == "queued" || it.state == "running" }
    }

    AnimatedContent(
        targetState = activeCategory,
        label = "settings_category_transition"
    ) { category ->
        if (category == null) {
            // ANA AYARLAR MENÜSÜ (Telefon Ayarları Görünümü)
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = bottomBarClearance(24.dp))
            ) {
                Spacer(Modifier.height(16.dp))
                Text(
                    "Ayarlar",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                Spacer(Modifier.height(12.dp))

                // Telefon ayarlarındaki gibi her zaman görünen arama kutusu
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Aramayı temizle")
                            }
                        }
                    },
                    placeholder = { Text("Ayarlarda ara") },
                    colors = OutlinedTextFieldDefaults.colors(
                        unfocusedContainerColor = colors.card,
                        focusedContainerColor = colors.card,
                        unfocusedBorderColor = Color.Transparent
                    )
                )

                val searching = query.isNotBlank()

                // Deezer Hesap Kartı (Telefon Ayarları Üst Profil Kartı gibi)
                if (!searching || foldForSearch("hesap deezer giriş çıkış arl senkronize profil").contains(foldForSearch(query))) {
                PhoneSettingsGroupLabel("HESAP")
                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.card),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (colors.legacyUiMode) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Default.AccountCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(30.dp)
                                    )
                                }
                            } else {
                                Icon(
                                    Icons.Default.AccountCircle,
                                    contentDescription = null,
                                    tint = colors.textSecondary,
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    user?.name ?: "Deezer Hesabı",
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    user?.statusLabel ?: "Kitaplığın ve tam şarkılar için giriş yapın",
                                    color = colors.textSecondary,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        if (user != null) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = viewModel::refreshDeezerData,
                                    modifier = Modifier.weight(1f),
                                    enabled = !busy,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Senkronize Et")
                                }
                                OutlinedButton(
                                    onClick = viewModel::disconnectDeezer,
                                    modifier = Modifier.weight(1f),
                                    enabled = !busy,
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Çıkış Yap")
                                }
                            }
                        } else {
                            Button(
                                onClick = { showLogin = true },
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(if (busy) "Giriş yapılıyor…" else "Deezer ile Giriş Yap")
                            }
                            TextButton(onClick = { showArl = !showArl }) {
                                Text("ARL Anahtarı ile Giriş")
                            }
                            if (showArl) {
                                OutlinedTextField(
                                    value = arl,
                                    onValueChange = { arl = it },
                                    label = { Text("Deezer ARL") },
                                    visualTransformation = PasswordVisualTransformation(),
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                TextButton(
                                    onClick = {
                                        val value = arl
                                        arl = ""
                                        viewModel.connectDeezerArl(value)
                                    },
                                    enabled = arl.isNotBlank() && !busy
                                ) {
                                    Text("Bağlan")
                                }
                            }
                        }
                    }
                }

                }

                // Gruplu ayar girdileri: her satır ikon + başlık + kısa alt yazı + ok.
                // Arama, başlık/alt yazı ve anahtar kelimeler üzerinden süzer.
                val entries = listOf(
                    SettingsEntry(
                        group = "GÖRÜNÜM",
                        icon = Icons.Default.Palette,
                        badgeColor = Color(0xFFF59E0B),
                        title = "Temalar",
                        subtitle = "Etkin tema: ${theme.name}",
                        keywords = "tema galeri renk twilight pinkie breeze özel",
                        onClick = onNavigateThemes
                    ),
                    SettingsEntry(
                        group = "GÖRÜNÜM",
                        icon = Icons.Default.ViewDay,
                        badgeColor = SettingsCategory.DISPLAY_AND_NAVIGATION.badgeColor,
                        title = SettingsCategory.DISPLAY_AND_NAVIGATION.title,
                        subtitle = "${navBarStyle.title} • ${screenTransition.title}" + if (legacyUiMode) " • Eski Mod" else "",
                        keywords = "eski mod klasik alt gezinme dock hap çubuk menü sekme geçiş animasyon kayma büyüme uçuş dinamik renk 120 hz yenileme ekran",
                        onClick = { activeCategoryName = SettingsCategory.DISPLAY_AND_NAVIGATION.name }
                    ),
                    SettingsEntry(
                        group = "GÖRÜNÜM",
                        icon = CustomizationCategory.IDENTITY.icon,
                        badgeColor = Color(0xFF8B5CF6),
                        title = "Uygulama ikonu ve logo",
                        subtitle = CustomizationCategory.IDENTITY.subtitle,
                        keywords = "kimlik logo ikon uygulama",
                        onClick = { onNavigateCustomization(CustomizationCategory.IDENTITY) }
                    ),
                    SettingsEntry(
                        group = "ANA SAYFA VE KİTAPLIK",
                        icon = SettingsCategory.HOME_AND_WIDGETS.icon,
                        badgeColor = SettingsCategory.HOME_AND_WIDGETS.badgeColor,
                        title = "Widget'lar",
                        subtitle = "${enabledWidgets.size} aktif widget • Kaldığın yerden devam et",
                        keywords = "widget ana sayfa kaldığın devam istatistik sanatçı şanslı uyku miks basılı tut düzenleme flow",
                        onClick = { activeCategoryName = SettingsCategory.HOME_AND_WIDGETS.name }
                    ),
                    SettingsEntry(
                        group = "ANA SAYFA VE KİTAPLIK",
                        icon = CustomizationCategory.HOME_AND_SHORTCUTS.icon,
                        badgeColor = Color(0xFF0EA5E9),
                        title = "Hızlı erişim ve kitaplık",
                        subtitle = "Kart stilleri, tuş boyutları, öneriler, kitaplık görünümü",
                        keywords = "ana sayfa hızlı erişim kart tuş boyut öneri kitaplık görünüm ızgara liste kompakt sabitle flow seçici çeşit ruh hali tür çark",
                        onClick = { onNavigateCustomization(CustomizationCategory.HOME_AND_SHORTCUTS) }
                    ),
                    SettingsEntry(
                        group = "OYNATMA VE SES",
                        icon = CustomizationCategory.PLAYER_AND_VISUALS.icon,
                        badgeColor = Color(0xFFEC4899),
                        title = "Oynatıcı görünümü",
                        subtitle = "Çubuk: ${seekbarStyle.title} • Kapak, renkler, cep tuşları",
                        keywords = "oynatıcı görsel efekt dinamik renk kapak çerçeve ilerleme çubuk seekbar cep tuş arka plan",
                        onClick = { onNavigateCustomization(CustomizationCategory.PLAYER_AND_VISUALS) }
                    ),
                    SettingsEntry(
                        group = "OYNATMA VE SES",
                        icon = SettingsCategory.AUDIO_AND_PLAYBACK.icon,
                        badgeColor = SettingsCategory.AUDIO_AND_PLAYBACK.badgeColor,
                        title = "Ses kalitesi",
                        subtitle = "Wi-Fi: ${wifiQuality.label} • Sound Boost: " + if (soundBoostEnabled) "Açık" else "Kapalı",
                        keywords = "ses kalite wifi mobil flac mp3 oynatma sound boost yükseltici",
                        onClick = { activeCategoryName = SettingsCategory.AUDIO_AND_PLAYBACK.name }
                    ),
                    SettingsEntry(
                        group = "OYNATMA VE SES",
                        icon = SettingsCategory.DOWNLOADS_AND_STORAGE.icon,
                        badgeColor = SettingsCategory.DOWNLOADS_AND_STORAGE.badgeColor,
                        title = "İndirmeler ve depolama",
                        subtitle = if (activeDownloadsCount > 0) {
                            "$activeDownloadsCount aktif indirme • Kalite: ${downloadQuality.label}"
                        } else {
                            "Kalite: ${downloadQuality.label} • Çevrimdışı müzikler"
                        },
                        keywords = "indir çevrimdışı depolama sabitle dosya mobil veri kayıt konumu kısa ses",
                        onClick = { activeCategoryName = SettingsCategory.DOWNLOADS_AND_STORAGE.name }
                    ),
                    SettingsEntry(
                        group = "GİZLİLİK VE SİSTEM",
                        icon = SettingsCategory.DATA_AND_PRIVACY.icon,
                        badgeColor = SettingsCategory.DATA_AND_PRIVACY.badgeColor,
                        title = "Gizlilik ve veriler",
                        subtitle = "${viewModel.formatDurationTr(totalListeningMs)} dinleme • $totalPlays çalma • yedekleme",
                        keywords = "veri gizlilik istatistik süre sayaç geçmiş json csv yedek sıfırla gizli oturum önbellek temizle",
                        onClick = { activeCategoryName = SettingsCategory.DATA_AND_PRIVACY.name }
                    ),
                    SettingsEntry(
                        group = "GİZLİLİK VE SİSTEM",
                        icon = SettingsCategory.PLUGINS_AND_ABOUT.icon,
                        badgeColor = SettingsCategory.PLUGINS_AND_ABOUT.badgeColor,
                        title = "Eklentiler ve hakkında",
                        subtitle = "Mod yöneticisi, güncellemeler • v${BuildConfig.VERSION_NAME}",
                        keywords = "eklenti mod hakkında sürüm kawaii deezer geliştirici güncelleme",
                        onClick = { activeCategoryName = SettingsCategory.PLUGINS_AND_ABOUT.name }
                    )
                )
                val visibleEntries = if (searching) {
                    val q = foldForSearch(query.trim())
                    entries.filter {
                        foldForSearch("${it.title} ${it.subtitle} ${it.keywords}").contains(q)
                    }
                } else {
                    entries
                }

                visibleEntries.groupBy { it.group }.forEach { (group, rows) ->
                    PhoneSettingsGroupLabel(group)
                    PhoneSettingsCard {
                        rows.forEachIndexed { index, entry ->
                            if (index > 0) PhoneSettingsDivider()
                            PhoneCategoryRow(
                                icon = entry.icon,
                                badgeColor = entry.badgeColor,
                                title = entry.title,
                                subtitle = entry.subtitle,
                                onClick = entry.onClick
                            )
                        }
                    }
                }

                if (searching && visibleEntries.isEmpty()) {
                    Spacer(Modifier.height(32.dp))
                    Text(
                        "\"${query.trim()}\" için ayar bulunamadı",
                        color = colors.textSecondary,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp)
                    )
                }
                Spacer(Modifier.height(16.dp))
            }
        } else {
            // ALT KATEGORİ SAYFASI
            Column(
                modifier = modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp)
                    .padding(bottom = bottomBarClearance(24.dp))
            ) {
                Spacer(Modifier.height(14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    IconButton(onClick = { activeCategoryName = null }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Geri")
                    }
                    Spacer(Modifier.width(4.dp))
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(category.badgeColor.copy(alpha = 0.18f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            category.icon,
                            contentDescription = null,
                            tint = category.badgeColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            category.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            category.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                when (category) {
                    SettingsCategory.HOME_AND_WIDGETS -> {
                        PhoneSettingsGroupLabel("WIDGET EKLE / DÜZENLE (${enabledWidgets.size} / ${HomeWidgetType.entries.size} AKTİF)")
                        PhoneSettingsCard {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Ana sayfada görmek istediğiniz widget'ları seçin:",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.textSecondary,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = {
                                        HomeWidgetType.entries.forEach { w ->
                                            viewModel.setHomeWidgetEnabled(w, true)
                                        }
                                    }
                                ) {
                                    Text("Tümünü Aç")
                                }
                            }
                            PhoneSettingsDivider()
                            HomeWidgetType.entries.forEachIndexed { index, widget ->
                                val isEnabled = widget in enabledWidgets
                                val widgetIcon = when (widget) {
                                    HomeWidgetType.STATS -> Icons.Default.BarChart
                                    HomeWidgetType.QUICK_ARTIST -> Icons.Default.PersonSearch
                                    HomeWidgetType.QUICK_THEME -> Icons.Default.Palette
                                    HomeWidgetType.LUCKY_PICK -> Icons.Default.Casino
                                    HomeWidgetType.SLEEP_TIMER -> Icons.Default.Bedtime
                                    HomeWidgetType.MOOD_MIX -> Icons.Default.AutoAwesome
                                    HomeWidgetType.RECENT_TRACKS -> Icons.Default.History
                                    HomeWidgetType.LISTENING_SUMMARY -> Icons.Default.Speed
                                }
                                SettingsToggle(
                                    icon = widgetIcon,
                                    title = widget.title,
                                    subtitle = widget.subtitle,
                                    checked = isEnabled,
                                    onChange = { viewModel.setHomeWidgetEnabled(widget, it) }
                                )
                                if (index < HomeWidgetType.entries.lastIndex) {
                                    PhoneSettingsDivider()
                                }
                            }
                        }

                        PhoneSettingsGroupLabel("KALDIĞIN YERDEN DEVAM ET")
                        PhoneSettingsCard {
                            SettingsToggle(
                                icon = Icons.Default.Restore,
                                title = "Ana sayfada 'Kaldığın yerden devam et' kartını göster",
                                subtitle = "Son dinlediğiniz şarkıya kaldığınız saniyeden tek dokunuşla devam edin",
                                checked = resumeCardEnabled,
                                onChange = viewModel::setResumePlaybackEnabled
                            )
                            PhoneSettingsDivider()
                            SettingsToggle(
                                icon = Icons.Default.PlayCircleOutline,
                                title = "Son çalınan şarkı ve saniyesini otomatik kaydet",
                                subtitle = "Uygulama kapansa bile kaldığınız saniye ve sıra hatırlanır",
                                checked = saveResumePos,
                                onChange = viewModel::setSaveResumePositionEnabled
                            )
                        }

                        PhoneSettingsGroupLabel("DÜZENLEME MODU BASILI TUTMA SÜRESİ")
                        PhoneSettingsCard {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Default.TouchApp,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Düzenleme Modu Basılı Tutma",
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold)
                                        )
                                        Text(
                                            "Ana sayfada düzenleme modunu açmak için gereken süre (3 – 10 sn)",
                                            style = MaterialTheme.typography.bodySmall.copy(color = colors.textSecondary)
                                        )
                                    }
                                    Text(
                                        "$homeEditHoldSeconds sn",
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold
                                        )
                                    )
                                }
                                Slider(
                                    value = homeEditHoldSeconds.toFloat(),
                                    onValueChange = { viewModel.setHomeEditHoldSeconds(it.toInt().coerceIn(3, 10)) },
                                    valueRange = 3f..10f,
                                    steps = 6
                                )
                            }
                        }

                        PhoneSettingsGroupLabel("ANA SAYFA KARTLARI VE SABİTLEMELER")
                        PhoneSettingsCard {
                            SettingsToggle(
                                icon = Icons.Default.AutoAwesome,
                                title = "Deezer Flow kartını ana sayfada göster",
                                subtitle = "Ana sayfanın üst kısmında büyük Deezer Flow kartı",
                                checked = flowHeroCardEnabled,
                                onChange = viewModel::setFlowHeroCardEnabled
                            )
                            PhoneSettingsDivider()
                            SettingsToggle(
                                icon = Icons.Default.PushPin,
                                title = "Deezer Flow'u Hızlı Erişim'e sabitle",
                                subtitle = "Hızlı erişim ızgarasında Deezer Flow kısayolunu göster",
                                checked = flowQuickAccessPinned,
                                onChange = viewModel::setFlowQuickAccessPinned
                            )
                            PhoneSettingsDivider()
                            SettingsToggle(
                                icon = Icons.Default.DownloadDone,
                                title = "İndirilenleri Hızlı Erişim'e sabitle",
                                subtitle = "Ana sayfadaki Hızlı Erişim alanında İndirilen Müzikler kartını göster",
                                checked = downloadsQuickAccessPinned,
                                onChange = viewModel::setDownloadsQuickAccessPinned
                            )
                        }
                    }

                    SettingsCategory.DISPLAY_AND_NAVIGATION -> {
                        PhoneSettingsGroupLabel("EKRAN")
                        PhoneSettingsCard {
                            SettingsToggle(
                                icon = Icons.Default.Palette,
                                title = "Eski Mod (Klasik Görünüm)",
                                subtitle = "Eski renkli gradyanlar, çerçeveli kartlar, daire ikonlar ve pin rozetlerini geri getir",
                                checked = legacyUiMode,
                                onChange = viewModel::setLegacyUiMode
                            )
                            PhoneSettingsDivider()
                            SettingsToggle(
                                icon = Icons.Default.ColorLens,
                                title = "Dinamik albüm renkleri",
                                subtitle = "Mini oynatıcı ve oynatıcı ekranını çalan kapağa göre renklendir",
                                checked = dynamicColor,
                                onChange = viewModel::setDynamicColorEnabled
                            )
                            PhoneSettingsDivider()
                            SettingsToggle(
                                icon = Icons.Default.Speed,
                                title = "Yüksek ekran yenileme hızı (120 Hz)",
                                subtitle = "Desteklenen ekranlarda 120 Hz akıcı kaydırma",
                                checked = highRefresh,
                                onChange = viewModel::setHighRefreshRate
                            )
                        }

                        PhoneSettingsGroupLabel("ALT GEZİNME STİLİ")
                        PickerHint("Alt çubuğun ve mini oynatıcının görünümünü seçin:")
                        Column(Modifier.selectableGroup()) {
                            NavBarStyle.entries.forEach { style ->
                                PreviewOptionCard(
                                    title = style.title,
                                    subtitle = style.subtitle,
                                    selected = style == navBarStyle,
                                    onClick = { viewModel.setNavBarStyle(style) }
                                ) { accent -> NavBarStylePreview(style, accent) }
                            }
                        }

                        PhoneSettingsGroupLabel("GEÇİŞ ANİMASYONU")
                        PickerHint("Ekranlar arasında geçerken kullanılan animasyonu seçin:")
                        Column(Modifier.selectableGroup()) {
                            ScreenTransition.entries.forEach { transition ->
                                val isSelected = transition == screenTransition
                                PreviewOptionCard(
                                    title = transition.title,
                                    subtitle = transition.subtitle,
                                    selected = isSelected,
                                    onClick = { viewModel.setScreenTransition(transition) }
                                ) { accent -> ScreenTransitionPreview(transition, accent, animate = isSelected) }
                            }
                        }
                    }

                    SettingsCategory.AUDIO_AND_PLAYBACK -> {
                        PhoneSettingsGroupLabel("YAYIN VE İNDİRME SES KALİTESİ")
                        PhoneSettingsCard {
                            QualityRow(
                                icon = Icons.Default.Wifi,
                                title = "Wi-Fi ile dinleme kalitesi",
                                subtitle = "Kablosuz ağ bağlantısında",
                                selected = wifiQuality.label,
                                options = StreamingQuality.entries.map { it.label },
                                onSelect = { viewModel.setWifiQuality(StreamingQuality.entries[it]) }
                            )
                            PhoneSettingsDivider()
                            QualityRow(
                                icon = Icons.Default.SignalCellularAlt,
                                title = "Mobil veriyle dinleme kalitesi",
                                subtitle = "Mobil ve ölçülen ağlarda",
                                selected = mobileQuality.label,
                                options = StreamingQuality.entries.map { it.label },
                                onSelect = { viewModel.setMobileQuality(StreamingQuality.entries[it]) }
                            )
                            PhoneSettingsDivider()
                            QualityRow(
                                icon = Icons.Default.HighQuality,
                                title = "Varsayılan indirme kalitesi",
                                subtitle = "Deezer hesabına bağlı",
                                selected = downloadQuality.label,
                                options = DownloadQuality.entries.map { it.label },
                                onSelect = { viewModel.setDownloadQuality(DownloadQuality.entries[it]) }
                            )
                        }

                        PhoneSettingsGroupLabel("SES GÜÇLENDİRİCİ (SOUND BOOST)")
                        PhoneSettingsCard {
                            SettingsToggle(
                                icon = Icons.Default.VolumeUp,
                                title = "Ses Yükseltici (Sound Boost)",
                                subtitle = if (soundBoostEnabled) {
                                    "Açık • Tam ekran oynatıcıda ses yükseltme butonu aktif (+%$soundBoostPercent)"
                                } else {
                                    "Kapalı (Varsayılan) • Tam ekran oynatıcıda ses yükseltme butonu gizli"
                                },
                                checked = soundBoostEnabled,
                                onChange = viewModel.playbackManager::setSoundBoostEnabled
                            )
                        }

                        PhoneSettingsGroupLabel("OYNATMA DEVAMLILIĞI")
                        PhoneSettingsCard {
                            SettingsToggle(
                                icon = Icons.Default.PlayCircleOutline,
                                title = "Kaldığın yerden devam et konumunu kaydet",
                                subtitle = "Son dinlediğiniz şarkının saniyesini ve sırasını otomatik hatırlar",
                                checked = saveResumePos,
                                onChange = viewModel::setSaveResumePositionEnabled
                            )
                        }
                    }

                    SettingsCategory.DOWNLOADS_AND_STORAGE -> {
                        LaunchedEffect(Unit) { viewModel.refreshStorageBreakdown() }
                        var pendingDeletePlaylist by remember { mutableStateOf<DownloadedPlaylistSummary?>(null) }
                        var showDeleteAllConfirm by remember { mutableStateOf(false) }

                        pendingDeletePlaylist?.let { target ->
                            AlertDialog(
                                onDismissRequest = { pendingDeletePlaylist = null },
                                title = { Text("İndirilen Listeyi Sil", fontWeight = FontWeight.Bold) },
                                text = {
                                    Text(
                                        "\"${target.name}\" (${target.completedCount} şarkı • ${formatStorageSizeTr(target.sizeBytes)}) cihazdan silinecek. Başka indirilen listelerde ortak kullanılan şarkılar korunur."
                                    )
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            viewModel.deleteDownloadedPlaylist(target.taskIds, target.name)
                                            pendingDeletePlaylist = null
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                                    ) { Text("Sil") }
                                },
                                dismissButton = {
                                    TextButton(onClick = { pendingDeletePlaylist = null }) { Text("İptal") }
                                }
                            )
                        }
                        if (showDeleteAllConfirm) {
                            AlertDialog(
                                onDismissRequest = { showDeleteAllConfirm = false },
                                title = { Text("Tüm İndirilen Müzikleri Sil", fontWeight = FontWeight.Bold) },
                                text = {
                                    Text(
                                        "${storageBreakdown.downloadedTrackCount} indirilen şarkı (${formatStorageSizeTr(storageBreakdown.downloadsBytes)}) cihazdan kalıcı olarak silinecek."
                                    )
                                },
                                confirmButton = {
                                    Button(
                                        onClick = {
                                            viewModel.deleteAllDownloadedMusic()
                                            showDeleteAllConfirm = false
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                                    ) { Text("Tümünü Sil") }
                                },
                                dismissButton = {
                                    TextButton(onClick = { showDeleteAllConfirm = false }) { Text("İptal") }
                                }
                            )
                        }

                        PhoneSettingsGroupLabel("DEPOLAMA KULLANIMI")
                        PhoneSettingsCard {
                            val totalBytes = storageBreakdown.totalBytes.coerceAtLeast(1L)
                            val musicFraction = (storageBreakdown.downloadsBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            val cacheBytes = storageBreakdown.mediaCacheBytes + storageBreakdown.imageCacheBytes
                            val cacheFraction = (cacheBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f - musicFraction)
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "İndirilen Müzikler: ${formatStorageSizeTr(storageBreakdown.downloadsBytes)}",
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.titleSmall
                                        )
                                        Text(
                                            "${storageBreakdown.downloadedTrackCount} şarkı • ${storageBreakdown.downloadedPlaylistCount} liste • Toplam uygulama: ${formatStorageSizeTr(storageBreakdown.totalBytes)}",
                                            color = colors.textSecondary,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(8.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(colors.border.copy(alpha = 0.4f))
                                ) {
                                    if (musicFraction > 0f) {
                                        Box(
                                            Modifier
                                                .fillMaxHeight()
                                                .weight(musicFraction.coerceAtLeast(0.01f))
                                                .background(MaterialTheme.colorScheme.primary)
                                        )
                                    }
                                    if (cacheFraction > 0f) {
                                        Box(
                                            Modifier
                                                .fillMaxHeight()
                                                .weight(cacheFraction.coerceAtLeast(0.01f))
                                                .background(Color(0xFF14B8A6))
                                        )
                                    }
                                    val rest = (1f - musicFraction - cacheFraction).coerceAtLeast(0f)
                                    if (rest > 0f) {
                                        Box(Modifier.fillMaxHeight().weight(rest.coerceAtLeast(0.01f)))
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    "Önbellek: ${formatStorageSizeTr(cacheBytes)} • Veritabanı: ${formatStorageSizeTr(storageBreakdown.dbBytes)}",
                                    color = colors.textSecondary,
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                            PhoneSettingsDivider()
                            SettingsLink(
                                icon = Icons.Default.CleaningServices,
                                title = "Medya ve kapak önbelleğini temizle",
                                subtitle = "İndirilen şarkılarınız ve listeleriniz etkilenmez",
                                onClick = { viewModel.clearAppCaches() }
                            )
                        }

                        if (storageBreakdown.downloadedPlaylists.isNotEmpty() || storageBreakdown.downloadedTrackCount > 0) {
                            PhoneSettingsGroupLabel("İNDİRİLEN LİSTELER (${storageBreakdown.downloadedPlaylists.size})")
                            PhoneSettingsCard {
                                storageBreakdown.downloadedPlaylists.forEachIndexed { index, summary ->
                                    if (index > 0) PhoneSettingsDivider()
                                    val qualityText = summary.qualities.joinToString("/") { it.shortLabel() }
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            Icons.Default.LibraryMusic,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                summary.name,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                "${summary.completedCount}/${summary.trackCount} şarkı • $qualityText • ${formatStorageSizeTr(summary.sizeBytes)}",
                                                color = colors.textSecondary,
                                                style = MaterialTheme.typography.bodySmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        IconButton(onClick = { pendingDeletePlaylist = summary }) {
                                            Icon(
                                                Icons.Default.DeleteOutline,
                                                contentDescription = "Listeyi cihazdan sil",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                                if (storageBreakdown.downloadedPlaylists.isNotEmpty()) PhoneSettingsDivider()
                                SettingsLink(
                                    icon = Icons.Default.DeleteSweep,
                                    title = "Tüm indirilen müzikleri sil",
                                    subtitle = "${storageBreakdown.downloadedTrackCount} şarkı (${formatStorageSizeTr(storageBreakdown.downloadsBytes)}) kaldırılır",
                                    onClick = { showDeleteAllConfirm = true }
                                )
                            }
                        }

                        PhoneSettingsGroupLabel("İNDİRME YÖNETİMİ VE DEPOLAMA")
                        PhoneSettingsCard {
                            SettingsLink(
                                icon = Icons.Default.Download,
                                title = "İndirme sırası ve dosyalar",
                                subtitle = if (activeDownloadsCount > 0) {
                                    "$activeDownloadsCount şarkı sırada veya indiriliyor"
                                } else {
                                    "İndirme ilerlemesi, iptal ve çevrimdışı şarkılar"
                                },
                                onClick = onNavigateDownloads
                            )
                            PhoneSettingsDivider()
                            SettingsInfo(
                                icon = Icons.Default.Folder,
                                title = "Kayıt konumu",
                                subtitle = "Müzik / KawaiiDeezer"
                            )
                            PhoneSettingsDivider()
                            SettingsToggle(
                                icon = Icons.Default.FilterAlt,
                                title = "Cihazdaki kısa sesleri gizle (10 sn altı)",
                                subtitle = "Zil sesleri ve kısa sesli mesajları yerel müzik listesinden çıkarır",
                                checked = localFilterShortTracks,
                                onChange = viewModel::setLocalFilterShortTracks
                            )
                        }

                        PhoneSettingsGroupLabel("VERİ VE SABİTLEME SEÇENEKLERİ")
                        PhoneSettingsCard {
                            SettingsToggle(
                                icon = Icons.Default.DataUsage,
                                title = "Mobil veriyle indirmeye izin ver",
                                subtitle = "Kapalıyken yalnızca Wi-Fi veya Ethernet üzerinden indirilir",
                                checked = mobileDownloads,
                                onChange = viewModel::setMobileDownloadsAllowed
                            )
                            PhoneSettingsDivider()
                            SettingsToggle(
                                icon = Icons.Default.PushPin,
                                title = "İndirilenleri ana sayfaya sabitle",
                                subtitle = "Ana sayfadaki Hızlı Erişim alanında İndirilen Müzikler kartını göster",
                                checked = downloadsQuickAccessPinned,
                                onChange = viewModel::setDownloadsQuickAccessPinned
                            )
                            PhoneSettingsDivider()
                            SettingsToggle(
                                icon = Icons.Default.LibraryMusic,
                                title = "İndirilenleri kitaplığa sabitle",
                                subtitle = "Kitaplık sekmesinde İndirilen Müzikler koleksiyonunu sabitle",
                                checked = downloadsLibraryPinned,
                                onChange = viewModel::setDownloadsLibraryPinned
                            )
                        }
                    }

                    SettingsCategory.DATA_AND_PRIVACY -> {
                        LaunchedEffect(Unit) {
                            viewModel.refreshStorageBreakdown()
                            viewModel.refreshPrivateSessionStatus()
                        }
                        val topSong = remember(trackStats) { trackStats.firstOrNull() }
                        PhoneSettingsGroupLabel("DİNLEME İSTATİSTİKLERİ VE SAYAÇLAR")
                        Card(
                            colors = CardDefaults.cardColors(containerColor = colors.card),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onNavigateStats() }
                        ) {
                            Column(Modifier.padding(16.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (colors.legacyUiMode) {
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                Icons.Default.BarChart,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    } else {
                                        Icon(
                                            Icons.Default.BarChart,
                                            contentDescription = null,
                                            tint = colors.textSecondary,
                                            modifier = Modifier.size(24.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            "Dinleme İstatistikleri ve Verilerim",
                                            fontWeight = FontWeight.Bold,
                                            style = MaterialTheme.typography.titleMedium
                                        )
                                        Text(
                                            "Toplam süre: ${viewModel.formatDurationTr(totalListeningMs)} • $totalPlays dinlenme (${trackStats.size} şarkı)",
                                            color = colors.textSecondary,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        if (topSong != null) {
                                            Text(
                                                "En çok: ${topSong.track.title} (${topSong.playCount} kez)",
                                                color = if (colors.legacyUiMode) MaterialTheme.colorScheme.primary else colors.textSecondary,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = onNavigateStats,
                                        modifier = Modifier.weight(1f),
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(Icons.Default.QueryStats, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Detaylı İstatistikler")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                val path = viewModel.exportUserDataToDownloads()
                                                if (path != null) {
                                                    Toast.makeText(
                                                        context,
                                                        "Verileriniz İndirilenler klasörüne kaydedildi:\n$path",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                } else {
                                                    Toast.makeText(
                                                        context,
                                                        "Veriler dışa aktarılamadı; depolama iznini kontrol edin.",
                                                        Toast.LENGTH_LONG
                                                    ).show()
                                                }
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp)
                                    ) {
                                        Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("JSON İndir")
                                    }
                                }
                            }
                        }

                        PhoneSettingsGroupLabel("GİZLİ DİNLEME OTURUMU")
                        PhoneSettingsCard {
                            SettingsToggle(
                                icon = Icons.Default.VisibilityOff,
                                title = "Gizli dinleme oturumu",
                                subtitle = if (privateSession.active) {
                                    "Aktif — dinlenen şarkılar istatistiklere ve geçmişe kaydedilmez"
                                } else {
                                    "Açıkken dinlediğiniz şarkılar sayaçlara ve geçmişe işlenmez"
                                },
                                checked = privateSession.active,
                                onChange = { enabled -> viewModel.setPrivateSession(enabled, 0L) }
                            )
                            PhoneSettingsDivider()
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val remainingMs = if (privateSession.active && privateSession.untilEpochMs > 0uL) {
                                    (privateSession.untilEpochMs.toLong() - System.currentTimeMillis()).coerceAtLeast(0L)
                                } else 0L
                                FilterChip(
                                    selected = privateSession.active && privateSession.untilEpochMs == 0uL,
                                    onClick = { viewModel.setPrivateSession(true, 0L) },
                                    label = { Text("Kapatana kadar") }
                                )
                                FilterChip(
                                    selected = privateSession.active && privateSession.untilEpochMs > 0uL && remainingMs <= 90 * 60_000L,
                                    onClick = { viewModel.setPrivateSession(true, 3_600_000L) },
                                    label = { Text("1 Saat") }
                                )
                                FilterChip(
                                    selected = privateSession.active && privateSession.untilEpochMs > 0uL && remainingMs > 90 * 60_000L,
                                    onClick = { viewModel.setPrivateSession(true, 3 * 3_600_000L) },
                                    label = { Text("3 Saat") }
                                )
                            }
                        }

                        PhoneSettingsGroupLabel("VERİ TOPLAMA İZİNLERİ")
                        PhoneSettingsCard {
                            SettingsToggle(
                                icon = Icons.Default.Analytics,
                                title = "Dinleme istatistiklerini ve şarkı sayaçlarını topla",
                                subtitle = "Hangi şarkıyı kaç kere dinlediğinizi ve toplam dinleme sürenizi cihazda kaydeder",
                                checked = collectStats,
                                onChange = viewModel::setCollectListeningStatsEnabled
                            )
                            PhoneSettingsDivider()
                            SettingsToggle(
                                icon = Icons.Default.History,
                                title = "Son çalınanlar geçmişini kaydet",
                                subtitle = "Dinlediğiniz son parçaları ve öneri geçmişini cihazda tutar",
                                checked = collectHistory,
                                onChange = viewModel::setCollectListeningHistoryEnabled
                            )
                            PhoneSettingsDivider()
                            SettingsToggle(
                                icon = Icons.Default.PlayCircleOutline,
                                title = "Kaldığın yerden devam et konumunu kaydet",
                                subtitle = "Son dinlediğiniz şarkının saniyesini ve sırasını otomatik hatırlar",
                                checked = saveResumePos,
                                onChange = viewModel::setSaveResumePositionEnabled
                            )
                        }

                        PhoneSettingsGroupLabel("YEDEKLEME, DIŞA VE İÇE AKTARMA")
                        PhoneSettingsCard {
                            SettingsLink(
                                icon = Icons.Default.FileDownload,
                                title = "Verilerimi indir (JSON yedek)",
                                subtitle = "İstatistikler, günlük/saatlik grafikler, geçmiş ve özel temalar",
                                onClick = {
                                    scope.launch {
                                        val path = viewModel.exportUserDataToDownloads()
                                        if (path != null) {
                                            Toast.makeText(
                                                context,
                                                "Verileriniz İndirilenler klasörüne kaydedildi:\n$path",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "Veriler dışa aktarılamadı; depolama iznini kontrol edin.",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                }
                            )
                            PhoneSettingsDivider()
                            SettingsLink(
                                icon = Icons.Default.TableChart,
                                title = "İstatistikleri CSV olarak dışa aktar",
                                subtitle = "Excel veya Google E-Tablolar ile açılabilir tablo dosyası",
                                onClick = { csvExportLauncher.launch("kawaii_deezer_istatistikler.csv") }
                            )
                            PhoneSettingsDivider()
                            SettingsLink(
                                icon = Icons.Default.UploadFile,
                                title = "Yedekten geri yükle (JSON içe aktar)",
                                subtitle = "Önceki JSON yedeğinizi mevcut verilerle birleştirin veya geri yükleyin",
                                onClick = { jsonImportLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) }
                            )
                        }

                        PhoneSettingsGroupLabel("DEPOLAMA VE VERİTABANI DÖKÜMÜ")
                        PhoneSettingsCard {
                            val fmtMb: (Long) -> String = { b -> "%.1f MB".format(b / (1024f * 1024f)) }
                            SettingsInfo(
                                icon = Icons.Default.Storage,
                                title = "Rust Veritabanı (kawaiideezer.db)",
                                subtitle = fmtMb(storageBreakdown.dbBytes)
                            )
                            PhoneSettingsDivider()
                            SettingsInfo(
                                icon = Icons.Default.Cached,
                                title = "Medya ve Kapak Önbelleği",
                                subtitle = "Medya: ${fmtMb(storageBreakdown.mediaCacheBytes)} • Kapak: ${fmtMb(storageBreakdown.imageCacheBytes)}"
                            )
                            PhoneSettingsDivider()
                            SettingsInfo(
                                icon = Icons.Default.Folder,
                                title = "İndirilen Müzikler (Müzik/KawaiiDeezer)",
                                subtitle = fmtMb(storageBreakdown.downloadsBytes)
                            )
                            PhoneSettingsDivider()
                            SettingsLink(
                                icon = Icons.Default.CleaningServices,
                                title = "Medya ve kapak önbelleğini temizle",
                                subtitle = "İndirilen şarkılarınız ve istatistikleriniz etkilenmez",
                                onClick = { viewModel.clearAppCaches() }
                            )
                        }

                        PhoneSettingsGroupLabel("SEÇİCİ VERİ TEMİZLEME VE SIFIRLAMA")
                        PhoneSettingsCard {
                            SettingsLink(
                                icon = Icons.Default.Schedule,
                                title = "Son 24 saatin verilerini temizle",
                                subtitle = "Son bir gündeki dinleme geçmişini ve günlük kayıtları siler",
                                onClick = {
                                    deleteConfirmStep = 1
                                    pendingDeleteAction = DataDeleteAction.LAST_24H
                                }
                            )
                            PhoneSettingsDivider()
                            SettingsLink(
                                icon = Icons.Default.HistoryToggleOff,
                                title = "Yalnızca son çalınanlar geçmişini sil",
                                subtitle = "Şarkı sayaçları ve toplam dinleme süreniz korunur",
                                onClick = {
                                    deleteConfirmStep = 1
                                    pendingDeleteAction = DataDeleteAction.HISTORY_ONLY
                                }
                            )
                            PhoneSettingsDivider()
                            SettingsLink(
                                icon = Icons.Default.RestartAlt,
                                title = "Yalnızca dinleme sayaçlarını sıfırla",
                                subtitle = "Sayaçlar, grafikler ve toplam süre sıfırlanır",
                                onClick = {
                                    deleteConfirmStep = 1
                                    pendingDeleteAction = DataDeleteAction.STATS_ONLY
                                }
                            )
                            PhoneSettingsDivider()
                            SettingsLink(
                                icon = Icons.Default.DeleteSweep,
                                title = "Toplanan tüm verileri sıfırla ve temizle",
                                subtitle = "Kaydedilen tüm dinleme istatistiklerini, grafikleri ve geçmişi sil",
                                onClick = {
                                    deleteConfirmStep = 1
                                    pendingDeleteAction = DataDeleteAction.ALL_DATA
                                }
                            )
                        }
                    }

                    SettingsCategory.PLUGINS_AND_ABOUT -> {
                        PhoneSettingsGroupLabel("EKLENTİLER VE GELİŞTİRİCİ")
                        PhoneSettingsCard {
                            SettingsLink(
                                icon = Icons.Default.Extension,
                                title = "Eklentiler (Mod Yöneticisi)",
                                subtitle = "Yüklü modları ve özel aksiyonları yönetin",
                                onClick = onNavigateMods
                            )
                            PhoneSettingsDivider()
                            SettingsToggle(
                                icon = Icons.Default.Code,
                                title = "Geliştirme örneklerini göster",
                                subtitle = "Yalnızca test içerikleri ve örnek veriler",
                                checked = settings.showDevFixtures,
                                onChange = { viewModel.updateSettings(settings.copy(showDevFixtures = it)) }
                            )
                        }

                        PhoneSettingsGroupLabel("GÜNCELLEMELER")
                        PhoneSettingsCard {
                            SettingsToggle(
                                icon = Icons.Default.SystemUpdate,
                                title = "Otomatik güncelleme kontrolü",
                                subtitle = "Uygulama açılışında GitHub üzerinden yeni sürüm kontrol et",
                                checked = autoUpdateCheck,
                                onChange = viewModel::setAutoUpdateCheckEnabled
                            )
                            PhoneSettingsDivider()
                            val updateSubtitle = when (val st = updateState) {
                                UpdateState.Checking -> "Kontrol ediliyor..."
                                is UpdateState.Available -> "Yeni sürüm hazır: v${st.release.version} (indirmek için dokun)"
                                is UpdateState.Downloading -> "İndiriliyor: v${st.release.version} (%${st.progressPercent})"
                                is UpdateState.ReadyToInstall -> "Kuruluma hazır: v${st.release.version} (kurmak için dokun)"
                                is UpdateState.UpToDate -> "Güncel (v${st.currentVersion})"
                                is UpdateState.Error -> "Son kontrol başarısız • Tekrar dene"
                                UpdateState.Idle -> "Mevcut sürüm: v${BuildConfig.VERSION_NAME}"
                            }
                            SettingsLink(
                                icon = Icons.Default.Update,
                                title = "Güncellemeleri denetle",
                                subtitle = updateSubtitle,
                                onClick = { viewModel.checkForUpdates(manual = true) }
                            )
                        }

                        PhoneSettingsGroupLabel("UYGULAMA HAKKINDA")
                        PhoneSettingsCard {
                            SettingsInfo(
                                icon = Icons.Default.Info,
                                title = "Uygulama Adı",
                                subtitle = "Kawaii Deezer"
                            )
                            PhoneSettingsDivider()
                            SettingsInfo(
                                icon = Icons.Default.Verified,
                                title = "Sürüm",
                                subtitle = BuildConfig.VERSION_NAME
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun PhoneSettingsGroupLabel(title: String) {
    val legacyUi = LocalPlasmaColors.current.legacyUiMode
    val formattedTitle = if (legacyUi) {
        title
    } else {
        title.lowercase(java.util.Locale("tr", "TR"))
            .replaceFirstChar { it.titlecase(java.util.Locale("tr", "TR")) }
    }
    Spacer(Modifier.height(20.dp))
    Text(
        text = formattedTitle,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = LocalPlasmaColors.current.textSecondary,
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 6.dp)
    )
}

@Composable
private fun PhoneSettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        colors = CardDefaults.cardColors(containerColor = LocalPlasmaColors.current.card),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth(), content = content)
    }
}

@Composable
private fun PhoneSettingsDivider() {
    HorizontalDivider(
        color = LocalPlasmaColors.current.border.copy(alpha = 0.35f),
        thickness = 0.8.dp,
        modifier = Modifier.padding(start = 64.dp, end = 16.dp)
    )
}

@Composable
private fun PhoneCategoryRow(
    icon: ImageVector,
    badgeColor: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val colors = LocalPlasmaColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (colors.legacyUiMode) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(badgeColor.copy(alpha = 0.18f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = badgeColor,
                    modifier = Modifier.size(22.dp)
                )
            }
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.textSecondary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = LocalPlasmaColors.current.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = LocalPlasmaColors.current.textSecondary
        )
    }
}

@Composable
private fun SettingsLink(icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    SettingRow(icon, title, subtitle, Modifier.clickable(onClick = onClick)) {
        Icon(
            Icons.AutoMirrored.Filled.ArrowForwardIos,
            contentDescription = null,
            modifier = Modifier.size(15.dp),
            tint = LocalPlasmaColors.current.textSecondary
        )
    }
}

@Composable
private fun SettingsInfo(icon: ImageVector, title: String, subtitle: String) {
    SettingRow(icon, title, subtitle) {}
}

@Composable
private fun SettingsToggle(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    SettingRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        modifier = Modifier.clickable { onChange(!checked) }
    ) {
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun QualityRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    selected: String,
    options: List<String>,
    onSelect: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        SettingRow(icon, title, "$subtitle • $selected", Modifier.clickable { expanded = true }) {
            Icon(Icons.Default.ExpandMore, contentDescription = "Kalite seç")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEachIndexed { index, option ->
                DropdownMenuItem(
                    text = { Text(option) },
                    leadingIcon = {
                        if (selected == option) Icon(Icons.Default.Check, contentDescription = null)
                    },
                    onClick = {
                        onSelect(index)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit
) {
    val colors = LocalPlasmaColors.current
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (colors.legacyUiMode) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        } else {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = colors.textSecondary
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = LocalPlasmaColors.current.textSecondary
            )
        }
        Spacer(Modifier.width(8.dp))
        trailing()
    }
}

/** Lowercases and strips Turkish diacritics so "gecis" also finds "Geçiş". */
private fun foldForSearch(text: String): String =
    text.lowercase(java.util.Locale("tr", "TR")).map {
        when (it) {
            'ç' -> 'c'
            'ğ' -> 'g'
            'ı' -> 'i'
            'ö' -> 'o'
            'ş' -> 's'
            'ü' -> 'u'
            else -> it
        }
    }.joinToString("")

/** One row on the main settings list; grouped by [group] and filtered by the search box. */
private data class SettingsEntry(
    val group: String,
    val icon: ImageVector,
    val badgeColor: Color,
    val title: String,
    val subtitle: String,
    val keywords: String,
    val onClick: () -> Unit
)

@Composable
private fun PickerHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = LocalPlasmaColors.current.textSecondary,
        modifier = Modifier.padding(start = 6.dp, end = 6.dp, bottom = 6.dp)
    )
}

/**
 * Single-choice option card with a live preview, matching the seekbar style picker on the
 * "Oynatıcı & Görsel Efektler" page: highlighted border, radio button and check badge.
 */
@Composable
private fun PreviewOptionCard(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    preview: @Composable (accent: Color) -> Unit
) {
    val colors = LocalPlasmaColors.current
    val primary = MaterialTheme.colorScheme.primary
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(12.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) primary else colors.border,
                shape = RoundedCornerShape(12.dp)
            ),
        colors = CardDefaults.cardColors(containerColor = colors.card)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                RadioButton(
                    selected = selected,
                    onClick = null,
                    colors = RadioButtonDefaults.colors(selectedColor = primary)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontWeight = FontWeight.Bold,
                            color = if (selected) primary else MaterialTheme.colorScheme.onBackground
                        )
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(color = colors.textSecondary)
                    )
                }
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = "Seçili",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.5f))
            ) {
                preview(if (selected) primary else primary.copy(alpha = 0.75f))
            }
        }
    }
}

private val previewTabIcons = listOf(
    Icons.Default.Home,
    Icons.Default.LibraryMusic,
    Icons.Default.Search,
    Icons.Default.Settings
)

@Composable
private fun PreviewLine(width: Dp, alpha: Float = 0.45f) {
    Box(
        Modifier
            .width(width)
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(LocalPlasmaColors.current.textSecondary.copy(alpha = alpha))
    )
}

@Composable
private fun PreviewMiniPlayer(accent: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(16.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(accent.copy(alpha = 0.7f))
        )
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            PreviewLine(56.dp, 0.7f)
            PreviewLine(36.dp)
        }
        Icon(
            Icons.Default.PlayArrow,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onBackground,
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
private fun PreviewTabRow(accent: Color, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        previewTabIcons.forEachIndexed { index, icon ->
            Icon(
                icon,
                contentDescription = null,
                tint = if (index == 0) accent else LocalPlasmaColors.current.textSecondary,
                modifier = Modifier.size(14.dp)
            )
        }
    }
}

/** Miniature drawing of each bottom navigation style, built from the same parts. */
@Composable
private fun NavBarStylePreview(style: NavBarStyle, accent: Color) {
    val bar = LocalPlasmaColors.current.card
    val textSecondary = LocalPlasmaColors.current.textSecondary
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        when (style) {
            NavBarStyle.CLASSIC -> Column(Modifier.fillMaxWidth()) {
                PreviewMiniPlayer(accent, Modifier.fillMaxWidth().background(bar.copy(alpha = 0.7f)))
                HorizontalDivider(color = LocalPlasmaColors.current.border.copy(alpha = 0.5f), thickness = 0.5.dp)
                PreviewTabRow(accent, Modifier.fillMaxWidth().background(bar))
            }
            NavBarStyle.DOCK -> Column(
                Modifier
                    .padding(horizontal = 14.dp, vertical = 6.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(bar)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            ) {
                PreviewMiniPlayer(accent, Modifier.fillMaxWidth())
                PreviewTabRow(accent, Modifier.fillMaxWidth())
            }
            NavBarStyle.PILL -> Column(
                Modifier.padding(bottom = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PreviewMiniPlayer(
                    accent,
                    Modifier
                        .width(170.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(bar)
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(bar)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.22f))
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Home, contentDescription = null, tint = accent, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Ana sayfa", color = accent, fontSize = 9.sp, fontWeight = FontWeight.SemiBold)
                    }
                    previewTabIcons.drop(1).forEach { icon ->
                        Icon(icon, contentDescription = null, tint = textSecondary, modifier = Modifier.size(13.dp))
                    }
                }
            }
            NavBarStyle.CENTER -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(bar)
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    previewTabIcons.forEachIndexed { index, icon ->
                        if (index == 2) Spacer(Modifier.width(30.dp))
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = if (index == 0) accent else textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Box(
                    Modifier
                        .padding(bottom = 10.dp)
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(accent)
                        .border(2.dp, bar, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

/**
 * Looping miniature of a screen change: a list screen opens a detail screen using the given
 * transition. Only the selected card animates, and progress is read inside `graphicsLayer`
 * so animations stay in the draw/layer phase with zero per-frame recompositions.
 */
@Composable
private fun ScreenTransitionPreview(
    transition: ScreenTransition,
    accent: Color,
    animate: Boolean
) {
    val colors = LocalPlasmaColors.current
    val rawState = if (animate) {
        val loop = rememberInfiniteTransition(label = "transition_preview")
        loop.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = keyframes {
                    durationMillis = 2800
                    0f at 0
                    0f at 800 using FastOutSlowInEasing
                    1f at 1500
                    1f at 2800
                }
            ),
            label = "transition_progress"
        )
    } else {
        remember { mutableStateOf(0.55f) }
    }
    fun progress(): Float {
        val raw = rawState.value
        return if (transition == ScreenTransition.NONE) (if (raw >= 0.5f) 1f else 0f) else raw
    }

    val frameWidth = 150.dp
    val frameHeight = 68.dp
    val tileSize = 12.dp
    val tileStart = 8.dp
    val rowTops = listOf(6.dp, 27.dp, 48.dp)
    val coverSize = 30.dp
    val coverX = (frameWidth - coverSize) / 2
    val coverY = 6.dp
    val density = LocalDensity.current
    val tileStartPx = with(density) { tileStart.toPx() }
    val rowSourceTopPx = with(density) { rowTops[1].toPx() }
    val coverXPx = with(density) { coverX.toPx() }
    val coverYPx = with(density) { coverY.toPx() }
    val minCoverScale = with(density) { tileSize.toPx() / coverSize.toPx() }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(frameWidth, frameHeight)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.card.copy(alpha = 0.6f))
                .border(1.dp, colors.border.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
        ) {
            // Liste ekranı (A)
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (transition == ScreenTransition.SLIDE) {
                            translationX = -progress() * size.width * 0.3f
                        }
                    }
            ) {
                rowTops.forEachIndexed { index, top ->
                    val isSource = index == 1
                    Box(
                        Modifier
                            .offset(tileStart, top)
                            .size(tileSize)
                            .graphicsLayer {
                                if (isSource && transition == ScreenTransition.SHARED) {
                                    alpha = if (progress() > 0f) 0f else 1f
                                }
                            }
                            .clip(RoundedCornerShape(3.dp))
                            .background(
                                if (isSource) accent else colors.textSecondary.copy(alpha = 0.35f)
                            )
                    )
                    Column(
                        Modifier.offset(tileStart + tileSize + 6.dp, top + 1.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        PreviewLine(70.dp, 0.6f)
                        PreviewLine(44.dp)
                    }
                }
            }

            // Detay ekranı (B)
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val p = progress()
                        when (transition) {
                            ScreenTransition.SLIDE -> translationX = (1f - p) * size.width
                            ScreenTransition.ZOOM -> {
                                val scale = 0.15f + 0.85f * p
                                scaleX = scale
                                scaleY = scale
                                alpha = p
                                transformOrigin = TransformOrigin(0.1f, 0.48f)
                            }
                            ScreenTransition.SHARED, ScreenTransition.NONE -> alpha = p
                        }
                    }
                    .background(colors.card)
            ) {
                if (transition != ScreenTransition.SHARED) {
                    Box(
                        Modifier
                            .offset(coverX, coverY)
                            .size(coverSize)
                            .clip(RoundedCornerShape(5.dp))
                            .background(accent)
                    )
                }
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    PreviewLine(80.dp, 0.7f)
                    PreviewLine(52.dp)
                }
            }

            // Kapak uçuşu: kapak listedeki yerinden başlığa uçar ve büyür (graphicsLayer ile 0 recomposition)
            if (transition == ScreenTransition.SHARED) {
                Box(
                    Modifier
                        .size(coverSize)
                        .graphicsLayer {
                            val p = progress()
                            alpha = if (p > 0f) 1f else 0f
                            val scale = minCoverScale + (1f - minCoverScale) * p
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(0f, 0f)
                            translationX = tileStartPx + (coverXPx - tileStartPx) * p
                            translationY = rowSourceTopPx + (coverYPx - rowSourceTopPx) * p
                        }
                        .clip(RoundedCornerShape(5.dp))
                        .background(accent)
                )
            }
        }
    }
}
