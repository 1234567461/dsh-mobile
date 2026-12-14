package com.dsh.mobile

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import java.io.File

/**
 * proot 的外部目录挂载。
 *
 * 不挂的话，Linux 里根本看不见手机上的文件 —— 这是「装了个 Linux 却什么也干不了」的根源。
 * 这里给几组常用位置，宿主路径按设备实际情况探测，客端统一挂到 /mnt 下。
 */
object Mounts {

    data class Point(
        val id: String,
        val label: String,
        val hostPath: String,
        val guestPath: String,
        val note: String
    )

    /** 宿主上常见的对外目录，全部按是否存在过滤 */
    fun available(ctx: Context): List<Point> {
        val out = mutableListOf<Point>()
        val root = runCatching { Environment.getExternalStorageDirectory().absolutePath }.getOrDefault("/sdcard")

        fun add(id: String, label: String, path: String, guest: String, note: String) {
            val f = File(path)
            if (f.exists()) out.add(Point(id, label, path, guest, note))
        }

        add("sdcard", "手机存储", root, "/mnt/phone", "整个内部存储，包含下载、图片、文档")
        add("download", "下载目录", "$root/Download", "/mnt/download", "浏览器与下载器保存的安装包")
        add("dcim", "相册", "$root/DCIM", "/mnt/dcim", "相机拍摄的照片与视频")
        add("documents", "文档", "$root/Documents", "/mnt/documents", "各类办公文档")
        add("pictures", "图片", "$root/Pictures", "/mnt/pictures", "截图与保存的图片")
        add("movies", "视频", "$root/Movies", "/mnt/movies", "本地视频文件")
        add("music", "音乐", "$root/Music", "/mnt/music", "本地音乐文件")

        // 自定义路径：用户手填，存在才认
        Prefs.customMounts.split("\n").map { it.trim() }.filter { it.isNotEmpty() }.forEachIndexed { i, p ->
            val f = File(p)
            if (f.exists()) {
                out.add(Point("custom$i", "自定义 " + (f.name.ifBlank { p }), p, "/mnt/host$i", p))
            }
        }
        return out
    }

    fun enabled(ctx: Context): List<Point> {
        val ids = Prefs.mountIds.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        return available(ctx).filter { ids.contains(it.id) }
    }

    /** 默认全给「手机存储」，让首次进 Linux 就有东西可看 */
    fun defaultIds(ctx: Context): Set<String> =
        available(ctx).filter { it.id == "sdcard" || it.id == "download" }.map { it.id }.toSet()

    fun toggle(ctx: Context, id: String, on: Boolean) {
        val set = Prefs.mountIds.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toMutableSet()
        if (on) set.add(id) else set.remove(id)
        Prefs.mountIds = set.joinToString(",")
    }

    fun isOn(id: String): Boolean =
        Prefs.mountIds.split(",").map { it.trim() }.contains(id)

    // ---------- 权限 ----------
    fun hasStoragePermission(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return Environment.isExternalStorageManager()
        }
        return ctx.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun permissionHint(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            "需要「所有文件访问」权限才能读写手机存储"
        else
            "需要存储读写权限才能读写手机存储"
}
