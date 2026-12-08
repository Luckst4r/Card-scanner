package com.luckst4r.cardscanner.scan

import org.junit.Assert.assertEquals
import org.junit.Test

class MotionTriggerTest {
    private val empty = FloatArray(16) { 0f }
    private val cardA = FloatArray(16) { if (it % 2 == 0) 0.3f else -0.3f }
    private val cardB = FloatArray(16) { if (it < 8) 0.25f else -0.25f }

    /** Shows [sig] steadily for [ms] and counts how many captures fire. */
    private fun MotionTrigger.hold(sig: FloatArray, start: Long, ms: Long): Int {
        var fired = 0
        var t = start
        while (t < start + ms) {
            if (onFrame(sig, t)) fired++
            t += 33
        }
        return fired
    }

    @Test
    fun firesOncePerNewCardAndNeverOnEmptyStand() {
        val trigger = MotionTrigger(settleMillis = 300)
        assertEquals(0, trigger.hold(empty, 0, 1000))     // learns the empty stand
        assertEquals(1, trigger.hold(cardA, 1000, 1500))  // new card -> one photo
        assertEquals(0, trigger.hold(empty, 2500, 1000))  // card removed -> nothing
        assertEquals(1, trigger.hold(cardB, 3500, 1000))  // next card
        assertEquals(1, trigger.hold(cardA, 4500, 1000))  // slid straight over the last one
    }

    @Test
    fun waitsForTheCardToSettle() {
        val trigger = MotionTrigger(settleMillis = 600)
        trigger.hold(empty, 0, 1000)
        assertEquals(0, trigger.hold(cardA, 1000, 500))
        assertEquals(1, trigger.hold(cardA, 1500, 500))
    }
}
