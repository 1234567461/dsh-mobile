package com.dsh.mobile

enum class PetStateLite { IDLE, THINK, WORK, SLEEP, HAPPY, ERROR }

/**
 * 极轻量的桌宠状态总线：同进程内直连，避免广播开销。
 * 任务开始 → THINK，工具执行 → WORK，完成 → HAPPY，异常 → ERROR。
 */
object PetBus {

    interface Listener {
        fun onState(state: PetStateLite)
    }

    private var listener: Listener? = null
    var lastState: PetStateLite = PetStateLite.IDLE
        private set

    fun bind(l: Listener?) {
        listener = l
    }

    fun setState(s: PetStateLite) {
        lastState = s
        if (!Prefs.petLink) return
        listener?.onState(s)
    }
}
