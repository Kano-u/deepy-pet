package com.deepy.pet.overlay

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView

/** The long-press menu: a small rounded card with text rows. */
class PetMenuView(
    context: Context,
    private val rows: List<MenuRow>,
    private val onChosen: (Int) -> Unit,
) : LinearLayout(context) {
    data class MenuRow(val label: String, val key: String)

    private val density = resources.displayMetrics.density
    private val night = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES
    private val ink = if (night) 0xFFF2F5FB.toInt() else 0xFF1E2431.toInt()
    private val accent = 0xFF4EA8FF.toInt()
    private val selectedBg = if (night) 0x33FFFFFF else 0x16000000
    private var highlighted = -1
    private val rowViews = ArrayList<TextView>()

    init {
        orientation = VERTICAL
        val pad = (6f * density).toInt()
        setPadding(pad, pad, pad, pad)
        background = GradientDrawable().apply {
            cornerRadius = 16f * density
            setColor(if (night) 0xF21E2431.toInt() else 0xF8FFFFFF.toInt())
            setStroke((1.2f * density).toInt(), if (night) 0xFF3A4356.toInt() else 0xFFD6DCE8.toInt())
        }
        elevation = 6f * density

        rows.forEachIndexed { i, row ->
            val tv = TextView(context).apply {
                text = row.label
                textSize = 15.5f
                setTextColor(ink)
                gravity = Gravity.CENTER_VERTICAL
                setPadding((16f * density).toInt(), 0, (20f * density).toInt(), 0)
                minHeight = (46f * density).toInt()
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    highlight(i)
                    onChosen(i)
                }
            }
            val lp = LayoutParams(
                (174f * density).toInt(),
                LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = if (i == 0) 0 else (2f * density).toInt() }
            addView(tv, lp)
            rowViews.add(tv)
        }
    }

    private fun highlight(index: Int) {
        if (highlighted == index) return
        highlighted = index
        rowViews.forEachIndexed { i, tv ->
            tv.background = if (i == index) GradientDrawable().apply {
                cornerRadius = 11f * density
                setColor(selectedBg)
            } else null
            tv.setTextColor(if (i == index) accent else ink)
        }
    }

    /** Highlights the row under a screen point while the finger is still down on the pet. */
    fun selectAt(rawX: Int, rawY: Int) {
        highlight(indexAt(rawX, rawY))
    }

    fun endPointer(rawX: Int, rawY: Int, cancelled: Boolean) {
        val i = if (cancelled) -1 else indexAt(rawX, rawY)
        if (i >= 0) {
            highlight(i)
            onChosen(i)
        } else {
            highlight(-1)
        }
    }

    private fun indexAt(rawX: Int, rawY: Int): Int {
        val loc = IntArray(2)
        rowViews.forEachIndexed { i, tv ->
            tv.getLocationOnScreen(loc)
            if (rawX >= loc[0] && rawX < loc[0] + tv.width && rawY >= loc[1] && rawY < loc[1] + tv.height) {
                return i
            }
        }
        return -1
    }

    companion object {
        const val WIDTH_DP = 186
    }
}
