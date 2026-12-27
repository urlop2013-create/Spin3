package dev.spinshot.core

/** "Quality" slider: size of saved frames and how hard JPEG and MP4 compress them. */
data class QualityLevel(
    /** Longer edge of a saved 3:4 frame, in pixels. */
    val longSide: Int,
    val jpegQuality: Int,
    /** MP4 bit budget per pixel per video frame. */
    val videoBitsPerPixel: Double,
) {
    val shortSide get() = longSide * 3 / 4
}

/** "Smoothness" slider: how densely frames are taken and played back. */
data class SmoothnessLevel(
    val stepDegrees: Float,
    /** Default frame interval when recording without a gyroscope. */
    val intervalMs: Int,
    val videoFps: Int,
    /** Quiet safety cap; enough for a full 360° turn at [stepDegrees]. */
    val maxFrames: Int,
    /** Longer captures are thinned to this many frames in the video. */
    val maxVideoFrames: Int,
)

data class CaptureSettings(
    val quality: Int = DEFAULT_LEVEL,
    val smoothness: Int = DEFAULT_LEVEL,
    val noGyro: Boolean = false,
    val intervalMs: Int = SMOOTHNESS[DEFAULT_LEVEL].intervalMs,
) {
    val qualityLevel get() = QUALITY[quality]
    val smoothnessLevel get() = SMOOTHNESS[smoothness]

    fun withQuality(level: Int) = copy(quality = level.coerceIn(QUALITY.indices))

    /** Moving this slider also resets the interval to the one matching the new level. */
    fun withSmoothness(level: Int): CaptureSettings {
        val safe = level.coerceIn(SMOOTHNESS.indices)
        return copy(smoothness = safe, intervalMs = SMOOTHNESS[safe].intervalMs)
    }

    /** Guards against stale or damaged stored values. */
    fun sanitized(): CaptureSettings {
        val safeSmoothness = smoothness.coerceIn(SMOOTHNESS.indices)
        return copy(
            quality = quality.coerceIn(QUALITY.indices),
            smoothness = safeSmoothness,
            intervalMs = if (intervalMs in INTERVALS_MS) intervalMs else SMOOTHNESS[safeSmoothness].intervalMs,
        )
    }

    companion object {
        const val DEFAULT_LEVEL = 2

        val QUALITY = listOf(
            QualityLevel(longSide = 720, jpegQuality = 75, videoBitsPerPixel = 0.20),
            QualityLevel(longSide = 960, jpegQuality = 82, videoBitsPerPixel = 0.25),
            QualityLevel(longSide = 1280, jpegQuality = 88, videoBitsPerPixel = 0.30),
            QualityLevel(longSide = 1440, jpegQuality = 92, videoBitsPerPixel = 0.35),
            QualityLevel(longSide = 1600, jpegQuality = 95, videoBitsPerPixel = 0.40),
        )
        val SMOOTHNESS = listOf(
            SmoothnessLevel(4.0f, intervalMs = 300, videoFps = 15, maxFrames = 100, maxVideoFrames = 90),
            SmoothnessLevel(3.0f, intervalMs = 250, videoFps = 18, maxFrames = 130, maxVideoFrames = 120),
            SmoothnessLevel(2.5f, intervalMs = 200, videoFps = 20, maxFrames = 160, maxVideoFrames = 150),
            SmoothnessLevel(2.0f, intervalMs = 150, videoFps = 22, maxFrames = 200, maxVideoFrames = 180),
            SmoothnessLevel(1.5f, intervalMs = 100, videoFps = 24, maxFrames = 250, maxVideoFrames = 200),
        )
        val INTERVALS_MS = listOf(100, 150, 200, 250, 300)
    }
}

/** Target MP4 bit rate. The encoder may still clamp it to what the hardware supports. */
fun videoBitRate(width: Int, height: Int, fps: Int, bitsPerPixel: Double): Int =
    (width.toLong() * height * fps * bitsPerPixel).toLong().coerceIn(3_000_000L, 30_000_000L).toInt()
