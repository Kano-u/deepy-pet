package com.deepy.pet.pet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PetInteractionTest {
    private val area = SafeArea(screenW = 1000, screenH = 2000, left = 40, top = 80, right = 60, bottom = 100)

    @Test fun firstMovePastSlopReportsTotalDisplacement() {
        assertFalse(DragRules.crossedSlop(5f, 3f, 8))
        assertTrue(DragRules.crossedSlop(12f, 5f, 8))
        assertEquals(WindowPos(12, 5), DragRules.offset(112f, 105f, 100f, 100f))
        assertEquals(WindowPos(30, 10), DragRules.offset(130f, 110f, 100f, 100f))
        assertEquals(WindowPos(32, 12), DragRules.offset(132f, 112f, 100f, 100f))
    }

    @Test fun frameRoundTripKeepsRestOrigin() {
        val rest = WindowPos(765, 912)
        val held = FramePx(-8, -42, 92, 158)
        val window = PetFrames.windowAt(rest, held)
        assertEquals(WindowPos(757, 870), window)
        assertEquals(rest, PetFrames.restOf(window, held))
        val restFrame = FramePx(0, 0, 100, 200)
        val back = PetFrames.windowAt(rest, restFrame)
        assertEquals(rest, back)
        assertEquals(rest, PetFrames.restOf(back, restFrame))
    }

    @Test fun safeAreaBoundsUseAllInsets() {
        assertEquals(40, EdgeSnap.minX(area, 0))
        assertEquals(840, EdgeSnap.maxX(area, 100, 0))
        assertEquals(80, EdgeSnap.minY(area, 0))
        assertEquals(1700, EdgeSnap.maxY(area, 200, 0))
    }

    @Test fun dockRoundTripBothSidesAndHeights() {
        val w = 100
        val h = 200
        val margin = 24
        for (side in Side.values()) for (f in listOf(0f, 0.5f, 1f)) {
            val dock = Dock(side, f)
            val at = EdgeSnap.position(dock, w, h, area, margin)
            val back = EdgeSnap.dockFor(at.x, at.y, w, h, area, margin)
            val again = EdgeSnap.position(back, w, h, area, margin)
            assertEquals(side, back.side)
            assertTrue("x ${at.x} vs ${again.x}", kotlin.math.abs(at.x - again.x) <= 1)
            assertTrue("y ${at.y} vs ${again.y}", kotlin.math.abs(at.y - again.y) <= 1)
        }
    }

    @Test fun velocityBoundarySelectsSideAndTucks() {
        val xOnRight = 700
        assertEquals(Side.LEFT, EdgeSnap.sideFor(xOnRight, 100, area, -1200f))
        assertEquals(Side.RIGHT, EdgeSnap.sideFor(xOnRight, 100, area, -1199f))
        assertEquals(Side.RIGHT, EdgeSnap.sideFor(xOnRight, 100, area, 0f))
        assertEquals(Side.RIGHT, EdgeSnap.sideFor(xOnRight, 100, area, 1199f))
        assertEquals(Side.RIGHT, EdgeSnap.sideFor(xOnRight, 100, area, 1200f))
        assertEquals(Side.LEFT, EdgeSnap.sideFor(xOnRight, 100, area, -1200f))

        assertFalse(TuckRules.tuckOnDrop(false, -1200f))
        assertFalse(TuckRules.tuckOnDrop(false, 1200f))
        assertFalse(TuckRules.tuckOnDrop(true, -1199f))
        assertFalse(TuckRules.tuckOnDrop(true, 1199f))
        assertTrue(TuckRules.tuckOnDrop(true, -1200f))
        assertTrue(TuckRules.tuckOnDrop(true, 1200f))
    }

    @Test fun idleTuckDeadlineFiresOnceAndNeverWhenOff() {
        val last = 1_000L
        assertTrue(TuckRules.canIdleTuck(true, true, true, false, false, false, false, false))
        assertEquals(31_000L, TuckRules.nextWake(true, last, 30_999L))
        assertNull(TuckRules.nextWake(true, last, 31_000L))
        assertNull(TuckRules.nextWake(true, last, 61_000L))
        assertTrue(TuckRules.due(31_000L, last))
        assertTrue(TuckRules.due(61_000L, last))

        // After the one tuck, the state no longer asks for an idle deadline.
        assertFalse(TuckRules.canIdleTuck(true, true, true, false, false, false, false, true))
        assertNull(TuckRules.nextWake(false, last, 30_999L))

        // Switch off: no idle action and no stale wake.
        assertFalse(TuckRules.canIdleTuck(false, true, true, false, false, false, false, false))
        assertNull(TuckRules.idleDeadline(false, last))
        assertNull(TuckRules.nextWake(false, last, 30_999L))
    }

    @Test fun idleTuckInterruptedByAnyBlockingState() {
        assertFalse(TuckRules.canIdleTuck(true, true, true, pressed = true, dragging = false, menuOpen = false, bubbleVisible = false, tucked = false))
        assertFalse(TuckRules.canIdleTuck(true, true, true, pressed = false, dragging = true, menuOpen = false, bubbleVisible = false, tucked = false))
        assertFalse(TuckRules.canIdleTuck(true, true, true, pressed = false, dragging = false, menuOpen = true, bubbleVisible = false, tucked = false))
        assertFalse(TuckRules.canIdleTuck(true, true, true, pressed = false, dragging = false, menuOpen = false, bubbleVisible = true, tucked = false))
        assertFalse(TuckRules.canIdleTuck(true, true, calm = false, pressed = false, dragging = false, menuOpen = false, bubbleVisible = false, tucked = false))
        assertFalse(TuckRules.canIdleTuck(true, shown = false, calm = true, pressed = false, dragging = false, menuOpen = false, bubbleVisible = false, tucked = false))
    }

    @Test fun dropAimHidesOnlyOnArmedNormalRelease() {
        val aim = DropAim()
        aim.begin(); aim.update(targetValid = true, overTarget = true)
        assertTrue(aim.hidesOnRelease(cancelled = false, targetValid = true))
        assertFalse(aim.hidesOnRelease(cancelled = true, targetValid = true))
        assertFalse(aim.hidesOnRelease(cancelled = false, targetValid = false))

        aim.begin(); aim.update(true, true); aim.update(true, false)
        assertFalse(aim.hidesOnRelease(false, true))

        // A previous hit must not leak into the next short drag.
        aim.begin(); aim.update(true, false)
        assertFalse(aim.hidesOnRelease(false, true))
    }

    @Test fun displayPolicyHonoursPrefsAndNeverForcesHiddenPet() {
        val machine = OverlayMachine()
        machine.enabled = true
        machine.alwaysShow = true
        machine.canHost = true
        machine.hasPet = true
        machine.interactive = true
        machine.onForeground(false, 1_000L)
        fun push(fade: Boolean = true, quiet: Boolean = false, bubble: PetBubble? = null) = PetPush(
            packId = "deepy-whale", state = PetPack.IDLE, tier = 0, bubble = bubble,
            sessionId = null, host = null, active = false, size = "medium", quiet = quiet, fade = fade,
        )

        machine.onPush(push(fade = true), 1_000L)
        machine.onTouch(1_000L)
        machine.decide(1_000L)
        assertFalse(machine.decide(10_999L).dimmed)
        assertEquals(11_000L, machine.decide(10_999L).wakeAt)
        assertTrue(machine.decide(11_000L).dimmed)

        machine.onPush(push(fade = false), 20_000L)
        assertFalse(machine.decide(40_000L).dimmed)

        val bubble = PetBubble(id = "b1", kind = "done", text = "做完了", title = null, sessionId = null, host = null, untilMs = 30_000L)
        machine.onPush(push(quiet = true, bubble = bubble), 20_000L)
        assertNull(machine.decide(20_000L).bubble)

        machine.onPush(push(), 20_000L)
        machine.snoozedUntil = 50_000L
        assertEquals(Visibility.HIDDEN, machine.decide(20_000L).visibility)

        machine.snoozedUntil = 0L
        machine.onForeground(true, 20_000L)
        assertEquals(Visibility.HIDDEN, machine.decide(20_000L).visibility)

        machine.onForeground(false, 20_000L)
        machine.interactive = false
        assertEquals(Visibility.PAUSED, machine.decide(20_000L).visibility)

        machine.interactive = true
        val shown = machine.decide(20_000L)
        assertEquals(Visibility.SHOWN, shown.visibility)
        assertNotNull(shown)
    }
}
