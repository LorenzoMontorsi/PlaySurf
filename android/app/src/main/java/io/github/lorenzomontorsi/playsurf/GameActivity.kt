package io.github.lorenzomontorsi.playsurf

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.armsx3.core.ARMSX3
import com.armsx3.core.BootResult
import com.armsx3.core.EmulatorState
import io.github.lorenzomontorsi.playsurf.controller.ControllerOverlay
import io.github.lorenzomontorsi.playsurf.controller.PadLayout
import io.github.lorenzomontorsi.playsurf.controller.PadState
import io.github.lorenzomontorsi.playsurf.controller.XButton

/**
 * One running game. Lives in its own process (":game", see the manifest): RPCS3 does not
 * reliably boot a second game in the process of the first, so quitting ends the process.
 */
class GameActivity : Activity(), SurfaceHolder.Callback {
    private val main = Handler(Looper.getMainLooper())
    private val pad = PadState()
    private lateinit var overlay: ControllerOverlay
    private lateinit var status: TextView
    private var surfaceSeen = false
    private var booted = false
    private var wasRunning = false
    private var stoppedTicks = 0
    private var lastFrames = 0L
    private var lastTick = 0L

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }

        val frame = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        val surface = SurfaceView(this)
        surface.holder.addCallback(this)
        frame.addView(surface)
        overlay = ControllerOverlay(this, pad, PadLayout.load(Prefs.padLayout(this))) { showMenu() }.apply {
            controlsVisible = Prefs.padVisible(this@GameActivity)
            opacity = Prefs.padOpacity(this@GameActivity)
        }
        frame.addView(overlay)
        status = TextView(this).apply {
            setTextColor(Color.WHITE); setShadowLayer(4f, 0f, 0f, Color.BLACK); setPadding(24, 12, 24, 12)
            text = getString(R.string.starting_core)
        }
        frame.addView(status, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        setContentView(frame)
        hideSystemBars()

        Thread({
            val ok = Core.start(this)
            main.post { if (!ok) fail(Core.error ?: getString(R.string.failed)) else maybeBoot() }
        }, "ps3-start").start()
        main.postDelayed(tick, 500)
    }

    private fun hideSystemBars() {
        window.insetsController?.let {
            it.hide(WindowInsets.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    // ---------------------------------------------------------------- boot

    /** Boots once both the core and the surface are up. */
    private fun maybeBoot() {
        if (booted || !Core.ready || !surfaceSeen) return
        booted = true
        val path = intent.getStringExtra(EXTRA_PATH) ?: return fail("no game")
        status.text = getString(R.string.booting, intent.getStringExtra(EXTRA_TITLE) ?: path)
        Thread({
            val r = BootResult.fromInt(ARMSX3.instance.boot(path))
            Log.i("PlaySurf", "boot $path: $r")
            if (r != BootResult.NoErrors && r != BootResult.AlreadyAdded) {
                val detail = runCatching { ARMSX3.instance.takeGameError() }.getOrDefault("")
                main.post { fail(getString(R.string.boot_failed, r.name) + if (detail.isNotEmpty()) "\n\n$detail" else "") }
            }
        }, "ps3-boot").start()
    }

    private val tick = object : Runnable {
        override fun run() {
            if (Core.ready && booted) {
                val state = EmulatorState.fromInt(ARMSX3.instance.getState())
                if (state == EmulatorState.Running) wasRunning = true
                // A game that starts another executable (an intro, a launcher, exitspawn) stops
                // the emulator for a moment before it boots the next one: only a stop that
                // lasts, with no restart queued, is the game ending.
                val restarting = runCatching { ARMSX3.instance.isRestartPending() }.getOrDefault(false)
                stoppedTicks = if (state == EmulatorState.Stopped && !restarting) stoppedTicks + 1 else 0
                if (wasRunning && stoppedTicks >= 8) { quit(); return }
                val now = System.nanoTime()
                val frames = ARMSX3.instance.getPresentedFrames()
                if (lastTick != 0L && frames > lastFrames) {
                    val fps = (frames - lastFrames) * 1e9 / (now - lastTick)
                    status.text = if (Prefs.showFps(this@GameActivity)) String.format("%.0f FPS", fps) else ""
                } else if (state != EmulatorState.Running && frames == 0L) {
                    status.text = getString(R.string.state, state.name)
                }
                lastFrames = frames; lastTick = now
            }
            main.postDelayed(this, 1000)
        }
    }

    private fun fail(text: String) {
        if (isFinishing) return
        AlertDialog.Builder(this).setMessage(text).setCancelable(false)
            .setPositiveButton(android.R.string.ok) { _, _ -> quit() }.show()
    }

    private fun quit() {
        main.removeCallbacks(tick)
        runCatching { if (Core.ready) ARMSX3.instance.kill() }
        finish()
        // a fresh process for the next game
        main.postDelayed({ Process.killProcess(Process.myPid()) }, 300)
    }

    // ---------------------------------------------------------------- surface

    override fun surfaceCreated(holder: SurfaceHolder) {}

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
        if (!Core.ready) {
            // the core is still loading: tell it once it is up
            Thread({ if (Core.start(this)) main.post { surfaceChanged(holder, format, width, height) } }).start()
            return
        }
        ARMSX3.instance.surfaceSizeChanged(width, height)
        ARMSX3.instance.surfaceEvent(holder.surface, if (surfaceSeen) 1 else 0)
        surfaceSeen = true
        maybeBoot()
    }

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (Core.ready && surfaceSeen) ARMSX3.instance.surfaceEvent(holder.surface, 2)
        surfaceSeen = false
    }

    override fun onPause() {
        super.onPause()
        if (Core.ready) runCatching { ARMSX3.instance.setAppBackgrounded(true) }
        overlay.releaseAll()
    }

    override fun onResume() {
        super.onResume()
        if (Core.ready) runCatching { ARMSX3.instance.setAppBackgrounded(false) }
    }

    // ---------------------------------------------------------------- menu

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = showMenu()

    private fun showMenu() {
        overlay.releaseAll()
        val items = arrayOf(
            getString(R.string.menu_resume),
            getString(if (overlay.controlsVisible) R.string.menu_hide_pad else R.string.menu_show_pad),
            getString(R.string.menu_edit_pad),
            getString(R.string.menu_fps),
            getString(R.string.menu_quit),
        )
        AlertDialog.Builder(this).setTitle(intent.getStringExtra(EXTRA_TITLE)).setItems(items) { _, which ->
            when (which) {
                1 -> { overlay.controlsVisible = !overlay.controlsVisible; Prefs.setPadVisible(this, overlay.controlsVisible) }
                2 -> editLayout()
                3 -> { Prefs.setShowFps(this, !Prefs.showFps(this)); status.text = "" }
                4 -> quit()
            }
        }.show()
    }

    private fun editLayout() {
        overlay.editMode = true
        val bar = LinearLayout(this).apply { setBackgroundColor(0xC0000000.toInt()) }
        fun b(label: String, f: () -> Unit) = android.widget.Button(this).apply { text = label; setOnClickListener { f() } }
        val frame = overlay.parent as FrameLayout
        bar.addView(b("−") { overlay.resizeSelected(0.9f) })
        bar.addView(b("+") { overlay.resizeSelected(1.1f) })
        bar.addView(b(getString(R.string.reset)) { overlay.elements = PadLayout.defaults(); overlay.invalidate() })
        bar.addView(b(getString(R.string.done)) {
            overlay.editMode = false
            Prefs.setPadLayout(this, PadLayout.toJson(overlay.elements))
            frame.removeView(bar)
        })
        frame.addView(bar, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL))
    }

    // ---------------------------------------------------------------- physical gamepad

    private fun isGamepad(source: Int) =
        source and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            source and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK

    private fun bitFor(code: Int) = when (code) {
        KeyEvent.KEYCODE_BUTTON_A -> XButton.A
        KeyEvent.KEYCODE_BUTTON_B -> XButton.B
        KeyEvent.KEYCODE_BUTTON_X -> XButton.X
        KeyEvent.KEYCODE_BUTTON_Y -> XButton.Y
        KeyEvent.KEYCODE_BUTTON_L1 -> XButton.LEFT_SHOULDER
        KeyEvent.KEYCODE_BUTTON_R1 -> XButton.RIGHT_SHOULDER
        KeyEvent.KEYCODE_BUTTON_L2 -> XButton.LT
        KeyEvent.KEYCODE_BUTTON_R2 -> XButton.RT
        KeyEvent.KEYCODE_BUTTON_THUMBL -> XButton.LEFT_THUMB
        KeyEvent.KEYCODE_BUTTON_THUMBR -> XButton.RIGHT_THUMB
        KeyEvent.KEYCODE_BUTTON_START -> XButton.START
        KeyEvent.KEYCODE_BUTTON_SELECT -> XButton.BACK
        KeyEvent.KEYCODE_BUTTON_MODE -> XButton.GUIDE
        KeyEvent.KEYCODE_DPAD_UP -> XButton.DPAD_UP
        KeyEvent.KEYCODE_DPAD_DOWN -> XButton.DPAD_DOWN
        KeyEvent.KEYCODE_DPAD_LEFT -> XButton.DPAD_LEFT
        KeyEvent.KEYCODE_DPAD_RIGHT -> XButton.DPAD_RIGHT
        else -> 0
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val bit = bitFor(event.keyCode)
        if (bit == 0 || !isGamepad(event.source)) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0) return true
        pad.setPhysicalButton(bit, event.action == KeyEvent.ACTION_DOWN)
        return true
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!isGamepad(event.source) || event.action != MotionEvent.ACTION_MOVE) return super.dispatchGenericMotionEvent(event)
        fun ax(a: Int): Float {
            val v = event.getAxisValue(a)
            val r = event.device?.getMotionRange(a, event.source)
            return if (kotlin.math.abs(v) < (r?.flat ?: 0.1f).coerceAtLeast(0.08f)) 0f else v
        }
        val lt = maxOf(ax(MotionEvent.AXIS_LTRIGGER), ax(MotionEvent.AXIS_BRAKE))
        val rt = maxOf(ax(MotionEvent.AXIS_RTRIGGER), ax(MotionEvent.AXIS_GAS))
        pad.setPhysicalAxes(
            ax(MotionEvent.AXIS_X), ax(MotionEvent.AXIS_Y), ax(MotionEvent.AXIS_Z), ax(MotionEvent.AXIS_RZ),
            lt, rt, ax(MotionEvent.AXIS_HAT_X), ax(MotionEvent.AXIS_HAT_Y),
        )
        return true
    }

    companion object {
        const val EXTRA_PATH = "path"
        const val EXTRA_TITLE = "title"
    }
}
