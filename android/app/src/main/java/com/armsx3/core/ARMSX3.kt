package com.armsx3.core

import android.view.Surface

/**
 * The JNI glue of ARMSX3 (native-lib.cpp, built as libarmsx3-jni.so) binds its functions to
 * this class by name, so the package and class name must stay com.armsx3.core.ARMSX3.
 *
 * Only the functions PlaySurf uses are declared; the glue exports more, which is harmless.
 * The glue forwards each call to the core (libarmsx3-core.so), which [openLibrary] dlopen()s.
 */
class ARMSX3 {
    external fun openLibrary(path: String): Boolean
    external fun initialize(rootDir: String, user: String, socInfo: String): Boolean
    external fun setPrivateCacheDir(dir: String)
    /** Binds a custom Vulkan driver through adrenotools; an empty path goes back to the system one. */
    external fun setCustomDriver(path: String, libraryName: String, hookDir: String): Boolean
    external fun installFw(fd: Int, progressId: Long): Boolean
    external fun install(fd: Int, progressId: Long): Boolean
    external fun installKey(fd: Int, requestId: Long, gamePath: String): Boolean
    external fun isInstallableFile(fd: Int): Boolean
    external fun boot(path: String): Int
    external fun surfaceEvent(surface: Surface, event: Int): Boolean
    external fun surfaceSizeChanged(width: Int, height: Int)
    external fun overlayPadData(port: Int, digital1: Int, digital2: Int, leftStickX: Int, leftStickY: Int, rightStickX: Int, rightStickY: Int): Boolean
    external fun getPadRumble(port: Int): Int
    external fun collectGameInfo(rootDir: String, progressId: Long): Boolean
    external fun processCompilationQueue(): Boolean
    external fun startMainThreadProcessor(): Boolean
    external fun settingsGet(path: String): String
    external fun settingsSet(path: String, value: String): Boolean
    external fun systemInfo(): String
    external fun takeGameError(): String
    external fun getState(): Int
    external fun isRestartPending(): Boolean
    external fun kill()
    external fun resume()
    external fun pause()
    external fun setAppBackgrounded(backgrounded: Boolean)
    external fun openHomeMenu()
    external fun getTitle(): String?
    external fun getTitleId(): String
    external fun getVersion(): String
    external fun getFramePeriodNs(): Long
    external fun getPresentedFrames(): Long
    external fun probeDiscInfo(isoPath: String, iconOut: String): String

    companion object {
        val instance = ARMSX3()

        init {
            System.loadLibrary("armsx3-jni")
        }
    }
}

/** Mirrors the core's emulator state, by ordinal. */
enum class EmulatorState {
    Stopped, Loading, Stopping, Running, Paused, Frozen, Ready, Starting;

    companion object {
        fun fromInt(value: Int) = entries.getOrNull(value) ?: Stopped
    }
}

/** Mirrors game_boot_result in rpcs3/Emu/System.h, by ordinal. */
enum class BootResult {
    NoErrors, GenericError, NothingToBoot, WrongDiscLocation, InvalidFileOrFolder, InvalidBDvdFolder,
    InstallFailed, DecryptionError, FileCreationError, FirmwareMissing, FirmwareVersion,
    UnsupportedDiscType, SavestateCorrupted, SavestateVersionUnsupported, StillRunning, AlreadyAdded,
    CurrentlyRestricted, DatabaseConfigMissing;

    companion object {
        fun fromInt(value: Int) = entries.getOrNull(value) ?: GenericError
    }
}

/** CELL_PAD_CTRL_* bits of the first digital word. */
object Digital1 {
    const val SELECT = 0x01
    const val L3 = 0x02
    const val R3 = 0x04
    const val START = 0x08
    const val UP = 0x10
    const val RIGHT = 0x20
    const val DOWN = 0x40
    const val LEFT = 0x80
    const val PS = 0x100
}

/** CELL_PAD_CTRL_* bits of the second digital word. */
object Digital2 {
    const val L2 = 0x01
    const val R2 = 0x02
    const val L1 = 0x04
    const val R1 = 0x08
    const val TRIANGLE = 0x10
    const val CIRCLE = 0x20
    const val CROSS = 0x40
    const val SQUARE = 0x80
}
