package com.dsh.mobile

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class Provider(
    val id: String,
    var name: String,
    var baseUrl: String,
    var model: String,
    var apiKey: String,
    var note: String = "",
    var kind: String = "openai" // openai | anthropic | ollama | custom
)

object Providers {

    val presets = listOf(
        Provider("p_deepseek", "DeepSeek", "https://api.deepseek.com/v1", "deepseek-chat", "", "官方直连，最省心", "openai"),
        Provider("p_openai", "OpenAI", "https://api.openai.com/v1", "gpt-4o-mini", "", "需自备 Key 与网络", "openai"),
        Provider("p_moonshot", "Moonshot", "https://api.moonshot.cn/v1", "moonshot-v1-8k", "", "长文本友好", "openai"),
        Provider("p_zhipu", "智谱 GLM", "https://open.bigmodel.cn/api/paas/v4", "glm-4-flash", "", "国内低延迟", "openai"),
        Provider("p_dashscope", "通义千问", "https://dashscope.aliyuncs.com/compatible-mode/v1", "qwen-plus", "", "兼容模式", "openai"),
        Provider("p_silicon", "SiliconFlow", "https://api.siliconflow.cn/v1", "deepseek-ai/DeepSeek-V3", "", "聚合开源模型", "openai"),
        Provider("p_ollama", "本机 Ollama", "http://127.0.0.1:11434/v1", "qwen2.5:7b", "ollama", "局域网/本机推理", "ollama")
    )

    private fun raw(): MutableList<Provider> {
        val text = Prefs.providersJson
        val out = mutableListOf<Provider>()
        if (text.isBlank()) {
            presets.forEach { out.add(it.copy()) }
            return out
        }
        try {
            val arr = JSONArray(text)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(
                    Provider(
                        o.optString("id", UUID.randomUUID().toString()),
                        o.optString("name"),
                        o.optString("baseUrl"),
                        o.optString("model"),
                        o.optString("apiKey"),
                        o.optString("note"),
                        o.optString("kind", "openai")
                    )
                )
            }
        } catch (_: Throwable) {
            presets.forEach { out.add(it.copy()) }
        }
        return out
    }

    private fun persist(list: List<Provider>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("baseUrl", p.baseUrl)
                put("model", p.model)
                put("apiKey", p.apiKey)
                put("note", p.note)
                put("kind", p.kind)
            })
        }
        Prefs.providersJson = arr.toString()
    }

    fun all(): List<Provider> = raw()

    fun active(): Provider {
        val list = raw()
        val id = Prefs.activeProviderId
        return list.firstOrNull { it.id == id } ?: list.first().also { Prefs.activeProviderId = it.id }
    }

    fun activate(id: String) {
        Prefs.activeProviderId = id
    }

    fun save(p: Provider) {
        val list = raw()
        val idx = list.indexOfFirst { it.id == p.id }
        if (idx >= 0) list[idx] = p else list.add(p)
        persist(list)
    }

    fun delete(id: String) {
        val list = raw().filterNot { it.id == id }
        persist(list)
        if (Prefs.activeProviderId == id) {
            Prefs.activeProviderId = list.firstOrNull()?.id ?: ""
        }
    }

    fun newDraft(): Provider = Provider(
        "p_" + UUID.randomUUID().toString().take(8),
        "自定义供应商", "https://", "model-name", "", "OpenAI 兼容", "custom"
    )
}
