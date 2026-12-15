package com.deepy.pet.overlay

import android.animation.Animator
import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import androidx.core.content.ContextCompat
import com.deepy.pet.MainActivity
import com.deepy.pet.data.PetPrefs
import com.deepy.pet.pet.Decision
import com.deepy.pet.pet.Dock
import com.deepy.pet.pet.DropAim
import com.deepy.pet.pet.EdgeSnap
import com.deepy.pet.pet.OverlayMachine
import com.deepy.pet.pet.PetFrames
import com.deepy.pet.pet.PetPlayer
import com.deepy.pet.pet.PetPush
import com.deepy.pet.pet.PetRuntime
import com.deepy.pet.pet.PetSprites
import com.deepy.pet.pet.PetView
import com.deepy.pet.pet.SafeArea
import com.deepy.pet.pet.Side
import com.deepy.pet.pet.TuckRules
import com.deepy.pet.pet.Visibility
import com.deepy.pet.pet.WindowPos
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.random.Random

/** Window type used by every overlay surface; API 26+ uses the typed overlay window. */
@Suppress("DEPRECATION")
private fun overlayType(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    else WindowManager.LayoutParams.TYPE_PHONE

/**
 * Owns the floating pet: loads the pack, drives the visibility rules, draws frames,
 * handles gestures, bubbles, the long-press menu and dragging to hide.
 */
class PetOverlayEngine(private val context: Context) {
    companion object {
        const val TUCK_AFTER_MS = 30_000L
        const val LEAN_DEG = 8f
        const val MENU_MS = 8_000L
        const val TARGET_DP = 56f
        const val TARGET_GAP_DP = 28f
        const val BUBBLE_DP = 250f
    }

    private val main = Handler(Looper.getMainLooper())
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs = PetPrefs(context)
    private var density = context.resources.displayMetrics.density
    private val random = Random.Default
    private val worker = Executors.newSingleThreadExecutor()

    private val sprites = PetSprites(context) { it }
    private val machine = OverlayMachine()
    private var dock = Dock(Side.RIGHT, 0.72f)

    private var loaded: PetSprites.Loaded? = null
    private var loadedKey: String? = null
    private var packGeneration = 0
    private var player = PetPlayer()
    private var runtime: PetRuntime? = null

    private var started = false
    private var evaluating = false
    private var reevaluate = false
    private var isForeground = false
    private var greeted = false
    private var interactive = true

    private var petView: PetView? = null
    private var petParams: WindowManager.LayoutParams? = null
    private var rest = WindowPos(0, 0)
    private var dimmed = false
    private var dimAnim: ValueAnimator? = null

    private var lastActivityAt = 0L
    private var tucked = false
    private var peeking = false
    private var moveAnim: ValueAnimator? = null
    private var peekWait: Runnable? = null
    private var peekBack: Runnable? = null
    private var tickRunnable: Runnable? = null
    private var autoTuckApplied = false
    private var pressed = false
    private var detaching = false
    private var lastArea: SafeArea? = null
    private var lastStateKey: String? = null
    private var lastReactionKey: String? = null
    private var frameRun: Runnable? = null

    private var dragging = false
    private var dragRestStart = WindowPos(0, 0)
    private var dropRest = WindowPos(0, 0)
    private val dropAim = DropAim()
    private var dragArea: SafeArea? = null
    private var dragDx = 0
    private var dragDy = 0
    private var dragAllowLeft = 0
    private var dragAllowRight = 0
    private var dismissTarget: PetDismissTargetView? = null
    private var dismissParams: WindowManager.LayoutParams? = null
    private var targetCenter = WindowPos(0, 0)
    private var bubbleView: PetOverlayBubble? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var bubbleAttached = false
    private var bubbleText: String? = null

    private var menuView: PetMenuView? = null
    private var menuParams: WindowManager.LayoutParams? = null
    private var menuWait: Runnable? = null

    private val listener = object : PetView.Listener {
        override fun onPressStart() = pressStart()
        override fun onPressEnd() = pressEnd()
        override fun onDragStart() = startDrag()
        override fun onDrag(dx: Int, dy: Int) = dragBy(dx, dy)
        override fun onDragEnd(velocityX: Float) = endDrag(velocityX)
        override fun onDragCancel() = cancelDrag()
        override fun onPoke(leftHalf: Boolean, x: Float, y: Float) = poke(leftHalf)
        override fun onTap(leftHalf: Boolean) = tickle()
        override fun onLongPress(rawX: Float?, rawY: Float?) = openMenu()
        override fun onMenuMove(rawX: Float, rawY: Float) {
            menuView?.selectAt(rawX.toInt(), rawY.toInt())
        }
        override fun onMenuEnd(rawX: Float, rawY: Float, cancelled: Boolean) {
            menuView?.endPointer(rawX.toInt(), rawY.toInt(), cancelled)
        }
        override fun onShownChanged(shown: Boolean) {}
        override fun onBlendEnd() {
            main.post { frameTick() }
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            main.post { interactive = isScreenInteractive(); evaluate() }
        }
    }

    fun start() {
        if (started) return
        started = true
        runtime = PetRuntime(context, prefs) { p -> main.post { handlePush(p) } }
        dock = Dock(if (prefs.side == "left") Side.LEFT else Side.RIGHT, prefs.yFraction.coerceIn(0f, 1f))
        autoTuckApplied = prefs.autoTuck
        pressed = false
        lastArea = null
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            ContextCompat.registerReceiver(context, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
        reloadPack()
        evaluate()
    }

    fun refresh() {
        if (!started) {
            start()
            return
        }
        dock = Dock(if (prefs.side == "left") Side.LEFT else Side.RIGHT, prefs.yFraction.coerceIn(0f, 1f))
        val id = prefs.packId
        val key = "$id|${prefs.sizeKey}|$density"
        if (key != loadedKey) {
            runtime?.reloadPack()
            reloadPack()
        } else {
            runtime?.refreshPrefs()
        }
        applyAutoTuckChange()
        evaluate()
    }

    /** Turning auto-tuck off cancels tuck/peek and restores the full dock; turning it on starts fresh. */
    private fun applyAutoTuckChange() {
        val autoNow = prefs.autoTuck
        if (autoNow == autoTuckApplied) return
        autoTuckApplied = autoNow
        if (autoNow) {
            lastActivityAt = SystemClock.uptimeMillis()
            return
        }
        val wasOff = tucked || peeking
        cancelPeek()
        tucked = false
        peeking = false
        petView?.lean = 0f
        if (dragging) return
        if (wasOff) {
            cancelMove()
            if (petView != null) {
                animateRest(dockedRest(dock, safeArea()), 200L) { evaluate() }
            }
        }
    }

    /** Display size, cutout or density changed: rebuild positions without saving a transient state. */
    fun onConfigurationChanged() {
        if (!started) return
        val prevArea = lastArea
        val newDensity = context.resources.displayMetrics.density
        val area = safeArea()
        val densityChanged = newDensity != density
        if (!densityChanged && prevArea == area) return
        density = newDensity
        if (dragging) {
            cancelDrag()
        } else {
            cancelMove()
            cancelPeek()
            dismissMenu(false)
            if (tucked && !prefs.autoTuck) {
                tucked = false
                peeking = false
                petView?.lean = 0f
            }
        }
        if (densityChanged) {
            reloadPack()
            return
        }
        val l = loaded
        val v = petView
        val p = petParams
        if (l != null && v != null && p != null) {
            rest = if (tucked) tuckedRest(dock, area) else dockedRest(dock, area, l)
            applyRest()
            bubbleText?.let { positionBubble(it) }
        }
        evaluate()
    }

    fun setAppForeground(foreground: Boolean) {
        if (foreground == isForeground) {
            evaluate()
            return
        }
        isForeground = foreground
        val now = SystemClock.uptimeMillis()
        machine.onForeground(foreground, now)
        if (!foreground) lastActivityAt = now
        evaluate()
    }

    fun destroy() {
        started = false
        runCatching { context.unregisterReceiver(screenReceiver) }
        main.removeCallbacksAndMessages(null)
        cancelPeek()
        cancelMove()
        detachVisuals()
        loaded?.release()
        loaded = null
        pressed = false
        dragging = false
        dragArea = null
        worker.shutdownNow()
    }

    // ---- pack loading ----------------------------------------------------------------------------

    private fun reloadPack() {
        val id = prefs.packId
        val sizeKey = prefs.sizeKey
        val key = "$id|$sizeKey|$density"
        if (key == loadedKey) return
        loadedKey = key
        machine.hasPet = false
        val gen = ++packGeneration
        if (id == "none") {
            swapLoaded(id, sizeKey, null, gen)
            return
        }
        worker.execute {
            val result = runCatching {
                sprites.load(id, worker) { pack -> pack.screenScale(sizeKey, density) }?.also { it.warmResident() }
            }.getOrNull()
            main.post {
                if (!started || gen != packGeneration) {
                    result?.release()
                    return@post
                }
                swapLoaded(id, sizeKey, result, gen)
            }
        }
    }

    private fun swapLoaded(id: String, sizeKey: String, next: PetSprites.Loaded?, gen: Int) {
        if (gen != packGeneration) {
            next?.release()
            return
        }
        detachVisuals()
        loaded?.release()
        loaded = next
        next?.pack?.reaction("drag")?.let { next.request(it) {} }
        player = PetPlayer()
        lastStateKey = null
        lastReactionKey = null
        machine.hasPet = next != null &&
            id == prefs.packId && sizeKey == prefs.sizeKey
        lastActivityAt = SystemClock.uptimeMillis()
        evaluate()
    }

    // ---- rule evaluation -------------------------------------------------------------------------

    private fun handlePush(push: PetPush) {
        if (!started) return
        val now = SystemClock.uptimeMillis()
        if (push.bubble != null) lastActivityAt = now
        syncMachineClock(now)
        machine.onPush(push, now)
        syncPlayer(now)
        evaluate()
    }

    private fun syncMachineClock(now: Long) {
        machine.enabled = prefs.overlayEnabled
        machine.alwaysShow = prefs.alwaysShow
        machine.canHost = Settings.canDrawOverlays(context)
        machine.phoneTask = false
        machine.dshService = true
        machine.holding = dragging || menuView != null
        val wallRemaining = prefs.hiddenUntil - System.currentTimeMillis()
        machine.snoozedUntil = if (wallRemaining > 0) now + wallRemaining else 0L
        interactive = isScreenInteractive()
        machine.interactive = interactive
    }

    private fun evaluate() {
        if (!started) return
        if (evaluating) {
            reevaluate = true
            return
        }
        evaluating = true
        try {
            val now = SystemClock.uptimeMillis()
            syncMachineClock(now)
            if (machine.appForeground != isForeground) machine.onForeground(isForeground, now)
            val decision = machine.decide(now)
            when (decision.visibility) {
                Visibility.HIDDEN, Visibility.PAUSED -> detachVisuals()
                Visibility.SHOWN -> show(decision, now)
            }
            scheduleNext(decision, now)
        } finally {
            evaluating = false
            if (reevaluate) {
                reevaluate = false
                main.post { evaluate() }
            }
        }
    }

    private fun show(decision: Decision, now: Long) {
        if (petView == null) attachPet(now)
        syncPlayer(now)
        setDimmed(decision.dimmed)
        syncBubble(decision.bubble?.line)
        if (!greeted) {
            greeted = true
            if (!prefs.hasSeenWelcome) runtime?.greet()
        }
        updateTuck(now, decision)
        frameTick()
    }

    private fun scheduleNext(decision: Decision, now: Long) {
        tickRunnable?.let { main.removeCallbacks(it) }
        tickRunnable = null
        val times = ArrayList<Long>()
        decision.wakeAt?.let { times += it }
        val canIdle = TuckRules.canIdleTuck(
            prefs.autoTuck, decision.visibility == Visibility.SHOWN, machine.last?.calm == true,
            pressed, dragging, menuView != null, decision.bubble != null, tucked,
        )
        TuckRules.nextWake(canIdle, lastActivityAt, now)?.let { times += it }
        val next = times.minOrNull() ?: return
        val r = Runnable { evaluate() }
        tickRunnable = r
        main.postDelayed(r, (next - now).coerceAtLeast(0))
    }

    // ---- player ----------------------------------------------------------------------------------

    private fun syncPlayer(now: Long) {
        val l = loaded ?: return
        val p = machine.last ?: return
        val pack = l.pack
        val primary = pack.primary(p.state, p.tier)
        val calmPool = if (p.calm) pack.idlePool else null
        val key = "${p.packId}|${p.state}|${p.tier}|${p.calm}|${p.quiet}"
        if (key != lastStateKey) {
            lastStateKey = key
            player.setState(primary, calmPool, pack.bonusOf(p.state, p.tier), now, pack::playMsOf)
        }
        val reaction = p.reaction
        if (reaction != lastReactionKey) {
            lastReactionKey = reaction
            if (reaction == null) {
                player.endReaction()
            } else {
                val anim = pack.reaction(reaction)
                    ?: (if (p.reactionLoop) pack.reaction("drag") else pack.reaction("tapLeft"))
                    ?: primary
                player.react(anim, p.reactionLoop, now)
            }
        }
    }

    private fun frameTick() {
        frameRun?.let { main.removeCallbacks(it) }
        val v = petView ?: return
        if (!started || petView !== v) return
        val f = player.frame(SystemClock.uptimeMillis()) ?: return
        if (!v.show(f.anim, f.index)) {
            loaded?.request(f.anim) {
                main.post {
                    if (petView === v) frameTick()
                }
            }
            return
        }
        fitFrame()
        val wait = f.nextInMs
        if (wait != null) {
            val r = Runnable { frameTick() }
            frameRun = r
            main.postDelayed(r, wait.coerceAtLeast(16))
        } else {
            frameRun = null
        }
    }

    /** Keeps the window big enough for the current picture while the rest origin stays put. */
    private fun fitFrame() {
        val v = petView ?: return
        val p = petParams ?: return
        val l = loaded ?: return
        val old = v.frame
        val next = l.frames.frameFor(v.shown, dragging, v.fadingFrom)
        if (!v.setFrame(next)) return
        if (dragging) {
            // Recompute the drag from the gesture start with the new frame; never from the last window pos.
            applyDrag(dragDx, dragDy)
            return
        }
        val at = PetFrames.restOf(WindowPos(p.x, p.y), old)
        rest = at
        p.x = at.x + next.left
        p.y = at.y + next.top
        runCatching { wm.updateViewLayout(v, p) }
        if (bubbleView != null) bubbleText?.let { positionBubble(it) }
    }

    // ---- attach / detach -------------------------------------------------------------------------

    private fun attachPet(now: Long) {
        if (petView != null) return
        val l = loaded ?: return
        val v = PetView(context, listener)
        v.setSprites(l)
        v.blends = true
        v.alpha = 1f
        dimmed = false
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            setCanPlayMoveAnimation(false)
        }
        val area = safeArea()
        val home = dockedRest(dock, area, l)
        rest = home
        v.setFrame(l.frames.rest)
        p.x = rest.x + v.frame.left
        p.y = rest.y + v.frame.top
        ensureDismissTarget()
        wm.addView(v, p)
        petView = v
        petParams = p
        tucked = false
        peeking = false
        dragging = false
        dragArea = null
        pressed = false
        lastActivityAt = now
        frameTick()
    }

    private fun detachVisuals() {
        if (detaching) return
        detaching = true
        try {
            val wasDragging = dragging
            dragging = false
            dragArea = null
            dropAim.clear()
            pressed = false
            removeFrameRun()
            cancelMove()
            cancelPeek()
            dismissMenu(false)
            removeDismissTarget()
            disposeDismissTarget()
            removeBubbleView()
            val v = petView
            petView = null
            petParams = null
            v?.let {
                it.animate().cancel()
                runCatching { wm.removeView(it) }
            }
            tucked = false
            peeking = false
            dimmed = false
            dimAnim?.cancel()
            dimAnim = null
            if (wasDragging) runtime?.dragEnd()
        } finally {
            detaching = false
        }
    }

    // ---- dim -------------------------------------------------------------------------------------

    private fun setDimmed(dim: Boolean) {
        if (dim) dismissMenu(false)
        val v = petView ?: return
        if (dim == dimmed) return
        dimmed = dim
        dimAnim?.cancel()
        dimAnim = ValueAnimator.ofFloat(v.alpha, if (dim) OverlayMachine.DIM_ALPHA else 1f).apply {
            duration = 320L
            interpolator = DecelerateInterpolator()
            addUpdateListener { a -> v.alpha = a.animatedValue as Float }
            start()
        }
    }

    // ---- tuck / peek / movement ------------------------------------------------------------------

    private fun tuck() {
        if (!prefs.autoTuck) return
        val v = petView ?: return
        if (tucked) {
            if (!peeking && !pressed) schedulePeek()
            return
        }
        val area = safeArea()
        tucked = true
        peeking = false
        cancelPeek()
        v.lean = if (dock.side == Side.LEFT) -LEAN_DEG else LEAN_DEG
        val target = tuckedRest(dock, area)
        animateRest(target, 280L) {
            if (tucked && prefs.autoTuck && !pressed && !dragging) schedulePeek()
        }
    }

    private fun untuck(snap: Boolean) {
        val wasOff = tucked || peeking
        cancelPeek()
        tucked = false
        peeking = false
        petView?.lean = 0f
        if (!wasOff) return
        lastActivityAt = SystemClock.uptimeMillis()
        val area = safeArea()
        val target = dockedRest(dock, area)
        cancelMove()
        if (snap || petView == null) {
            rest = target
            applyRest()
        } else {
            animateRest(target, 260L) { evaluate() }
        }
    }

    private fun updateTuck(now: Long, decision: Decision) {
        if (!prefs.autoTuck) {
            if (tucked || peeking) untuck(snap = true)
            return
        }
        val calm = machine.last?.calm == true
        val busy = decision.bubble != null || machine.last?.active == true
        if (tucked) {
            if (pressed || dragging) return
            if (menuView != null || busy || !calm) {
                untuck(snap = false)
                return
            }
            if (!peeking) schedulePeek()
            return
        }
        val canIdle = TuckRules.canIdleTuck(
            prefs.autoTuck, true, calm, pressed, dragging, menuView != null, busy, tucked,
        )
        if (!canIdle) return
        if (TuckRules.due(now, lastActivityAt)) tuck()
    }

    private fun schedulePeek() {
        if (!prefs.autoTuck || !tucked || pressed || dragging || menuView != null) return
        if (peekWait != null || peekBack != null || peeking) return
        val delay = 7_000L + random.nextLong(9_000L)
        val r = Runnable { startPeek() }
        peekWait = r
        main.postDelayed(r, delay)
    }

    private fun startPeek() {
        peekWait = null
        val v = petView ?: return
        if (!prefs.autoTuck || !tucked || dragging || pressed || menuView != null) return
        if (machine.last?.state == "sleeping") {
            schedulePeek()
            return
        }
        peeking = true
        v.lean = 0f
        val area = safeArea()
        val home = tuckedRest(dock, area)
        val out = EdgeSnap.peek(home, dock.side, v.pixelWidth)
        animateRest(out, 420L) {
            if (!peeking || !tucked || !prefs.autoTuck || dragging || pressed) return@animateRest
            val back = Runnable {
                if (!peeking || !tucked || !prefs.autoTuck || dragging || pressed) return@Runnable
                peeking = false
                petView?.lean = if (dock.side == Side.LEFT) -LEAN_DEG else LEAN_DEG
                animateRest(tuckedRest(dock, safeArea()), 360L) {
                    if (tucked && prefs.autoTuck && !pressed && !dragging) schedulePeek()
                }
            }
            peekBack = back
            main.postDelayed(back, 1_200L + random.nextLong(1_200L))
        }
    }

    private fun cancelPeek() {
        peekWait?.let { main.removeCallbacks(it) }
        peekWait = null
        peekBack?.let { main.removeCallbacks(it) }
        peekBack = null
        peeking = false
    }

    private fun dockedRest(dock: Dock, area: SafeArea, l: PetSprites.Loaded? = loaded): WindowPos {
        val loadedNow = l ?: return rest
        return EdgeSnap.position(dock, loadedNow.frames.reach, area, marginPx())
    }

    private fun tuckedRest(dock: Dock, area: SafeArea): WindowPos {
        val l = loaded ?: return rest
        return EdgeSnap.tucked(dock, l.frames.rest.width, l.frames.reach, area, marginPx())
    }

    private fun applyRest() {
        val v = petView ?: return
        val p = petParams ?: return
        p.x = rest.x + v.frame.left
        p.y = rest.y + v.frame.top
        runCatching { wm.updateViewLayout(v, p) }
    }

    private fun animateRest(
        target: WindowPos,
        duration: Long,
        onEnd: (() -> Unit)? = null,
    ) {
        cancelMove()
        val v = petView
        val p = petParams
        if (v == null || p == null) {
            rest = target
            onEnd?.invoke()
            return
        }
        val from = WindowPos(rest.x, rest.y)
        moveAnim = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            interpolator = DecelerateInterpolator()
            addUpdateListener { a ->
                val f = a.animatedValue as Float
                rest = WindowPos(
                    from.x + ((target.x - from.x) * f).roundToInt(),
                    from.y + ((target.y - from.y) * f).roundToInt(),
                )
                p.x = rest.x + v.frame.left
                p.y = rest.y + v.frame.top
                runCatching { wm.updateViewLayout(v, p) }
            }
            addListener(object : Animator.AnimatorListener {
                override fun onAnimationStart(animation: Animator) {}
                override fun onAnimationCancel(animation: Animator) {}
                override fun onAnimationRepeat(animation: Animator) {}
                override fun onAnimationEnd(animation: Animator) {
                    if (moveAnim !== animation) return
                    moveAnim = null
                    onEnd?.invoke()
                }
            })
            start()
        }
    }

    private fun cancelMove() {
        val a = moveAnim
        moveAnim = null
        a?.cancel()
    }

    private fun removeFrameRun() {
        frameRun?.let { main.removeCallbacks(it) }
        frameRun = null
    }

    // ---- bubble ----------------------------------------------------------------------------------

    private fun syncBubble(text: String?) {
        if (text == null) {
            removeBubbleView()
            return
        }
        if (bubbleView == null) {
            val v = PetOverlayBubble(context)
            val p = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.START; setCanPlayMoveAnimation(false) }
            bubbleView = v
            bubbleParams = p
            bubbleAttached = false
            bubbleText = text
            if (!positionBubble(text)) {
                bubbleView = null
                bubbleParams = null
                return
            }
            v.alpha = 0f
            v.animate().alpha(1f).setDuration(160L).start()
        } else if (bubbleText != text) {
            bubbleText = text
            positionBubble(text)
        }
    }

    private fun positionBubble(text: String): Boolean {
        val v = bubbleView ?: return false
        val p = bubbleParams ?: return false
        val l = loaded ?: return false
        val pet = petView ?: return false
        val area = safeArea()
        val tailH = (PetOverlayBubble.TAIL_HEIGHT_DP * density).roundToInt()
        val margin = marginPx()
        val gap = (6f * density).toInt()
        val maxCard = (BUBBLE_DP * density).toInt()
            .coerceAtMost((area.screenW - 2 * margin - tailH).coerceAtLeast((120f * density).toInt()))
        val (bw, bh) = v.measureContent(text, maxCard)
        val body = l.frames.rest.at(rest)
        val art = l.frames.art(pet.shown).at(rest)
        val place = EdgeSnap.bubble(
            body, art, dock.side, bw, bh, tailH, area, gap, margin, (16f * density).toInt(),
        )
        v.bind(place.tail, place.tailAt, bw, bh)
        p.x = place.pos.x
        p.y = place.pos.y
        p.width = place.w
        p.height = place.h
        if (!bubbleAttached) {
            bubbleAttached = runCatching { wm.addView(v, p) }.isSuccess
            return bubbleAttached
        }
        runCatching { wm.updateViewLayout(v, p) }
        return true
    }

    private fun removeBubbleView() {
        val v = bubbleView
        if (v != null) {
            v.animate().cancel()
            if (bubbleAttached) runCatching { wm.removeView(v) }
        }
        bubbleView = null
        bubbleParams = null
        bubbleAttached = false
        bubbleText = null
    }

    // ---- menu ------------------------------------------------------------------------------------

    private fun openMenu() {
        val now = SystemClock.uptimeMillis()
        machine.onTouch(now)
        lastActivityAt = now
        untuck(snap = true)
        runtime?.dismissBubble()
        dismissMenu(false)
        val rows = listOf(
            PetMenuView.MenuRow("换宠物", "switch"),
            PetMenuView.MenuRow("藏起来 1 小时", "hide"),
            PetMenuView.MenuRow("宠物设置", "settings"),
        )
        val view = PetMenuView(context, rows) { index ->
            val key = rows.getOrNull(index)?.key
            if (key != null) onMenuChoice(key)
        }
        view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED),
            android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED),
        )
        val p = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START; setCanPlayMoveAnimation(false) }
        positionMenu(view, p)
        if (runCatching { wm.addView(view, p) }.isFailure) return
        menuView = view
        menuParams = p
        val wait = Runnable { dismissMenu() }
        menuWait = wait
        main.postDelayed(wait, MENU_MS)
        evaluate()
    }

    private fun positionMenu(view: PetMenuView, p: WindowManager.LayoutParams) {
        val l = loaded ?: return
        val area = safeArea()
        val margin = marginPx() + (4f * density).toInt()
        val gap = (6f * density).toInt()
        val art = l.frames.art(petView?.shown).at(rest)
        val body = l.frames.rest.at(rest)
        val mw = view.measuredWidth.coerceAtLeast((PetMenuView.WIDTH_DP * density).toInt())
        val mh = view.measuredHeight
        val maxX = (area.screenW - area.right - margin - mw).coerceAtLeast(area.left + margin)
        val x = (body.centerX - mw / 2).coerceIn(area.left + margin, maxX)
        var y = art.top - gap - mh
        if (y < area.top + margin) y = art.bottom + gap
        val maxY = (area.screenH - area.bottom - margin - mh).coerceAtLeast(area.top + margin)
        p.x = x
        p.y = y.coerceIn(area.top + margin, maxY)
    }

    private fun dismissMenu(recheck: Boolean = true) {
        menuWait?.let { main.removeCallbacks(it) }
        menuWait = null
        menuView?.let { runCatching { wm.removeView(it) } }
        menuView = null
        menuParams = null
        if (recheck && started) evaluate()
    }

    private fun onMenuChoice(key: String) {
        dismissMenu(false)
        when (key) {
            "switch" -> openSettings()
            "settings" -> openSettings()
            "hide" -> {
                prefs.hideFor(PetPrefs.HIDE_HOUR_MS)
                val now = SystemClock.uptimeMillis()
                val remaining = prefs.hiddenUntil - System.currentTimeMillis()
                machine.snoozedUntil = if (remaining > 0) now + remaining else 0L
                runtime?.reset()
                detachVisuals()
                evaluate()
            }
        }
    }

    private fun openSettings() {
        val intent = Intent(context, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(MainActivity.EXTRA_SCROLL_TO, "picker")
        }
        runCatching { context.startActivity(intent) }
    }

    // ---- touch actions ---------------------------------------------------------------------------

    private fun markTouched() {
        val now = SystemClock.uptimeMillis()
        machine.onTouch(now)
        lastActivityAt = now
        dismissMenu(false)
    }

    private fun poke(leftHalf: Boolean) {
        markTouched()
        if (tucked) {
            untuck(snap = true)
            evaluate()
            return
        }
        val area = safeArea()
        val target = dockedRest(dock, area)
        if (petView != null && rest != target) {
            rest = target
            applyRest()
        }
        runtime?.tap(leftHalf)
    }

    private fun tickle() {
        markTouched()
        if (tucked) {
            untuck(snap = true)
            evaluate()
            return
        }
        val area = safeArea()
        val target = dockedRest(dock, area)
        if (petView != null && rest != target) {
            rest = target
            applyRest()
        }
        runtime?.tickle()
    }

    // ---- dragging --------------------------------------------------------------------------------

    private fun pressStart() {
        if (detaching) return
        pressed = true
        cancelPeek()
        cancelMove()
        lastActivityAt = SystemClock.uptimeMillis()
    }

    private fun pressEnd() {
        if (detaching) return
        pressed = false
        if (!dragging) lastActivityAt = SystemClock.uptimeMillis()
        evaluate()
    }

    private fun startDrag() {
        if (detaching || dragging) return
        val now = SystemClock.uptimeMillis()
        val v = petView
        val area = safeArea()
        machine.onTouch(now)
        lastActivityAt = now
        cancelMove()
        cancelPeek()
        tucked = false
        peeking = false
        petView?.lean = 0f
        dismissMenu(false)
        dragging = true
        dragArea = area
        dragRestStart = rest
        dragDx = 0
        dragDy = 0
        if (v != null) {
            val at = PetFrames.windowAt(rest, v.frame)
            dragAllowLeft = maxOf(0, area.left - at.x)
            dragAllowRight = maxOf(0, at.x + v.frame.width - (area.screenW - area.right))
        } else {
            dragAllowLeft = 0
            dragAllowRight = 0
        }
        dropRest = rest
        dropAim.begin()
        setDimmed(false)
        showDismissTarget()
        runtime?.dismissBubble()
        runtime?.dragStart()
        evaluate()
    }

    private fun dragBy(dx: Int, dy: Int) {
        if (!dragging) return
        dragDx = dx
        dragDy = dy
        applyDrag(dx, dy)
    }

    private fun applyDrag(dx: Int, dy: Int) {
        val v = petView ?: return
        val p = petParams ?: return
        val area = dragArea ?: safeArea()
        val at = EdgeSnap.carry(dragRestStart, dx, dy, v.frame, area, dragAllowLeft, dragAllowRight)
        if (p.x != at.x || p.y != at.y) {
            p.x = at.x
            p.y = at.y
            runCatching { wm.updateViewLayout(v, p) }
        }
        dragAllowLeft = minOf(dragAllowLeft, maxOf(0, area.left - p.x))
        dragAllowRight = minOf(dragAllowRight, maxOf(0, p.x + v.frame.width - (area.screenW - area.right)))
        rest = PetFrames.restOf(WindowPos(p.x, p.y), v.frame)
        val requested = WindowPos(dragRestStart.x + dx, dragRestStart.y + dy)
        dropRest = EdgeSnap.clampDrag(requested.x, requested.y, v.pixelWidth, v.pixelHeight, area)
        val radius = (TARGET_DP * density).toInt()
        val valid = dismissTarget != null
        dropAim.update(valid, valid && EdgeSnap.overDismiss(dropRest, v.pixelWidth, v.pixelHeight, targetCenter, radius))
        dismissTarget?.armed = dropAim.armed
    }

    private fun endDrag(velocityX: Float) {
        if (detaching || !dragging) return
        dragging = false
        dragArea = null
        removeDismissTarget()
        val hide = dropAim.hidesOnRelease(cancelled = false, targetValid = dismissTarget != null)
        if (hide) {
            dropAim.clear()
            prefs.hideToday()
            runtime?.reset()
            detachVisuals()
            evaluate()
            return
        }
        dropAim.clear()
        val area = safeArea()
        val v = petView
        val l = loaded
        val now = SystemClock.uptimeMillis()
        if (v == null || l == null) {
            runtime?.dragEnd()
            evaluate()
            return
        }
        val newDock = EdgeSnap.dockFor(dropRest, v.pixelWidth, v.reach, area, marginPx(), velocityX)
        dock = newDock
        prefs.side = if (newDock.side == Side.LEFT) "left" else "right"
        prefs.yFraction = newDock.yFraction
        lastActivityAt = now
        val tuckOnDrop = TuckRules.tuckOnDrop(prefs.autoTuck, velocityX)
        if (tuckOnDrop) {
            tucked = true
            peeking = false
            cancelPeek()
            v.lean = if (dock.side == Side.LEFT) -LEAN_DEG else LEAN_DEG
            runtime?.dragEnd()
            animateRest(tuckedRest(dock, area), 220L) {
                if (tucked && prefs.autoTuck && !pressed && !dragging) schedulePeek()
            }
        } else {
            tucked = false
            peeking = false
            cancelPeek()
            v.lean = 0f
            runtime?.dragEnd()
            animateRest(dockedRest(dock, area), 180L) { evaluate() }
        }
        evaluate()
    }

    private fun cancelDrag() {
        if (detaching || !dragging) return
        dragging = false
        dragArea = null
        dropAim.clear()
        removeDismissTarget()
        runtime?.dragEnd()
        lastActivityAt = SystemClock.uptimeMillis()
        val area = safeArea()
        tucked = false
        peeking = false
        cancelPeek()
        petView?.lean = 0f
        cancelMove()
        animateRest(dockedRest(dock, area), 200L) { evaluate() }
        evaluate()
    }

    /** Adds the 「×」 window once, hidden; showing it while dragging must not cost a window transaction. */
    private fun ensureDismissTarget() {
        if (dismissTarget != null) return
        val area = safeArea()
        val size = (TARGET_DP * density).toInt()
        val gap = (TARGET_GAP_DP * density).toInt()
        val center = EdgeSnap.dismissCenter(area, size, gap)
        targetCenter = center
        val view = PetDismissTargetView(context)
        val p = WindowManager.LayoutParams(
            size,
            size,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            setCanPlayMoveAnimation(false)
            x = center.x - size / 2
            y = center.y - size / 2
        }
        view.visibility = View.GONE
        view.alpha = 0f
        if (runCatching { wm.addView(view, p) }.isFailure) return
        dismissTarget = view
        dismissParams = p
    }

    private fun showDismissTarget() {
        ensureDismissTarget()
        val view = dismissTarget ?: return
        val p = dismissParams ?: return
        val area = safeArea()
        val size = (TARGET_DP * density).toInt()
        val gap = (TARGET_GAP_DP * density).toInt()
        val center = EdgeSnap.dismissCenter(area, size, gap)
        targetCenter = center
        val nx = center.x - size / 2
        val ny = center.y - size / 2
        if (p.x != nx || p.y != ny) {
            p.x = nx
            p.y = ny
            runCatching { wm.updateViewLayout(view, p) }
        }
        view.animate().cancel()
        view.armed = false
        view.visibility = View.VISIBLE
        view.alpha = 0f
        view.animate().alpha(1f).setDuration(150L).start()
    }

    private fun removeDismissTarget() {
        dismissTarget?.let {
            it.animate().cancel()
            it.visibility = View.GONE
            it.alpha = 0f
        }

    }

    private fun disposeDismissTarget() {
        dismissTarget?.let {
            it.animate().cancel()
            runCatching { wm.removeView(it) }
        }
        dismissTarget = null
        dismissParams = null
        dropAim.clear()
    }

    // ---- screen geometry -------------------------------------------------------------------------

    private fun marginPx(): Int = (8f * density).toInt()
    private fun hugPx(): Int = (2f * density).toInt()

    private fun safeArea(): SafeArea {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val result = runCatching {
                val metrics = wm.currentWindowMetrics
                val bounds = metrics.bounds
                val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
                )
                SafeArea(
                    bounds.width(), bounds.height(),
                    insets.left, insets.top, insets.right, insets.bottom,
                )
            }.getOrNull()
            if (result != null && result.screenW > 0 && result.screenH > 0) {
                lastArea = result
                return result
            }
        }
        val res = context.resources
        val dm = res.displayMetrics
        val statusId = res.getIdentifier("status_bar_height", "dimen", "android")
        val navId = res.getIdentifier("navigation_bar_height", "dimen", "android")
        val top = if (statusId > 0) res.getDimensionPixelSize(statusId) else (24f * dm.density).toInt()
        val bottom = if (navId > 0) res.getDimensionPixelSize(navId) else (48f * dm.density).toInt()
        return SafeArea(dm.widthPixels, dm.heightPixels, 0, top, 0, bottom).also { lastArea = it }
    }

    private fun isScreenInteractive(): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        val km = context.getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager
        val interactiveNow = pm?.isInteractive ?: true
        val locked = km?.isKeyguardLocked ?: false
        return interactiveNow && !locked
    }
}
