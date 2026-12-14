package com.dsh.mobile

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView

class MainActivity : AppCompatActivity() {

    private lateinit var nav: BottomNavigationView

    private val tags = listOf("dash", "sessions", "tools", "pet", "settings")

    /**
     * 坑：BottomNavigationView 的选中状态在监听器**返回之后**才写入，
     * 所以在监听器内部读 selectedItemId 拿到的还是旧值。
     * 旧实现里 switchTo() 末尾会「回写」selectedItemId，于是每次点击都：
     *   点击 → 监听器 → switchTo → 发现不一致 → 再赋值 → 再次触发监听器 → …
     * 无限递归，轻则主线程卡死（ANR），重则 StackOverflowError 直接崩。
     * 现在用 switching 标志把这条链路掐断，并且监听器里绝不再回写选中态。
     */
    private var switching = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        nav = findViewById(R.id.nav)

        if (savedInstanceState == null) {
            val initial = listOf<Pair<String, Fragment>>(
                "dash" to DashboardFragment(),
                "sessions" to SessionsFragment(),
                "tools" to ToolsFragment(),
                "pet" to PetFragment(),
                "settings" to SettingsFragment()
            )
            supportFragmentManager.beginTransaction().apply {
                initial.forEachIndexed { index, (tag, fragment) ->
                    add(R.id.container, fragment, tag)
                    // 事务尚未提交，findFragmentByTag 此刻必为 null，只能靠实例引用 hide
                    if (index > 0) hide(fragment)
                }
            }.commitNowAllowingStateLoss()
        }

        nav.setOnItemSelectedListener { item ->
            if (switching) return@setOnItemSelectedListener false
            val target = when (item.itemId) {
                R.id.tab_home -> "dash"
                R.id.tab_sessions -> "sessions"
                R.id.tab_tools -> "tools"
                R.id.tab_pet -> "pet"
                R.id.tab_settings -> "settings"
                else -> return@setOnItemSelectedListener false
            }
            showPage(target)
            true
        }

        showPage("dash")
        CrashCatcher.reportIfAny(this)
    }

    /** 只负责显示，绝不回写 nav 选中态 —— 回写就是死循环的入口 */
    private fun showPage(tag: String) {
        if (supportFragmentManager.isStateSaved) return
        val tx = supportFragmentManager.beginTransaction()
        var changed = false
        tags.forEach { t ->
            val f = supportFragmentManager.findFragmentByTag(t) ?: return@forEach
            if (t == tag) {
                if (f.isHidden) {
                    tx.show(f)
                    changed = true
                }
            } else if (!f.isHidden) {
                tx.hide(f)
                changed = true
            }
        }
        if (changed) {
            runCatching { tx.commitNowAllowingStateLoss() }
                .onFailure { runCatching { tx.commitAllowingStateLoss() } }
        }
    }

    /** 代码方式切页（主页快捷入口等）：这里才需要同步导航选中态，且必须用 switching 包住 */
    fun switchTo(tag: String) {
        if (!tags.contains(tag)) return
        showPage(tag)
        val id = when (tag) {
            "dash" -> R.id.tab_home
            "sessions" -> R.id.tab_sessions
            "tools" -> R.id.tab_tools
            "pet" -> R.id.tab_pet
            else -> R.id.tab_settings
        }
        if (nav.selectedItemId == id) return
        switching = true
        try {
            nav.selectedItemId = id
        } catch (_: Throwable) {
        } finally {
            switching = false
        }
    }

    override fun onResume() {
        super.onResume()
        // 从悬浮窗返回时刷新一下桌宠状态
        runCatching {
            supportFragmentManager.findFragmentByTag("pet")?.let { (it as? PetFragment)?.refreshState() }
        }
    }
}
