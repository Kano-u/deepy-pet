package com.deepy.pet.ui

import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.CompoundButton
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import com.deepy.pet.R

/** Semantic colours loaded from `values/colors.xml` and `values-night/colors.xml`. */
data class Palette(
    val night: Boolean,
    val bg: Int,
    val surface: Int,
    val ink: Int,
    val muted: Int,
    val faint: Int,
    val hairline: Int,
    val accent: Int,
    val onAccent: Int,
    val accentSoft: Int,
    val perch: Int,
    val track: Int,
    val thumbOff: Int,
    val danger: Int,
    val dangerSoft: Int,
)

object Ui {
    fun palette(context: Context): Palette {
        val night = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        fun c(id: Int) = ContextCompat.getColor(context, id)
        return Palette(
            night = night,
            bg = c(R.color.page_bg),
            surface = c(R.color.surface),
            ink = c(R.color.ink),
            muted = c(R.color.ink_muted),
            faint = c(R.color.ink_faint),
            hairline = c(R.color.divider),
            accent = c(R.color.primary),
            onAccent = c(R.color.on_primary),
            accentSoft = c(R.color.primary_container),
            perch = c(R.color.perch),
            track = c(R.color.track),
            thumbOff = c(R.color.thumb_off),
            danger = c(R.color.danger),
            dangerSoft = c(R.color.danger_container),
        )
    }

    fun dp(context: Context, value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, context.resources.displayMetrics)
            .toInt().let { if (it == 0 && value > 0f) 1 else it }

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
        weight: Int? = null,
    ): TextView = TextView(context).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color)
        when {
            weight != null -> typeface = Typeface.create(
                Typeface.create("sans-serif", Typeface.NORMAL),
                weight.coerceIn(100, 900),
                false,
            )
            bold -> setTypeface(typeface, Typeface.BOLD)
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

    /** Group heading: 16sp, 600 weight. */
    fun sectionTitle(context: Context, palette: Palette, text: String): TextView =
        textView(context, text, 16f, palette.ink, weight = 600)

    /** A rounded settings group with 16dp inner padding and 20dp corners. */
    class Card(context: Context, palette: Palette) : LinearLayout(context) {
        init {
            orientation = VERTICAL
            background = rounded(context, palette.surface, 20f)
            elevation = 0f
            val padH = dp(context, 16f)
            setPadding(padH, dp(context, 4f), padH, dp(context, 4f))
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
        }
    }

    /** One settings row: 16sp title, optional 13sp subtitle, optional trailing control. */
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
            minimumHeight = dp(context, if (subtitle != null) 64f else 56f)
            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
            val texts = LinearLayout(context).apply {
                orientation = VERTICAL
                layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
            }
            titleView = textView(context, title, titleSize, palette.ink)
            subtitleView = subtitle?.let {
                textView(context, it, 13f, palette.muted).apply {
                    setLineSpacing(dp(context, 2f).toFloat(), 1.15f)
                }
            }
            texts.addView(titleView)
            if (subtitleView != null) {
                val lp = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT)
                lp.topMargin = dp(context, 3f)
                texts.addView(subtitleView, lp)
            }
            addView(texts)
            if (trailing != null) {
                trailingView = trailing
                addView(trailing, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(context, 12f)
                })
            }
        }

        fun setSubtitle(text: String?) {
            val sub = subtitleView
            if (sub != null) {
                sub.text = text ?: ""
                sub.visibility = if (text.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
        }

        fun setTitleColor(color: Int) {
            titleView.setTextColor(color)
        }
    }

    fun divider(context: Context, palette: Palette, insetStart: Int = 0): View = View(context).apply {
        setBackgroundColor(palette.hairline)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
            marginStart = insetStart
        }
    }

    fun spacer(context: Context, dp: Float): View = View(context).apply {
        layoutParams = LinearLayout.LayoutParams(1, Ui.dp(context, dp))
    }

    fun marginParams(top: Int = 0, bottom: Int = 0): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply {
            topMargin = top
            bottomMargin = bottom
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

@Suppress("unused")
private fun unusedColor() = Color.WHITE
