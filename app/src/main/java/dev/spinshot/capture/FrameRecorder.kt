package dev.spinshot.capture

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import dev.spinshot.core.CaptureMode
import dev.spinshot.core.CaptureSettings
import dev.spinshot.core.FrameGate
import dev.spinshot.data.CaptureRepository
import dev.spinshot.data.CaptureWriter
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import kotlin.math.max
import kotlin.math.min

sealed interface RecordingEvent {
    data class Progress(val frames: Int, val maxFrames: Int, val sweepDegrees: Float) : RecordingEvent
    data class Saved(val id: String) : RecordingEvent
    data object TooShort : RecordingEvent
    data object Failed : RecordingEvent
}

/**
 * All recording state is confined to [worker], which is also the analyzer's executor,
 * so start, stop and frame handling can never overlap.
 */
class FrameRecorder(
    private val repository: CaptureRepository,
    private val worker: ExecutorService,
    private val main: Executor,
    private val yaw: () -> Float,
    private val onEvent: (RecordingEvent) -> Unit,
) : ImageAnalysis.Analyzer {

    private class Session(
        val writer: CaptureWriter,
        val gate: FrameGate,
        val longSide: Int,
        val jpegQuality: Int,
    )

    private var session: Session? = null

    fun start(mode: CaptureMode, settings: CaptureSettings) = worker.execute {
        if (session != null) return@execute
        try {
            val gate = FrameGate(
                mode,
                stepDegrees = settings.smoothnessLevel.stepDegrees,
                timeIntervalMs = settings.intervalMs.toLong(),
                maxFrames = settings.smoothnessLevel.maxFrames,
            )
            session = Session(
                repository.newCapture(mode, settings),
                gate,
                settings.qualityLevel.longSide,
                settings.qualityLevel.jpegQuality,
            )
        } catch (e: Exception) {
            Log.e(TAG, "Cannot start recording", e)
            emit(RecordingEvent.Failed)
        }
    }

    fun stop() = worker.execute { finish() }

    override fun analyze(image: ImageProxy) {
        image.use {
            val current = session ?: return
            val now = SystemClock.elapsedRealtime()
            val angle = yaw()
            if (current.gate.isExpired(now)) {
                finish()
                return
            }
            if (!current.gate.offer(now, angle)) return
            try {
                val frame = upright(it, current.longSide)
                current.writer.addFrame(now, angle, frame.width, frame.height) { out ->
                    check(frame.compress(Bitmap.CompressFormat.JPEG, current.jpegQuality, out))
                }
                frame.recycle()
                emit(RecordingEvent.Progress(current.gate.count, current.gate.maxFrames, current.gate.sweepDegrees))
                if (current.gate.isFull) finish()
            } catch (e: Exception) {
                Log.e(TAG, "Cannot save frame", e)
                current.writer.abort()
                session = null
                emit(RecordingEvent.Failed)
            }
        }
    }

    /**
     * Cuts out the area shown in the preview (the shared ViewPort), rotates it upright and
     * shrinks it to [longSide]; never upscales.
     */
    private fun upright(image: ImageProxy, longSide: Int): Bitmap {
        val source = image.toBitmap()
        val degrees = image.imageInfo.rotationDegrees
        // toBitmap() returns the whole buffer, so the crop has to be applied here.
        val crop = image.cropRect
        val scale = min(1f, longSide.toFloat() / max(crop.width(), crop.height()))
        val whole = crop.width() == source.width && crop.height() == source.height
        if (degrees == 0 && scale == 1f && whole) return source
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postRotate(degrees.toFloat())
        }
        val result = Bitmap.createBitmap(source, crop.left, crop.top, crop.width(), crop.height(), matrix, true)
        if (result !== source) source.recycle()
        return result
    }

    private fun finish() {
        val current = session ?: return
        session = null
        try {
            val id = current.writer.finish(current.gate.sweepDegrees)
            emit(if (id == null) RecordingEvent.TooShort else RecordingEvent.Saved(id))
        } catch (e: Exception) {
            Log.e(TAG, "Cannot finalize recording", e)
            current.writer.abort()
            emit(RecordingEvent.Failed)
        }
    }

    private fun emit(event: RecordingEvent) = main.execute { onEvent(event) }

    private companion object {
        const val TAG = "FrameRecorder"
    }
}
