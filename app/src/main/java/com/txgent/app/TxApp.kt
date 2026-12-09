package com.txgent.app

import android.app.Application
import android.content.Context

class TxApp : Application() {
    companion object {
        var context: Context? = null
    }

    override fun onCreate() {
        super.onCreate()
        context = applicationContext
        Prefs.init(this)
        AgentEngine.init(this)
        Notifier.init(this)
    }
}
