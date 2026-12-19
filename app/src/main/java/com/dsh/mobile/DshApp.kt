package com.dsh.mobile

import android.app.Application
import android.content.Context

class DshApp : Application() {
    override fun onCreate() {
        // 部分网络的 IPv6 出口异常（镜像 403/404 都由此而来），统一走 IPv4
        runCatching { System.setProperty("java.net.preferIPv4Stack", "true") }
        super.onCreate()
        appContext = applicationContext
        Prefs.init(applicationContext)
        CrashCatcher.install(applicationContext)
    }

    companion object {
        lateinit var appContext: Context
            private set
    }
}