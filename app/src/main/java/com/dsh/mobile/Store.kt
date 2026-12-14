package com.dsh.mobile

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Approval(
    val id: String,
    var title: String,
    var detail: String,
    var risk: String, // low / mid / high
    var state: String, // pending / allowed / denied
    var createdAt: Long = System.currentTimeMillis()
)

data class ScheduledTask(
    val id: String,
    var title: String,
    var prompt: String,
    var everyMinutes: Int,
    var enabled: Boolean,
    var lastRun: Long = 0L
)

data class MemoryItem(
    val id: String,
    var key: String,
    var value: String
)

/** 审批 / 定时任务 / 记忆库 的本地仓库 */
object Store {

    // ---------- 审批 ----------
    fun approvals(): MutableList<Approval> {
        val out = mutableListOf<Approval>()
        try {
            val arr = JSONArray(Prefs.approvalsJson)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    Approval(
                        o.optString("id"),
                        o.optString("title"),
                        o.optString("detail"),
                        o.optString("risk", "low"),
                        o.optString("state", "pending"),
                        o.optLong("createdAt")
                    )
                )
            }
        } catch (_: Throwable) {
            out.addAll(
                listOf(
                    Approval(
                        "a1", "执行 npm install", "在 /root/projects/dsh-demo 安装 21 个依赖，将写入 node_modules",
                        "mid", "pending"
                    ),
                    Approval(
                        "a2", "写入 ~/.bashrc", "agent 想追加 2 行环境变量配置",
                        "low", "pending"
                    )
                )
            )
        }
        return out
    }

    fun saveApprovals(list: List<Approval>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().apply {
                put("id", it.id); put("title", it.title); put("detail", it.detail)
                put("risk", it.risk); put("state", it.state); put("createdAt", it.createdAt)
            })
        }
        Prefs.approvalsJson = arr.toString()
    }

    fun pendingCount(): Int = approvals().count { it.state == "pending" }

    // ---------- 定时任务 ----------
    fun tasks(): MutableList<ScheduledTask> {
        val out = mutableListOf<ScheduledTask>()
        try {
            val arr = JSONArray(Prefs.tasksJson)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    ScheduledTask(
                        o.optString("id"),
                        o.optString("title"),
                        o.optString("prompt"),
                        o.optInt("every", 60),
                        o.optBoolean("enabled", true),
                        o.optLong("lastRun")
                    )
                )
            }
        } catch (_: Throwable) { }
        if (out.isEmpty()) {
            out.add(ScheduledTask("t1", "每日进度小结", "把今天做完的事整理成三条，附下一步建议", 1440, false))
        }
        return out
    }

    fun saveTasks(list: List<ScheduledTask>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().apply {
                put("id", it.id); put("title", it.title); put("prompt", it.prompt)
                put("every", it.everyMinutes); put("enabled", it.enabled); put("lastRun", it.lastRun)
            })
        }
        Prefs.tasksJson = arr.toString()
    }

    // ---------- 记忆 ----------
    fun memories(): MutableList<MemoryItem> {
        val out = mutableListOf<MemoryItem>()
        try {
            val arr = JSONArray(Prefs.memoriesJson)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(MemoryItem(o.optString("id"), o.optString("k"), o.optString("v")))
            }
        } catch (_: Throwable) { }
        if (out.isEmpty()) {
            out.add(MemoryItem("m1", "常用工作区", "/root/projects"))
            out.add(MemoryItem("m2", "偏好", "回答简洁，先给结论"))
        }
        return out
    }

    fun saveMemories(list: List<MemoryItem>) {
        val arr = JSONArray()
        list.forEach {
            arr.put(JSONObject().apply {
                put("id", it.id); put("k", it.key); put("v", it.value)
            })
        }
        Prefs.memoriesJson = arr.toString()
    }

    fun memoryPrompt(): String {
        val list = memories()
        if (list.isEmpty()) return ""
        return "已知用户长期信息：\n" + list.joinToString("\n") { "- " + it.key + "：" + it.value }
    }

    fun newId(prefix: String) = prefix + "_" + UUID.randomUUID().toString().take(8)
}
