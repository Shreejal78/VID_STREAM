package com.example.auracast.control

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.auracast.protocol.ControlAction
import com.example.auracast.protocol.ControlCommand
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Authorized AccessibilityService for remote touch gestures, system navigation,
 * focused-field text entry, and user-consented clipboard synchronization.
 *
 * Security rule: Never executes any command unless the active authenticated sessionToken matches.
 */
class AuraCastAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        _isConnected.value = false
        super.onDestroy()
    }

    fun executeCommand(
        command: ControlCommand,
        clipboardConsentGranted: Boolean
    ): Boolean {
        val (width, height) = currentScreenBounds()
        return when (command.action) {
            ControlAction.TAP -> {
                val p = InputCoordinateMapper.toScreenPoint(command.normalizedX, command.normalizedY, width, height)
                dispatchStroke(p.x, p.y, p.x, p.y, durationMs = 55L)
            }
            ControlAction.LONG_PRESS -> {
                val p = InputCoordinateMapper.toScreenPoint(command.normalizedX, command.normalizedY, width, height)
                dispatchStroke(p.x, p.y, p.x, p.y, durationMs = command.durationMs.coerceIn(550L, 1500L))
            }
            ControlAction.DRAG -> {
                val start = InputCoordinateMapper.toScreenPoint(command.normalizedX, command.normalizedY, width, height)
                val end = InputCoordinateMapper.toScreenPoint(command.endNormalizedX, command.endNormalizedY, width, height)
                dispatchStroke(start.x, start.y, end.x, end.y, durationMs = command.durationMs.coerceIn(120L, 1200L))
            }
            ControlAction.SCROLL -> {
                val (start, end) = InputCoordinateMapper.computeScrollEndpoints(
                    command.normalizedX, command.normalizedY, command.deltaY, width, height
                )
                dispatchStroke(start.x, start.y, end.x, end.y, durationMs = 180L)
            }
            ControlAction.NAV_BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
            ControlAction.NAV_HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
            ControlAction.NAV_RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
            ControlAction.TEXT_INPUT -> {
                val text = command.text ?: return false
                val focused = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
                }
                focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
            }
            ControlAction.CLIPBOARD_SYNC -> {
                if (!clipboardConsentGranted) return false
                val text = command.text ?: return false
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return false
                cm.setPrimaryClip(ClipData.newPlainText("AuraCast Clipboard", text))
                true
            }
        }
    }

    private fun dispatchStroke(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long
    ): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            if (startX != endX || startY != endY) {
                lineTo(endX, endY)
            }
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    private fun currentScreenBounds(): Pair<Int, Int> {
        val wm = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        if (wm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.maximumWindowMetrics.bounds
            return bounds.width() to bounds.height()
        }
        val dm = resources.displayMetrics
        return dm.widthPixels to dm.heightPixels
    }

    companion object {
        @Volatile
        private var instance: AuraCastAccessibilityService? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        fun dispatchAuthorized(
            command: ControlCommand,
            activeSessionToken: String?,
            clipboardConsentGranted: Boolean
        ): Boolean {
            if (!InputCoordinateMapper.isCommandAuthorized(command, activeSessionToken)) {
                return false
            }
            return instance?.executeCommand(command, clipboardConsentGranted) ?: false
        }
    }
}
