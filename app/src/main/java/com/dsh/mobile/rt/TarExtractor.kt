package com.dsh.mobile.rt

import android.system.Os
import java.io.File
import java.io.InputStream

/**
 * 纯 Kotlin 的 POSIX tar 解包器（支持 GNU longname、pax header、符号链接、硬链接、权限位）。
 * 用于在 App 私有目录里落地 Ubuntu base rootfs —— 不依赖任何 native 库或外部 tar 命令。
 */
object TarExtractor {

    private const val BLOCK = 512

    class Cancelled : RuntimeException("解包已取消")

    /** 上一次解包中创建失败的符号链接数量；不为 0 说明 rootfs 会残缺（/bin、/lib 等是指向 usr 的链接） */
    @Volatile
    var lastSymlinkFailures = 0
        private set

    fun extract(
        input: InputStream,
        destRoot: File,
        shouldCancel: () -> Boolean = { false },
        stripPrefix: String = ""
    ) {
        destRoot.mkdirs()
        lastSymlinkFailures = 0
        val header = ByteArray(BLOCK)
        var pendingName: String? = null
        var pendingLink: String? = null
        var paxSize: Long = -1
        val paxOverrides = HashMap<String, String>()
        var guard = 0

        while (true) {
            // 解包 20 万条目里插一次检查，代价可忽略，但能保证「停止」真的停得下来
            if (++guard and 0xFF == 0 && shouldCancel()) throw Cancelled()
            if (!readFully(input, header, BLOCK)) break
            if (isZeroBlock(header)) break

            val rawName = cstr(header, 0, 100)
            val prefix = cstr(header, 345, 155)
            val mode = octLong(header, 100, 8)
            var size = octLong(header, 124, 12)
            val type = header[156].toInt().toChar()
            val linkName = cstr(header, 157, 100)

            var name = if (prefix.isNotEmpty()) "$prefix/$rawName" else rawName
            if (pendingName != null) {
                name = pendingName!!
                pendingName = null
            }
            if (paxSize >= 0) {
                size = paxSize
                paxSize = -1
            }

            when (type) {
                'L' -> { // GNU long name
                    pendingName = String(readData(input, size), Charsets.UTF_8).trimEnd('\u0000')
                    continue
                }
                'K' -> { // GNU long link
                    pendingLink = String(readData(input, size), Charsets.UTF_8).trimEnd('\u0000')
                    continue
                }
                'x', 'X' -> { // pax extended header
                    val body = String(readData(input, size), Charsets.UTF_8)
                    parsePax(body, paxOverrides)
                    paxOverrides["path"]?.let { pendingName = it; paxOverrides.remove("path") }
                    paxOverrides["linkpath"]?.let { pendingLink = it; paxOverrides.remove("linkpath") }
                    paxOverrides["size"]?.let { paxSize = it.toLongOrNull() ?: -1; paxOverrides.remove("size") }
                    continue
                }
                'g' -> { // pax global header：跳过内容
                    skip(input, size)
                    continue
                }
            }

            var clean = name.removePrefix("./").trimEnd('/')
            if (stripPrefix.isNotEmpty()) {
                // 只保留 stripPrefix 下面的条目，用来把 tarball 的外层目录去掉
                if (!clean.startsWith(stripPrefix)) {
                    skip(input, size)
                    continue
                }
                clean = clean.removePrefix(stripPrefix).trimEnd('/')
            }
            if (clean.isEmpty()) {
                skip(input, size)
                continue
            }
            val target = File(destRoot, clean)
            ensureInside(destRoot, target)

            when (type) {
                '5' -> target.mkdirs()
                '2' -> {
                    target.parentFile?.mkdirs()
                    val link = pendingLink ?: linkName
                    pendingLink = null
                    runCatching { if (target.exists() || target.isDirectory) target.deleteRecursively() }
                    // Android 上 java.nio.file 到 API 26 才有，且部分 ROM 的 createSymbolicLink 不可靠；
                    // Os.symlink 是 API 21 就有的底层调用，rootfs 的 /bin -> usr/bin 全靠它。
                    val ok = runCatching { Os.symlink(link, target.absolutePath) }.isSuccess ||
                        runCatching {
                            java.nio.file.Files.createSymbolicLink(
                                target.toPath(), java.nio.file.Paths.get(link)
                            )
                        }.isSuccess
                    if (!ok) {
                        lastSymlinkFailures++
                        runCatching { target.writeBytes(ByteArray(0)) }
                    }
                }
                '1' -> {
                    target.parentFile?.mkdirs()
                    val link = pendingLink ?: linkName
                    pendingLink = null
                    val src = File(destRoot, link.removePrefix("./").removePrefix("/"))
                    runCatching {
                        if (target.exists()) target.deleteRecursively()
                        src.copyTo(target, overwrite = true)
                    }.onFailure {
                        // 硬链接的源还没解出来时，退化成一个软链，语义基本一致
                        if (!runCatching { Os.symlink(src.absolutePath, target.absolutePath) }.isSuccess) {
                            lastSymlinkFailures++
                        }
                    }
                }
                '0', '\u0000', '7' -> {
                    target.parentFile?.mkdirs()
                    target.outputStream().use { out ->
                        copyN(input, out, size)
                    }
                    if (mode and 0b001_000_000L != 0L || clean.startsWith("bin/") || clean.startsWith("usr/bin/")) {
                        target.setExecutable(true, false)
                    }
                    target.setReadable(true, false)
                    target.setReadable(true, true)
                }
                else -> skip(input, size)
            }
            // 目录也需要可执行位才能进入
            if (type == '5') target.setExecutable(true, false)
        }
    }

    private fun parsePax(body: String, out: MutableMap<String, String>) {
        var i = 0
        while (i < body.length) {
            val sp = body.indexOf(' ', i)
            if (sp < 0) break
            val len = body.substring(i, sp).toLongOrNull() ?: break
            if (len <= 0) break
            val end = (i + len).toInt().coerceAtMost(body.length)
            val record = body.substring(sp + 1, (end - 1).coerceAtLeast(sp + 1))
            val eq = record.indexOf('=')
            if (eq > 0) {
                out[record.substring(0, eq)] = record.substring(eq + 1)
            }
            i = end
        }
    }

    private fun ensureInside(root: File, target: File) {
        val rp = root.canonicalPath
        val tp = target.canonicalPath
        require(tp == rp || tp.startsWith(rp + File.separator)) { "非法路径: $tp" }
    }

    private fun readData(input: InputStream, size: Long): ByteArray {
        val data = ByteArray(size.toInt())
        var read = 0
        while (read < data.size) {
            val n = input.read(data, read, data.size - read)
            if (n < 0) break
            read += n
        }
        val pad = ((BLOCK - (size % BLOCK)) % BLOCK).toInt()
        if (pad > 0) skip(input, pad.toLong())
        return data
    }

    private fun copyN(input: InputStream, out: java.io.OutputStream, size: Long) {
        var left = size
        val buf = ByteArray(64 * 1024)
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) break
            out.write(buf, 0, n)
            left -= n
        }
        val pad = ((BLOCK - (size % BLOCK)) % BLOCK).toLong()
        if (pad > 0) skip(input, pad)
    }

    private fun skip(input: InputStream, size: Long) {
        var left = size
        val buf = ByteArray(8192)
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) break
            left -= n
        }
    }

    private fun readFully(input: InputStream, buf: ByteArray, len: Int): Boolean {
        var read = 0
        while (read < len) {
            val n = input.read(buf, read, len - read)
            if (n < 0) return read > 0
            read += n
        }
        return true
    }

    private fun isZeroBlock(b: ByteArray): Boolean {
        for (x in b) if (x.toInt() != 0) return false
        return true
    }

    private fun cstr(b: ByteArray, off: Int, len: Int): String {
        var end = off
        while (end < off + len && b[end].toInt() != 0) end++
        return String(b, off, end - off, Charsets.UTF_8)
    }

    private fun octLong(b: ByteArray, off: Int, len: Int): Long {
        // base-256 编码（大文件）
        if (b[off].toInt() and 0x80 != 0) {
            var v = (b[off].toInt() and 0x7F).toLong()
            for (i in 1 until len) {
                v = (v shl 8) or (b[off + i].toLong() and 0xFF)
            }
            return v
        }
        val s = cstr(b, off, len).trim().trim('\u0000')
        return s.toLongOrNull(8) ?: 0L
    }
}