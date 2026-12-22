package com.dsh.mobile

import android.system.Os
import java.io.File

/**
 * dsh 插件安装的前置处理：
 *  - dsh plugin 底层转发给 pnpm，而 rootfs 里只有 npm —— 缺 pnpm 会自动补装
 *  - pnpm 10.26+ 默认禁止依赖执行构建脚本，github 托管的插件靠 prepare 构建，
 *    在对应 profile 的 pnpm-workspace.yaml 里放行构建，否则 add 直接失败
 */
object DshPlugins {

    fun install(cmd: String, onLog: (String) -> Unit): Boolean {
        if (!Prefs.bootstrapDone) {
            onLog("× 还没装 dsh，先跑一遍初始化向导")
            return false
        }
        onLog("→ " + cmd)
        if (cmd.contains("plugin")) {
            if (!ensurePnpm(onLog)) return false
            preparePnpmBuilds(cmd, onLog)
        }
        return LocalRuntime.exec(cmd, onLog = onLog) == 0
    }

    /** 把 /opt/node/bin/<name> 链到 /usr/local/bin，普通 shell 里也能直接敲 */
    private fun linkGlobal(name: String) {
        val rootfs = LocalRuntime.rootfs
        val target = File(rootfs, "opt/node/bin/" + name)
        if (!target.exists()) return
        val link = File(rootfs, "usr/local/bin/" + name)
        runCatching { link.delete() }
        runCatching { Os.symlink("/opt/node/bin/" + name, link.absolutePath) }
        runCatching { link.setExecutable(true, false) }
    }

    private fun ensurePnpm(onLog: (String) -> Unit): Boolean {
        val bin = File(LocalRuntime.rootfs, "opt/node/bin/pnpm")
        if (bin.exists()) {
            linkGlobal("pnpm")
            return true
        }
        onLog("… rootfs 里没有 pnpm（dsh plugin 靠它装插件），先装一个")
        // 不能用 pnpm@latest：pnpm 12 起改发预编译二进制，只覆盖常见平台，
        // 32 位 ARM（linux-arm）直接报 "does not ship a prebuilt binary"。
        // 10.34.10 是纯 JS 包（bin/pnpm.cjs），Node 18+ 即可跑，且支持 allowBuilds。
        val code = LocalRuntime.exec(
            "npm install -g pnpm@10.34.10 --ignore-scripts --no-audit --no-fund",
            onLog = onLog
        )
        if (!bin.exists()) {
            onLog("× pnpm 没装上（退出码 " + code + "），检查网络后重试")
            return false
        }
        linkGlobal("pnpm")
        onLog("√ pnpm 已就绪：/opt/node/bin/pnpm")
        return true
    }

    private fun preparePnpmBuilds(cmd: String, onLog: (String) -> Unit) {
        val rootfs = LocalRuntime.rootfs
        val m = Regex("--profile\\s+([A-Za-z0-9_-]+)").find(cmd)
        val profile = m?.groupValues?.get(1) ?: "web"
        val dir = File(rootfs, "root/.dsh/profiles/" + profile)
        runCatching {
            dir.mkdirs()
            val f = File(dir, "pnpm-workspace.yaml")
            val cur = if (f.exists()) f.readText() else ""
            if (!cur.contains("dangerouslyAllowAllBuilds:")) {
                val add = (if (cur.isNotEmpty() && !cur.endsWith("\n")) "\n" else "") +
                    "# 允许插件的 prepare / postinstall 构建脚本（github 插件需要）\n" +
                    "dangerouslyAllowAllBuilds: true\n"
                f.appendText(add)
                onLog("√ 已允许 pnpm 构建脚本：root/.dsh/profiles/" + profile + "/pnpm-workspace.yaml")
            }
        }.onFailure { onLog("！写 pnpm-workspace.yaml 失败：" + it.message) }
        if (!File(rootfs, "usr/bin/git").exists() && !File(rootfs, "usr/bin/git-core").exists()) {
            onLog("！rootfs 里没有 git：github: 插件若走 clone 会失败（终端里 apt-get install -y git 可补）")
        }
    }
}
