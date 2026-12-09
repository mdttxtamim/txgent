package com.txgent.app

import android.content.Context
import android.webkit.WebChromeClient
import android.webkit.WebView

object WebViewSetup {
    const val URL = "file:///android_asset/web/index.html"

    fun apply(webView: WebView, context: Context, hash: String = "") {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(false)
        }
        webView.webChromeClient = WebChromeClient()
        webView.addJavascriptInterface(TxBridge(context), "TxAgent")
        UiBus.register(webView)
        webView.loadUrl(URL + hash)
    }
}
