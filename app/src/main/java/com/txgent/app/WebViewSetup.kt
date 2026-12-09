package com.txgent.app

import android.content.Context
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView

object WebViewSetup {
    const val URL = "file:///android_asset/web/index.html"

    fun apply(
        webView: WebView,
        context: Context,
        hash: String = "",
        onChooseFiles: ((ValueCallback<Array<Uri>>?, WebChromeClient.FileChooserParams?) -> Boolean)? = null
    ) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = true
            allowContentAccess = true
            loadWithOverviewMode = true
            useWideViewPort = true
            setSupportZoom(false)
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                return onChooseFiles?.invoke(filePathCallback, fileChooserParams) ?: false
            }
        }
        webView.addJavascriptInterface(TxBridge(context), "TxAgent")
        UiBus.register(webView)
        webView.loadUrl(URL + hash)
    }
}
