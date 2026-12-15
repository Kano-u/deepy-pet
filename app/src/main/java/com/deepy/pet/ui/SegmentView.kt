package com.deepy.pet.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.view.ViewCompat
import com.deepy.pet.Motion

/**
 * Segmented control with a light track and a clearly selected thumb that slides over 180ms.
 * Tapping the current segment does not emit a change; each segment exposes selected semantics.
 */
class SegmentView(
    context: Context,
    private val options: List<String>,
    initial: Int,
    private val palette: Palette,
    private val onChange: (Int) -> Unit = {},
) : ViewGroup(context) {
    private val labels = ArrayList<TextView>()
    private val thumb: View
    private var thumbFraction = 0f
    private var thumbAnim: ValueAnimator? = null
    private val pad = Ui.dp(context, 3f)
    private val segWidth = FloatArray(1)

    var selected: Int = initial.coerceIn(0, (options.size - 1).coerceAtLeast(0))
        private set

    init {
        background = Ui.rounded(context, palette.track, 999f)
        thumb = View(context).apply {
            background = GradientDrawable().apply {
                cornerRadius = Ui.dp(context, 999f).toFloat()
                setColor(palette.accentSoft)
            }
        }
        addView(thumb)
        val rippleRes = TypedValue().also {
            context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, it, true)
        }
        val ripple = if (rippleRes.resourceId != 0) {
            runCatching { androidx.core.content.ContextCompat.getDrawable(context, rippleRes.resourceId) }.getOrNull()
        } else null
        options.forEachIndexed { i, label ->
            val tv = TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                isSingleLine = true
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                if (ripple != null) background = ripple.mutate()
                isClickable = true
                isFocusable = true
                minimumHeight = Ui.dp(context, 48f)
                setOnClickListener { select(i, notify = true) }
            }
            labels += tv
            addView(tv)
        }
        thumbFraction = selected.toFloat()
        paintLabels()
    }

    fun select(index: Int, notify: Boolean = false) {
        val next = index.coerceIn(0, (options.size - 1).coerceAtLeast(0))
        if (next == selected) return
        val from = thumbFraction
        selected = next
        paintLabels()
        animateThumb(from, next.toFloat())
        if (notify) onChange(selected)
    }

    private fun paintLabels() {
        labels.forEachIndexed { i, tv ->
            val on = i == selected
            tv.setTextColor(if (on) palette.accent else palette.muted)
            tv.setTypeface(Typeface.create("sans-serif", if (on) Typeface.BOLD else Typeface.NORMAL))
            tv.isSelected = on
            ViewCompat.setStateDescription(tv, if (on) "selected" else null)
        }
    }

    private fun animateThumb(from: Float, to: Float) {
        thumbAnim?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled()) {
            thumbFraction = to
            applyThumb()
            return
        }
        val a = ValueAnimator.ofFloat(from, to).apply {
            duration = Motion.SEGMENT_MS
            interpolator = Motion.EASE
            addUpdateListener {
                thumbFraction = it.animatedValue as Float
                applyThumb()
            }
        }
        thumbAnim = a
        a.start()
    }

    private fun applyThumb() {
        val seg = segWidth[0]
        if (seg <= 0f) return
        thumb.translationX = pad + seg * thumbFraction
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = Ui.dp(context, 48f)
        setMeasuredDimension(w, h)
        val segW = ((w - 2 * pad).coerceAtLeast(0) / options.size.coerceAtLeast(1))
        segWidth[0] = segW.toFloat()
        val lh = MeasureSpec.makeMeasureSpec(h - 2 * pad, MeasureSpec.EXACTLY)
        val lw = MeasureSpec.makeMeasureSpec(segW, MeasureSpec.EXACTLY)
        for (tv in labels) tv.measure(lw, lh)
        thumb.measure(lw, lh)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val segW = segWidth[0].toInt()
        val h = b - t - 2 * pad
        labels.forEachIndexed { i, tv ->
            val x = pad + i * segW
            tv.layout(x, pad, x + segW, pad + h)
        }
        thumb.layout(pad, pad, pad + segW, pad + h)
        applyThumb()
    }

    override fun onDetachedFromWindow() {
        thumbAnim?.cancel()
        thumbAnim = null
        super.onDetachedFromWindow()
    }
}
