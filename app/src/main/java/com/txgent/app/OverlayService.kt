package com.txgent.app

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.WebView
import android.widget.ImageView
import android.widget.LinearLayout
import kotlin.math.abs

/** Floating panel that can be dragged anywhere and expanded over any app. */
class OverlayService : Service() {

    companion object {
        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        private var current: OverlayService? = null

        fun collapseCurrent() {
            val svc = current ?: return
            Handler(Looper.getMainLooper()).post { svc.collapse() }
        }
    }

    private lateinit var wm: WindowManager
    private var container: View? = null
    private var params: WindowManager.LayoutParams? = null
    private var webView: WebView? = null
    private var bubbleView: View? = null
    private var expanded = false

    private var downX = 0
    private var downY = 0
    private var startX = 0
    private var startY = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        current = this
        Notifier.init(this)
        startForeground(1001, Notifier.build(this, "txgent", "Floating panel active"))
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        buildOverlay()
        isRunning = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    @SuppressLint("ClickableViewAccessibility")
    private fun buildOverlay() {
        val dm = resources.displayMetrics

        val bubble = ImageView(this).apply {
            setImageResource(R.drawable.ic_bubble)
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
            scaleType = ImageView.ScaleType.FIT_CENTER
            elevation = dp(10).toFloat()
            contentDescription = "txgent"
        }
        bubbleView = bubble

        val web = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
            setBackgroundColor(0x00000000)
        }
        webView = web

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0x00000000)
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
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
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
        WebViewSetup.apply(web, this, "#overlay")
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun collapse() {
        if (expanded) toggle()
    }

    private fun toggle() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { toggle() }
            return
        }
        val dm = resources.displayMetrics
        expanded = !expanded
        webView?.visibility = if (expanded) View.VISIBLE else View.GONE
        bubbleView?.visibility = if (expanded) View.GONE else View.VISIBLE
        if (!expanded) {
            try {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                imm.hideSoftInputFromWindow(webView?.windowToken, 0)
            } catch (_: Exception) {
            }
            webView?.clearFocus()
        }
        params?.let { p ->
            if (expanded) {
                p.x = dp(6)
                p.y = dp(54)
                p.width = dm.widthPixels - dp(12)
                p.height = (dm.heightPixels * 0.72f).toInt()
                p.flags = WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
            } else {
                p.width = WindowManager.LayoutParams.WRAP_CONTENT
                p.height = WindowManager.LayoutParams.WRAP_CONTENT
                p.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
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
        current = null
        isRunning = false
        webView?.let { UiBus.unregister(it) }
        container?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
    }
}
