package com.deepy.pet.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewTreeObserver
import com.deepy.pet.Motion
import com.deepy.pet.pet.PetAnimation
import com.deepy.pet.pet.PetPack
import com.deepy.pet.pet.PetPlayer
import com.deepy.pet.pet.PetSize
import com.deepy.pet.pet.PetSprites
import com.deepy.pet.pet.RequestGate
import java.util.concurrent.Executors
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Live preview shared by the settings page:
 *
 * - [pickerMode]: a fixed medium-size preview for a square picker cell (perch at 74%,
 *   capsule 62% wide, body centred on `contentBox`, baseline on the perch, whole physical
 *   pixel scaling for pixel art and ~34% body share for hi-res packs);
 * - main mode: the current pet at its actual size over a light capsule, with tap/tickle
 *   preview interactions, a 180ms crossfade on change and aspect fitting for extreme sizes.
 *
 * Packs are parsed and decoded on shared background workers; stale results are dropped by a
 * [RequestGate]. Drawing is driven by [PetPlayer.Frame.nextInMs] instead of a fixed 33ms poll
 * and pauses when detached, hidden or scrolled out of view. With system animations off only
 * the first frame is shown and no per-frame refresh is scheduled.
 */
class PetPreviewView(context: Context, val pickerMode: Boolean = false) : View(context) {
    var onLoadState: ((Boolean) -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val sprites = PetSprites(context) { it }
    private val palette = Ui.palette(context)
    private val main = Handler(Looper.getMainLooper())
    private val gate = RequestGate()
    private val paint = Paint().apply { isAntiAlias = false; isDither = false }
    private val perchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    private var loaded: PetSprites.Loaded? = null
    private var player: PetPlayer? = null
    private var currentFrame: PetPlayer.Frame? = null
    private var petId: String? = null
    private var sizeKey: String = "medium"
    private var draftDp: Float? = null
    private var requestKey: String? = null
    private var loadingKey: String? = null
    private var waitingSheet: String? = null

    private var attached = false
    private var visible = false
    private var tick: Runnable? = null
    private var reactionUntil = 0L

    private var fadingLoaded: PetSprites.Loaded? = null
    private var fadingAnim: PetAnimation? = null
    private var fadingIndex = 0
    private var fadeStart = 0L

    private val scrollListener = ViewTreeObserver.OnScrollChangedListener { updateActive() }

    private val gesture: GestureDetector? = if (pickerMode) null else GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                previewTap(e.x < width / 2f)
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                previewTickle()
                return true
            }
        },
    )

    init {
        if (!pickerMode) {
            isClickable = true
            isFocusable = true
            contentDescription = context.getString(com.deepy.pet.R.string.a11y_preview)
        }
        importantForAccessibility = if (pickerMode) IMPORTANT_FOR_ACCESSIBILITY_NO else IMPORTANT_FOR_ACCESSIBILITY_YES
    }

    // ---- public API ---------------------------------------------------------------------------

    /** Selects the pet and committed size; loading starts immediately only when active. */
    fun setPet(id: String?, sizeKey: String, forceReload: Boolean = false) {
        val changed = id != petId || sizeKey != this.sizeKey
        if (!changed && !forceReload) return
        petId = id
        this.sizeKey = sizeKey
        draftDp = null
        if (id.isNullOrEmpty()) {
            cancelLoads()
            releaseAll()
            requestKey = null
            notifyState(false)
            postInvalidate()
            return
        }
        requestKey = null
        if (attached && visible) {
            loadCurrent(force = forceReload)
        } else if (forceReload) {
            releaseAll()
        }
    }

    /** Redraws at a draft height during a slider drag without reloading the pack. */
    fun setDraftDp(dp: Float?) {
        if (dp == draftDp) return
        draftDp = dp
        if (attached && visible && loaded != null) renderNow()
    }

    /** Reloads the same pack (same-id import replacement) on the next active render. */
    fun forceReload() {
        requestKey = null
        if (attached && visible && petId != null) loadCurrent(force = true)
    }

    // ---- lifecycle & visibility ---------------------------------------------------------------

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        attached = true
        viewTreeObserver.addOnScrollChangedListener(scrollListener)
        updateActive()
    }

    override fun onDetachedFromWindow() {
        attached = false
        visible = false
        removeTick()
        viewTreeObserver.removeOnScrollChangedListener(scrollListener)
        cancelLoads()
        releaseAll()
        requestKey = null
        super.onDetachedFromWindow()
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        super.onVisibilityChanged(changedView, visibility)
        updateActive()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        updateActive()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateActive()
    }

    private fun updateActive() {
        if (!attached) {
            visible = false
            removeTick()
            return
        }
        val rect = Rect()
        val nowVisible = windowVisibility == VISIBLE && isShown && width > 0 && height > 0 &&
            getLocalVisibleRect(rect)
        if (nowVisible == visible) {
            if (nowVisible && loaded != null && tick == null) renderNow()
            return
        }
        visible = nowVisible
        if (visible) {
            if (loaded == null && petId != null) loadCurrent(force = false) else renderNow()
        } else {
            removeTick()
            if (pickerMode) suspendResources()
        }
    }

    // ---- loading ------------------------------------------------------------------------------

    private fun loadCurrent(force: Boolean) {
        val id = petId ?: return
        if (id.isEmpty()) return
        val target = "$id|$sizeKey|${if (pickerMode) "picker" else "main"}"
        if (!force && target == requestKey) return
        if (!force && target == loadingKey) return
        requestKey = target
        loadingKey = target
        val token = gate.next()
        val wantSize = sizeKey
        val loadSize = if (pickerMode) "medium" else sizeKey
        WORKER.execute {
            val result = runCatching {
                sprites.load(id, WORKER) { pack ->
                    if (pickerMode) pack.screenScale(PetSize.MEDIUM, density)
                    else pack.screenScale(loadSize, density)
                }?.also { it.warmResident() }
            }.getOrNull()
            main.post {
                if (!gate.isCurrent(token)) {
                    result?.release()
                    return@post
                }
                loadingKey = null
                if (result == null) {
                    releaseAll()
                    notifyState(false)
                    postInvalidate()
                    return@post
                }
                if (!attached || !visible || petId != id || sizeKey != wantSize) {
                    result.release()
                    requestKey = null
                    return@post
                }
                applyLoaded(result)
            }
        }
    }

    private fun applyLoaded(next: PetSprites.Loaded) {
        val now = SystemClock.uptimeMillis()
        waitingSheet = null
        val old = loaded
        if (old != null) {
            if (pickerMode) {
                old.release()
            } else {
                val oldFrame = currentFrame ?: player?.frame(now)
                releaseFading()
                fadingLoaded = old
                fadingAnim = oldFrame?.anim ?: old.pack.primary(PetPack.IDLE, 0)
                fadingIndex = oldFrame?.index ?: 0
                fadeStart = now
            }
        }
        loaded = next
        val p = PetPlayer()
        p.setState(next.pack.primary(PetPack.IDLE, 0), null, null, now)
        p.still = !ValueAnimator.areAnimatorsEnabled()
        player = p
        reactionUntil = 0L
        currentFrame = null
        notifyState(true)
        renderNow()
    }

    private fun notifyState(ok: Boolean) {
        onLoadState?.invoke(ok)
    }

    private fun cancelLoads() {
        gate.cancel()
        loadingKey = null
        waitingSheet = null
    }

    private fun releaseFading() {
        fadingLoaded?.release()
        fadingLoaded = null
        fadingAnim = null
    }

    private fun releaseAll() {
        removeTick()
        releaseFading()
        loaded?.release()
        loaded = null
        player = null
        currentFrame = null
        waitingSheet = null
        reactionUntil = 0L
    }

    /** Picker cells scrolled out of view keep no decoded sheets resident. */
    private fun suspendResources() {
        cancelLoads()
        releaseAll()
        requestKey = null
    }

    // ---- playback scheduling ------------------------------------------------------------------

    private fun removeTick() {
        tick?.let { main.removeCallbacks(it) }
        tick = null
    }

    private fun renderNow() {
        if (!attached || !visible) return
        removeTick()
        val l = loaded ?: return
        val p = player ?: return
        val now = SystemClock.uptimeMillis()
        if (reactionUntil > 0 && now >= reactionUntil) {
            p.endReaction()
            reactionUntil = 0L
        }
        val enabled = ValueAnimator.areAnimatorsEnabled()
        p.still = !enabled
        val frame = p.frame(now) ?: return
        currentFrame = frame
        val sheet = l.sheet(frame.anim)
        if (sheet == null) {
            if (waitingSheet != frame.anim.sheet) {
                waitingSheet = frame.anim.sheet
                val sheetName = frame.anim.sheet
                l.request(frame.anim) {
                    main.post {
                        if (attached && waitingSheet == sheetName) {
                            waitingSheet = null
                            renderNow()
                        }
                    }
                }
            }
            postInvalidate()
            return
        }
        waitingSheet = null
        if (fadingLoaded != null && (!enabled || now - fadeStart >= Motion.PREVIEW_FADE_MS)) {
            releaseFading()
        }
        postInvalidate()
        if (!enabled) {
            // First frame only; one delayed wake returns a one-shot reaction to idle.
            if (reactionUntil > 0) scheduleTick((reactionUntil - now).coerceAtLeast(16L))
            return
        }
        var wait: Long? = frame.nextInMs
        if (fadingLoaded != null) {
            val rem = (fadeStart + Motion.PREVIEW_FADE_MS - now).coerceAtLeast(0L)
            wait = listOfNotNull(wait, rem).minOrNull()
        }
        if (reactionUntil > 0) {
            val rem = (reactionUntil - now).coerceAtLeast(0L)
            wait = listOfNotNull(wait, rem).minOrNull()
        }
        if (wait != null) scheduleTick(wait.coerceAtLeast(16L))
    }

    private fun scheduleTick(delayMs: Long) {
        removeTick()
        if (!attached || !visible) return
        val r = Runnable {
            tick = null
            renderNow()
        }
        tick = r
        main.postDelayed(r, delayMs)
    }

    // ---- preview interactions -----------------------------------------------------------------

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val g = gesture ?: return super.onTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            // Bring the preview to the front so taps work over any parent touch interception.
            parent?.requestDisallowInterceptTouchEvent(false)
        }
        return g.onTouchEvent(event)
    }

    private fun previewTap(left: Boolean) {
        val l = loaded ?: return
        val kind = if (left) "tapLeft" else "tapRight"
        val anim = l.pack.reaction(kind) ?: l.pack.reaction(if (left) "tapRight" else "tapLeft") ?: return
        startReaction(l, anim)
    }

    private fun previewTickle() {
        val l = loaded ?: return
        val anim = l.pack.reaction("tickle") ?: l.pack.reaction("tapRight") ?: l.pack.reaction("tapLeft") ?: return
        startReaction(l, anim)
    }

    private fun startReaction(l: PetSprites.Loaded, anim: PetAnimation) {
        val p = player ?: return
        val now = SystemClock.uptimeMillis()
        val loops = anim.loop
        p.react(anim, loops, now)
        reactionUntil = now + (if (loops) 2 * anim.totalMs else anim.totalMs)
        l.request(anim) {
            main.post { if (attached) renderNow() }
        }
        renderNow()
    }

    // ---- drawing ------------------------------------------------------------------------------

    private data class Metrics(
        val scale: Float,
        val left: Float,
        val top: Float,
        val perchTop: Float,
        val perchLeft: Float,
        val perchWidth: Float,
        val perchHeight: Float,
    )

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return
        val pack = loaded?.pack ?: fadingLoaded?.pack ?: return
        val m = metrics(pack)
        perchPaint.color = palette.perch
        val perch = RectF(m.perchLeft, m.perchTop, m.perchLeft + m.perchWidth, m.perchTop + m.perchHeight)
        canvas.drawRoundRect(perch, m.perchHeight / 2f, m.perchHeight / 2f, perchPaint)

        val fade = fadingLoaded
        if (pickerMode) {
            drawLayer(canvas, loaded, currentFrame, 1f)
            return
        }
        val enabled = ValueAnimator.areAnimatorsEnabled()
        if (fade != null) {
            val t = if (!enabled) 1f else
                ((SystemClock.uptimeMillis() - fadeStart).toFloat() / Motion.PREVIEW_FADE_MS).coerceIn(0f, 1f)
            if (t < 1f) drawSnapshot(canvas, fade, fadingAnim, fadingIndex, 1f - t)
            drawLayer(canvas, loaded, currentFrame, t)
        } else {
            drawLayer(canvas, loaded, currentFrame, 1f)
        }
    }

    private fun drawSnapshot(canvas: Canvas, s: PetSprites.Loaded, anim: PetAnimation?, index: Int, alpha: Float) {
        if (anim == null || alpha <= 0f) return
        val cell = anim.cellAt(index) ?: return
        drawBitmap(canvas, s, anim, cell, alpha)
    }

    private fun drawLayer(canvas: Canvas, s: PetSprites.Loaded?, frame: PetPlayer.Frame?, alpha: Float) {
        if (s == null || frame == null || alpha <= 0f) return
        val cell = frame.anim.cellAt(frame.index) ?: return
        drawBitmap(canvas, s, frame.anim, cell, alpha)
    }

    private fun drawBitmap(canvas: Canvas, s: PetSprites.Loaded, anim: PetAnimation, cell: Int, alpha: Float) {
        val sheet = s.sheet(anim) ?: return
        val pack = s.pack
        val m = metrics(pack)
        val r = sheet.perLogical
        val cw = (anim.box.w * r).toInt()
        val ch = (anim.box.h * r).toInt()
        val (col, row) = anim.cellGrid(cell)
        val src = Rect(col * cw, row * ch, (col + 1) * cw, (row + 1) * ch)
        if (src.right > sheet.bitmap.width || src.bottom > sheet.bitmap.height) return
        paint.isFilterBitmap = pack.filterBitmap
        paint.alpha = (alpha.coerceIn(0f, 1f) * 255).roundToInt()
        val dst = RectF(
            m.left + anim.box.x * m.scale,
            m.top + anim.box.y * m.scale,
            m.left + (anim.box.x + anim.box.w) * m.scale,
            m.top + (anim.box.y + anim.box.h) * m.scale,
        )
        canvas.drawBitmap(sheet.bitmap, src, dst, paint)
        paint.alpha = 255
    }

    private fun desiredScale(pack: PetPack): Float {
        val draft = draftDp
        return if (draft != null) {
            pack.screenScale("custom:${draft.roundToInt()}", density)
        } else {
            pack.screenScale(sizeKey, density)
        }
    }

    private fun metrics(pack: PetPack): Metrics {
        val w = width.toFloat()
        val h = height.toFloat()
        if (pickerMode) {
            val side = min(w, h)
            val perchTop = side * PICKER_PERCH_AT
            val perchW = side * PICKER_PERCH_WIDTH
            val perchH = maxOf(Ui.dp(context, 6f).toFloat(), side * 0.07f)
            val scale = pickerScale(pack, side, perchTop)
            val cx = w / 2f
            val left = (cx - ((pack.contentBox.x + pack.contentBox.right) / 2f) * scale).roundToInt().toFloat()
            val top = (perchTop - pack.baseline * scale).roundToInt().toFloat()
            return Metrics(
                scale, left, top, perchTop,
                (w - perchW) / 2f, perchW, perchH,
            )
        }
        val perchH = Ui.dp(context, 6f).toFloat()
        val perchTop = h - Ui.dp(context, 14f)
        var scale = desiredScale(pack)
        val box = pack.unionBox(pack.usedAnimations(skipStates = setOf("roam")))
        val margin = Ui.dp(context, 16f).toFloat()
        val contentCenter = pack.contentBox.x + pack.contentBox.w / 2f
        val roomAbove = (perchTop - Ui.dp(context, 4f)).coerceAtLeast(1f)
        val roomBelow = (h - Ui.dp(context, 4f) - perchTop).coerceAtLeast(0f)
        val leftExtent = (contentCenter - box.x).coerceAtLeast(1f)
        val rightExtent = (box.right - contentCenter).coerceAtLeast(1f)
        val maxHalf = (w / 2f - margin).coerceAtLeast(1f)
        val topExtent = ((pack.baseline - box.y) * scale).coerceAtLeast(1f)
        val bottomExtent = ((box.bottom - pack.baseline).coerceAtLeast(0f) * scale)
        val sideExtent = (maxOf(leftExtent, rightExtent) * scale).coerceAtLeast(1f)
        var fit = minOf(1f, roomAbove / topExtent, maxHalf / sideExtent)
        if (bottomExtent > 0f) fit = minOf(fit, roomBelow / bottomExtent)
        scale *= fit.coerceIn(0f, 1f)
        val left = (w / 2f - (pack.contentBox.x + pack.contentBox.w / 2f) * scale).roundToInt().toFloat()
        val top = (perchTop - pack.baseline * scale).roundToInt().toFloat()
        val perchW = (pack.contentBox.w * scale * 1.6f).coerceIn(
            Ui.dp(context, 48f).toFloat(),
            (w - Ui.dp(context, 32f)).coerceAtLeast(1f),
        )
        return Metrics(scale, left, top, perchTop, (w - perchW) / 2f, perchW, perchH)
    }

    private fun pickerScale(pack: PetPack, side: Float, perchTop: Float): Float {
        val room = (perchTop - Ui.dp(context, 4f)).coerceAtLeast(1f)
        val topExtent = (pack.baseline - pack.contentBox.y).coerceAtLeast(1f)
        val maxW = side * 0.92f
        if (pack.pixelArt) {
            var k = pack.devicePixels(PetSize.MEDIUM, density)
            while (k > 1 && topExtent * k > room) k--
            while (k > 1 && pack.contentBox.w * k > maxW) k--
            val fit = minOf(1f, room / (topExtent * k).coerceAtLeast(1f), maxW / (pack.contentBox.w * k).coerceAtLeast(1f))
            return k * fit
        }
        val s = side * PICKER_BODY_SHARE / pack.contentBox.h
        val fit = minOf(1f, room / (topExtent * s).coerceAtLeast(1f), maxW / (pack.contentBox.w * s).coerceAtLeast(1f))
        return s * fit
    }

    companion object {
        private const val PICKER_PERCH_AT = 0.74f
        private const val PICKER_PERCH_WIDTH = 0.62f
        private const val PICKER_BODY_SHARE = 0.34f

        /** Shared decode workers: picker cells never create their own threads. */
        val WORKER = Executors.newFixedThreadPool(2) { r ->
            Thread(r, "pet-preview").apply { isDaemon = true }
        }
    }
}
