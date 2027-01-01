package io.github.lorenzomontorsi.playsurf

import android.content.Context
import android.os.Build
import android.util.Log
import com.armsx3.core.ARMSX3
import com.armsx3.core.FirmwareRepository
import java.io.File

/**
 * Brings up the PS3 core once per process: loads libarmsx3-core.so through the JNI glue,
 * initialises it on the data folder and starts the two service loops it needs.
 */
object Core {
    private const val TAG = "PlaySurf"

    @Volatile var ready = false
        private set
    var error: String? = null
        private set

    lateinit var root: File
        private set

    /** Where the emulator keeps dev_flash, dev_hdd0, config and caches. */
    fun dataDir(ctx: Context): File = File(ctx.filesDir, "ps3")

    @Synchronized
    fun start(ctx: Context): Boolean {
        if (ready) return true
        val app = ctx.applicationContext
        val lib = File(app.applicationInfo.nativeLibraryDir, "libarmsx3-core.so")
        if (!lib.exists()) { error = "core missing: $lib"; Log.e(TAG, error!!); return false }
        if (!ARMSX3.instance.openLibrary(lib.absolutePath)) { error = "core failed to load"; Log.e(TAG, error!!); return false }

        root = dataDir(app).apply { mkdirs() }
        File(root, ".nomedia").createNewFile()
        runCatching { ARMSX3.instance.setPrivateCacheDir(app.cacheDir.absolutePath) }
        val soc = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE
        if (!ARMSX3.instance.initialize(root.absolutePath + "/", "00000001", soc)) {
            error = "core initialisation failed"; Log.e(TAG, error!!); return false
        }

        // Both block for the life of the process. The first runs what the core posts to its
        // main thread (save states, dialogs); the second compiles PPU/SPU code.
        Thread({ runCatching { ARMSX3.instance.startMainThreadProcessor() } }, "ps3-main-thread").apply { isDaemon = true }.start()
        Thread({ runCatching { ARMSX3.instance.processCompilationQueue() } }, "ps3-compile-queue").apply { isDaemon = true }.start()

        FirmwareRepository.installedVersion = Prefs.firmware(app)
        ready = true
        Log.i(TAG, "core ${runCatching { ARMSX3.instance.getVersion() }.getOrDefault("?")} up at $root")
        return true
    }

    /** True once a firmware is installed: dev_flash holds the system modules games need. */
    fun firmwareInstalled(ctx: Context): Boolean =
        File(dataDir(ctx), "config/dev_flash/sys/external/libsysutil_savedata.sprx").exists() ||
            File(dataDir(ctx), "dev_flash/sys/external/libsysutil_savedata.sprx").exists()
}
