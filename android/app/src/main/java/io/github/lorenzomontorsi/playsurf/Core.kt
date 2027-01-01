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
        bindDriver(app)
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
     * A custom Vulkan driver (Turnip, or a newer Qualcomm build) in files/drivers/<name>/, an
     * adrenotools package: meta.json names the library. files/drivers/active holds the name of the
     * one in use; no file means the system driver. Bound before anything touches Vulkan.
     */
    private fun bindDriver(app: Context) {
        val name = runCatching { File(app.filesDir, "drivers/active").readText().trim() }.getOrNull()
        if (name.isNullOrEmpty()) return
        val dir = File(app.filesDir, "drivers/$name")
        val lib = runCatching { org.json.JSONObject(File(dir, "meta.json").readText()).getString("libraryName") }.getOrNull()
        if (lib == null || !File(dir, lib).exists()) { Log.w(TAG, "driver $name: no library"); return }
        val ok = runCatching { ARMSX3.instance.setCustomDriver(dir.absolutePath, lib, app.applicationInfo.nativeLibraryDir) }.getOrDefault(false)
        Log.i(TAG, "custom driver $name ($lib): ${if (ok) "bound" else "failed, system driver in use"}")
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
        // Without a cap the texture cache keeps growing (GTA V passed 11 GB of system memory in
        // GPU allocations), the phone swaps, the frame rate collapses and Android kills the game.
        // The node lives under Video > Vulkan; "Video@@VRAM..." matched nothing.
        a.settingsSet("Video@@Vulkan@@VRAM allocation limit (MB)", "2048")
        // The core's "RPCS3 Alternative Scheduler" pins six SPU threads to a few big cores and
        // leaves the rest idle (GTA V: SPUs at 75% each, 2 cores idle, the PPU queued for a CPU
        // 44% of the time). ARMSX3 lets Android's scheduler place them, for the same reason.
        a.settingsSet("Core@@Thread Scheduler Mode", "\"Operating System\"")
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
