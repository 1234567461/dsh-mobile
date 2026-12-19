package com.dsh.mobile

import android.content.Context
import android.content.SharedPreferences

/**
 * 极简配置中心。全部落在私有 SharedPreferences，不上传任何服务端。
 */
object Prefs {

    private const val NAME = "dsh_prefs"
    private lateinit var sp: SharedPreferences

    fun init(ctx: Context) {
        if (!::sp.isInitialized) {
            sp = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        }
    }

    private fun ensure(ctx: Context) {
        if (!::sp.isInitialized) init(ctx)
    }

    // ---- 引擎 ----
    var engineMode: Int
        get() = sp.getInt("engine_mode", MODE_LOCAL)
        set(v) = sp.edit().putInt("engine_mode", v).apply()

    // ---- 画质 ----
    /** 核心数少的中低端机：动画限帧、减少重绘，否则整个界面都会被拖住 */
    val lowPower: Boolean
        get() = Runtime.getRuntime().availableProcessors() <= 4

    var quality: Int
        get() = sp.getInt("quality", QUALITY_STD)
        set(v) = sp.edit().putInt("quality", v).apply()

    var glassEnabled: Boolean
        get() = sp.getBoolean("glass", false)
        set(v) = sp.edit().putBoolean("glass", v).apply()

    // ---- 自研增强 ----
    var powerGuard: Boolean
        get() = sp.getBoolean("power_guard", true)
        set(v) = sp.edit().putBoolean("power_guard", v).apply()

    var petLink: Boolean
        get() = sp.getBoolean("pet_link", true)
        set(v) = sp.edit().putBoolean("pet_link", v).apply()

    var floatingBall: Boolean
        get() = sp.getBoolean("float_ball", false)
        set(v) = sp.edit().putBoolean("float_ball", v).apply()

    var receipt: Boolean
        get() = sp.getBoolean("receipt", true)
        set(v) = sp.edit().putBoolean("receipt", v).apply()

    var offlineOnly: Boolean
        get() = sp.getBoolean("offline", false)
        set(v) = sp.edit().putBoolean("offline", v).apply()

    // ---- 直连模型 ----
    var baseUrl: String
        get() = sp.getString("base_url", "https://api.deepseek.com/v1") ?: ""
        set(v) = sp.edit().putString("base_url", v).apply()

    var apiKey: String
        get() = sp.getString("api_key", "") ?: ""
        set(v) = sp.edit().putString("api_key", v).apply()

    var model: String
        get() = sp.getString("model", "deepseek-chat") ?: ""
        set(v) = sp.edit().putString("model", v).apply()

    // ---- 远程主机 ----
    var host: String
        get() = sp.getString("host", "192.168.1.10") ?: ""
        set(v) = sp.edit().putString("host", v).apply()

    var port: String
        get() = sp.getString("port", "8788") ?: ""
        set(v) = sp.edit().putString("port", v).apply()

    var pairCode: String
        get() = sp.getString("pair", "") ?: ""
        set(v) = sp.edit().putString("pair", v).apply()

    // ---- 桌宠 ----
    var petRunning: Boolean
        get() = sp.getBoolean("pet_running", false)
        set(v) = sp.edit().putBoolean("pet_running", v).apply()

    var petX: Int
        get() = sp.getInt("pet_x", -1)
        set(v) = sp.edit().putInt("pet_x", v).apply()

    var petY: Int
        get() = sp.getInt("pet_y", -1)
        set(v) = sp.edit().putInt("pet_y", v).apply()

    var petSize: Int
        get() = sp.getInt("pet_size", 150)
        set(v) = sp.edit().putInt("pet_size", v).apply()

    var petAlpha: Int
        get() = sp.getInt("pet_alpha", 100)
        set(v) = sp.edit().putInt("pet_alpha", v).apply()

    var gravity: Int
        get() = sp.getInt("gravity", 45)
        set(v) = sp.edit().putInt("gravity", v).apply()

    var bounce: Int
        get() = sp.getInt("bounce", 62)
        set(v) = sp.edit().putInt("bounce", v).apply()

    // ---- 运行时 ----
    var rootfsReady: Boolean
        get() = sp.getBoolean("rootfs_ready", false)
        set(v) = sp.edit().putBoolean("rootfs_ready", v).apply()

    var bootstrapDone: Boolean
        get() = sp.getBoolean("bootstrap_done", false)
        set(v) = sp.edit().putBoolean("bootstrap_done", v).apply()

    /** 向导全部跑完 */
    var setupDone: Boolean
        get() = sp.getBoolean("setup_done", false)
        set(v) = sp.edit().putBoolean("setup_done", v).apply()

    /** 用户在向导里点了「以后再说」，之后不再自动弹出 */
    var wizardSkipped: Boolean
        get() = sp.getBoolean("wizard_skipped", false)
        set(v) = sp.edit().putBoolean("wizard_skipped", v).apply()

    var distroId: String
        get() = sp.getString("distro_id", "ubuntu2404") ?: "ubuntu2404"
        set(v) = sp.edit().putString("distro_id", v).apply()

    var distroLabel: String
        get() = sp.getString("distro_label", "Ubuntu 24.04 LTS") ?: "Ubuntu 24.04 LTS"
        set(v) = sp.edit().putString("distro_label", v).apply()

    var nodeMajor: String
        get() = sp.getString("node_major", "20") ?: "20"
        set(v) = sp.edit().putString("node_major", v).apply()

    /** 勾选要挂进 proot 的外部目录 id，逗号分隔 */
    var mountIds: String
        get() = sp.getString("mount_ids", "") ?: ""
        set(v) = sp.edit().putString("mount_ids", v).apply()

    /** 用户手填的宿主任意路径，一行一个 */
    var customMounts: String
        get() = sp.getString("custom_mounts", "") ?: ""
        set(v) = sp.edit().putString("custom_mounts", v).apply()


    // ---- 供应商 ----
    var providersJson: String
        get() = sp.getString("providers", "") ?: ""
        set(v) = sp.edit().putString("providers", v).apply()

    var activeProviderId: String
        get() = sp.getString("active_provider", "p_deepseek") ?: "p_deepseek"
        set(v) = sp.edit().putString("active_provider", v).apply()

    // ---- 用量 ----
    var totalTokens: Long
        get() = sp.getLong("tokens", 0L)
        set(v) = sp.edit().putLong("tokens", v).apply()

    var totalCostCents: Long
        get() = sp.getLong("cost_cents", 0L)
        set(v) = sp.edit().putLong("cost_cents", v).apply()


    var approvalsJson: String
        get() = sp.getString("approvals", "") ?: ""
        set(v) = sp.edit().putString("approvals", v).apply()

    var tasksJson: String
        get() = sp.getString("tasks", "") ?: ""
        set(v) = sp.edit().putString("tasks", v).apply()

    var memoriesJson: String
        get() = sp.getString("memories", "") ?: ""
        set(v) = sp.edit().putString("memories", v).apply()

    var themeAccent: Int
        get() = sp.getInt("accent", 0)
        set(v) = sp.edit().putInt("accent", v).apply()

    var a11yEnabled: Boolean
        get() = sp.getBoolean("a11y", false)
        set(v) = sp.edit().putBoolean("a11y", v).apply()

    var marketUrl: String
        get() = sp.getString("market", "https://www.dsh.so/plugins") ?: ""
        set(v) = sp.edit().putString("market", v).apply()


    var expensesJson: String
        get() = sp.getString("expenses", "") ?: ""
        set(v) = sp.edit().putString("expenses", v).apply()

    var todosJson: String
        get() = sp.getString("todos", "") ?: ""
        set(v) = sp.edit().putString("todos", v).apply()


    var flowsJson: String
        get() = sp.getString("flows", "") ?: ""
        set(v) = sp.edit().putString("flows", v).apply()

    const val MODE_LOCAL = 0
    const val MODE_REMOTE = 1
    const val MODE_DIRECT = 2

    const val QUALITY_SMOOTH = 0
    const val QUALITY_STD = 1
    const val QUALITY_ULTRA = 2
}