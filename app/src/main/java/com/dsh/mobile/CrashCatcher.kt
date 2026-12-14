package com.dsh.mobile

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃兜底：把上一次未捕获异常的堆栈落到私有目录，下次启动时弹出来。
 * 手机上没有 logcat，用户报「点一下就崩」时，这份记录就是唯一线索。
 */
object CrashCatcher {

    private fun file(ctx: Context) = File(ctx.filesDir, "crash-last.txt")

    fun install(ctx: Context) {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val sw = StringWriter()
                error.printStackTrace(PrintWriter(sw))
                val head = buildString {
                    append("时间：")
                    append(SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date()))
                    append("\n线程：").append(thread.name)
                    append("\n版本：").append(runCatching {
                        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
                    }.getOrNull() ?: "?")
                    append("\n机型：").append(android.os.Build.MANUFACTURER).append(' ')
                        .append(android.os.Build.MODEL)
                    append("\n系统：Android ").append(android.os.Build.VERSION.RELEASE)
                        .append(" (API ").append(android.os.Build.VERSION.SDK_INT).append(")\n")
                    append("ABI：").append(android.os.Build.SUPPORTED_ABIS.joinToString(","))
                    append("\n\n")
                }
                file(ctx).writeText(head + sw.toString())
            }
            // 交回系统，保持正常的崩溃上报与闪退行为
            prev?.uncaughtException(thread, error)
        }
    }

    /** 上次崩过就弹出来给用户看，可复制走 */
    fun reportIfAny(activity: Activity) {
        val f = file(activity)
        if (!f.exists()) return
        val text = runCatching { f.readText() }.getOrNull().orEmpty()
        if (text.isBlank()) {
            f.delete()
            return
        }
        val tv = TextView(activity).apply {
            this.text = text.take(12000)
            textSize = 11f
            setTextIsSelectable(true)
            setPadding(48, 32, 48, 16)
        }
        val sv = ScrollView(activity).apply { addView(tv) }
        AlertDialog.Builder(activity)
            .setTitle("上次启动崩溃了")
            .setView(sv)
            .setPositiveButton("复制原因") { _, _ ->
                val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("crash", text))
                f.delete()
            }
            .setNegativeButton("关闭") { _, _ -> }
            .setNeutralButton("清除") { _, _ -> f.delete() }
            .show()
    }

    fun clear(ctx: Context) {
        runCatching { file(ctx).delete() }
    }
}
