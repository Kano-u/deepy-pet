package com.deepy.pet.ui

import android.content.Context
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat

/** Rounded segmented pill; selected segment uses the accent fill. */
class SegmentView(
    context: Context,
    private val options: List<String>,
    initial: Int,
    private val palette: Palette,
    private val onChange: (Int) -> Unit = {},
) : LinearLayout(context) {
    private val labels = ArrayList<TextView>()
    var selected: Int = initial.coerceIn(0, (options.size - 1).coerceAtLeast(0))
        private set

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER
        background = Ui.rounded(context, palette.hairline, 999f)
        val pad = Ui.dp(context, 3f)
        setPadding(pad, pad, pad, pad)
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        options.forEachIndexed { i, label ->
            val tv = Ui.textView(context, label, 13.5f, palette.muted).apply {
                gravity = Gravity.CENTER
                isSingleLine = true
                minimumHeight = Ui.dp(context, 34f)
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { select(i, true) }
            }
            labels += tv
            addView(tv)
        }
        paint()
    }

    fun select(index: Int, notify: Boolean = false) {
        val next = index.coerceIn(0, (options.size - 1).coerceAtLeast(0))
        if (next == selected) return
        selected = next
        paint()
        if (notify) onChange(selected)
    }

    private fun paint() {
        labels.forEachIndexed { i, tv ->
            val on = i == selected
            tv.background = if (on) Ui.rounded(context, palette.accent, 999f) else null
            tv.setTextColor(if (on) palette.onAccent else palette.muted)
        }
    }
}
