package com.example.auracast.capture

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.Looper
import android.view.Surface
import com.example.auracast.diagnostics.DiagnosticLogStore
import org.webrtc.CapturerObserver
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoFrame

/**
 * WebRTC VideoCapturer backed by Android MediaProjection + VirtualDisplay.
 * Properly registers MediaProjection.Callback for Android 14/15/16 dynamic resize,
 * visibility updates, and system/lock-screen termination recovery.
 */
class AuraCastScreenCapturer(
    private val mediaProjection: MediaProjection,
    private val densityDpi: Int,
    private val logs: DiagnosticLogStore,
    private val onProjectionStopped: () -> Unit,
    private val onDimensionsChanged: (width: Int, height: Int) -> Unit
) : VideoCapturer {

    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var capturerObserver: CapturerObserver? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var surface: Surface? = null

    private var currentWidth: Int = 1080
    private var currentHeight: Int = 1920
    private var currentFps: Int = 30
    @Volatile
    private var isPaused: Boolean = false
    @Volatile
    private var isDisposed: Boolean = false

    private val mainHandler = Handler(Looper.getMainLooper())

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            logs.warn("ScreenCapturer", "MediaProjection stopped by system or status bar chip")
            onProjectionStopped()
        }

        override fun onCapturedContentResize(width: Int, height: Int) {
            if (width <= 0 || height <= 0 || isDisposed) return
            logs.info("ScreenCapturer", "Captured content resized: ${width}x${height}")
            val evenW = width and 1.inv()
            val evenH = height and 1.inv()
            if (evenW != currentWidth || evenH != currentHeight) {
                changeCaptureFormat(evenW, evenH, currentFps)
                onDimensionsChanged(evenW, evenH)
            }
        }

        override fun onCapturedContentVisibilityChanged(isVisible: Boolean) {
            logs.info("ScreenCapturer", "Captured content visibility changed: $isVisible")
        }
    }

    override fun initialize(
        surfaceTextureHelper: SurfaceTextureHelper?,
        applicationContext: Context?,
        capturerObserver: CapturerObserver?
    ) {
        this.surfaceTextureHelper = surfaceTextureHelper
        this.capturerObserver = capturerObserver
    }

    override fun startCapture(width: Int, height: Int, framerate: Int) {
        if (isDisposed) return
        currentWidth = (width.coerceAtLeast(320)) and 1.inv()
        currentHeight = (height.coerceAtLeast(320)) and 1.inv()
        currentFps = framerate.coerceIn(15, 120)

        mediaProjection.registerCallback(projectionCallback, mainHandler)

        val helper = surfaceTextureHelper ?: run {
            logs.error("ScreenCapturer", "SurfaceTextureHelper was null during startCapture")
            capturerObserver?.onCapturerStarted(false)
            return
        }

        helper.setTextureSize(currentWidth, currentHeight)
        surface = Surface(helper.surfaceTexture)
        virtualDisplay = mediaProjection.createVirtualDisplay(
            "AuraCastVirtualDisplay",
            currentWidth,
            currentHeight,
            densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            surface,
            null,
            mainHandler
        )

        helper.startListening { frame: VideoFrame ->
            if (!isPaused && !isDisposed) {
                capturerObserver?.onFrameCaptured(frame)
            }
        }
        capturerObserver?.onCapturerStarted(true)
        logs.info("ScreenCapturer", "VirtualDisplay started at ${currentWidth}x${currentHeight}@${currentFps}fps")
    }

    override fun changeCaptureFormat(width: Int, height: Int, framerate: Int) {
        if (isDisposed) return
        val newW = (width.coerceAtLeast(320)) and 1.inv()
        val newH = (height.coerceAtLeast(320)) and 1.inv()
        val newFps = framerate.coerceIn(15, 120)

        currentWidth = newW
        currentHeight = newH
        currentFps = newFps

        val helper = surfaceTextureHelper ?: return
        val handler = helper.handler
        handler.post {
            if (!isDisposed) {
                helper.setTextureSize(newW, newH)
                virtualDisplay?.resize(newW, newH, densityDpi)
                logs.info("ScreenCapturer", "Resized capture format to ${newW}x${newH}@${newFps}fps")
            }
        }
    }

    fun setPaused(paused: Boolean) {
        isPaused = paused
        logs.info("ScreenCapturer", if (paused) "Video stream paused" else "Video stream resumed")
    }

    override fun stopCapture() {
        val helper = surfaceTextureHelper
        if (helper != null) {
            helper.stopListening()
        }
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { surface?.release() }
        surface = null
        runCatching { mediaProjection.unregisterCallback(projectionCallback) }
        capturerObserver?.onCapturerStopped()
        logs.info("ScreenCapturer", "VirtualDisplay stopped")
    }

    override fun isScreencast(): Boolean = true

    override fun dispose() {
        isDisposed = true
        stopCapture()
    }
}
