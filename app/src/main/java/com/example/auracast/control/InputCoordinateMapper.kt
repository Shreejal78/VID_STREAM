package com.example.auracast.control

import com.example.auracast.protocol.ControlAction
import com.example.auracast.protocol.ControlCommand
import java.security.MessageDigest

data class ScreenPoint(val x: Float, val y: Float)

object InputCoordinateMapper {
    fun toScreenPoint(
        normalizedX: Float,
        normalizedY: Float,
        screenWidthPx: Int,
        screenHeightPx: Int
    ): ScreenPoint {
        val clampedX = normalizedX.coerceIn(0f, 1f)
        val clampedY = normalizedY.coerceIn(0f, 1f)
        val maxX = (screenWidthPx - 1).coerceAtLeast(1)
        val maxY = (screenHeightPx - 1).coerceAtLeast(1)
        return ScreenPoint(
            x = clampedX * maxX,
            y = clampedY * maxY
        )
    }

    fun computeScrollEndpoints(
        normalizedX: Float,
        normalizedY: Float,
        deltaY: Float,
        screenWidthPx: Int,
        screenHeightPx: Int
    ): Pair<ScreenPoint, ScreenPoint> {
        val start = toScreenPoint(normalizedX, normalizedY, screenWidthPx, screenHeightPx)
        val offsetNormalized = (deltaY * 0.18f).coerceIn(-0.4f, 0.4f)
        val end = toScreenPoint(normalizedX, (normalizedY + offsetNormalized), screenWidthPx, screenHeightPx)
        return start to end
    }

    fun isCommandAuthorized(command: ControlCommand, activeSessionToken: String?): Boolean {
        if (activeSessionToken.isNullOrBlank() || command.sessionToken.isBlank()) return false
        return MessageDigest.isEqual(
            activeSessionToken.toByteArray(),
            command.sessionToken.toByteArray()
        )
    }

    fun isGestureAction(action: ControlAction): Boolean = when (action) {
        ControlAction.TAP,
        ControlAction.LONG_PRESS,
        ControlAction.DRAG,
        ControlAction.SCROLL -> true
        else -> false
    }
}
