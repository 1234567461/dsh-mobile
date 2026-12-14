package com.dsh.mobile

import android.app.Application
import android.content.Context

class DshApp : Application() {
    override fun onCreate() {
        super.onCreate()
        appContext = applicationContext
        Prefs.init(applicationContext)
    }

    companion object {
        lateinit var appContext: Context
            private set
    }
}
