package com.dsh.mobile

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * 手机操控通道：无障碍服务，提供读屏、点按、滑动、返回、主页、输入。
 * 与 DSH Go 的三档确认不同，这里采用「默认询问 + 敏感应用保护」的策略：
 * 支付、密码、验证码类界面不会被自动操作。
 */
class DshA11yService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        Prefs.a11yEnabled = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        instance = null
        Prefs.a11yEnabled = false
        return super.onUnbind(intent)
    }

    companion object {
        @Volatile
        var instance: DshA11yService? = null
            private set

        private val BLOCK_HINTS = listOf("支付", "密码", "验证码", "付款", "授权登录", "银行卡")

        fun available() = instance != null

        fun back(): Boolean = instance?.performGlobalAction(GLOBAL_ACTION_BACK) ?: false
        fun home(): Boolean = instance?.performGlobalAction(GLOBAL_ACTION_HOME) ?: false
        fun recents(): Boolean = instance?.performGlobalAction(GLOBAL_ACTION_RECENTS) ?: false
        fun notifications(): Boolean = instance?.performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) ?: false

        /** 把当前界面的可操作元素拍平成文本，交给模型看 */
        fun dumpScreen(): String {
            val svc = instance ?: return "无障碍服务未开启"
            val root = svc.rootInActiveWindow ?: return "当前窗口不可读"
            val sb = StringBuilder()
            walk(root, sb, 0)
            val text = sb.toString()
            if (BLOCK_HINTS.any { text.contains(it) }) {
                return "⚠ 当前页面疑似敏感界面（支付/密码/验证码），已拒绕读取与操作。\n\n" +
                    "如需继续，请用户自己完成这一步。"
            }
            return text.ifBlank { "界面上没有可读文本" }
        }

        private fun walk(node: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int) {
            if (node == null || depth > 18) return
            val label = node.text?.toString() ?: node.contentDescription?.toString()
            if (!label.isNullOrBlank()) {
                sb.append("  ".repeat(depth)).append("- ").append(label)
                if (node.isClickable) sb.append("  [可点击]")
                sb.append("\n")
            }
            for (i in 0 until node.childCount) {
                walk(node.getChild(i), sb, depth + 1)
            }
        }

        /** 点击屏幕上某个坐标（0-1 归一化） */
        fun tap(nx: Float, ny: Float): Boolean {
            val svc = instance ?: return false
            val w = svc.resources.displayMetrics.widthPixels.toFloat()
            val h = svc.resources.displayMetrics.heightPixels.toFloat()
            val path = Path().apply { moveTo(nx * w, ny * h) }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, 60))
                .build()
            return svc.dispatchGesture(gesture, null, null)
        }

        fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, ms: Long = 260): Boolean {
            val svc = instance ?: return false
            val w = svc.resources.displayMetrics.widthPixels.toFloat()
            val h = svc.resources.displayMetrics.heightPixels.toFloat()
            val path = Path().apply {
                moveTo(x1 * w, y1 * h)
                lineTo(x2 * w, y2 * h)
            }
            val gesture = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(path, 0, ms))
                .build()
            return svc.dispatchGesture(gesture, null, null)
        }

        /** 往当前焦点输入框写文字 */
        fun typeText(text: String): Boolean {
            val svc = instance ?: return false
            val root = svc.rootInActiveWindow ?: return false
            val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
            val args = android.os.Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
            }
            return focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        }

        /** 按可见文字点击 */
        fun clickByText(text: String): Boolean {
            val svc = instance ?: return false
            val root = svc.rootInActiveWindow ?: return false
            val list = root.findAccessibilityNodeInfosByText(text)
            val target = list.firstOrNull { it.isClickable } ?: list.firstOrNull()
            var node: AccessibilityNodeInfo? = target
            while (node != null) {
                if (node.isClickable) return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                node = node.parent
            }
            return target?.performAction(AccessibilityNodeInfo.ACTION_CLICK) ?: false
        }
    }
}
