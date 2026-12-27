package com.coinfolio.portfolio.ui.kit

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * What a finger moved sideways over a page with a part that stays in sight asks for ([Pin]), without a screen: what
 * follows the part goes with the finger (a part of the way where there is no choice on that side); lifted far or
 * fast enough, the finger steps to the choice on that side, the next when moved left; a choice shown comes in from
 * its side, or is in its place at once with no motion.
 */
class PinTest {
    /** The choices: [at] of [count], and each step asked for. */
    private class Choices(var at: Int, val count: Int) : Sideways {
        val went = ArrayList<Int>()

        override fun has(step: Int) = at + step in 0 until count

        override fun go(step: Int) {
            went += step
            at += step
        }
    }

    private var motion = true

    private fun pin(choices: Choices) = Pin(choices, { 0 }) { motion }

    @Test fun whatFollowsGoesWithTheFinger() {
        val pin = pin(Choices(1, 3))
        pin.dragged(-30f)
        assertEquals(-30f, pin.shift)
        pin.dragged(50f)
        assertEquals(50f, pin.shift)
    }

    @Test fun whereThereIsNoChoiceItGoesAPartOfTheWay() {
        val first = pin(Choices(0, 3))
        first.dragged(80f)
        assertEquals("No choice before the first", 20f, first.shift)
        first.dragged(-80f)
        assertEquals("There is one after it", -80f, first.shift)
        val last = pin(Choices(2, 3))
        last.dragged(-80f)
        assertEquals("No choice after the last", -20f, last.shift)
    }

    @Test fun aFingerLiftedFarStepsToTheChoiceOnThatSide() {
        val choices = Choices(1, 3)
        val pin = pin(choices)
        pin.released(-FAR, 0f)
        assertEquals("Moved left: the next", listOf(1), choices.went)
        pin.released(FAR, 0f)
        assertEquals("Moved right: the one before", listOf(1, -1), choices.went)
    }

    @Test fun aFingerLiftedNearStepsNowhereUnlessItIsFast() {
        // With choices to spare on both sides: a step is refused by the rule alone.
        val choices = Choices(2, 5)
        val pin = pin(choices)
        pin.released(-NEAR, 0f)
        pin.released(NEAR, SLOW)
        assertEquals(emptyList<Int>(), choices.went)
        pin.released(-NEAR, -FAST)
        assertEquals("Flung left: the next", listOf(1), choices.went)
        pin.released(-NEAR, FAST)
        assertEquals("Moving back as it is lifted: nowhere", listOf(1), choices.went)
        pin.released(NEAR, FAST)
        assertEquals("Flung right: the one before", listOf(1, -1), choices.went)
    }

    @Test fun thereIsNoStepPastTheEnds() {
        val choices = Choices(0, 2)
        val pin = pin(choices)
        pin.released(FAR, FAST)
        assertEquals(emptyList<Int>(), choices.went)
        pin.released(-FAR, -FAST)
        pin.released(-FAR, -FAST)
        assertEquals("One step to the last, none past it", listOf(1), choices.went)
    }

    @Test fun aChoiceShownComesInFromItsSide() {
        val pin = pin(Choices(1, 3))
        pin.entered(1)
        assertEquals("The next from the right", ENTER, pin.shift)
        pin.entered(-2)
        assertEquals("One before from the left, however far it is", -ENTER, pin.shift)
    }

    @Test fun withNoMotionNothingMovesByItself() {
        motion = false
        val pin = pin(Choices(1, 3))
        pin.entered(1)
        assertEquals("In its place at once", 0f, pin.shift)
        pin.dragged(-30f)
        assertEquals("A finger still moves it", -30f, pin.shift)
        pin.dropped()
        assertEquals("And it is back at once", 0f, pin.shift)
    }

    @Test fun itIsFainterTheFurtherItIsFromItsPlace() {
        val pin = pin(Choices(1, 3))
        assertEquals(1f, pin.opacity)
        pin.dragged(-80f)
        assertEquals(.65f, pin.opacity, .001f)
        pin.dragged(400f)
        assertEquals("No fainter than this", .3f, pin.opacity, .001f)
    }

    private fun assertEquals(expected: Float, actual: Float) = assertEquals(expected, actual, 0f)

    private fun assertEquals(message: String, expected: Float, actual: Float) =
        assertEquals(message, expected, actual, 0f)

    private companion object {
        // In dp, a pixel each: nothing is drawn here.
        const val FAR = 73f
        const val NEAR = 40f
        const val FAST = 501f
        const val SLOW = 400f
        const val ENTER = 40f
    }
}
