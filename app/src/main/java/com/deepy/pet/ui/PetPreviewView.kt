package com.deepy.pet.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.view.View
import com.deepy.pet.pet.PetPack
import com.deepy.pet.pet.PetPlayer
import com.deepy.pet.pet.PetSprites
import java.util.concurrent.Executors

/** Small live idle preview, drawn from the same sprite sheets as the floating pet. */
class PetPreviewView(context: Context) : View(context) {
    private val sprites = PetSprites(context) { path -> path }
    private val paint = Paint().apply { isAntiAlias = false; isDither = false }
    private var loaded: PetSprites.Loaded? = null
    private var player: PetPlayer? = null
    private var petId: String? = null
    private var sizeKey: String = "medium"
    private var attached = false

    private val ticker = object : Runnable {
        override fun run() {
            if (!attached) return
            invalidate()
            if (loaded != null) postDelayed(this, 33L)
        }
    }

    fun setPet(id: String?, sizeKey: String) {
        val changed = id != petId || sizeKey != this.sizeKey
        if (!changed) return
        this.sizeKey = sizeKey
        if (id.isNullOrEmpty()) {
            loaded?.release()
            loaded = null
            player = null
            petId = id
            invalidate()
            return
        }
        if (id == petId && loaded != null) {
            // Same pack, different size: reload at the new scale.
            loaded?.release()
        }
        petId = id
        loaded = null
        player = null
        invalidate()
        val density = resources.displayMetrics.density
        val next = sprites.load(id, WORKER) { pack -> pack.screenScale(sizeKey, density) }
        if (next == null) {
            loaded = null
            return
        }
        val now = SystemClock.uptimeMillis()
        val p = PetPlayer()
        p.setState(next.pack.primary(PetPack.IDLE, 0), null, null, now)
        loaded = next
        player = p
        WORKER.execute {
            next.warmResident()
            postInvalidate()
        }
        if (attached) {
            removeCallbacks(ticker)
            postDelayed(ticker, 33L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        if (loaded != null) {
            removeCallbacks(ticker)
            postDelayed(ticker, 33L)
        }
    }

    override fun onDetachedFromWindow() {
        attached = false
        removeCallbacks(ticker)
        loaded?.release()
        loaded = null
        player = null
        petId = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val s = loaded ?: return
        val p = player ?: return
        val frame = p.frame(SystemClock.uptimeMillis()) ?: return
        val anim = frame.anim
        val sheet = s.sheet(anim)
        if (sheet == null) {
            s.request(anim) { postInvalidate() }
            return
        }
        val r = sheet.perLogical
        val cellW = (anim.box.w * r).toInt()
        val cellH = (anim.box.h * r).toInt()
        val col = frame.index % anim.cols
        val row = frame.index / anim.cols
        val src = Rect(col * cellW, row * cellH, (col + 1) * cellW, (row + 1) * cellH)
        if (src.right > sheet.bitmap.width || src.bottom > sheet.bitmap.height) return
        val frames = s.frames
        val cell = frames.cell(anim)
        val viewW = width.toFloat()
        val viewH = height.toFloat()
        val rest = frames.rest
        val fit = minOf(1f, viewW * 0.94f / rest.width, viewH * 0.90f / rest.height)
        val originX = (viewW - rest.width) / 2f
        val originY = (viewH - rest.height) / 2f
        paint.isFilterBitmap = !s.pack.pixelArt
        canvas.save()
        if (fit < 1f) canvas.scale(fit, fit, viewW / 2f, viewH / 2f)
        val dst = RectF(
            originX + cell.left, originY + cell.top,
            originX + cell.right, originY + cell.bottom,
        )
        canvas.drawBitmap(sheet.bitmap, src, dst, paint)
        canvas.restore()
    }

    companion object {
        private val WORKER = Executors.newFixedThreadPool(2) { r ->
            Thread(r, "pet-preview").apply { isDaemon = true }
        }
    }
}
