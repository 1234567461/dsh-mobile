package com.dsh.mobile

import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

/**
 * 三种运行形态：
 *  - DIRECT：直接打任意 OpenAI 兼容供应商，手机上独立可用
 *  - REMOTE：把消息转发给电脑端桥接服务 /api/mobile/v1/chat
 *  - LOCAL ：交给 App 内 proot/Ubuntu 运行时
 */
object ReplyEngine {

    fun answer(
        prompt: String,
        chatSessionId: String? = null,
        onProgress: ((String) -> Unit)? = null
    ): String {
        if (Prefs.offlineOnly) {
            return "当前开启了纯离线模式，不会发起任何外网请求，这条消息只在本地留档。\n\n把「纯离线模式」关掉，或在设置里配好直连模型 / 远程主机，我再真正执行。"
        }
        return when (Prefs.engineMode) {
            Prefs.MODE_DIRECT -> direct(prompt, onProgress)
            Prefs.MODE_REMOTE -> remote(prompt)
            else -> local(prompt, chatSessionId, onProgress)
        }
    }

    private fun systemPrompt(): String {
        val mem = Store.memoryPrompt()
        val base = "你是运行在用户手机上的 DSH 助手，回答简洁、可直接执行，中文优先。"
        return if (mem.isBlank()) base else base + "\n\n" + mem
    }

    private fun direct(prompt: String, onProgress: ((String) -> Unit)?): String {
        val p = Providers.active()
        if (p.apiKey.isBlank() && p.kind != "ollama") {
            return "「" + p.name + "」还没有填 Key。\n\n到「工具 → 模型供应商」里补上，" +
                "或者换一个已配置的供应商，这条消息就会真的发给模型。\n\n（本条是本地回执，没有发出任何请求）"
        }
        // 直连也能真的动手：带上 run_command 工具，需要看/做的时候由模型发起调用
        val sys = systemPrompt() +
            "\n\n你可以调用 run_command 工具在用户手机本地（Android shell 或 proot Ubuntu）执行命令。" +
            "凡是需要查看、运行、安装、改文件的事，直接调用工具拿真实结果，不要只给思路或说自己只能对话。"
        return LlmClient.chatWithTools(p, sys, prompt, onProgress)
    }

    private fun remote(prompt: String): String {
        val url = "http://" + Prefs.host + ":" + Prefs.port + "/api/mobile/v1/chat"
        return try {
            val body = JSONObject().apply {
                put("pair", Prefs.pairCode)
                put("message", prompt)
            }
            val resp = Http.postJson(url, body.toString(), null, 20000)
            val obj = JSONObject(resp)
            obj.optString("reply").ifBlank { obj.optString("content", resp) }
        } catch (e: Throwable) {
            "连不上远程主机：" + url + "\n原因：" + (e.message ?: e.javaClass.simpleName) +
                "\n\n检查电脑端 DSH 是否开机、端口是否放行、配对码是否填对。\n（当前网络：" + Net.type() + "）"
        }
    }

    /** dsh --profile headless --json 的事件收进这里，再拼成一条回复 */
    private class HeadlessSink(
        val chatId: String?,
        val onProgress: ((String) -> Unit)?
    ) {
        val tools = ArrayList<String>()
        val diag = ArrayList<String>()
        val thinking = StringBuilder()
        var finalText: String? = null
        var error: String? = null

        fun onEvent(line: String) {
            runCatching {
                val o = JSONObject(line)
                when (o.optString("type")) {
                    "session" -> bind(o.optString("sessionId"))
                    "thinking" -> {
                        val t = o.optString("text")
                        if (t.isNotBlank()) thinking.append(t).append("\n")
                    }
                    "tool_call" -> {
                        val name = o.optString("tool").ifBlank { "tool" }
                        val input = o.opt("input")?.toString().orEmpty()
                        val brief = input.replace(Regex("\\s+"), " ").trim()
                        tools.add(name)
                        onProgress?.invoke(
                            "正在调用工具 " + name + (if (brief.isNotEmpty() && brief != "{}") "：" + brief.take(70) else "")
                        )
                        Unit
                    }
                    "final" -> {
                        finalText = o.optString("text")
                        bind(o.optString("sessionId"))
                    }
                    "error" -> error = o.optString("message")
                    else -> Unit
                }
            }
        }

        private fun bind(dshId: String) {
            if (dshId.isNotBlank() && chatId != null) SessionStore.bindDshSession(chatId, dshId)
        }

        fun onLog(line: String) {
            // proot 拼装诊断（· 开头）不往对话里塞
            if (line.isNotBlank() && !line.startsWith("· ")) diag.add(line.trimEnd())
        }
    }

    private fun render(code: Int, sink: HeadlessSink): String {
        val text = sink.finalText
        if (code == 0 && text != null) {
            return if (text.isBlank()) "（引擎跑完了，但没有返回文字）" else text
        }
        val sb = StringBuilder()
        if (!text.isNullOrBlank()) sb.append(text).append("\n\n")
        if (!sink.error.isNullOrBlank()) sb.append("引擎报错：").append(sink.error).append("\n")
        if (sb.isEmpty()) sb.append("本地引擎执行失败（退出码 ").append(code).append("）。\n")
        val tail = sink.diag.takeLast(12).joinToString("\n")
        if (tail.isNotBlank()) sb.append("\n诊断输出：\n").append(tail)
        return sb.toString().trim()
    }

    private fun local(prompt: String, chatId: String?, onProgress: ((String) -> Unit)?): String {
        if (!Prefs.rootfsReady || !Prefs.bootstrapDone || !LocalRuntime.dshInstalled) {
            val runtime = LocalRuntime.statusText()
            return "本地引擎还没装好，这条指令没有执行。\n\n运行时状态：" + runtime + "\n\n" +
                "去「设置 → 本地运行时」，先「准备 Ubuntu 环境」，再「装 Node + DSH」。\n" +
                "急着用可以先切到「直连」：工具 → 模型供应商，填好 Key 就能聊。"
        }
        val key = Prefs.apiKey.trim()
        val base = Prefs.baseUrl.trim()
        val isLocalEndpoint = base.contains("127.0.0.1") || base.contains("localhost")
        if (key.isEmpty() && !isLocalEndpoint) {
            return "还没填 API Key，dsh 虽然装着，但没有可用模型，所以没有执行。\n\n" +
                "到「设置 → 直连模型 → API Key」填好后再发一次。"
        }

        onProgress?.invoke("正在启动本地引擎…")
        val sid = chatId?.let { SessionStore.dshSession(it) }
        var sink = HeadlessSink(chatId, onProgress)
        var code = LocalRuntime.runHeadless(prompt, sid, sink::onEvent, sink::onLog)

        // 引擎里找不到旧会话（清过 rootfs / 重装过 / 会话被清）→ 丢掉映射，重开一段
        if (sid != null && sink.finalText == null && chatId != null) {
            if (code != 0 || sink.error != null) {
                SessionStore.forgetDshSession(chatId)
                sink = HeadlessSink(chatId, onProgress)
                code = LocalRuntime.runHeadless(prompt, null, sink::onEvent, sink::onLog)
            }
        }
        return render(code, sink)
    }
}

object LlmClient {

    private const val MAX_TOOL_STEPS = 8

    private fun toolsJson(): JSONArray = JSONArray().put(JSONObject().apply {
        put("type", "function")
        put("function", JSONObject().apply {
            put("name", "run_command")
            put("description", "在用户手机本地执行一条 shell 命令并返回输出（Android 宿主机 /system/bin/sh，或装好的 proot Ubuntu）。适合查看文件、查系统与网络信息、跑脚本、装命令行工具。")
            put("parameters", JSONObject().apply {
                put("type", "object")
                put("properties", JSONObject().apply {
                    put("command", JSONObject().apply {
                        put("type", "string")
                        put("description", "要执行的 shell 命令")
                    })
                    put("timeout_seconds", JSONObject().apply {
                        put("type", "integer")
                        put("description", "超时秒数，默认 60，最大 300")
                    })
                })
                put("required", JSONArray().put("command"))
            })
        })
    })

    /**
     * 直连模式 + 工具调用：OpenAI 兼容的 tools / tool_calls 循环。
     * 最多 8 步，模型每次都拿到真实命令输出；供应商不支持 tools 时自动退回纯对话。
     */
    fun chatWithTools(p: Provider, system: String, prompt: String, onProgress: ((String) -> Unit)?): String {
        val base = p.baseUrl.trimEnd('/')
        val url = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        val messages = JSONArray()
        messages.put(JSONObject().apply { put("role", "system"); put("content", system) })
        messages.put(JSONObject().apply { put("role", "user"); put("content", prompt) })
        var plain = false
        for (step in 1..MAX_TOOL_STEPS) {
            val body = JSONObject().apply {
                put("model", p.model)
                put("stream", false)
                put("messages", messages)
                if (!plain) put("tools", toolsJson())
            }
            val resp = try {
                Http.postJson(url, body.toString(), p.apiKey, 90000)
            } catch (e: Throwable) {
                // 有些供应商 / 模型不认 tools 参数，第一步就报错的话退回纯对话再试一次
                if (!plain && step == 1) { plain = true; continue }
                return "请求失败：" + (e.message ?: e.javaClass.simpleName) +
                    "\n\n检查 Base URL（形如 https://api.deepseek.com/v1）、Key 是否有效、模型是否支持 tools 调用。"
            }
            val obj = JSONObject(resp)
            recordUsage(obj.optJSONObject("usage"))
            val choices = obj.optJSONArray("choices")
            if (choices == null || choices.length() == 0) {
                val err = obj.optJSONObject("error")
                return "接口没有返回 choices：" + (err?.optString("message") ?: resp.take(300))
            }
            val msg = choices.getJSONObject(0).optJSONObject("message")
                ?: return "接口返回里没有 message。"
            val calls = msg.optJSONArray("tool_calls")
            if (calls == null || calls.length() == 0) {
                return msg.optString("content").orEmpty().ifBlank { "模型返回了空内容。" }
            }
            // 回填 assistant 的 tool_calls 消息
            messages.put(JSONObject().apply {
                put("role", "assistant")
                val c = msg.optString("content").orEmpty()
                if (c.isNotEmpty()) put("content", c) else put("content", JSONObject.NULL)
                put("tool_calls", calls)
            })
            for (i in 0 until calls.length()) {
                val call = calls.getJSONObject(i)
                val id = call.optString("id")
                val fn = call.optJSONObject("function")
                val name = fn?.optString("name").orEmpty()
                val rawArgs = fn?.optString("arguments").orEmpty()
                val args = runCatching { JSONObject(rawArgs) }.getOrElse { JSONObject() }
                val command = args.optString("command")
                val timeoutSec = args.optInt("timeout_seconds", 60).coerceIn(5, 300)
                val result = if (name == "run_command" && command.isNotBlank()) {
                    onProgress?.invoke("正在执行命令：" + command.replace(Regex("\\s+"), " ").trim().take(60))
                    runShell(command, timeoutSec)
                } else {
                    "未知工具或缺少 command 参数：" + name
                }
                messages.put(JSONObject().apply {
                    put("role", "tool")
                    put("tool_call_id", id)
                    put("content", result.take(6000))
                })
            }
            onProgress?.invoke("已拿到命令输出，继续思考…")
        }
        return "工具调用超过 " + MAX_TOOL_STEPS + " 步上限，已停止。把问题拆小一点再试。"
    }

    /** 优先在装好的 proot Ubuntu 里跑；没有 rootfs 就退回 Android 宿主机 shell */
    private fun runShell(cmd: String, timeoutSec: Int): String {
        val useProot = Prefs.rootfsReady && LocalRuntime.abiTag() != null &&
            runCatching { LocalRuntime.proot.exists() }.getOrDefault(false)
        if (useProot) {
            val sb = StringBuilder()
            val code = LocalRuntime.exec(cmd, onLog = { line -> if (!line.startsWith("· ")) sb.append(line).append("\n") })
            val out = sb.toString().trimEnd()
            return "[proot Ubuntu · 退出码 " + code + "]\n" + out.takeLast(4000)
        }
        return try {
            val pb = ProcessBuilder("/system/bin/sh", "-c", cmd)
            pb.redirectErrorStream(true)
            val proc = pb.start()
            val out = StringBuilder()
            val reader = Thread {
                runCatching {
                    proc.inputStream.bufferedReader().useLines { lines ->
                        lines.forEach { l -> out.append(l).append("\n") }
                    }
                }
            }
            reader.start()
            val done = proc.waitFor(timeoutSec.toLong(), java.util.concurrent.TimeUnit.SECONDS)
            if (!done) {
                runCatching { proc.destroy() }
                return "[超时 " + timeoutSec + "s，已终止]\n" + out.toString().takeLast(4000)
            }
            runCatching { reader.join(1000) }
            "[Android sh · 退出码 " + proc.exitValue() + "]\n" + out.toString().trimEnd().takeLast(4000)
        } catch (e: Throwable) {
            "执行失败：" + (e.message ?: e.javaClass.simpleName)
        }
    }

    fun chat(p: Provider, system: String, prompt: String): String {
        val base = p.baseUrl.trimEnd('/')
        val url = if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
        return try {
            val body = JSONObject().apply {
                put("model", p.model)
                put("stream", false)
                put("messages", JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "system")
                        put("content", system)
                    })
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", prompt)
                    })
                })
            }
            val resp = Http.postJson(url, body.toString(), p.apiKey, 60000)
            val obj = JSONObject(resp)
            recordUsage(obj.optJSONObject("usage"))
            val choices = obj.optJSONArray("choices")
            if (choices != null && choices.length() > 0) {
                val msg = choices.getJSONObject(0).optJSONObject("message")
                msg?.optString("content").orEmpty().ifBlank { "模型返回了空内容。" }
            } else {
                val err = obj.optJSONObject("error")
                "接口没有返回 choices：" + (err?.optString("message") ?: resp.take(300))
            }
        } catch (e: Throwable) {
            "请求失败：" + (e.message ?: e.javaClass.simpleName) +
                "\n\n检查 Base URL（形如 https://api.deepseek.com/v1）、Key 是否有效、网络是否可用。"
        }
    }

    private fun recordUsage(usage: JSONObject?) {
        if (usage == null) return
        val tokens = usage.optLong("total_tokens", 0L)
        if (tokens > 0) {
            Prefs.totalTokens = Prefs.totalTokens + tokens
            // 粗估：每千 token 约 2 分钱，真实计费以供应商账单为准
            Prefs.totalCostCents = Prefs.totalCostCents + (tokens / 1000 * 2)
        }
    }
}

object Http {

    fun postJson(url: String, body: String, apiKey: String?, timeoutMs: Int): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "POST"
        conn.connectTimeout = 15000
        conn.readTimeout = timeoutMs
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        conn.setRequestProperty("Accept", "application/json")
        if (!apiKey.isNullOrBlank()) {
            conn.setRequestProperty("Authorization", "Bearer $apiKey")
        }
        conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
        val text = BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        conn.disconnect()
        if (code !in 200..299) throw IllegalStateException("HTTP $code " + text.take(200))
        return text
    }
}

object Net {
    fun type(): String {
        val cm = DshApp.appContext.getSystemService(android.content.Context.CONNECTIVITY_SERVICE)
            as android.net.ConnectivityManager
        val n = cm.activeNetwork ?: return "无网络"
        val cap = cm.getNetworkCapabilities(n) ?: return "未知"
        return when {
            cap.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            cap.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动数据"
            cap.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "以太网"
            else -> "其他"
        }
    }
}
