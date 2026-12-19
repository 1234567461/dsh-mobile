package com.dsh.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat

/**
 * 运行时前台服务：安装/初始化期间挂一条常驻通知。
 *
 * 两个作用：
 * 1. 明明白白告诉用户「后台正在装东西，进度多少」，不会以为卡死了；
 * 2. 通知里直接给「停止」，点了就把 proot 进程 destroy 掉 ——
 *    没有这个入口，一旦 apt 卡住就只能杀应用，用户看到的就是「死循环吃内存停不下来」。
 */
class RuntimeService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                ensureChannel()
                startForeground(NOTIF_ID, build("正在准备运行时", "初始化中，可随时停止", -1))
            }
            ACTION_PROGRESS -> {
                val text = intent.getStringExtra(EXTRA_TEXT) ?: "处理中"
                val pct = intent.getIntExtra(EXTRA_PCT, -1)
                notify(build("DSH 运行时", text, pct))
            }
            ACTION_FINISH -> {
                val text = intent.getStringExtra(EXTRA_TEXT) ?: "已完成"
                notify(build("DSH 运行时", text, 100).also {
                    it.flags = it.flags or Notification.FLAG_AUTO_CANCEL
                })
                stopForeground(false)
                stopSelf()
            }
            ACTION_STOP -> {
                LocalRuntime.cancel()
                notify(build("正在停止…", "已请求中断，正在回收进程", -1))
            }
        }
        return START_NOT_STICKY
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) != null) return
        val ch = NotificationChannel(CHANNEL, "运行时状态", NotificationManager.IMPORTANCE_LOW).apply {
            description = "显示 Linux 环境初始化进度，并提供停止入口"
            setShowBadge(false)
            enableVibration(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun build(title: String, text: String, pct: Int): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stop = PendingIntent.getService(
            this, 1,
            Intent(this, RuntimeService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_terminal)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(open)
            .addAction(0, "停止", stop)
        if (pct >= 0) {
            b.setProgress(100, pct.coerceIn(0, 100), pct < 0)
            b.setSubText(pct.toString() + "%")
        }
        return b.build()
    }

    private fun notify(n: Notification) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { nm.notify(NOTIF_ID, n) }
    }

    companion object {
        private const val CHANNEL = "dsh_runtime"
        private const val NOTIF_ID = 4201
        const val ACTION_START = "com.dsh.mobile.rt.START"
        const val ACTION_PROGRESS = "com.dsh.mobile.rt.PROGRESS"
        const val ACTION_FINISH = "com.dsh.mobile.rt.FINISH"
        const val ACTION_STOP = "com.dsh.mobile.rt.STOP"
        const val EXTRA_TEXT = "text"
        const val EXTRA_PCT = "pct"

        fun start(ctx: Context) {
            val i = Intent(ctx, RuntimeService::class.java).setAction(ACTION_START)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        fun progress(ctx: Context, text: String, pct: Int) {
            runCatching {
                ctx.startService(
                    Intent(ctx, RuntimeService::class.java)
                        .setAction(ACTION_PROGRESS)
                        .putExtra(EXTRA_TEXT, text)
                        .putExtra(EXTRA_PCT, pct)
                )
            }
        }

        fun finish(ctx: Context, text: String) {
            runCatching {
                ctx.startService(
                    Intent(ctx, RuntimeService::class.java)
                        .setAction(ACTION_FINISH)
                        .putExtra(EXTRA_TEXT, text)
                )
            }
        }

        fun stop(ctx: Context) {
            runCatching {
                ctx.startService(Intent(ctx, RuntimeService::class.java).setAction(ACTION_STOP))
            }
        }
    }
}