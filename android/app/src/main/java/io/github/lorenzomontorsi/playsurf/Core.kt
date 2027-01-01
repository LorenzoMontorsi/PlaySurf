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
        copyAssets(app, "Icons", File(root, "config/Icons"))
        runCatching { ARMSX3.instance.setPrivateCacheDir(app.cacheDir.absolutePath) }
        val soc = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE
        if (!ARMSX3.instance.initialize(root.absolutePath + "/", "00000001", soc)) {
            error = "core initialisation failed"; Log.e(TAG, error!!); return false
        }

        // Both block for the life of the process. The first runs what the core posts to its
        // main thread (save states, dialogs); the second compiles PPU/SPU code.
        Thread({ runCatching { ARMSX3.instance.startMainThreadProcessor() } }, "ps3-main-thread").apply { isDaemon = true }.start()
        Thread({ runCatching { ARMSX3.instance.processCompilationQueue() } }, "ps3-compile-queue").apply { isDaemon = true }.start()

        applyDefaults()
        FirmwareRepository.installedVersion = Prefs.firmware(app)
        ready = true
        Log.i(TAG, "core ${runCatching { ARMSX3.instance.getVersion() }.getOrDefault("?")} up at $root")
        return true
    }

    /**
     * Settings where PlaySurf departs from RPCS3's desktop defaults, the same choices ARMSX3's
     * app makes (com.armsx2.config.Settings): written at every start, before any boot.
     */
    private fun applyDefaults() {
        val a = ARMSX3.instance
        // Upstream's "Async Recompiler with Shader Interpreter" first precompiles thousands of
        // interpreter pipelines (hours on Adreno) and the uber-shader fails on some drivers.
        a.settingsSet("Video@@Shader Mode", "\"Async Recompiler (multi-threaded)\"")
        a.settingsSet("Video@@MSAA", "\"Disabled\"")
        a.settingsSet("Video@@VRAM allocation limit (MB)", "2048")
    }

    /** Copies an asset folder to [dest] once per app version. */
    private fun copyAssets(ctx: Context, dir: String, dest: File) {
        val stamp = File(dest, ".version")
        val version = ctx.packageManager.getPackageInfo(ctx.packageName, 0).longVersionCode.toString() +
            "-" + ctx.packageManager.getPackageInfo(ctx.packageName, 0).lastUpdateTime
        if (stamp.exists() && stamp.readText() == version) return
        fun copy(path: String, to: File) {
            val children = ctx.assets.list(path).orEmpty()
            if (children.isEmpty()) {
                to.parentFile?.mkdirs()
                ctx.assets.open(path).use { i -> to.outputStream().use { i.copyTo(it) } }
            } else children.forEach { copy("$path/$it", File(to, it)) }
        }
        runCatching { copy(dir, dest); stamp.writeText(version) }.onFailure { Log.w(TAG, "assets $dir: $it") }
    }

    /** True once a firmware is installed: dev_flash holds the system modules games need. */
    fun firmwareInstalled(ctx: Context): Boolean =
        File(dataDir(ctx), "config/dev_flash/sys/external/libsysutil_savedata.sprx").exists() ||
            File(dataDir(ctx), "dev_flash/sys/external/libsysutil_savedata.sprx").exists()
}
