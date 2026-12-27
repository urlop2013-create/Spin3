package dev.spinshot.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import kotlin.math.cos
import kotlin.math.sin

class CoreTest {
    /** Device held upright (tilted 90° about X), then turned about the world's vertical axis. */
    private fun upright(yawDegrees: Double): FloatArray {
        val a = Math.toRadians(yawDegrees)
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        return floatArrayOf(c, 0f, s, s, 0f, -c, 0f, 1f, 0f)
    }

    @Test
    fun yawAccumulatesPastFullTurnWithUprightPhone() {
        val integrator = YawIntegrator()
        for (angle in 0..450 step 5) integrator.update(upright(angle.toDouble()))
        assertEquals(450f, integrator.degrees, 0.1f)
    }

    @Test
    fun yawIsNegativeWhenTurningClockwise() {
        val integrator = YawIntegrator()
        for (angle in 0 downTo -90 step 3) integrator.update(upright(angle.toDouble()))
        assertEquals(-90f, integrator.degrees, 0.1f)
    }

    @Test
    fun rotationGateIgnoresJitterAndBacktracking() {
        val gate = FrameGate(CaptureMode.ROTATION, stepDegrees = 2f, minIntervalMs = 0)
        assertTrue(gate.offer(0, 0f))
        assertFalse(gate.offer(10, 1f))
        assertTrue(gate.offer(20, -2f)) // first movement fixes the direction
        assertFalse(gate.offer(30, 0f)) // going back
        assertFalse(gate.offer(40, -3f))
        assertTrue(gate.offer(50, -4f))
        assertEquals(3, gate.count)
        assertEquals(-4f, gate.sweepDegrees, 0.001f)
    }

    @Test
    fun timeGateUsesIntervalAndStopsAtMaximum() {
        val gate = FrameGate(CaptureMode.TIME, timeIntervalMs = 100, maxFrames = 2)
        assertTrue(gate.offer(0, 0f))
        assertFalse(gate.offer(99, 0f))
        assertTrue(gate.offer(100, 0f))
        assertTrue(gate.isFull)
        assertFalse(gate.offer(500, 0f))
    }

    @Test
    fun recordingIsNotCutByAngleOnlyByTheFrameCap() {
        val gate = FrameGate(CaptureMode.ROTATION, stepDegrees = 4f, maxFrames = 150)
        var i = 0
        while (!gate.isFull) {
            gate.offer(i * 100L, i * 4f)
            i++
        }
        assertEquals(150, gate.count)
        assertEquals(596f, gate.sweepDegrees, 0.001f)
    }

    @Test
    fun forgottenRecordingExpires() {
        val gate = FrameGate(CaptureMode.ROTATION, maxDurationMs = 1000)
        assertFalse(gate.isExpired(5000)) // nothing recorded yet
        gate.offer(5000, 0f)
        assertFalse(gate.isExpired(5999))
        assertTrue(gate.isExpired(6000))
        assertFalse(gate.offer(6000, 10f))
    }

    @Test
    fun qualitySliderRaisesResolutionJpegAndBitRate() {
        assertEquals(5, CaptureSettings.QUALITY.size)
        for ((low, high) in CaptureSettings.QUALITY.zipWithNext()) {
            assertTrue(low.longSide < high.longSide)
            assertTrue(low.jpegQuality < high.jpegQuality)
            assertTrue(low.videoBitsPerPixel < high.videoBitsPerPixel)
        }
    }

    @Test
    fun smoothnessSliderTakesMoreFramesAndPlaysThemFaster() {
        val levels = CaptureSettings.SMOOTHNESS
        assertEquals(5, levels.size)
        for ((low, high) in levels.zipWithNext()) {
            assertTrue(low.stepDegrees > high.stepDegrees)
            assertTrue(low.intervalMs > high.intervalMs)
            assertTrue(low.videoFps < high.videoFps)
            assertTrue(low.maxFrames < high.maxFrames)
            assertTrue(low.maxVideoFrames < high.maxVideoFrames)
        }
        assertTrue(levels.all { it.videoFps in 15..24 && it.maxFrames >= 360 / it.stepDegrees + 1 })
        assertTrue(CaptureSettings.INTERVALS_MS.all { it in 100..300 })
    }

    @Test
    fun slidersAreIndependentAndBadValuesAreRejected() {
        val settings = CaptureSettings().withSmoothness(4).withQuality(0)
        assertEquals(0, settings.quality)
        assertEquals(4, settings.smoothness)
        assertEquals(100, settings.intervalMs)
        val fixed = CaptureSettings(quality = -3, smoothness = 99, intervalMs = 500).sanitized()
        assertEquals(0, fixed.quality)
        assertEquals(4, fixed.smoothness)
        assertEquals(100, fixed.intervalMs)
    }

    @Test
    fun videoBitRateIsHigherThanBeforeAndCapped() {
        // Version 1.1 used 0.14 bits per pixel: about 4.1 Mbit/s for this size at 24 fps.
        assertTrue(videoBitRate(960, 1280, 24, 0.30) > 8_000_000)
        assertEquals(30_000_000, videoBitRate(4000, 4000, 24, 0.40))
        assertEquals(3_000_000, videoBitRate(160, 160, 15, 0.20))
    }

    @Test
    fun exportLoopsForwardAndBackWithoutRepeatingEnds() {
        val plan = ExportPlanner.plan(4, fps = 20, maxUnique = 150, minSeconds = 0)
        assertEquals(listOf(0, 1, 2, 3, 2, 1), plan.sequence)
        assertEquals(listOf(0, 1), ExportPlanner.plan(2, 20, 150, minSeconds = 0).sequence)
    }

    @Test
    fun exportLengthIsBoundedForAnyCapture() {
        for (level in CaptureSettings.SMOOTHNESS) {
            for (count in 1..level.maxFrames) {
                val plan = ExportPlanner.plan(count, level.videoFps, level.maxVideoFrames)
                assertEquals(level.videoFps, plan.fps)
                assertTrue(plan.sequence.size >= 6 * plan.fps)
                assertTrue(plan.sequence.size <= 2 * level.maxVideoFrames)
                assertTrue(plan.sequence.all { it in 0 until count })
                assertTrue(count - 1 in plan.sequence)
            }
        }
    }

    @Test
    fun exportSizesAreAlignedAndNeverUpscaled() {
        assertEquals(VideoSize(1200, 1600), ExportPlanner.sizes(1200, 1600).first())
        assertEquals(listOf(VideoSize(528, 720), VideoSize(480, 640)), ExportPlanner.sizes(540, 720))
    }

    @Test
    fun yuvConversionHandlesPlanarAndPaddedSemiPlanarLayouts() {
        val red = IntArray(4) { 0xffff0000.toInt() }
        val y = ByteBuffer.allocate(16)
        val u = ByteBuffer.allocate(4)
        val v = ByteBuffer.allocate(4)
        argbToYuv420(red, 2, 2, YuvPlane(y, 8, 1), YuvPlane(u, 4, 1), YuvPlane(v, 4, 1))
        assertEquals(82, y.get(0).toInt() and 0xff)
        assertEquals(82, y.get(9).toInt() and 0xff) // second row honours the stride
        assertEquals(0, y.get(2).toInt()) // padding stays untouched
        assertEquals(90, u.get(0).toInt() and 0xff)
        assertEquals(240, v.get(0).toInt() and 0xff)

        val interleaved = ByteBuffer.allocate(8)
        val white = IntArray(8) { -1 }
        argbToYuv420(
            white, 4, 2,
            YuvPlane(ByteBuffer.allocate(8), 4, 1),
            YuvPlane(interleaved, 4, 2),
            YuvPlane((interleaved.duplicate().position(1) as ByteBuffer).slice(), 4, 2),
        )
        assertTrue((0 until 4).all { interleaved.get(it).toInt() and 0xff == 128 })
    }

    @Test
    fun fullWidthSwipeCoversWholeSequence() {
        assertEquals(-59f, Scrubbing.framesPerPixel(60, 1000, 90f, false) * 1000, 0.01f)
        assertEquals(59f, Scrubbing.framesPerPixel(60, 1000, -90f, false) * 1000, 0.01f)
        assertEquals(59f, Scrubbing.framesPerPixel(60, 1000, 90f, true) * 1000, 0.01f)
        assertEquals(0f, Scrubbing.framesPerPixel(1, 1000, 90f, false), 0f)
    }

    @Test
    fun decodeScaleRespectsMemoryBudget() {
        assertEquals(1f, Scrubbing.decodeScale(960, 1280, 10, 100_000_000), 0f)
        val scale = Scrubbing.decodeScale(960, 1280, 90, 50_000_000)
        assertTrue(960 * scale * 1280 * scale * 2 * 90 <= 50_000_000 * 1.001)
    }
}
