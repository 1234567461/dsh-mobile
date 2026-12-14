package com.dsh.mobile

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

class TaskReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra("task_id") ?: return
        val task = Store.tasks().firstOrNull { it.id == id } ?: return
        if (!task.enabled) return

        val pending = goAsync()
        Thread {
            val reply = ReplyEngine.answer(task.prompt)
            val list = Store.tasks()
            list.firstOrNull { it.id == id }?.lastRun = System.currentTimeMillis()
            Store.saveTasks(list)
            notify(context, task.title, reply)
            Scheduler.scheduleOne(context, task)
            pending.finish()
        }.start()
    }

    private fun notify(ctx: Context, title: String, body: String) {
        if (!Prefs.receipt) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = "task"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (nm.getNotificationChannel(ch) == null) {
                nm.createNotificationChannel(NotificationChannel(ch, "定时任务", NotificationManager.IMPORTANCE_DEFAULT))
            }
        }
        val pi = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            android.app.Notification.Builder(ctx, ch) else android.app.Notification.Builder(ctx)
        val n = b.setContentTitle("任务完成 · " + title)
            .setContentText(body.take(80))
            .setStyle(android.app.Notification.BigTextStyle().bigText(body.take(400)))
            .setSmallIcon(R.drawable.ic_whale)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(title.hashCode(), n) }
    }
}
