package com.asedwa.kawaiideezer.ui.components

import androidx.annotation.DrawableRes

enum class HeaderLogoStyle(
    val title: String,
    val subtitle: String,
    @DrawableRes val drawableRes: Int?
) {
    ORIGINAL(
        title = "Klasik (Orijinal)",
        subtitle = "Maskot ve uygulama adı",
        drawableRes = null
    ),
    CUSTOM(
        title = "Özel PNG Logosu",
        subtitle = "Kendi yüklediğin görsel",
        drawableRes = null
    )
}
