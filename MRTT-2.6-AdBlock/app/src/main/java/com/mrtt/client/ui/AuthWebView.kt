package com.mrtt.client

import android.content.Context
import android.view.ContextThemeWrapper
import android.webkit.WebView
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature

internal fun createAuthWebView(context: Context, dark: Boolean, background: Int): WebView {
    val theme = if (dark) android.R.style.Theme_Material_NoActionBar else android.R.style.Theme_Material_Light_NoActionBar
    return WebView(ContextThemeWrapper(context, theme)).apply {
        setBackgroundColor(background)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, dark)
        }
    }
}
