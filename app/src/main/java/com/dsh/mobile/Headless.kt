package com.dsh.mobile

import java.io.File

/** /opt/node/bin/dsh 是否已经装进 rootfs */
val LocalRuntime.dshInstalled: Boolean
    get() = File(LocalRuntime.rootfs, "opt/node/bin/dsh").exists()

/** sh 单引号转义：任务文本原样进命令行，不会被 shell 解释 */
private fun shQuote(s: String): String = "'" + s.replace("'", "'\\''") + "'"

/**
 * 本地模式真正干活：跑 `dsh --profile headless --json`，一行一个 JSON 事件。
 * JSON 事件交给 onEvent 解析，stderr 诊断和 proot 拼装日志走 onLog。
 * 返回进程退出码。不是 TTY 也能跑——headless 就是给脚本 / 自动化用的。
 */
fun LocalRuntime.runHeadless(
    task: String,
    dshSessionId: String? = null,
    onEvent: (String) -> Unit,
    onLog: (String) -> Unit = {}
): Int {
    if (!proot.exists()) {
        onLog("× proot 未就位，先完成初始化向导")
        return -1
    }
    if (!dshInstalled) {
        onLog("× 没找到 /opt/node/bin/dsh，先去向导里装 Node + DSH")
        return -1
    }
    val cmd = StringBuilder("/opt/node/bin/dsh --profile headless")
    cmd.append(" --permission-mode danger-full-access --approval-policy never --json")
    if (!dshSessionId.isNullOrBlank()) cmd.append(" --session-id ").append(shQuote(dshSessionId))
    cmd.append(" ").append(shQuote(task))
    return exec(cmd.toString(), onLog = { line ->
        val t = line.trimStart()
        if (t.startsWith("{")) onEvent(t) else onLog(line)
    })
}
