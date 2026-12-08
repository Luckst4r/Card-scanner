package com.luckst4r.cardscanner.scan

import kotlin.math.abs

/**
 * Decides when to take a photo hands-free, for a phone fixed on a scan stand.
 *
 * Feed it a small brightness grid of every camera frame. It fires once each time the
 * picture changes (a new card slides in, or a card is flipped) and then holds still for
 * [settleMillis]. The first steady view is learned as the empty stand, and an empty
 * stand never triggers a capture.
 *
 * Pure Kotlin so it can be unit tested without a camera.
 */
class MotionTrigger(
    var settleMillis: Long = 600,
    private val cooldownMillis: Long = 400,
    /** Mean per-cell change between two frames that counts as movement. */
    private val motionThreshold: Float = 0.025f,
    /** Mean per-cell difference that makes two still scenes "different". */
    private val changeThreshold: Float = 0.05f,
) {
    private var previous: FloatArray? = null
    private var stableSince = 0L
    private var lastCaptured: FloatArray? = null
    private var lastCaptureAt = Long.MIN_VALUE / 2
    var background: FloatArray? = null
        private set

    /** Forget the learned empty stand; the next steady view becomes the new background. */
    fun reset() {
        previous = null
        lastCaptured = null
        background = null
    }

    /** Returns true when a photo should be taken now. */
    fun onFrame(signature: FloatArray, nowMillis: Long): Boolean {
        val prev = previous
        previous = signature
        if (prev == null || prev.size != signature.size || diff(prev, signature) > motionThreshold) {
            stableSince = nowMillis
            return false
        }
        if (nowMillis - stableSince < settleMillis) return false
        if (nowMillis - lastCaptureAt < cooldownMillis) return false

        val last = lastCaptured
        if (last != null && diff(last, signature) < changeThreshold) return false

        val bg = background
        if (bg == null) {
            background = signature
            lastCaptured = signature
            return false
        }
        lastCaptured = signature
        if (diff(bg, signature) < changeThreshold) return false

        lastCaptureAt = nowMillis
        return true
    }

    /** Tell the trigger a manual photo was taken, so it does not take the same scene again. */
    fun onManualCapture(nowMillis: Long) {
        lastCaptured = previous
        lastCaptureAt = nowMillis
    }

    companion object {
        fun diff(a: FloatArray, b: FloatArray): Float {
            var sum = 0f
            for (i in a.indices) sum += abs(a[i] - b[i])
            return sum / a.size
        }

        /**
         * Builds a [grid]x[grid] brightness signature from a camera luma (Y) plane.
         * Values are 0..1 with the frame's mean removed, so auto-exposure drift is ignored.
         */
        fun signature(
            luma: java.nio.ByteBuffer,
            width: Int,
            height: Int,
            rowStride: Int,
            pixelStride: Int = 1,
            grid: Int = 24,
        ): FloatArray {
            val out = FloatArray(grid * grid)
            val step = 4
            for (gy in 0 until grid) {
                val y0 = gy * height / grid
                val y1 = (gy + 1) * height / grid
                for (gx in 0 until grid) {
                    val x0 = gx * width / grid
                    val x1 = (gx + 1) * width / grid
                    var sum = 0L
                    var n = 0
                    var y = y0
                    while (y < y1) {
                        var x = x0
                        while (x < x1) {
                            sum += luma.get(y * rowStride + x * pixelStride).toInt() and 0xFF
                            n++
                            x += step
                        }
                        y += step
                    }
                    out[gy * grid + gx] = if (n == 0) 0f else sum / (n * 255f)
                }
            }
            val mean = out.average().toFloat()
            for (i in out.indices) out[i] -= mean
            return out
        }
    }
}
