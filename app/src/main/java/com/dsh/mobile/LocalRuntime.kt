package com.dsh.mobile

import android.os.Build
import com.dsh.mobile.rt.TarExtractor
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * 手机本地运行时：proot + Linux rootfs。
 * 思路与 Termux 的 proot-distro 一致 —— 不 root，全部落在 App 私有目录。
 * 32 位设备自动使用 arm 版 proot 与 armhf rootfs，64 位使用 arm64。
 */
object LocalRuntime {

    // ---------- 可选发行版 ----------
    data class Distro(
        val id: String,
        val label: String,
        val rel: String,       // 镜像目录里的版本号
        val fileVer: String,   // 归档文件名中的版本
        val note: String
    )

    val distros = listOf(
        Distro("ubuntu2404", "Ubuntu 24.04 LTS", "24.04", "24.04.4", "长期支持，软件包最新，推荐"),
        Distro("ubuntu2204", "Ubuntu 22.04 LTS", "22.04", "22.04.5", "兼容性最好，老机型更稳")
    )

    // ---------- 可选镜像 ----------
    data class Mirror(val id: String, val label: String, val note: String, val base: (String) -> String)

    val mirrors = listOf(
        Mirror("tuna", "清华 TUNA", "国内直连，速度最快", { rel ->
            "https://mirrors.tuna.tsinghua.edu.cn/ubuntu-cdimage/ubuntu-base/releases/$rel/release/"
        }),
        Mirror("aliyun", "阿里云", "国内备选线路", { rel ->
            "https://mirrors.aliyun.com/ubuntu-cdimage/ubuntu-base/releases/$rel/release/"
        }),
        Mirror("official", "Ubuntu 官方", "海外源，国内可能偏慢", { rel ->
            "https://cdimage.ubuntu.com/ubuntu-base/releases/$rel/release/"
        })
    )

    /** 一次安装的完整计划，由向导收集 */
    data class Plan(
        val distroId: String = "ubuntu2404",
        val mirrorId: String = "tuna",
        val nodeMajor: String = "20",
        val installDsh: Boolean = true
    ) {
        val distro: Distro get() = distros.firstOrNull { it.id == distroId } ?: distros[0]
        val mirror: Mirror get() = mirrors.firstOrNull { it.id == mirrorId } ?: mirrors[0]
    }

    private val ctx get() = DshApp.appContext
    val rtDir: File get() = File(ctx.filesDir, "rt")
    val rootfs: File get() = File(ctx.filesDir, "ubuntu")

    /**
     * proot 本体被打包成 libproot.so 放在 nativeLibraryDir。
     *
     * 原因：Android 10 起，SELinux 不再允许 untrusted_app 执行 app_data_file，
     * 也就是 /data/user/0/<包名>/files 下的任何二进制 —— 表现就是 error=13 Permission denied，
     * 而且 chmod +x / setExecutable 完全无效（试一百次也一样）。
     * apk 自己的 lib 目录（apk_data_file）仍然允许 execute，所以从那里跑。
     * 依赖库则可以从私有目录加载：mmap 只要读权限，不需要执行权限。
     */
    val nativeLibDir: File get() = File(ctx.applicationInfo.nativeLibraryDir)

    val proot: File
        get() = File(nativeLibDir, "libproot.so").takeIf { it.exists() } ?: File(abiDir(), "proot")

    @Volatile
    var cancelled = false
        private set

    /** 正在跑的 proot 进程，停止时直接 destroy，否则等 apt 自己退可能要几分钟 */
    @Volatile
    private var current: Process? = null

    fun cancel() {
        cancelled = true
        runCatching { current?.destroy() }
    }

    fun resetCancel() {
        cancelled = false
    }

    fun abiTag(): String? = when {
        Build.SUPPORTED_ABIS.contains("arm64-v8a") -> "arm64"
        Build.SUPPORTED_ABIS.contains("armeabi-v7a") -> "arm"
        else -> null
    }

    fun abiDir(): File = File(rtDir, abiTag() ?: "arm")

    fun archHint(): String = when {
        abiTag() == null -> "当前 CPU（" + Build.SUPPORTED_ABIS.firstOrNull() + "）不支持本地运行时，proot 只有 ARM 版"
        abiTag() == "arm64" -> "检测到 64 位 ARM，将使用 arm64 版 proot 与 rootfs"
        else -> "检测到 32 位 ARM，将使用 arm 版 proot 与 armhf rootfs"
    }

    fun archiveName(d: Distro): String {
        val suffix = if (abiTag() == "arm64") "arm64" else "armhf"
        return "ubuntu-base-${d.fileVer}-base-$suffix.tar.gz"
    }

    fun statusText(): String = when {
        abiTag() == null -> "当前架构不支持本地运行时（仅 ARM）"
        !Prefs.rootfsReady -> "未初始化：还没有 Linux 环境"
        !Prefs.bootstrapDone -> Prefs.distroLabel + " 已就绪 · Node/DSH 未安装"
        else -> Prefs.distroLabel + " 就绪 · Node " + Prefs.nodeMajor
    }

    /** 当前环境体积（MB） */
    fun rootfsSizeMb(): Long {
        var total = 0L
        runCatching {
            rootfs.walkTopDown().forEach { if (it.isFile) total += it.length() }
        }
        return total / 1024 / 1024
    }

    // ---------- 第 1 步：proot 落地 ----------
    fun installProot(onLog: (String) -> Unit): Boolean {
        val tag = abiTag() ?: run {
            onLog("× " + archHint())
            return false
        }
        val dir = File(rtDir, tag)
        dir.mkdirs()

        // 依赖库放私有目录就行：动态链接器只是 mmap 它，不需要执行权限
        val fromJni = File(nativeLibDir, "libtalloc2.so").exists()
        val libs = listOf(
            "libtalloc.so.2" to "libtalloc2.so",
            "libandroid-shmem.so" to "libandroid-shmem.so",
            "libandroid-support.so" to "libandroid-support.so",
            "libtermux-exec.so" to "libtermux-exec.so"
        )
        libs.forEach { (target, jniName) ->
            val out = File(dir, target)
            runCatching {
                val src = File(nativeLibDir, jniName)
                if (fromJni && src.exists()) {
                    src.inputStream().use { i ->
                        FileOutputStream(out).use { o -> i.copyTo(o, 64 * 1024) }
                    }
                } else {
                    ctx.assets.open("rt/$tag/$target").use { i ->
                        FileOutputStream(out).use { o -> i.copyTo(o, 64 * 1024) }
                    }
                }
                out.setReadable(true, false)
            }
        }

        // proot 本体：优先用系统的 lib 目录
        val jniProot = File(nativeLibDir, "libproot.so")
        if (jniProot.exists()) {
            onLog("√ proot " + tag + " 已就位（系统库目录，" + (jniProot.length() / 1024) + " KB）")
            return true
        }

        // 兜底：老包装法，Android 10 以下才跑得动
        val out = File(dir, "proot")
        runCatching {
            ctx.assets.open("rt/$tag/proot").use { i ->
                FileOutputStream(out).use { o -> i.copyTo(o, 64 * 1024) }
            }
            out.setReadable(true, false)
            out.setExecutable(true, false)
        }
        onLog("！proot 落在私有目录：" + out.absolutePath)
        onLog("  Android 10 及以上会拒绝执行（error=13），请用含 jniLibs 的新安装包")
        return out.exists()
    }

    // ---------- 第 2 步：下载并解包 rootfs ----------
    fun prepareRootfs(
        plan: Plan,
        onLog: (String) -> Unit,
        onProgress: (Int) -> Unit = {}
    ): Boolean {
        if (Prefs.rootfsReady && File(rootfs, "bin/sh").exists() && Prefs.distroId == plan.distro.id) {
            onLog("√ " + plan.distro.label + " 已存在，跳过下载")
            onProgress(100)
            return true
        }
        if (Prefs.rootfsReady && Prefs.distroId != plan.distro.id) {
            onLog("→ 检测到已装 " + Prefs.distroLabel + "，将清空后重装 " + plan.distro.label)
            wipeRootfs()
        }

        val archive = archiveName(plan.distro)
        val cache = File(ctx.cacheDir, archive)

        // 选中的镜像优先，其余作为自动回落
        val ordered = listOf(plan.mirror) + mirrors.filter { it.id != plan.mirror.id }
        var ok = false
        for (m in ordered) {
            if (cancelled) return false
            val url = m.base(plan.distro.rel) + archive
            try {
                onLog("→ [" + m.label + "] " + archive)
                download(url, cache, onLog) { pct -> onProgress(pct) }
                ok = true
                break
            } catch (e: Throwable) {
                onLog("× " + m.label + " 失败：" + (e.message ?: e.javaClass.simpleName) + "，换下一个镜像")
            }
        }
        if (!ok) {
            onLog("× 所有镜像都下载失败，检查网络后重试")
            return false
        }
        if (cancelled) return false

        onLog("→ 解包 rootfs（解压后约 200MB，需要一会儿）")
        onProgress(0)
        rootfs.mkdirs()
        try {
            GZIPInputStream(cache.inputStream().buffered(256 * 1024)).use { gz ->
                TarExtractor.extract(gz, rootfs) { cancelled }
            }
        } catch (e: TarExtractor.Cancelled) {
            onLog("× 已取消，清理不完整的 rootfs")
            wipeRootfs()
            return false
        } catch (e: Throwable) {
            onLog("× 解包失败：" + (e.message ?: e.javaClass.simpleName))
            return false
        }
        if (!File(rootfs, "bin/sh").exists()) {
            onLog("× 解包后没有 /bin/sh，rootfs 不完整")
            return false
        }
        Prefs.rootfsReady = true
        Prefs.distroId = plan.distro.id
        Prefs.distroLabel = plan.distro.label
        cache.delete()
        ensureMountDirs()
        onLog("√ " + plan.distro.label + " 已解包：" + rootfs.absolutePath)
        onProgress(100)
        return true
    }

    fun wipeRootfs() {
        runCatching { rootfs.deleteRecursively() }
        Prefs.rootfsReady = false
        Prefs.bootstrapDone = false
    }

    private fun download(url: String, target: File, onLog: (String) -> Unit, onPct: (Int) -> Unit) {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        conn.instanceFollowRedirects = true
        conn.connect()
        if (conn.responseCode !in 200..299) {
            conn.disconnect()
            throw IllegalStateException("HTTP " + conn.responseCode)
        }
        val total = conn.contentLengthLong
        if (total > 0) onLog("   文件大小 " + (total / 1024 / 1024) + " MB")
        var done = 0L
        var lastPct = -1
        conn.inputStream.use { input ->
            FileOutputStream(target).use { out ->
                val buf = ByteArray(256 * 1024)
                while (true) {
                    if (cancelled) throw IllegalStateException("已取消")
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    if (total > 0) {
                        val pct = (done * 100 / total).toInt()
                        if (pct != lastPct) {
                            lastPct = pct
                            onPct(pct)
                            if (pct % 20 == 0) onLog("   " + pct + "%（" + (done / 1024 / 1024) + "/" + (total / 1024 / 1024) + " MB）")
                        }
                    }
                }
            }
        }
        conn.disconnect()
        if (total > 0 && done != total) throw IllegalStateException("下载不完整 $done/$total")
    }

    // ---------- 第 3 步：rootfs 内装 Node + DSH ----------
    fun bootstrap(plan: Plan, onLog: (String) -> Unit): Boolean {
        if (!Prefs.rootfsReady) {
            onLog("× 先准备 rootfs")
            return false
        }
        val script = File(rtDir, "bootstrap.sh")
        rtDir.mkdirs()
        ctx.assets.open("rt/bootstrap.sh").use { it.copyTo(FileOutputStream(script), 8192) }
        script.setReadable(true, false)

        onLog("→ 进入 proot，安装基础工具" + (if (plan.installDsh) "、Node " + plan.nodeMajor + " 与 dsh" else ""))
        onLog("  首次安装约 3–10 分钟，取决于网络")
        val code = exec(
            "/bin/sh /root/bootstrap.sh",
            listOf("-b", script.absolutePath + ":/root/bootstrap.sh"),
            mapOf(
                "DSH_PKG" to "dsh",
                "NODE_MAJOR" to plan.nodeMajor,
                "INSTALL_DSH" to (if (plan.installDsh) "1" else "0")
            ),
            onLog
        )
        if (code == 0) {
            Prefs.bootstrapDone = true
            Prefs.nodeMajor = plan.nodeMajor
            Prefs.setupDone = true
            onLog("√ 完成")
            return true
        }
        onLog("× 引导脚本退出码 " + code + "（可看上方日志定位）")
        return false
    }

    @Volatile
    private var running: Process? = null

    /** 在 proot 里执行一条命令，实时回传输出 */
    fun exec(
        command: String,
        extraBinds: List<String> = emptyList(),
        extraEnv: Map<String, String> = emptyMap(),
        onLog: (String) -> Unit
    ): Int {
        if (!proot.exists()) {
            onLog("× proot 未就位，先完成初始化向导")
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
            "-b", ctx.filesDir.absolutePath + ":/host-home",
            "-w", "/root"
        )
        // /system 在部分设备/部分 ROM 上不可读，挂载失败会直接让 proot 起不来
        if (File("/system").exists()) {
            args.add("-b")
            args.add("/system")
        }
        // 外部目录：不挂的话 Linux 里看不到手机上的任何文件
        val mounts = runCatching { Mounts.enabled(ctx) }.getOrDefault(emptyList())
        mounts.forEach { m ->
            if (File(m.hostPath).canRead()) {
                args.add("-b")
                args.add(m.hostPath + ":" + m.guestPath)
            }
        }
        extraBinds.forEach { args.add("-b"); args.add(it) }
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
            current = p
            p.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { onLog(it) }
            }
            p.waitFor()
        } catch (e: Throwable) {
            onLog("× 执行失败：" + (e.message ?: e.javaClass.simpleName))
            -1
        } finally {
            current = null
        }
    }

    /** proot 的 bind 目标要是存在，部分 ROM 上 proot 自己建目录会失败 */
    fun ensureMountDirs() {
        if (!Prefs.rootfsReady) return
        runCatching {
            File(rootfs, "mnt").mkdirs()
            Mounts.available(ctx).forEach { m ->
                File(rootfs, m.guestPath.trimStart('/')).mkdirs()
            }
        }
    }

    /** 真装一个 DSH 插件：走 proot 里的 dsh CLI，输出实时回传 */
    fun installPlugin(cmd: String, onLog: (String) -> Boolean = { true }) {
        // 占位，实际签名见下
    }

    fun installPlugin(cmd: String, onLog: (String) -> Unit, unused: Int = 0): Boolean {
        if (!Prefs.bootstrapDone) {
            onLog("× 还没装 dsh，先跑一遍初始化向导")
            return false
        }
        onLog("→ " + cmd)
        val code = exec(cmd, onLog = onLog)
        return code == 0
    }
}
