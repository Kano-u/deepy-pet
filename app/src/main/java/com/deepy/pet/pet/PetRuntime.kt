package com.deepy.pet.pet

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.deepy.pet.data.PetLibrary
import com.deepy.pet.data.PetPrefs
import kotlin.random.Random

/**
 * Standalone host for the pet pack: keeps the state machine in one calm place and
 * turns user actions into reactions and speech. Pack animations stay as authored.
 */
class PetRuntime(
    context: Context,
    private val prefs: PetPrefs,
    private val emit: (PetPush) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val appContext = context.applicationContext
    private val random = Random.Default
    private var pack: PetPack? = null
    private var state = PetPack.IDLE
    private var calmAt = SystemClock.uptimeMillis()
    private var lastLeft = true
    private var bubble: SpeechSlot? = null
    private var reactionKey: String? = null
    private var reactionLoop = false
    private var reactionSeq = 0

    private val bubbleOff = Runnable { clearBubble() }
    private val reactionOff = Runnable {
        reactionKey = null
        reactionLoop = false
        publish(null, false)
    }

    init {
        reloadPack()
    }

    /** Re-publishes the current state after a display-only pref changed (no reset, no re-decode). */
    internal fun refreshPrefs() {
        if (prefs.quiet && bubble != null) {
            main.removeCallbacks(bubbleOff)
            bubble = null
        }
        publish(reactionKey, reactionLoop)
    }

    fun reloadPack() {
        val id = prefs.packId
        pack = if (id == "none") null else runCatching { PetLibrary.load(appContext, id) }.getOrNull()
        if (pack == null) {
            state = PetPack.IDLE
            clearBubble()
            clearReaction()
        }
        publish(reactionKey, reactionLoop)
    }

    fun currentPack(): PetPack? = pack

    fun setState(next: String) {
        if (next == state) return
        state = next
        calmAt = SystemClock.uptimeMillis()
        // A state change ends a speech bubble and any one-off reaction; drag loops survive.
        if (state != PetPack.IDLE) clearBubble()
        if (reactionKey != null && !reactionLoop) {
            main.removeCallbacks(reactionOff)
            reactionKey = null
        }
        publish(reactionKey, reactionLoop)
    }

    fun touch() {
        // Waking from a dimmed calm state is decided by the engine; no animation needed here.
        publish(reactionKey, reactionLoop)
    }

    fun greet() {
        if (!prefs.hasSeenWelcome) {
            prefs.hasSeenWelcome = true
            bubble("你好呀～我是小鲸鱼！", 3_400)
        } else if (bubble == null) {
            bubble("我来啦～", 2_400)
        }
    }

    fun tap(left: Boolean) {
        lastLeft = left
        val kind = if (left) "tapLeft" else "tapRight"
        val anim = pack?.reaction(kind) ?: pack?.reaction(if (left) "tapRight" else "tapLeft")
        if (anim != null) {
            playReaction(kindFor(anim, kind), anim, false, anim.totalMs)
            if (bubble == null && random.nextFloat() < 0.45f) {
                bubble(
                    when (random.nextInt(3)) {
                        0 -> if (left) "左边也摸摸～" else "右边也要～"
                        1 -> "好舒服～"
                        else -> "嘿嘿～"
                    },
                    (anim.totalMs + 1_400L).coerceIn(2_000L, 4_200L),
                )
            }
        } else {
            bubble("我在这儿呢～", 2_200)
        }
    }

    fun tickle() {
        val anim = pack?.reaction("tickle") ?: pack?.reaction("tapRight") ?: pack?.reaction("tapLeft")
        if (anim != null) {
            val loops = anim.loop
            val ms = if (loops) 2 * anim.totalMs else anim.totalMs
            playReaction(kindFor(anim, "tickle"), anim, loops, ms)
            bubble("咯咯～好痒！", 2_200)
        } else {
            bubble("咯咯～", 2_000)
        }
    }

    fun dragStart() {
        val anim = pack?.reaction("drag") ?: return
        playReaction("drag", anim, true, 0)
    }

    fun dragEnd() {
        if (reactionKey == "drag") {
            main.removeCallbacks(reactionOff)
            reactionKey = null
            reactionLoop = false
            publish(null, false)
        }
    }

    fun showMenuBubble() {
        if (bubble == null) bubble("想要什么呀？", 2_800)
    }

    fun reset() {
        clearBubble()
        clearReaction()
        state = PetPack.IDLE
        publish(null, false)
    }

    fun dismissBubble() {
        if (bubble != null) clearBubble()
    }

    private fun kindFor(anim: PetAnimation, fallback: String): String {
        val reactions = pack?.reactions ?: return fallback
        return reactions.entries.firstOrNull { it.value.contains(anim.name) }?.key ?: fallback
    }

    private fun playReaction(key: String, anim: PetAnimation, loop: Boolean, ms: Long) {
        reactionSeq++
        reactionKey = key
        reactionLoop = loop
        main.removeCallbacks(reactionOff)
        if (ms > 0) main.postDelayed(reactionOff, ms + 40)
        publish(reactionKey, reactionLoop)
    }

    private fun clearReaction() {
        main.removeCallbacks(reactionOff)
        reactionKey = null
        reactionLoop = false
    }

    private fun bubble(text: String, ttlMs: Long) {
        if (prefs.quiet) return
        val now = SystemClock.uptimeMillis()
        val ttl = ttlMs.coerceIn(1_800L, 5_000L)
        val slot = SpeechSlot(text, now, now + ttl, now + ttl)
        main.removeCallbacks(bubbleOff)
        bubble = slot
        // A speech bubble is more important than a small reaction; publish together.
        publish(reactionKey, reactionLoop)
        main.postDelayed(bubbleOff, ttl + 80)
    }

    private fun clearBubble() {
        main.removeCallbacks(bubbleOff)
        if (bubble == null) return
        bubble = null
        publish(reactionKey, reactionLoop)
    }

    private fun publish(reaction: String?, loop: Boolean) {
        val p = pack
        val now = SystemClock.uptimeMillis()
        val visibleBubble = bubble?.takeIf { now < it.showUntil }
        val active = state in PetPack.BUSY || visibleBubble != null || reaction != null
        emit(
            PetPush(
                packId = if (p != null) prefs.packId else null,
                state = state,
                tier = 0,
                bubble = visibleBubble?.let {
                    PetBubble(
                        id = "local-${it.shownAt}",
                        kind = "speech",
                        text = it.text,
                        title = null,
                        sessionId = null,
                        host = null,
                        untilMs = it.showUntil,
                    )
                },
                sessionId = null,
                host = null,
                active = active,
                size = prefs.sizeKey,
                quiet = prefs.quiet,
                reduceMotion = false,
                canStop = false,
                hosts = emptyList(),
                fade = prefs.fade,
                alertSound = false,
                alertHaptics = false,
                reaction = reaction,
                reactionLoop = loop,
            ),
        )
    }
}

/** A speech bubble with a fixed lifetime on screen. */
class SpeechSlot(
    val text: String,
    val shownAt: Long,
    val showUntil: Long,
    val wakeAt: Long,
) {
    /** Remaining milliseconds, for scheduling the next machine tick. */
    fun remaining(now: Long): Long = (showUntil - now).coerceAtLeast(0)
}
