package com.dsh.mobile

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build

/** 定时任务：轻量闹钟调度，任务内容由 TaskReceiver 执行 */
object Scheduler {

    fun syncAll(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        Store.tasks().forEach { t ->
            val pi = pending(ctx, t)
            am.cancel(pi)
            if (!t.enabled) return@forEach
            val interval = (t.everyMinutes.coerceAtLeast(15) * 60_000L)
            val trigger = System.currentTimeMillis() + interval
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
                } else {
                    am.set(AlarmManager.RTC_WAKEUP, trigger, pi)
                }
            } catch (_: Throwable) {
            }
        }
    }

    fun scheduleOne(ctx: Context, t: ScheduledTask) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(ctx, t)
        am.cancel(pi)
        if (!t.enabled) return
        val interval = (t.everyMinutes.coerceAtLeast(15) * 60_000L)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + interval, pi)
            } else {
                am.set(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + interval, pi)
            }
        } catch (_: Throwable) {
        }
    }

    private fun pending(ctx: Context, t: ScheduledTask): PendingIntent {
        val i = Intent(ctx, TaskReceiver::class.java).apply {
            action = "com.dsh.mobile.TASK"
            putExtra("task_id", t.id)
        }
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags = flags or PendingIntent.FLAG_IMMUTABLE
        return PendingIntent.getBroadcast(ctx, t.id.hashCode(), i, flags)
    }
}
