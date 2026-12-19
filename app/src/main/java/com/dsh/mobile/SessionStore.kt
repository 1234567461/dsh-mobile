package com.dsh.mobile

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class Session(
    val id: String,
    var title: String,
    var preview: String,
    var state: String,
    var meta: String,
    val updatedAt: Long = System.currentTimeMillis()
)

data class ChatMsg(
    val fromUser: Boolean,
    var text: String,
    val time: Long = System.currentTimeMillis(),
    var pending: Boolean = false
)

/**
 * 进程内会话仓库。真正的持久化版本可以替换成 DSH 的会话文件，
 * 这里保证 UI 与调用逻辑完整、可跑通。
 */
object SessionStore {

    val sessions = mutableListOf<Session>()
    private val messages = HashMap<String, MutableList<ChatMsg>>()
    /** App 会话 id -> dsh headless 会话 id：同一对话里的上一条指令能被引擎记住 */
    private val dshSessions = HashMap<String, String>()

    init {
        reset()
    }

    fun reset() {
        sessions.clear()
        messages.clear()
        dshSessions.clear()
        sessions.add(
            Session(
                "s1", "整理 ~/work 里的构建日志",
                "已定位 3 处 warning，正在整理成表格…", "running",
                "本地 · 2 分钟前 · 8.4k"
            )
        )
        sessions.add(
            Session(
                "s2", "把 README 翻译成英文",
                "Term done. 已生成 README.en.md 并保持原格式。", "done",
                "本地 · 1 小时前 · 3.1k"
            )
        )
        sessions.add(
            Session(
                "s3", "检查 32 位兼容性",
                "APK 无 native 库，abi 检查通过，可直接在 armeabi-v7a 安装。", "done",
                "远程 · 昨天 · 5.7k"
            )
        )
        messages["s1"] = mutableListOf(
            ChatMsg(true, "帮我把 ~/work 里的构建日志整理一下，把报错挑出来。"),
            ChatMsg(false, "已扫描 42 个日志文件，发现 3 处 warning、1 处真实报错：\n\n1. gradle 7.4 与 AGP 版本不匹配\n2. SDK 路径未写入 local.properties\n3. 缺少签名配置（会退回 debug 签名）\n\n正在整理成表格，稍等。")
        )
        messages["s2"] = mutableListOf(
            ChatMsg(true, "README 翻译成英文，保持 Markdown 结构。"),
            ChatMsg(false, "Term done。已输出 README.en.md，代码块、链接与图片路径全部保持原样，标题层级未变动。")
        )
        messages["s3"] = mutableListOf(
            ChatMsg(true, "这个 APK 32 位机器能装吗？"),
            ChatMsg(false, "能。安装包内没有任何 .so，不含 native 代码，所以 ABI 限制不生效；armeabi-v7a、arm64-v8a、x86 都能安装。")
        )
    }

    fun create(title: String): Session {
        val id = "s" + (System.currentTimeMillis() % 100000)
        val s = Session(id, title, "新会话已创建，等待指令。", "idle", "本地 · 刚刚 · 0")
        sessions.add(0, s)
        messages[id] = mutableListOf()
        return s
    }

    fun messages(id: String): MutableList<ChatMsg> {
        return messages.getOrPut(id) { mutableListOf() }
    }

    fun touch(id: String, preview: String, state: String = "running") {
        sessions.firstOrNull { it.id == id }?.let {
            it.preview = preview
            it.state = state
            it.meta = "本地 · 刚刚 · " + (messages[id]?.size ?: 0) * 2 + ".0k"
        }
    }

    fun dshSession(id: String): String? = dshSessions[id]

    fun bindDshSession(id: String, dshId: String) {
        dshSessions[id] = dshId
    }

    fun forgetDshSession(id: String) {
        dshSessions.remove(id)
    }

    /** 删除整个会话（连同消息） */
    fun remove(id: String) {
        sessions.removeAll { it.id == id }
        messages.remove(id)
        dshSessions.remove(id)
    }

    /** 只清空消息，保留会话本身 */
    fun clear(id: String) {
        messages[id]?.clear()
        dshSessions.remove(id)
        sessions.firstOrNull { it.id == id }?.let {
            it.preview = "已清空"
            it.state = "idle"
        }
    }

    fun timeText(t: Long): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))
}
