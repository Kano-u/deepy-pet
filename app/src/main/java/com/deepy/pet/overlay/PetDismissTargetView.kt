package com.deepy.pet.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View

/** The "drop here to hide for today" target that appears at the bottom while dragging. */
class PetDismissTargetView(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
    }
    private val crossPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 2.6f * density
    }

    var armed: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            invalidate()
        }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val r = 22f * density
        bgPaint.color = if (armed) 0xF23A2630.toInt() else 0xD91E2431.toInt()
        ringPaint.color = if (armed) 0xFFFF8FA0.toInt() else 0xB3FFFFFF.toInt()
        crossPaint.color = if (armed) 0xFFFFFFFF.toInt() else 0xCCFFFFFF.toInt()
        canvas.drawCircle(cx, cy, r, bgPaint)
        canvas.drawCircle(cx, cy, r, ringPaint)
        val d = if (armed) 9f * density else 7.5f * density
        canvas.drawLine(cx - d, cy - d, cx + d, cy + d, crossPaint)
        canvas.drawLine(cx + d, cy - d, cx - d, cy + d, crossPaint)
    }
}
