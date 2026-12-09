package com.txgent.app

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.webkit.WebView
import android.widget.Toast
import org.json.JSONObject
import java.util.Collections

/**
 * Pushes events from native code into every open WebView (main screen + overlay).
 */
object UiBus {
    private val views = Collections.synchronizedList(mutableListOf<WebView>())
    private val handler = Handler(Looper.getMainLooper())

    fun register(webView: WebView) {
        if (!views.contains(webView)) views.add(webView)
    }

    fun unregister(webView: WebView) {
        views.remove(webView)
    }

    fun emit(event: String, payload: String) {
        handler.post {
            val js = "window.txOnEvent && window.txOnEvent(${JSONObject.quote(event)}, ${JSONObject.quote(payload)});"
            views.toList().forEach { wv ->
                try {
                    wv.evaluateJavascript(js, null)
                } catch (_: Exception) {
                }
            }
        }
    }

    fun toast(context: Context, message: String) {
        handler.post {
            Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }
}
