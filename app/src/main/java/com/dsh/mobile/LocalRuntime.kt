package com.dsh.mobile

import android.os.Build
import android.system.Os
import android.system.OsConstants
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
        // 华为云对 CDN 节点最宽，国内实测稳定 200；清华时好时坏；阿里云已确认对 ubuntu-cdimage 返回 403，不再提供
        Mirror("huawei", "华为云", "国内直连，实测最稳", { rel ->
            "https://mirrors.huaweicloud.com/ubuntu-cdimage/ubuntu-base/releases/$rel/release/"
        }),
        Mirror("tuna", "清华 TUNA", "国内直连，速度快", { rel ->
            "https://mirrors.tuna.tsinghua.edu.cn/ubuntu-cdimage/ubuntu-base/releases/$rel/release/"
        }),
        Mirror("bfsu", "北外 BFSU", "教育网线路，备选", { rel ->
            "https://mirrors.bfsu.edu.cn/ubuntu-cdimage/ubuntu-base/releases/$rel/release/"
        }),
        Mirror("official", "Ubuntu 官方", "海外源，国内可能偏慢", { rel ->
            "https://cdimage.ubuntu.com/ubuntu-base/releases/$rel/release/"
        })
    )

    /** 一次安装的完整计划，由向导收集 */
    data class Plan(
        val distroId: String = "ubuntu2404",
        val mirrorId: String = "huawei",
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

    /**
     * proot 本体优先用私有目录里的 proot。
     * targetSdk 28 下 app_data_file 允许执行（Termux 就是这个做法）；
     * proot 内部会用 /proc/self/exe 重新 exec 自己去做 ELF loader，
     * 走 apk 的 lib 目录时这一步会被 linker namespace 拦掉，只能退化成一个失败的裸 execve。
     */
    val proot: File
        get() = File(abiDir(), "proot").takeIf { it.exists() } ?: File(nativeLibDir, "libproot.so")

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

    /** 32 位设备只能跑 dsh 0.2.1（Node 24 没有 armv7l 构建），64 位用最新版 */
    /**
     * 32/64 位都装最新版。0.2.2+ 声明了 engines.node >= 24，但那个字段只是声明，
     * install 时用 --engine-strict=false 关掉即可；已实测 0.3.0-rc.4 在 Node 22.23.4 上
     * 能 compose 出完整插件树并跑到 AUTH 校验，所以 32 位不必再被锁在老版本。
     * 注意 Node 24 没有 armv7l 构建，32 位仍然只能用 Node 22。
     */
    fun dshSpec(): String = "@deepseek-ai/dsh@latest"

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

    /** 解包标记版本：解包逻辑一变就加一，老 rootfs 会被判为过期并自动重下 */
    private const val ROOTFS_MARK_VER = 2

    /** 真正的 ELF 校验：文件在、且有 \x7fELF 魔数、大小合理 */
    private fun elfOk(f: File): Boolean {
        if (!f.isFile || f.length() < 128L) return false
        return runCatching {
            f.inputStream().use { ins ->
                val b = ByteArray(4)
                ins.read(b) == 4 &&
                    b[0] == 0x7F.toByte() && b[1] == 'E'.code.toByte() &&
                    b[2] == 'L'.code.toByte() && b[3] == 'F'.code.toByte()
            }
        }.getOrDefault(false)
    }

    /**
     * rootfs 到底能不能用。只看 bin/sh 是否存在是不够的：
     * 文件在但内容不是 ELF（软链断了被写成空占位）、或者动态链接器缺失，
     * proot 都会在执行时报 execve("/usr/bin/env") No such file，让人以为是 proot 坏了。
     */
    /**
     * 传给 proot 的路径必须是「真身」：/data/user/0 是个符号链接，
     * 而普通 App 没有读 /data 目录的权限，proot 内部 canonicalize 会失败，
     * 之后它就把 rootfs 里的文件当成不存在 —— 表现就是 execve No such file。
     * canonicalPath 走的是本 App 自己的 fd，能正常解析成 /data/data/...
     */
    private fun canon(p: String): String {
        val real = runCatching { File(p).canonicalPath }.getOrDefault(p)
        // /data/user/0 是 /data/data 的 bind mount，字符串不同但 inode 相同。
        // proot 通过 /proc/self/exe 读到的是 /data/data/...，两边不一致会让它的前缀替换失效，
        // 所以这里统一成 /data/data 形式（Termux 的路径也是这个形状）。
        return if (real.startsWith("/data/user/0/")) "/data/data/" + real.removePrefix("/data/user/0/") else real
    }

    /** host:guest 形式的绑定，只把 host 侧规范成真身 */
    private fun canonBind(b: String): String {
        val i = b.indexOf(':')
        if (i <= 0) return canon(b)
        val host = b.substring(0, i)
        val guest = b.substring(i + 1)
        return canon(host) + ":" + guest
    }

    /** proot 需要的 loader 路径，两个版本都给上 */
    private fun applyLoaderEnv(pb: ProcessBuilder) {
        val l = File(abiDir(), "loader")
        if (l.exists()) pb.environment()["PROOT_LOADER"] = canon(l.absolutePath)
        val l32 = File(rtDir, "arm/loader")
        if (l32.exists()) pb.environment()["PROOT_LOADER_32"] = canon(l32.absolutePath)
    }

    private fun prootTmp(): String =
        File(ctx.cacheDir, "proot-tmp").apply { mkdirs() }.canonicalPath

    private fun isLink(f: File): Boolean =
        runCatching { OsConstants.S_ISLNK(Os.lstat(f.absolutePath).st_mode) }.getOrDefault(false)

    private fun readLink(f: File): String =
        runCatching { Os.readlink(f.absolutePath) }.getOrDefault("?")

    /** 关键路径的落地情况，proot 起不来时先看这个 */
    fun rootfsLayoutReport(): List<String> {
        val paths = listOf(
            "bin", "bin/sh", "lib", "usr/lib", "usr/bin/env",
            "lib/ld-linux-armhf.so.3", "usr/lib/ld-linux-armhf.so.3",
            "usr/lib/arm-linux-gnueabihf/ld-linux-armhf.so.3",
            "lib/ld-linux-aarch64.so.1", "usr/lib/ld-linux-aarch64.so.1"
        )
        return paths.map { p ->
            val f = File(rootfs, p)
            val kind = when {
                isLink(f) -> "软链 -> " + readLink(f) + (if (f.exists()) "（可解析）" else "（断链）")
                f.exists() && f.isDirectory -> "目录"
                f.exists() -> "文件 " + f.length() + "B"
                else -> "缺失"
            }
            "· " + p + "  " + kind + (if (isLink(f)) "  [软链 -> " + readLink(f) + "]" else "")
        }
    }

    /**
     * proot 实际只报 execve("/usr/bin/env") No such file，但真正缺的往往是 ELF 解释器。
     * 内核按 PT_INTERP 去打开 /lib/ld-linux-armhf.so.3，而 Ubuntu 24.04 是 merged-usr，
     * /lib -> usr/lib 再加一层 ld -> arm-linux-gnueabihf/ld-x.so，任何一环断了都是 ENOENT。
     * 这里直接把真实文件绑到那个位置，绕过整条软链。
     */
    private fun linkerFixArgs(): List<String> {
        val arm64 = abiTag() == "arm64"
        val interp = if (arm64) "/lib/ld-linux-aarch64.so.1" else "/lib/ld-linux-armhf.so.3"
        if (File(rootfs, interp.removePrefix("/")).exists()) return emptyList()

        val cands = if (arm64) {
            listOf(
                "usr/lib/ld-linux-aarch64.so.1",
                "usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1",
                "usr/lib/aarch64-linux-gnu/ld-linux-aarch64.so.1"
            )
        } else {
            listOf(
                "usr/lib/ld-linux-armhf.so.3",
                "usr/lib/arm-linux-gnueabihf/ld-linux-armhf.so.3"
            )
        }
        var real = cands.map { File(rootfs, it) }.firstOrNull { it.exists() }
        if (real == null) {
            // 再扫一遍 usr/lib 及其一层子目录，找名字像 ld-linux / ld-2.x 的
            val dirs = listOf(File(rootfs, "usr/lib")) + (File(rootfs, "usr/lib").listFiles()?.filter { it.isDirectory } ?: emptyList())
            real = dirs.asSequence()
                .flatMap { d -> (d.listFiles() ?: emptyArray()).asSequence() }
                .firstOrNull { it.isFile && (it.name.startsWith("ld-linux") || it.name.matches(Regex("ld-2\\..*\\.so"))) }
        }
        if (real == null) return emptyList()

        // guest 的父目录必须存在，proot 才绑得进去
        val parent = File(rootfs, "lib")
        if (!parent.exists()) {
            runCatching { parent.delete() } // 断链占位
            runCatching { parent.mkdirs() }
        }
        return listOf(canon(real.absolutePath) + ":" + interp)
    }

    /**
     * 最小探针：不带任何 -b / -w，只让 proot 进 rootfs 跑 /bin/true。
     * 用来一刀切开「proot 进不去 rootfs」和「后续挂载/环境把参数搞乱」两种可能。
     */
    fun probe(flags: List<String> = emptyList(), prog: String = "/bin/true", progArgs: List<String> = emptyList()): String {
        if (!proot.exists()) return "proot 缺失"
        val a = mutableListOf(proot.absolutePath)
        a.addAll(flags)
        a.addAll(listOf("-r", canon(rootfs.absolutePath)))
        a.add(prog)
        a.addAll(progArgs)
        return runCatching {
            val pb = ProcessBuilder(a)
            pb.redirectErrorStream(true)
            pb.environment()["LD_LIBRARY_PATH"] = canon(abiDir().absolutePath)
            pb.environment()["PROOT_TMP_DIR"] = prootTmp()
            val p = pb.start()
            val out = p.inputStream.bufferedReader().readText().trim()
            p.waitFor()
            if (p.exitValue() == 0) "ok" else "exit=" + p.exitValue() + "：" + out.lines().firstOrNull().orEmpty().take(100)
        }.getOrElse { "启动失败：" + (it.message ?: it.javaClass.simpleName) }
    }

    /** 数一个 node_modules 里真正落地的包（含 @scope/xxx），跳过 .bin/.cache 这类 */
    private fun countPkgs(dir: File): Int {
        var n = 0
        runCatching {
            dir.listFiles()?.forEach { f ->
                if (f.name.startsWith(".")) return@forEach
                if (f.name.startsWith("@")) n += (f.listFiles()?.count { !it.name.startsWith(".") } ?: 0)
                else if (f.isDirectory) n += 1
            }
        }
        return n
    }

    /** npm 缓存目录的大小（MB）。只在需要时算，别每 2 秒扫一遍上万个小文件 */
    private fun cacheSizeMb(content: File): Int {
        var bytes = 0L
        var budget = 40000
        runCatching {
            content.walkTopDown().forEach { f ->
                if (budget-- <= 0) return@forEach
                if (f.isFile) bytes += f.length()
            }
        }
        return (bytes / (1024 * 1024)).toInt()
    }

    private fun String.whenStartsWith(prefix: String) = startsWith(prefix)

    /** 跑一次 dsh 并把 stdout 拿回来（只用于版本复查） */
    private fun probeOut(arg: String): String = runCatching {
        val a = mutableListOf(proot.absolutePath, "-0")
        a.addAll(emptyList<String>())
        a.addAll(listOf(
            "-r", canon(rootfs.absolutePath),
            "-b", "/dev", "-b", "/proc", "-b", "/sys",
            "-w", "/root",
            "/usr/bin/env", "-i",
            "HOME=/root",
            "PATH=/opt/node/bin:/usr/local/bin:/usr/bin:/bin",
            "LD_LIBRARY_PATH=/opt/node/lib",
            "/opt/node/bin/dsh", arg
        ))
        val pb = ProcessBuilder(a)
        pb.redirectErrorStream(true)
        pb.environment()["LD_LIBRARY_PATH"] = canon(abiDir().absolutePath)
        pb.environment()["PROOT_TMP_DIR"] = prootTmp()
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText().trim()
        p.waitFor()
        out.lines().firstOrNull { it.isNotBlank() }.orEmpty().take(80)
    }.getOrDefault("?")

    @Volatile
    private var chosenFlags: List<String>? = null

    /** 是否改用「动态链接器直接拉起程序」：内核解析 PT_INTERP 这条路走不通时的唯一活路 */
    @Volatile
    private var useLdEntry = false

    /** rootfs 里那个 ld 的 guest 路径 */
    fun ldGuestPath(): String? {
        val c = if (abiTag() == "arm64") "lib/ld-linux-aarch64.so.1" else "lib/ld-linux-armhf.so.3"
        return if (File(rootfs, c).exists()) "/" + c else null
    }

    private fun isArm64() = abiTag() == "arm64"

    private fun libPathOption(): String =
        if (isArm64()) "/lib/aarch64-linux-gnu:/usr/lib/aarch64-linux-gnu:/lib:/usr/lib"
        else "/lib/arm-linux-gnueabihf:/usr/lib/arm-linux-gnueabihf:/lib:/usr/lib"


    /**
     * 不同 ROM / 不同 proot 构建对参数的容忍度差很多：
     * --link2symlink 在非 Termux 环境里可能把 ELF 解释器处理搞坏，-0 也有差异。
     * 与其猜，不如挨组跑 /bin/true，哪组真能执行就用哪组。
     */
    fun resolveFlags(onLog: (String) -> Unit): List<String> {
        chosenFlags?.let { return it }
        val ldFix = linkerFixArgs()
        val cands = mutableListOf<List<String>>()
        cands.add(listOf("-0"))
        cands.add(emptyList())
        cands.add(listOf("-0", "--link2symlink"))
        cands.add(listOf("-0", "-b", "/dev", "-b", "/proc"))
        cands.add(listOf("-0", "-b", "/dev", "-b", "/proc", "-b", "/sys"))
        if (ldFix.isNotEmpty()) {
            cands.add(listOf("-0", "-b", ldFix[0]))
            cands.add(listOf("-0", "--link2symlink", "-b", ldFix[0]))
        }
        for (c in cands) {
            val r = probe(c)
            onLog("· 试试 [" + (if (c.isEmpty()) "空参数" else c.joinToString(" ")) + "] -> " + r)
            if (r == "ok") {
                chosenFlags = c
                onLog("√ 采用这组参数")
                return c
            }
        }
        // 内核对 PT_INTERP 的解析走不通时（这台机器就是），让 ld 自己去加载程序，
        // 内核只需要执行 ld 本身 —— ld 没有 INTERP，这一步必然过得去。
        val ld = ldGuestPath()
        if (ld != null) {
            val c = listOf("-0", "-b", "/dev", "-b", "/proc", "-b", "/sys")
            val r = probe(c, ld, listOf("--library-path", libPathOption(), "/bin/true"))
            onLog("· 试试 [ld 直启 " + ld + "] -> " + r)
            if (r == "ok") {
                useLdEntry = true
                chosenFlags = c
                onLog("√ 采用 ld 直启模式")
                return c
            }
        }
        chosenFlags = listOf("-0")
        onLog("！探针（/bin/true）没跑通，但仍按 -0 实际执行；探针对软链程序有误判")
        return chosenFlags!!
    }

    /** proot 自己能不能跑起来（不 exec rootfs 里任何东西），用来区分「proot 坏」还是「rootfs 坏」 */
    fun prootSelfTest(): String {
        if (!proot.exists()) return "proot 文件不存在"
        return runCatching {
            val pb = ProcessBuilder(proot.absolutePath, "--version")
            pb.redirectErrorStream(true)
            pb.environment()["LD_LIBRARY_PATH"] = canon(abiDir().absolutePath)
            pb.environment()["PROOT_TMP_DIR"] = prootTmp()
            val p = pb.start()
            val out = p.inputStream.bufferedReader().readText().trim().replace("\n", " ")
            p.waitFor()
            if (p.exitValue() == 0) "ok（" + out.take(60) + "）" else "退出码 " + p.exitValue() + "：" + out.take(120)
        }.getOrElse { "启动失败：" + (it.message ?: it.javaClass.simpleName) }
    }

    fun rootfsDiag(): List<String> {
        val bad = mutableListOf<String>()
        val mark = File(rootfs, ".dsh-ok")
        if (!mark.isFile) {
            bad.add("没有解包标记（旧版本残留，或从没解包完整过）")
        } else {
            val txt = runCatching { mark.readText() }.getOrDefault("")
            if (!txt.contains("v" + ROOTFS_MARK_VER)) bad.add("解包标记版本过期（v" + ROOTFS_MARK_VER + "）")
        }
        if (!elfOk(File(rootfs, "bin/sh"))) bad.add("bin/sh 不是有效 ELF，/bin -> usr/bin 的软链断了")
        if (!elfOk(File(rootfs, "usr/bin/env"))) bad.add("usr/bin/env 不是有效 ELF")
        val ld = if (abiTag() == "arm64") {
            listOf("lib/ld-linux-aarch64.so.1", "usr/lib/ld-linux-aarch64.so.1")
        } else {
            listOf(
                "lib/ld-linux-armhf.so.3",
                "usr/lib/ld-linux-armhf.so.3",
                "usr/lib/arm-linux-gnueabihf/ld-linux-armhf.so.3"
            )
        }
        if (ld.none { elfOk(File(rootfs, it)) }) bad.add("动态链接器缺失（" + ld.first() + "）")
        return bad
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

        // proot 本体：落私有目录并给执行位。targetSdk 28 保证 SELinux 放行，
        // 这样 proot 的 loader 用 /proc/self/exe 重新 exec 自己时也不会被拦。
        val out = File(dir, "proot")
        val jniProot = File(nativeLibDir, "libproot.so")
        runCatching {
            if (jniProot.exists()) {
                jniProot.inputStream().use { i ->
                    FileOutputStream(out).use { o -> i.copyTo(o, 64 * 1024) }
                }
            } else {
                ctx.assets.open("rt/$tag/proot").use { i ->
                    FileOutputStream(out).use { o -> i.copyTo(o, 64 * 1024) }
                }
            }
            out.setReadable(true, false)
            out.setExecutable(true, false)
        }
        // proot 的 ELF loader：没有它，proot 处理 PT_INTERP 的那一步会直接退化成裸 execve，
        // 表现就是 execve(...): No such file / Permission denied。Termux 的默认路径写死在
        // /data/data/com.termux/files/usr/libexec/proot/loader，必须用 PROOT_LOADER 指过来。
        val loaderOut = File(dir, "loader")
        val loaderJni = File(nativeLibDir, "libproot_loader.so")
        runCatching {
            if (loaderJni.exists()) {
                loaderJni.inputStream().use { i ->
                    FileOutputStream(loaderOut).use { o -> i.copyTo(o, 64 * 1024) }
                }
            } else {
                ctx.assets.open("rt/$tag/loader").use { i ->
                    FileOutputStream(loaderOut).use { o -> i.copyTo(o, 64 * 1024) }
                }
            }
            loaderOut.setReadable(true, false)
            loaderOut.setExecutable(true, false)
        }
        val loader32Jni = File(nativeLibDir, "libproot_loader32.so")
        if (loader32Jni.exists()) {
            val l32 = File(rtDir, "arm/loader")
            l32.parentFile?.mkdirs()
            runCatching {
                loader32Jni.inputStream().use { i ->
                    FileOutputStream(l32).use { o -> i.copyTo(o, 64 * 1024) }
                }
                l32.setReadable(true, false)
                l32.setExecutable(true, false)
            }
        }

        if (out.exists()) {
            onLog("√ proot " + tag + " 已就位（私有目录，" + (out.length() / 1024) + " KB）")
            onLog("√ loader " + (if (loaderOut.exists()) "已就位 " + loaderOut.length() + " B" else "缺失"))
            return true
        }
        if (jniProot.exists()) {
            onLog("！只能退回系统库目录：" + jniProot.absolutePath)
            return true
        }
        onLog("× proot 既没有内置也没有资产包，先跑 tools/fetch-proot.sh")
        return false
    }

    // ---------- 第 2 步：下载并解包 rootfs ----------
    /** 宿主侧探一下这个镜像到底能不能取到 Release，能取到才写进 sources.list */
    private fun mirrorAlive(url: String): Boolean = runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 6000
        conn.readTimeout = 6000
        conn.instanceFollowRedirects = true
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", "Debian APT-HTTP/1.3 (2.7.14)")
        conn.setRequestProperty("Range", "bytes=0-63")
        val code = conn.responseCode
        runCatching { conn.inputStream.use { it.readBytes() } }
        conn.disconnect()
        code in 200..299
    }.getOrDefault(false)

    /**
     * ubuntu-base 里既没有可用 DNS，也把 apt 源指向了 ports.ubuntu.com（国内常解析失败）。
     * 不写这两样，apt update 一定报 Temporary failure resolving。
     */
    fun prepareNetworking(plan: Plan, onLog: (String) -> Unit) {
        val etc = File(rootfs, "etc").apply { mkdirs() }
        val resolv = File(etc, "resolv.conf")
        runCatching {
            resolv.delete()
            resolv.writeText(
                "nameserver 223.5.5.5\n" +
                    "nameserver 119.29.29.29\n" +
                    "nameserver 114.114.114.114\n"
            )
        }
        // 24.04 默认走 deb822 的 ubuntu.sources，不删掉旧的，官方 ports 源会继续生效
        runCatching {
            File(etc, "apt/sources.list.d").listFiles()?.forEach { it.deleteRecursively() }
        }
        val codename = when {
            plan.distro.rel.startsWith("24") -> "noble"
            plan.distro.rel.startsWith("22") -> "jammy"
            else -> "noble"
        }
        // 明文 http：此时 ca-certificates 还没装，https 走不通
        // 不同网络下各镜像的可达性差别极大（真机上清华、华为云、官方都曾返回 404），
        // 所以先由宿主逐个探一遍 Release，只把真正能取到的写进去。
        val candidates = listOf(
            "http://mirrors.aliyun.com/ubuntu-ports/",
            "http://mirrors.huaweicloud.com/ubuntu-ports/",
            "http://mirrors.tuna.tsinghua.edu.cn/ubuntu-ports/",
            "http://ports.ubuntu.com/ubuntu-ports/"
        )
        val alive = candidates.filter { base ->
            val ok = mirrorAlive(base + "dists/" + codename + "/Release")
            onLog("· 镜像探测 " + base + " -> " + (if (ok) "可用" else "不可用"))
            ok
        }
        val mirrorList = if (alive.isNotEmpty()) alive.take(2) else candidates.take(2)
        if (alive.isEmpty()) onLog("！没有源探测通过，仍写入前两个，交给 apt 自己试")
        val list = StringBuilder()
        for (base in mirrorList) {
            list.append("deb ").append(base).append(codename).append(" main restricted universe multiverse\n")
            list.append("deb ").append(base).append(codename).append("-updates main restricted universe multiverse\n")
            list.append("deb ").append(base).append(codename).append("-backports main restricted universe multiverse\n")
            list.append("deb ").append(base).append(codename).append("-security main restricted universe multiverse\n")
        }
        runCatching {
            File(etc, "apt/sources.list").delete()
            File(etc, "apt/sources.list").writeText(list.toString())
        }
        // 实测这台设备的 IPv6 出口会把镜像请求打到返回 404 的节点上，强制走 IPv4
        runCatching {
            val conf = File(etc, "apt/apt.conf.d/99dsh")
            conf.parentFile?.mkdirs()
            conf.writeText(
                "Acquire::ForceIPv4 \"true\";\n" +
                    "Acquire::Retries \"3\";\n" +
                    "Acquire::http::Timeout \"25\";\n"
            )
        }
        onLog("√ DNS 与 apt 源已写入：" + mirrorList.joinToString("、") + "（" + codename + "）")
    }

    fun prepareRootfs(
        plan: Plan,
        onLog: (String) -> Unit,
        onProgress: (Int) -> Unit = {}
    ): Boolean {
        val diag = if (Prefs.rootfsReady) rootfsDiag() else listOf("尚未初始化")
        if (diag.isEmpty() && Prefs.distroId == plan.distro.id) {
            onLog("√ " + plan.distro.label + " 已存在，跳过下载")
            prepareNetworking(plan, onLog)
            runCatching { fixPerms(rootfs) }
            onProgress(100)
            return true
        }
        if (Prefs.rootfsReady) {
            onLog("→ 现有 rootfs 不可用：" + diag.joinToString("；"))
            onLog("  这是旧版本留下的残缺环境，proot 会在 execve 处报 No such file，清空后重装")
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
        // 必须先清空：旧的 bin/、usr/ 残留会和这次解出来的混在一起，软链就会指错
        runCatching { rootfs.deleteRecursively() }
        rootfs.mkdirs()
        try {
            GZIPInputStream(cache.inputStream().buffered(256 * 1024)).use { gz ->
                TarExtractor.extract(gz, rootfs, { cancelled })
            }
        } catch (e: TarExtractor.Cancelled) {
            onLog("× 已取消，清理不完整的 rootfs")
            wipeRootfs()
            return false
        } catch (e: Throwable) {
            onLog("× 解包失败：" + (e.message ?: e.javaClass.simpleName))
            return false
        }

        // 符号链接建不出来 = rootfs 一定是坏的（/bin、/lib、/sbin 全是指向 usr 的软链）
        if (TarExtractor.lastSymlinkFailures > 0) {
            onLog("× 解包时有 " + TarExtractor.lastSymlinkFailures + " 个符号链接创建失败")
            onLog("  这样 /bin/sh 会缺失，proot 必然报 execve No such file，先不要继续")
            return false
        }
        if (!File(rootfs, "bin/sh").exists()) {
            onLog("× 解包后没有 /bin/sh，rootfs 不完整")
            return false
        }
        Prefs.rootfsReady = true
        prepareNetworking(plan, onLog)
        onLog("→ 补齐文件权限")
        val fixed = runCatching { fixPerms(rootfs) }.getOrDefault(0)
        onLog("√ 已处理 " + fixed + " 个文件/目录")

        Prefs.distroId = plan.distro.id
        Prefs.distroLabel = plan.distro.label
        // 标记：解包器是自家写的，换版本就可能产生不兼容的 rootfs，靠这个标记强制重建
        runCatching {
            File(rootfs, ".dsh-ok").writeText(
                "v" + ROOTFS_MARK_VER + "\n" + plan.distro.id + "\n" + archive + "\n" + System.currentTimeMillis()
            )
        }
        cache.delete()
        ensureMountDirs()
        onLog("√ " + plan.distro.label + " 已解包：" + rootfs.absolutePath)
        onProgress(100)
        return true
    }

    /**
     * 保险起见把 rootfs 里所有文件的读/执行位补齐。
     * proot 报 Permission denied 时，十有八九是某个 ELF 少了 x 位（内核 execve 直接 EACCES）。
     */
    private fun fixPerms(root: File): Int {
        var n = 0
        val stack = ArrayDeque<File>().apply { add(root) }
        while (stack.isNotEmpty()) {
            val d = stack.removeFirst()
            d.setReadable(true, false)
            d.setExecutable(true, false)
            n++
            val kids = runCatching { d.listFiles() }.getOrNull() ?: continue
            for (f in kids) {
                if (isLink(f)) continue
                if (f.isDirectory) {
                    stack.add(f)
                } else {
                    f.setReadable(true, false)
                    f.setExecutable(true, false)
                    n++
                }
            }
        }
        return n
    }

    /**
     * Node 官方 armv7l 二进制需要 libatomic.so.1，ubuntu-base 里没有。
     * 我们把它打进 APK，装 Node 时一起释放到 /opt/node/lib，并链进系统 lib 目录。
     */
    /** 让 rootfs 里任何 shell（含 dsh plugin 调起来的子进程）都能找到 node/dsh */
    private fun writeNodeProfile(onLog: (String) -> Unit) {
        val line = "export PATH=/opt/node/bin:\$PATH\n" +
            "export LD_LIBRARY_PATH=/opt/node/lib\${LD_LIBRARY_PATH:+:\$LD_LIBRARY_PATH}\n"
        runCatching {
            File(rootfs, "etc/profile.d").mkdirs()
            File(rootfs, "etc/profile.d/10-dsh-node.sh").writeText(line)
            val prof = File(rootfs, "root/.profile")
            val cur = if (prof.exists()) prof.readText() else ""
            if (!cur.contains("/opt/node/bin")) prof.writeText(cur + "\n" + line)
        }
        // 直接链到系统 bin，连 profile 都不依赖
        listOf("node", "npm", "npx", "dsh").forEach { b ->
            val target = File(rootfs, "opt/node/bin/" + b)
            if (target.exists()) {
                val link = File(rootfs, "usr/local/bin/" + b)
                runCatching { link.delete() }
                runCatching { Os.symlink("/opt/node/bin/" + b, link.absolutePath) }
            }
        }
        onLog("√ 已写入 PATH（/opt/node/bin），dsh 可直接调用")
    }

    @Volatile
    private var nodeLinksChecked = false

    /**
     * rootfs 被重装 / 清数据后，/usr/local/bin 的软链和 profile 会丢。
     * 每次进 rootfs 前自查一遍，缺了就补，别把"能不能敲 dsh"交给历史状态。
     */
    private fun ensureNodeLinks() {
        if (nodeLinksChecked) return
        if (!File(rootfs, "opt/node/bin/dsh").exists() && !File(rootfs, "opt/node/bin/node").exists()) return
        listOf("node", "npm", "npx", "dsh").forEach { b ->
            if (!File(rootfs, "opt/node/bin/" + b).exists()) return@forEach
            val link = File(rootfs, "usr/local/bin/" + b)
            val ok = link.exists() || runCatching { Os.symlink("/opt/node/bin/" + b, link.absolutePath) }.isSuccess
            if (ok) runCatching { link.setExecutable(true, false) }
        }
        if (!File(rootfs, "etc/profile.d/10-dsh-node.sh").exists()) writeNodeProfile { }
        nodeLinksChecked = true
    }

    private fun installNodeLibs(onLog: (String) -> Unit) {
        val abi = if (abiTag() == "arm64") "arm64" else "armhf"
        val names = runCatching { ctx.assets.list("rt/lib/" + abi) }.getOrNull() ?: return
        if (names.isEmpty()) return
        val libDir = File(rootfs, "opt/node/lib").apply { mkdirs() }
        val sysRel = if (abi == "arm64") "usr/lib/aarch64-linux-gnu" else "usr/lib/arm-linux-gnueabihf"
        val sysDir = File(rootfs, sysRel).apply { mkdirs() }
        var n = 0
        for (nm in names) {
            if (nm.isNullOrEmpty()) continue
            runCatching {
                val out = File(libDir, nm)
                ctx.assets.open("rt/lib/" + abi + "/" + nm).use { input ->
                    out.outputStream().use { input.copyTo(it) }
                }
                out.setReadable(true, false)
                val sys = File(sysDir, nm)
                runCatching { sys.delete() }
                runCatching { Os.symlink("/opt/node/lib/" + nm, sys.absolutePath) }
                n++
            }
        }
        if (n > 0) onLog("√ 已补 Node 依赖库 " + n + " 个（" + abi + "）")
        installNodePty(onLog)
    }

    /**
     * 32 位 ARM 专用：node-pty 官方 prebuilds 没有 linux-arm，
     * 这里放一个用 arm-linux-gnueabihf 交叉编译好的 pty.node，
     * 由 bootstrap.sh 拷进 node-pty/prebuilds/linux-arm/。
     */
    private fun installNodePty(onLog: (String) -> Unit) {
        if (abiTag() != "arm") return
        val out = File(rootfs, "opt/node/lib/node-pty-linux-arm.node")
        runCatching {
            out.parentFile?.mkdirs()
            ctx.assets.open("rt/pty/armhf/node-pty.node").use { input ->
                out.outputStream().use { input.copyTo(it) }
            }
            out.setReadable(true, false)
            onLog("√ 已释放 32 位 ARM 的 node-pty 原生模块（" + out.length() + " B）")
        }.onFailure { onLog("！node-pty 原生模块释放失败：" + it.message) }
    }

    /**
     * 把 Android 系统的根证书拼成 rootfs 里的 CA bundle。
     * 没有它，rootfs 里的 npm / curl 走 https 一律报证书错误。
     */
    fun injectCaCertificates(onLog: (String) -> Unit) {
        val src = File("/system/etc/security/cacerts")
        val dir = File(rootfs, "etc/ssl/certs").apply { mkdirs() }
        val sb = StringBuilder()
        var n = 0
        runCatching {
            src.listFiles()?.forEach { f ->
                if (f.isFile) {
                    runCatching {
                        sb.append(f.readText()).append("\n")
                        n++
                    }
                }
            }
        }
        if (n > 0) {
            runCatching { File(dir, "ca-certificates.crt").writeText(sb.toString()) }
            onLog("√ 已注入系统 CA 证书 " + n + " 张")
        } else {
            onLog("！没读到系统 CA，https 可能失败（http 源不受影响）")
        }
    }

    /**
     * 直接在 App 侧把 Node 下载下来解压进 rootfs，完全不经过 rootfs 里的 apt / curl。
     * 这样即使 apt 源在这种网络下不可用，Node 也能装好，后面只用 npm 拉 dsh。
     */
    fun installNodeDirect(
        plan: Plan,
        onLog: (String) -> Unit,
        onProgress: (Int) -> Unit = {}
    ): Boolean {
        val tag = abiTag() ?: return false
        // Node 24 起官方不再提供 32 位 ARM 构建，而 dsh 最新版要求 Node >= 24，
        // 所以 32 位设备固定在 Node 22 + dsh 0.2.1，64 位设备用 Node 24 + 最新 dsh。
        val ver = if (tag == "arm64") "24.24.0" else "22.23.4"
        val arch = if (tag == "arm64") "arm64" else "armv7l"
        val name = "node-v" + ver + "-linux-" + arch
        val dest = File(rootfs, "opt/node")
        val mark = File(dest, ".node-ver")
        val same = File(dest, "bin/node").exists() && mark.exists() &&
            runCatching { mark.readText().trim() == ver }.getOrDefault(false)

        if (same) {
            onLog("√ Node 已存在：v" + ver + "（" + dest.absolutePath + "）")
            installNodeLibs(onLog)
            writeNodeProfile(onLog)
            return true
        }
        if (File(dest, "bin/node").exists()) {
            onLog("→ 现有 Node 版本与本次不匹配（需要 v" + ver + "），重新安装")
            runCatching { dest.deleteRecursively() }
            dest.mkdirs()
        }

        val urls = listOf(
            "https://mirrors.tuna.tsinghua.edu.cn/nodejs-release/v" + ver + "/" + name + ".tar.xz",
            "https://registry.npmmirror.com/-/binary/node/v" + ver + "/" + name + ".tar.xz",
            "https://nodejs.org/dist/v" + ver + "/" + name + ".tar.xz"
        )
        val cache = File(ctx.cacheDir, name + ".tar.xz")
        var got = false
        for (u in urls) {
            if (cancelled) return false
            onLog("→ 下载 Node " + ver + "（" + arch + "）")
            try {
                download(u, cache, onLog) { p -> onProgress(p) }
                got = true
                break
            } catch (e: Throwable) {
                onLog("× " + (e.message ?: e.javaClass.simpleName) + "，换下一个地址")
            }
        }
        if (!got) {
            onLog("× Node 三个地址都没下下来")
            return false
        }

        onLog("→ 解压到 /opt/node")
        runCatching { dest.deleteRecursively() }
        dest.mkdirs()
        try {
            org.tukaani.xz.XZInputStream(cache.inputStream().buffered(256 * 1024)).use { xz ->
                com.dsh.mobile.rt.TarExtractor.extract(xz, dest, { cancelled }, name + "/")
            }
        } catch (e: Throwable) {
            onLog("× 解压失败：" + (e.message ?: e.javaClass.simpleName))
            return false
        }

        val binDir = File(rootfs, "usr/local/bin").apply { mkdirs() }
        listOf("node", "npm", "npx").forEach { b ->
            val link = File(binDir, b)
            runCatching { link.delete() }
            runCatching { Os.symlink("/opt/node/bin/" + b, link.absolutePath) }
        }
        installNodeLibs(onLog)
        writeNodeProfile(onLog)
        runCatching { mark.writeText(ver) }
        runCatching { cache.delete() }
        val ok = File(dest, "bin/node").exists()
        onLog(if (ok) "√ Node 已就位（App 侧安装，未用 apt）" else "× Node 解压后没有 bin/node")
        return ok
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
        // 部分镜像会按 UA 或 Referer 拦非浏览器请求，伪装一下能显著减少 403
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36")
        conn.setRequestProperty("Referer", "https://cdimage.ubuntu.com/")
        conn.setRequestProperty("Accept", "*/*")
        conn.connect()
        if (conn.responseCode !in 200..299) {
            val code = conn.responseCode
            conn.disconnect()
            throw IllegalStateException(
                when (code) {
                    403 -> "HTTP 403（该源拒绝访问，换一个源）"
                    404 -> "HTTP 404（该源没有这个版本）"
                    else -> "HTTP $code"
                }
            )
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
    fun bootstrap(
        plan: Plan,
        onLog: (String) -> Unit,
        onProgress: (Int, String) -> Unit = { _, _ -> }
    ): Boolean {
        if (!Prefs.rootfsReady) {
            onLog("× 先准备 rootfs")
            return false
        }
        // 走 proot 之前先确认这个 rootfs 真能执行：文件在 != 能用
        val bad = rootfsDiag()
        if (bad.isNotEmpty()) {
            onLog("× rootfs 不可用：" + bad.joinToString("；"))
            onLog("  这不是权限问题，是环境本身残缺")
            onLog("  请回向导重新执行一次（会自动清空重下），或点「重新安装 rootfs」")
            Prefs.rootfsReady = false
            return false
        }
        onLog("√ rootfs 自检通过（sh/env/动态链接器均为有效 ELF）")
        onProgress(8, "rootfs 自检通过")

        injectCaCertificates(onLog)
        onProgress(12, "安装组件")
        if (!installNodeDirect(plan, onLog) { p -> onProgress(14 + p * 24 / 100, "下载并解压 Node") }) {
            onLog("× Node 没能装上，先不继续（可以换个网络重试）")
            return false
        }

        val script = File(rtDir, "bootstrap.sh")
        rtDir.mkdirs()
        ctx.assets.open("rt/bootstrap.sh").use { it.copyTo(FileOutputStream(script), 8192) }
        script.setReadable(true, false)

        onLog("· rootfs 关键路径：")
        rootfsLayoutReport().forEach { onLog("  " + it) }
        onLog("· 探针（原始）：" + probe())
        val st = prootSelfTest()
        onLog("· proot 自检：" + st)
        if (!st.startsWith("ok")) {
            onLog("× proot 本身起不来，和 rootfs 无关（看上面自检结果）")
            return false
        }
        if (!File(rootfs, "lib/ld-linux-armhf.so.3").exists() && !File(rootfs, "lib/ld-linux-aarch64.so.1").exists()) {
            onLog("· 解释器软链不通，已改用直接绑定动态链接器")
        }
        if (plan.installDsh && Prefs.apiKey.trim().isEmpty()) {
            onLog("！还没填 DeepSeek API Key，装完 dsh 也不会有可用模型：设置 → 直连模型 → API Key")
        }
        onLog("→ 进入 proot，安装基础工具" + (if (plan.installDsh) "、" + dshSpec() else ""))
        onLog("  首次安装 2–8 分钟，取决于网络与机型")
        onProgress(40, "安装依赖")
        // npm 不打进度。两个坑：①包主体在 dsh/node_modules 里，不在 node_modules 顶层；
        // ②node_modules 里的目录数 != npm 说的 “added N packages”（含既有/嵌套/可选包）。
        // 所以进度以「已下载 MB」为主线，包数只作为参考信息，不写死总数。
        val nmDsh = File(rootfs, "opt/node/lib/node_modules/@deepseek-ai/dsh/node_modules")
        val cache = File(rootfs, "root/.npm/_cacache/content-v2")
        val landed = java.util.concurrent.atomic.AtomicInteger(-1)
        val poller = Thread {
            var tick = 0
            while (!Thread.currentThread().isInterrupted) {
                runCatching {
                    val n = countPkgs(nmDsh)
                    val mb = if (tick % 3 == 0) cacheSizeMb(cache) else -1
                    val done = landed.get()
                    val pct = if (done > 0) 88 else
                        40 + (if (mb > 0) (mb.coerceAtMost(200) * 44 / 200) else 12)
                    val txt = "安装依赖（已落地 " + n + " 个包" +
                        (if (mb > 0) " · 已下载 " + mb + " MB" else "") +
                        (if (done > 0) " · npm 报告新增 " + done + " 个" else "") + "）"
                    onProgress(pct.coerceAtMost(88), txt)
                }
                tick++
                runCatching { Thread.sleep(2000) }.getOrElse { return@Thread }
            }
        }
        poller.isDaemon = true
        poller.start()
        val code = exec(
            "/bin/sh /root/bootstrap.sh",
            listOf(script.absolutePath + ":/root/bootstrap.sh"),
            mapOf(
                "DSH_PKG" to "@deepseek-ai/dsh",
                "DSH_SPEC" to dshSpec(),
                "NODE_MAJOR" to plan.nodeMajor,
                "INSTALL_DSH" to (if (plan.installDsh) "1" else "0")
            ),
            { line ->
                onLog(line)
                // npm 收尾会说 “added 612 packages”，这是最可信的完成信号
                Regex("added (\\d+) packages").find(line)?.let {
                    it.groupValues[1].toIntOrNull()?.let { v -> landed.set(v) }
                }
            }
        )
        poller.interrupt()
        onProgress(90, "补原生模块并校验")
        if (code == 0) {
            onProgress(100, "完成")
            Prefs.bootstrapDone = true
            Prefs.nodeMajor = plan.nodeMajor
            Prefs.setupDone = true
            onLog("√ 完成")
            return true
        }
        // 脚本常在「补丁/校验」这种收尾阶段挂掉，但 dsh 其实已经装好了。
        // 直接用 proot 跑一次 dsh --version 复查：能跑通就算装成功。
        if (code != 0) {
            onLog("· 复查：脚本退出码 " + code + "，但先确认 dsh 到底在不在")
            val v = probe(chosenFlags ?: listOf("-0"), "/opt/node/bin/dsh", listOf("--version"))
            if (v.whenStartsWith("ok")) {
                val real = probeOut("--version")
                onLog("√ dsh 实际可用（" + real + "），脚本只是收尾阶段报错，继续")
                onProgress(100, "完成")
                Prefs.bootstrapDone = true
                Prefs.nodeMajor = plan.nodeMajor
                Prefs.setupDone = true
                return true
            }
            onLog("× dsh 复查未通过：" + v)
            // 退出码 1 从脚本里不带行号冒出来时，这里直接把关键事实摆出来
            val f = chosenFlags ?: listOf("-0")
            onLog("· 诊断：")
            onLog("  node      → " + probe(f, "/opt/node/bin/node", listOf("-v")))
            onLog("  dsh 文件  → " + (if (File(rootfs, "opt/node/bin/dsh").exists()) "存在" else "不存在"))
            onLog("  koffi     → " + probe(f, "/bin/sh", listOf("-c",
                "cd /root && node -e \"require.resolve('koffi',{paths:['/opt/node/lib/node_modules/@deepseek-ai/dsh']})\" 2>&1 | tail -1")))
            onLog("  node-pty  → " + probe(f, "/bin/sh", listOf("-c",
                "cd /root && node -e \"require.resolve('node-pty',{paths:['/opt/node/lib/node_modules/@deepseek-ai/dsh']})\" 2>&1 | tail -1")))
            onLog("  已落地包  → " + countPkgs(File(rootfs, "opt/node/lib/node_modules/@deepseek-ai/dsh/node_modules")) + " 个")
        }
        onProgress(0, "安装失败")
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
        ensureNodeLinks()
        val args = mutableListOf(proot.absolutePath)
        val flags = resolveFlags(onLog)
        args.addAll(flags)
        args.addAll(listOf(
            "-r", canon(rootfs.absolutePath),
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", canon(ctx.filesDir.absolutePath) + ":/host-home",
            "-w", "/root"
        ))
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
                args.add(canonBind(m.hostPath + ":" + m.guestPath))
            }
        }
        // 防御：调用方可能带了 "-b" 前缀或空串，直接拼会产生 `-b -b`，proot 会把 "-b" 当绑定路径
        // 进而把真正的程序名顶掉，表现就是 env / sh 找不到。这里统一剥干净。
        linkerFixArgs().forEach { args.add("-b"); args.add(it) }
        extraBinds
            .flatMap { it.split(" ") }
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "-b" && !it.startsWith("-b=") }
            .forEach { args.add("-b"); args.add(canonBind(it)) }
        val guestEnv = mutableMapOf(
            "HOME" to "/root",
            "PATH" to "/opt/node/bin:/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "TERM" to "xterm-256color",
            "LANG" to "C.UTF-8"
        )
        extraEnv.forEach { (k, v) -> guestEnv[k] = v }
        // 设置页里填的 DeepSeek 凭据要透进 rootfs，否则 dsh 起来后没有可用模型
        val key = Prefs.apiKey.trim()
        if (key.isNotEmpty()) guestEnv["DEEPSEEK_API_KEY"] = key
        val base = Prefs.baseUrl.trim().trimEnd('/').removeSuffix("/v1")
        if (base.isNotEmpty()) guestEnv["DEEPSEEK_BASE_URL"] = base

        if (useLdEntry && ldGuestPath() != null) {
            args.add(ldGuestPath()!!)
            args.add("--library-path")
            args.add(libPathOption())
            args.add("/bin/sh")
            args.add("-lc")
            args.add(command)
        } else {
            args.add("/usr/bin/env")
            args.add("-i")
            guestEnv.forEach { (k, v) -> args.add("$k=$v") }
            args.add("/bin/sh")
            args.add("-lc")
            args.add(command)
        }

        // 把真正下发的命令行打出来：proot 的坑基本都能从这一行看出来
        // 两条都打：一条给人看的「实际执行」，一条完整的拼装结果，方便对照参数
        onLog("· 实际执行：/bin/sh -lc " + command)
        onLog("· 命令行：" + args.joinToString(" ").replace(key, "sk-******"))

        return try {
            val pb = ProcessBuilder(args)
            pb.redirectErrorStream(true)
            pb.environment()["PROOT_TMP_DIR"] = prootTmp()
            pb.environment()["LD_LIBRARY_PATH"] = canon(abiDir().absolutePath)
            applyLoaderEnv(pb)
            guestEnv.forEach { (k, v) -> pb.environment()[k] = v }
            val p = pb.start()
            current = p
            val secret = Prefs.apiKey.trim()
            p.inputStream.bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    // dsh / npm 自己的输出也可能带 key，统一过一遍
                    onLog(if (secret.isEmpty()) line else line.replace(secret, "sk-******"))
                }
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
    fun installPlugin(cmd: String, onLog: (String) -> Unit): Boolean {
        if (!Prefs.bootstrapDone) {
            onLog("× 还没装 dsh，先跑一遍初始化向导")
            return false
        }
        onLog("→ " + cmd)
        val code = exec(cmd, onLog = onLog)
        return code == 0
    }
}
