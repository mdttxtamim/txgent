package com.txgent.app

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/** Floating panel that can be dragged anywhere and expanded over any app. */
class OverlayService : Service() {

    private lateinit var wm: WindowManager
    private var container: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var webView: WebView? = null
    private var expanded = false

    private var downX = 0
    private var downY = 0
    private var startX = 0
    private var startY = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notifier.init(this)
        startForeground(1001, Notifier.build(this, "txgent", "Floating panel active"))
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        buildOverlay()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildOverlay() {
        val dm = resources.displayMetrics

        val bubble = TextView(this).apply {
            text = "✦"
            textSize = 20f
            setTextColor(0xFF0B0E14.toInt())
            setBackgroundColor(0xFF22D3EE.toInt())
            gravity = Gravity.CENTER
            val p = 22
            setPadding(p, p, p, p)
        }

        val web = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                (dm.widthPixels * 0.92f).toInt(),
                (dm.heightPixels * 0.62f).toInt()
            )
            visibility = View.GONE
        }
        webView = web

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFF0B0E14.toInt())
            addView(bubble)
            addView(web)
        }
        container = box

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 30
            y = 220
        }
        params = lp

        bubble.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX.toInt()
                    downY = event.rawY.toInt()
                    startX = lp.x
                    startY = lp.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = startX + (event.rawX - downX).toInt()
                    lp.y = startY + (event.rawY - downY).toInt()
                    try {
                        wm.updateViewLayout(box, lp)
                    } catch (_: Exception) {
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (abs(event.rawX - downX) < 12 && abs(event.rawY - downY) < 12) toggle()
                    true
                }
                else -> false
            }
        }

        try {
            wm.addView(box, lp)
        } catch (e: Exception) {
            UiBus.toast(this, "Overlay failed: ${e.message}")
            stopSelf()
            return
        }
        WebViewSetup.apply(web, this)
    }

    private fun toggle() {
        expanded = !expanded
        webView?.visibility = if (expanded) View.VISIBLE else View.GONE
        params?.let { p ->
            p.width = if (expanded) (resources.displayMetrics.widthPixels * 0.92f).toInt()
            else WindowManager.LayoutParams.WRAP_CONTENT
            p.height = if (expanded) (resources.displayMetrics.heightPixels * 0.62f).toInt()
            else WindowManager.LayoutParams.WRAP_CONTENT
            p.flags = if (expanded) {
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            } else {
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            }
            try {
                wm.updateViewLayout(container, p)
            } catch (_: Exception) {
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        webView?.let { UiBus.unregister(it) }
        container?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
    }
}
