package com.dsh.mobile

import android.content.Context
import android.graphics.Typeface
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

/**
 * 液态玻璃的开启闸门。
 * 规则很简单：界面本身已经够看，所以只有在「画质觉得不够」且「性能确认够用」时才允许开启，
 * 避免为了好看把中低端机的帧率拖死。
 */
object GlassGate {

    fun confirm(ctx: Context, onResult: (Boolean) -> Unit) {
        val pad = (20 * ctx.resources.displayMetrics.density).toInt()
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, 0)
        }

        root.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.glass_check_body)
            textSize = 14f
            setTextColor(0xFF9AA3B7.toInt())
            setLineSpacing(6f, 1f)
        })

        root.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.glass_check_q1)
            textSize = 14f
            setTextColor(0xFFF3F5FA.toInt())
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, pad, 0, 6)
        })

        val q1 = RadioGroup(ctx).apply { orientation = RadioGroup.HORIZONTAL }
        val a1 = RadioButton(ctx).apply { id = 1001; text = "够用，不折腾"; textSize = 13f }
        val a2 = RadioButton(ctx).apply { id = 1002; text = "不够，想更精致"; textSize = 13f }
        q1.addView(a1)
        q1.addView(a2)
        q1.check(1001)
        root.addView(q1)

        root.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.glass_check_q2)
            textSize = 14f
            setTextColor(0xFFF3F5FA.toInt())
            typeface = Typeface.DEFAULT_BOLD
            setPadding(0, pad, 0, 6)
        })

        val q2 = RadioGroup(ctx).apply { orientation = RadioGroup.HORIZONTAL }
        val b1 = RadioButton(ctx).apply { id = 2001; text = "性能够，撑得住"; textSize = 13f }
        val b2 = RadioButton(ctx).apply { id = 2002; text = "不确定 / 老机器"; textSize = 13f }
        q2.addView(b1)
        q2.addView(b2)
        q2.check(2001)
        root.addView(q2)

        val dialog = AlertDialog.Builder(ctx)
            .setTitle(R.string.glass_check_title)
            .setView(root)
            .setNegativeButton(R.string.glass_check_no) { _, _ -> onResult(false) }
            .setPositiveButton(R.string.glass_check_ok) { _, _ ->
                val wantBest = q1.checkedRadioButtonId == 1002
                val strongEnough = q2.checkedRadioButtonId == 2001
                when {
                    !wantBest -> {
                        Toast.makeText(ctx, "既然现在这套界面够用，就先保持着，液态玻璃随时可以再开", Toast.LENGTH_LONG).show()
                        onResult(false)
                    }
                    !strongEnough -> {
                        Toast.makeText(ctx, "那先别开：玻璃效果每帧都要额外做一次模糊与高光合成，老机器会掉帧", Toast.LENGTH_LONG).show()
                        onResult(false)
                    }
                    else -> onResult(true)
                }
            }
            .setCancelable(true)
            .create()

        dialog.setOnCancelListener { onResult(false) }
        dialog.show()
    }
}
