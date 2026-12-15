package com.deepy.pet.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import com.deepy.pet.R

/** Colours mirroring dsh-go's pet settings page (light and dark). */
data class Palette(
    val night: Boolean,
    val bgTop: Int,
    val bgBottom: Int,
    val ink: Int,
    val muted: Int,
    val faint: Int,
    val hairline: Int,
    val card: Int,
    val accent: Int,
    val onAccent: Int,
    val accentSoft: Int,
    val perch: Int,
    val track: Int,
    val thumbOff: Int,
    val danger: Int,
)

object Ui {
    fun palette(context: Context): Palette {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return if (night) Palette(
            night = true,
            bgTop = 0xFF1D222C.toInt(), bgBottom = 0xFF1B1C23.toInt(),
            ink = 0xFFE6E9F0.toInt(), muted = 0xFFB6BBC5.toInt(), faint = 0xFF9A9EA9.toInt(),
            hairline = 0xFF343841.toInt(), card = 0xCC232730.toInt(),
            accent = 0xFFA9C7F4.toInt(), onAccent = 0xFF12233D.toInt(),
            accentSoft = 0xFF33445F.toInt(), perch = 0xFF2D323C.toInt(),
            track = 0xFF3A4050.toInt(), thumbOff = 0xFFC7CCD8.toInt(), danger = 0xFFE69089.toInt(),
        ) else Palette(
            night = false,
            bgTop = 0xFFEBF1FE.toInt(), bgBottom = 0xFFF6F7FC.toInt(),
            ink = 0xFF1E232E.toInt(), muted = 0xFF4F5562.toInt(), faint = 0xFF646974.toInt(),
            hairline = 0xFFDCE0E8.toInt(), card = 0xCCFFFFFF.toInt(),
            accent = 0xFF4C6FA8.toInt(), onAccent = Color.WHITE,
            accentSoft = 0xFFD9E4F7.toInt(), perch = 0xFFE2E6F0.toInt(),
            track = 0xFFD5DAE5.toInt(), thumbOff = Color.WHITE, danger = 0xFFA54743.toInt(),
        )
    }

    fun dp(context: Context, value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics)
            .toInt().let { if (it == 0 && value > 0f) 1 else it }

    fun pageBackground(top: Int, bottom: Int): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(top, bottom))

    fun rounded(context: Context, fill: Int, radiusDp: Float, stroke: Int? = null, strokeDp: Float = 1f): GradientDrawable =
        GradientDrawable().apply {
            setColor(fill)
            cornerRadius = dp(context, radiusDp).toFloat()
            if (stroke != null) setStroke(dp(context, strokeDp).coerceAtLeast(1), stroke)
        }

    fun textView(
        context: Context,
        text: String,
        sizeSp: Float,
        color: Int,
        bold: Boolean = false,
        lineHeightSp: Float? = null,
    ): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        if (lineHeightSp != null) {
            setLineSpacing(0f, 1.15f)
        }
        includeFontPadding = false
    }

    fun switchCompat(context: Context, palette: Palette, checked: Boolean): SwitchCompat =
        SwitchCompat(context).apply {
            isChecked = checked
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            trackTintList = ColorStateList(states, intArrayOf(palette.accent, palette.track))
            thumbTintList = ColorStateList(states, intArrayOf(palette.onAccent, palette.thumbOff))
        }

    /** Small uppercase-ish section label. */
    fun sectionLabel(context: Context, palette: Palette, text: String): TextView =
        textView(context, text, 13f, palette.muted, bold = true).apply {
            setPadding(dp(context, 4f), dp(context, 10f), 0, dp(context, 6f))
        }

    /** A rounded settings card with vertical padding, matching dsh-go's grouped cards. */
    class Card(context: Context, palette: Palette) : LinearLayout(context) {
        init {
            orientation = VERTICAL
            background = rounded(context, palette.card, 20f, palette.hairline, 0.8f)
            elevation = 0f
            val pad = dp(context, 16f)
            setPadding(pad, dp(context, 12f), pad, dp(context, 12f))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = dp(context, 12f)
            }
        }
    }

    /** One settings row: title (+ optional subtitle) on the left, control on the right. */
    class Row(
        context: Context,
        palette: Palette,
        title: String,
        subtitle: String? = null,
        trailing: View? = null,
        titleSize: Float = 16f,
    ) : LinearLayout(context) {
        val titleView: TextView
        val subtitleView: TextView?
        var trailingView: View? = null

        init {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(context, 52f)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            val texts = LinearLayout(context).apply {
                orientation = VERTICAL
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            }
            titleView = textView(context, title, titleSize, palette.ink)
            subtitleView = subtitle?.let { textView(context, it, 12.5f, palette.muted) }
            texts.addView(titleView)
            if (subtitleView != null) {
                val lp = (subtitleView.layoutParams as? LayoutParams)
                    ?: LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
                lp.topMargin = dp(context, 3f)
                subtitleView.layoutParams = lp
                texts.addView(subtitleView)
            }
            addView(texts)
            if (trailing != null) {
                trailingView = trailing
                (trailing.layoutParams as? LayoutParams)?.marginStart = dp(context, 12f)
                addView(trailing)
            }
        }

        fun setSubtitle(text: String?) {
            val sub = subtitleView
            if (sub != null) {
                sub.text = text ?: ""
                sub.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
        }
    }

    fun divider(context: Context, palette: Palette): View = View(context).apply {
        setBackgroundColor(palette.hairline)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
            topMargin = dp(context, 2f)
            bottomMargin = dp(context, 2f)
        }
    }

    fun spacer(context: Context, dp: Float): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(1, Ui.dp(context, dp))
    }
}

fun <T : View> T.margins(left: Int = 0, top: Int = 0, right: Int = 0, bottom: Int = 0): T {
    val lp = layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
    )
    lp.marginStart = left
    lp.topMargin = top
    lp.marginEnd = right
    lp.bottomMargin = bottom
    layoutParams = lp
    return this
}

@Suppress("unused")
private fun unusedSwitchListener(b: CompoundButton) = Unit
