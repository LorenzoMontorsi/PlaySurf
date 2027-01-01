package io.github.lorenzomontorsi.playsurf.controller

import com.armsx3.core.ARMSX3
import com.armsx3.core.Digital1
import com.armsx3.core.Digital2
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Player 1: the on-screen controls and a physical gamepad, merged, and sent to the core's
 * virtual DualShock 3 on port 0 after every change.
 */
class PadState {
    private class Sticks {
        var lx = 0f; var ly = 0f; var rx = 0f; var ry = 0f
        var lt = 0f; var rt = 0f
    }

    private var touchButtons = 0
    private val touch = Sticks()
    private var physButtons = 0
    private val phys = Sticks()

    fun setTouchButton(bit: Int, down: Boolean) {
        val n = if (down) touchButtons or bit else touchButtons and bit.inv()
        if (n != touchButtons) { touchButtons = n; push() }
    }

    fun setTouchStick(right: Boolean, x: Float, y: Float) {
        if (right) { touch.rx = x; touch.ry = y } else { touch.lx = x; touch.ly = y }
        push()
    }

    fun setPhysicalButton(bit: Int, down: Boolean) {
        val n = if (down) physButtons or bit else physButtons and bit.inv()
        if (n != physButtons) { physButtons = n; push() }
    }

    fun setPhysicalAxes(lx: Float, ly: Float, rx: Float, ry: Float, lt: Float, rt: Float, hatX: Float, hatY: Float) {
        phys.lx = lx; phys.ly = ly; phys.rx = rx; phys.ry = ry; phys.lt = lt; phys.rt = rt
        var b = physButtons and (XButton.DPAD_UP or XButton.DPAD_DOWN or XButton.DPAD_LEFT or XButton.DPAD_RIGHT).inv()
        if (hatY < -0.5f) b = b or XButton.DPAD_UP
        if (hatY > 0.5f) b = b or XButton.DPAD_DOWN
        if (hatX < -0.5f) b = b or XButton.DPAD_LEFT
        if (hatX > 0.5f) b = b or XButton.DPAD_RIGHT
        physButtons = b
        push()
    }

    fun reset() {
        touchButtons = 0
        touch.lx = 0f; touch.ly = 0f; touch.rx = 0f; touch.ry = 0f
        push()
    }

    private fun pick(a: Float, b: Float) = if (abs(a) >= abs(b)) a else b

    fun push() {
        val b = touchButtons or physButtons
        val lt = if (b and XButton.LT != 0) 1f else phys.lt
        val rt = if (b and XButton.RT != 0) 1f else phys.rt

        var d1 = 0
        if (b and XButton.BACK != 0) d1 = d1 or Digital1.SELECT
        if (b and XButton.LEFT_THUMB != 0) d1 = d1 or Digital1.L3
        if (b and XButton.RIGHT_THUMB != 0) d1 = d1 or Digital1.R3
        if (b and XButton.START != 0) d1 = d1 or Digital1.START
        if (b and XButton.DPAD_UP != 0) d1 = d1 or Digital1.UP
        if (b and XButton.DPAD_RIGHT != 0) d1 = d1 or Digital1.RIGHT
        if (b and XButton.DPAD_DOWN != 0) d1 = d1 or Digital1.DOWN
        if (b and XButton.DPAD_LEFT != 0) d1 = d1 or Digital1.LEFT
        if (b and XButton.GUIDE != 0) d1 = d1 or Digital1.PS

        var d2 = 0
        if (lt > 0.5f) d2 = d2 or Digital2.L2
        if (rt > 0.5f) d2 = d2 or Digital2.R2
        if (b and XButton.LEFT_SHOULDER != 0) d2 = d2 or Digital2.L1
        if (b and XButton.RIGHT_SHOULDER != 0) d2 = d2 or Digital2.R1
        if (b and XButton.Y != 0) d2 = d2 or Digital2.TRIANGLE
        if (b and XButton.B != 0) d2 = d2 or Digital2.CIRCLE
        if (b and XButton.A != 0) d2 = d2 or Digital2.CROSS
        if (b and XButton.X != 0) d2 = d2 or Digital2.SQUARE

        // 0..255 with 128 at rest; down and right are the larger values, as on the screen
        fun axis(v: Float) = (128f + v.coerceIn(-1f, 1f) * 127f).roundToInt().coerceIn(0, 255)
        ARMSX3.instance.overlayPadData(
            0, d1, d2,
            axis(pick(touch.lx, phys.lx)), axis(pick(touch.ly, phys.ly)),
            axis(pick(touch.rx, phys.rx)), axis(pick(touch.ry, phys.ry)),
        )
    }

    /** Rumble set by the game: (large motor, small motor), 0..1 each. */
    fun rumble(): Pair<Float, Float> {
        val v = ARMSX3.instance.getPadRumble(0)
        return ((v ushr 16) and 0xffff) / 65535f to (v and 0xffff) / 65535f
    }
}
