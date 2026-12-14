package com.dsh.mobile

import android.os.Build
import com.dsh.mobile.rt.TarExtractor
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * 手机本地运行时：proot + Ubuntu rootfs。
 * 思路与 Termux 里的 proot-distro 一致——不 root、不用 ptrace 之外的特权，全部落在 App 私有目录。
 * 32 位设备自动使用 arm 版 proot 与 armhf rootfs，64 位使用 arm64。
 */
object LocalRuntime {

    const val MIRROR_CDIMAGE = "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/"
    const val MIRROR_TUNA = "https://mirrors.tuna.tsinghua.edu.cn/ubuntu-cdimage/ubuntu-base/releases/24.04/release/"

    private val ctx get() = DshApp.appContext
    val rtDir: File get() = File(ctx.filesDir, "rt")
    val rootfs: File get() = File(ctx.filesDir, "ubuntu")
    val proot: File get() = File(abiDir(), "proot")

    /** arm64 / arm；x86 设备暂不支持本地运行时（proot 只有 arm 版二进制） */
    fun abiTag(): String? = when {
        Build.SUPPORTED_ABIS.contains("arm64-v8a") -> "arm64"
        Build.SUPPORTED_ABIS.contains("armeabi-v7a") -> "arm"
        else -> null
    }

    fun abiDir(): File = File(rtDir, abiTag() ?: "arm")

    fun rootfsArchiveName(): String =
        if (abiTag() == "arm64") "ubuntu-base-24.04.4-base-arm64.tar.gz" else "ubuntu-base-24.04.4-base-armhf.tar.gz"

    fun statusText(): String = when {
        abiTag() == null -> "当前 CPU 架构不支持本地运行时（仅 arm/arm64）"
        !Prefs.rootfsReady -> "未初始化：未找到 Ubuntu rootfs"
        !Prefs.bootstrapDone -> "rootfs 已就绪，Node/DSH 未安装"
        else -> "Ubuntu 24.04 就绪 · dsh 已安装"
    }

    // ---------- 第 1 步：把 proot 与其依赖从 assets 落到私有目录 ----------
    fun installProot(onLog: (String) -> Unit): Boolean {
        val tag = abiTag() ?: run {
            onLog("× 这台设备的 ABI 是 " + Build.SUPPORTED_ABIS.joinToString() + "，proot 目前只有 arm/arm64 版本")
            return false
        }
        val dir = File(rtDir, tag)
        dir.mkdirs()
        val files = listOf("proot", "libtalloc.so.2", "libandroid-shmem.so", "libandroid-support.so", "libtermux-exec.so")
        files.forEach { name ->
            val out = File(dir, name)
            ctx.assets.open("rt/$tag/$name").use { input ->
                FileOutputStream(out).use { output -> input.copyTo(output, 64 * 1024) }
            }
            out.setReadable(true, false)
            out.setExecutable(name == "proot", false)
        }
        onLog("√ proot 已就位：" + dir.absolutePath)
        return true
    }

    // ---------- 第 2 步：下载并解包 Ubuntu base ----------
    fun prepareRootfs(onLog: (String) -> Unit): Boolean {
        if (Prefs.rootfsReady && File(rootfs, "bin/sh").exists()) {
            onLog("√ rootfs 已存在，跳过下载")
            return true
        }
        val cache = File(ctx.cacheDir, rootfsArchiveName())
        val candidates = listOf(MIRROR_TUNA + rootfsArchiveName(), MIRROR_CDIMAGE + rootfsArchiveName())
        var ok = false
        for (url in candidates) {
            try {
                onLog("→ 下载 " + url.substringAfterLast('/'))
                download(url, cache) { pct -> if (pct % 10 == 0) onLog("   " + pct + "%") }
                ok = true
                break
            } catch (e: Throwable) {
                onLog("× 镜像失败：" + (e.message ?: e.javaClass.simpleName))
            }
        }
        if (!ok) {
            onLog("× 全部镜像都下载失败，检查网络后重试")
            return false
        }

        onLog("→ 解包 rootfs（约 30MB 压缩，解压后 200MB+）")
        rootfs.mkdirs()
        try {
            GZIPInputStream(cache.inputStream().buffered(256 * 1024)).use { gz ->
                TarExtractor.extract(gz, rootfs)
            }
        } catch (e: Throwable) {
            onLog("× 解包失败：" + (e.message ?: e.javaClass.simpleName))
            return false
        }
        if (!File(rootfs, "bin/sh").exists()) {
            onLog("× 解包后没有找到 /bin/sh，rootfs 可能不完整")
            return false
        }
        Prefs.rootfsReady = true
        cache.delete()
        onLog("√ Ubuntu rootfs 就绪：" + rootfs.absolutePath)
        return true
    }

    private fun download(url: String, target: File, onPct: (Int) -> Unit) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        conn.instanceFollowRedirects = true
        conn.connect()
        if (conn.responseCode !in 200..299) throw IllegalStateException("HTTP " + conn.responseCode)
        val total = conn.contentLengthLong
        var done = 0L
        var lastPct = -1
        conn.inputStream.use { input ->
            FileOutputStream(target).use { out ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (total > 0) {
                        val pct = (done * 100 / total).toInt()
                        if (pct != lastPct) {
                            lastPct = pct
                            onPct(pct)
                        }
                    }
                }
            }
        }
        conn.disconnect()
        if (total > 0 && done != total) throw IllegalStateException("下载不完整 $done/$total")
    }

    // ---------- 第 3 步：进 rootfs 里装 Node + DSH ----------
    fun bootstrap(onLog: (String) -> Unit): Boolean {
        if (!Prefs.rootfsReady) {
            onLog("× 先准备 rootfs")
            return false
        }
        val script = File(rtDir, "bootstrap.sh")
        rtDir.mkdirs()
        ctx.assets.open("rt/bootstrap.sh").use { it.copyTo(FileOutputStream(script), 8192) }
        script.setReadable(true, false)

        onLog("→ 进入 proot，开始装 Node 与 dsh（首次较慢，约 3-10 分钟）")
        val code = exec(
            "/bin/sh /root/bootstrap.sh",
            listOf("-b", script.absolutePath + ":/root/bootstrap.sh"),
            mapOf("DSH_PKG" to "dsh", "NODE_MAJOR" to "20"),
            onLog
        )
        if (code == 0) {
            Prefs.bootstrapDone = true
            onLog("√ 完成，dsh 已装在 rootfs 内")
            return true
        }
        onLog("× 引导脚本退出码 " + code)
        return false
    }

    /** 在 proot 里执行一条命令，实时回传输出 */
    fun exec(
        command: String,
        extraBinds: List<String> = emptyList(),
        extraEnv: Map<String, String> = emptyMap(),
        onLog: (String) -> Unit
    ): Int {
        if (!proot.exists()) {
            onLog("× proot 未安装，先点「准备 Ubuntu 环境」")
            return -1
        }
        val args = mutableListOf(
            proot.absolutePath,
            "--link2symlink",
            "-0",
            "-r", rootfs.absolutePath,
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "/system",
            "-b", ctx.filesDir.absolutePath + ":/host-home",
            "-w", "/root"
        )
        extraBinds.forEach { args.add(it) }
        args.add("/usr/bin/env")
        args.add("-i")
        args.add("HOME=/root")
        args.add("PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin")
        args.add("TERM=xterm-256color")
        args.add("LANG=C.UTF-8")
        extraEnv.forEach { (k, v) -> args.add("$k=$v") }
        args.add("/bin/sh")
        args.add("-lc")
        args.add(command)

        return try {
            val pb = ProcessBuilder(args)
            pb.redirectErrorStream(true)
            pb.environment()["PROOT_TMP_DIR"] = File(ctx.cacheDir, "proot-tmp").apply { mkdirs() }.absolutePath
            pb.environment()["LD_LIBRARY_PATH"] = abiDir().absolutePath
            val p = pb.start()
            p.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { onLog(it) }
            }
            p.waitFor()
        } catch (e: Throwable) {
            onLog("× 执行失败：" + (e.message ?: e.javaClass.simpleName))
            -1
        }
    }
}
