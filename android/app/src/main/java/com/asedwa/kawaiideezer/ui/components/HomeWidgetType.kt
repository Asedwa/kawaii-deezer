package com.asedwa.kawaiideezer.ui.components

enum class HomeWidgetType(
    val id: String,
    val title: String,
    val subtitle: String,
    val defaultEnabled: Boolean
) {
    STATS(
        id = "widget_stats",
        title = "Şarkı ve Dinleme İstatistikleri",
        subtitle = "Toplam dinleme süreni ve en çok dinlediğin şarkıları gösterir",
        defaultEnabled = true
    ),
    QUICK_ARTIST(
        id = "widget_quick_artist",
        title = "Hızlıca Sanatçıya Git",
        subtitle = "En çok dinlediğin sanatçılara tek dokunuşla ulaş",
        defaultEnabled = true
    ),
    QUICK_THEME(
        id = "widget_quick_theme",
        title = "Hızlıca Tema Değiştir",
        subtitle = "Ana sayfadan çıkmadan temalar arasında geçiş yap",
        defaultEnabled = true
    ),
    LUCKY_PICK(
        id = "widget_lucky_pick",
        title = "Şanslı Şarkı Seçici (Şansımı Dene)",
        subtitle = "Kitaplığından rastgele bir şarkı önerir",
        defaultEnabled = true
    ),
    SLEEP_TIMER(
        id = "widget_sleep_timer",
        title = "Hızlı uyku zamanlayıcı",
        subtitle = "15 dk, 30 dk, 45 dk veya şarkı sonu için hızlı uyku zamanlayıcısı",
        defaultEnabled = false
    ),
    MOOD_MIX(
        id = "widget_mood_mix",
        title = "Ruh Haline Göre Anında Miks",
        subtitle = "Enerjik, Gece Sürüşü, Odaklanma ve Rahatlatıcı modlarına göre anında liste başlatır",
        defaultEnabled = false
    ),
    RECENT_TRACKS(
        id = "widget_recent_tracks",
        title = "Son Dinlenenler Şeridi",
        subtitle = "Son çaldığın parçaları kapaklarıyla yatay şeritte hızlıca tekrar başlatır",
        defaultEnabled = false
    ),
    LISTENING_SUMMARY(
        id = "widget_listening_summary",
        title = "Mini Dinleme Özeti",
        subtitle = "Toplam dinleme süresi, çalma sayısı ve favori sanatçı özetini kompakt gösterir",
        defaultEnabled = false
    )
}
