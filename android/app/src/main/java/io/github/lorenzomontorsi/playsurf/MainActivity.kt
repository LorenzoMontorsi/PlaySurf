package io.github.lorenzomontorsi.playsurf

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import com.armsx3.core.ARMSX3
import com.armsx3.core.FirmwareRepository
import com.armsx3.core.ProgressRepository
import java.io.File
import java.util.concurrent.Executors

/** The library: firmware setup, game folders, the list of games. */
class MainActivity : Activity() {
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private lateinit var firmwareText: TextView
    private lateinit var firmwareButtons: LinearLayout
    private lateinit var permissionRow: LinearLayout
    private lateinit var emptyText: TextView
    private val adapter = GameAdapter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        // Only a fresh launch starts a game. When Android recreates this activity (after the
        // game process was killed, say) the task's intent still carries the old extras, and
        // acting on them would boot the game again by itself.
        val fromHistory = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        if (savedInstanceState == null && !fromHistory) handleLaunch(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLaunch(intent)
    }

    /**
     * Other apps (frontends, or `adb shell am start`) can start a game directly:
     * `-e path <folder, .iso or EBOOT.BIN>`, optionally `-e title <name>`.
     */
    private fun handleLaunch(i: Intent?) {
        val path = i?.getStringExtra("path") ?: return
        i.removeExtra("path")
        open(Entry(Entry.Kind.DISC, i.getStringExtra("title") ?: File(path).name, "", path, null))
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    // ---------------------------------------------------------------- UI

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun button(text: Int, onClick: () -> Unit) = Button(this).apply {
        setText(text); isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(8))
            setBackgroundColor(0xFF0E1420.toInt())
            // Android 15 draws apps edge to edge: keep clear of the status and navigation bars
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
                v.setPadding(dp(16) + bars.left, dp(16) + bars.top, dp(16) + bars.right, dp(8) + bars.bottom)
                insets
            }
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.app_name); setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
        })
        root.addView(TextView(this).apply {
            text = getString(R.string.tagline); setTextColor(0xFF9FB0C8.toInt())
        })

        firmwareText = TextView(this).apply { setTextColor(Color.WHITE); setPadding(0, dp(12), 0, dp(4)) }
        root.addView(firmwareText)
        firmwareButtons = LinearLayout(this).apply {
            addView(button(R.string.fw_download) { downloadFirmware() })
            addView(button(R.string.fw_from_file) { pick(REQ_FIRMWARE) })
        }
        root.addView(firmwareButtons)

        permissionRow = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(this@MainActivity).apply {
                text = getString(R.string.perm_text); setTextColor(0xFFFFC070.toInt()); setPadding(0, dp(8), 0, 0)
            })
            addView(button(R.string.perm_button) { requestAllFiles() })
        }
        root.addView(permissionRow)

        root.addView(LinearLayout(this).apply {
            setPadding(0, dp(8), 0, 0)
            addView(button(R.string.install_pkg) { pick(REQ_PACKAGE) })
            addView(button(R.string.add_folder) { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_FOLDER) })
            addView(button(R.string.refresh) { refresh() })
        })

        root.addView(TextView(this).apply {
            text = getString(R.string.games); setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f); setPadding(0, dp(12), 0, dp(4))
        })
        emptyText = TextView(this).apply {
            setTextColor(0xFF9FB0C8.toInt())
            text = getString(R.string.no_games, Library.defaultFolder().absolutePath)
        }
        root.addView(emptyText)
        root.addView(ListView(this).apply {
            adapter = this@MainActivity.adapter
            setOnItemClickListener { _, _, pos, _ -> open(this@MainActivity.adapter.items[pos]) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        return root
    }

    private fun refresh() {
        val fw = Prefs.firmware(this)
        val installed = Core.firmwareInstalled(this)
        firmwareText.text = when {
            installed -> getString(R.string.fw_installed, fw ?: "?")
            else -> getString(R.string.fw_missing)
        }
        firmwareButtons.visibility = if (installed) View.GONE else View.VISIBLE
        permissionRow.visibility = if (hasAllFiles()) View.GONE else View.VISIBLE
        if (hasAllFiles()) Library.defaultFolder().mkdirs()
        io.execute {
            val list = Library.scan(this)
            main.post {
                adapter.items = list; adapter.notifyDataSetChanged()
                emptyText.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            }
        }
    }

    private fun hasAllFiles() = Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()

    private fun requestAllFiles() {
        runCatching {
            startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")))
        }.onFailure { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }

    private fun open(e: Entry) {
        if (e.kind == Entry.Kind.PKG) {
            AlertDialog.Builder(this).setTitle(e.title).setMessage(R.string.install_pkg_question)
                .setPositiveButton(R.string.install) { _, _ ->
                    runTask(getString(R.string.installing, e.title)) { id ->
                        ParcelFileDescriptor.open(File(e.path), ParcelFileDescriptor.MODE_READ_ONLY).use { ARMSX3.instance.install(it.fd, id) }
                    }
                }.setNegativeButton(android.R.string.cancel, null).show()
            return
        }
        if (!Core.firmwareInstalled(this)) {
            Toast.makeText(this, R.string.fw_needed, Toast.LENGTH_LONG).show(); return
        }
        startActivity(Intent(this, GameActivity::class.java).putExtra(GameActivity.EXTRA_PATH, e.path).putExtra(GameActivity.EXTRA_TITLE, e.title))
    }

    // ---------------------------------------------------------------- firmware and packages

    private fun downloadFirmware() {
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        val msg = TextView(this).apply { setPadding(0, dp(8), 0, 0) }
        var cancelled = false
        val dlg = AlertDialog.Builder(this).setTitle(R.string.fw_download)
            .setView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), 0); addView(bar); addView(msg) })
            .setNegativeButton(android.R.string.cancel) { _, _ -> cancelled = true }
            .setCancelable(false).show()
        msg.setText(R.string.fw_contacting)
        io.execute {
            val file = File(cacheDir, "PS3UPDAT.PUP")
            try {
                val r = Firmware.latest()
                main.post { msg.text = getString(R.string.fw_downloading, r.version) }
                val done = Firmware.download(r, file) { n, total ->
                    main.post {
                        if (total > 0) bar.progress = (n * 1000 / total).toInt() else bar.isIndeterminate = true
                        msg.text = getString(R.string.fw_downloading_mb, r.version, n / 1048576, if (total > 0) total / 1048576 else 0)
                    }
                    !cancelled
                }
                main.post { dlg.dismiss() }
                if (done) main.post { installFirmwareFile(file, r.version) }
            } catch (t: Throwable) {
                main.post { dlg.dismiss(); error(getString(R.string.fw_download_failed, t.message ?: t.toString())) }
            }
        }
    }

    private fun installFirmwareFile(file: File, version: String?) {
        runTask(getString(R.string.fw_installing), after = {
            file.delete()
            Prefs.setFirmware(this, FirmwareRepository.installedVersion ?: version)
        }) { id ->
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { ARMSX3.instance.installFw(it.fd, id) }
        }
    }

    private fun pick(req: Int) {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), req)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            REQ_FIRMWARE -> runTask(getString(R.string.fw_installing), after = {
                Prefs.setFirmware(this, FirmwareRepository.installedVersion)
            }) { id ->
                contentResolver.openFileDescriptor(uri, "r")!!.use { ARMSX3.instance.installFw(it.fd, id) }
            }
            REQ_PACKAGE -> {
                val name = displayName(uri)
                if (name.endsWith(".iso", true)) {
                    // A disc image is played from where it is; installing one would copy the
                    // whole disc (tens of GB) into the app's data.
                    val file = documentPath(uri)?.takeIf { it.canRead() }
                    if (file == null) { error(getString(R.string.iso_not_readable)); return }
                    file.parentFile?.let { Library.addFolder(this, it) }
                    refresh()
                    open(Entry(Entry.Kind.ISO, file.nameWithoutExtension, "", file.path, null))
                    return
                }
                runTask(getString(R.string.installing, name)) { id ->
                    contentResolver.openFileDescriptor(uri, "r")!!.use { ARMSX3.instance.install(it.fd, id) }
                }
            }
            REQ_FOLDER -> {
                // primary:Games/PS3 -> /storage/emulated/0/Games/PS3 (read with the all-files permission)
                val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull() ?: return
                val (vol, rel) = docId.split(':', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
                val base = if (vol == "primary") Environment.getExternalStorageDirectory().path else "/storage/$vol"
                Library.addFolder(this, File(base, rel))
                refresh()
            }
        }
    }

    /** primary:Download/x.iso or raw:/storage/... to a file path readable with the all-files permission. */
    private fun documentPath(uri: Uri): File? {
        val id = runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull() ?: return null
        if (id.startsWith("raw:")) return File(id.removePrefix("raw:"))
        val parts = id.split(':', limit = 2)
        if (parts.size != 2 || parts[0].isEmpty() || parts[0].all { it.isDigit() } || parts[0] == "msf") return null
        val base = if (parts[0] == "primary") Environment.getExternalStorageDirectory().path else "/storage/${parts[0]}"
        return File(base, parts[1])
    }

    private fun displayName(uri: Uri): String =
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: uri.lastPathSegment ?: "?"

    /**
     * Runs a core operation that reports through ProgressRepository, with a progress dialog.
     * The core is started first (it is loaded only when needed, not at every app start).
     */
    private fun runTask(title: String, after: () -> Unit = {}, op: (Long) -> Boolean) {
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { isIndeterminate = true; max = 1000 }
        val msg = TextView(this).apply { setPadding(0, dp(8), 0, 0); setText(R.string.starting_core) }
        val dlg = AlertDialog.Builder(this).setTitle(title)
            .setView(LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(12), dp(20), 0); addView(bar); addView(msg) })
            .setCancelable(false).show()
        io.execute {
            var failure: String? = null
            val ok = try {
                if (!Core.start(this)) { failure = Core.error; false } else {
                    val id = ProgressRepository.create { value, max, message ->
                        main.post {
                            if (value < 0) failure = message
                            if (max > 0 && value >= 0) { bar.isIndeterminate = false; bar.progress = (value * 1000 / max).toInt() }
                            if (!message.isNullOrEmpty()) msg.text = message
                        }
                        true
                    }
                    try { op(id) } finally { ProgressRepository.remove(id) }
                }
            } catch (t: Throwable) { failure = t.message; false }
            main.post {
                dlg.dismiss()
                if (ok) { after(); Toast.makeText(this, R.string.done, Toast.LENGTH_SHORT).show() }
                else error(failure ?: getString(R.string.failed))
                refresh()
            }
        }
    }

    private fun error(text: String) {
        AlertDialog.Builder(this).setMessage(text).setPositiveButton(android.R.string.ok, null).show()
    }

    // ---------------------------------------------------------------- list

    inner class GameAdapter : BaseAdapter() {
        var items: List<Entry> = emptyList()
        override fun getCount() = items.size
        override fun getItem(p: Int) = items[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, convert: View?, parent: ViewGroup?): View {
            val e = items[p]
            val row = (convert as? LinearLayout) ?: LinearLayout(this@MainActivity).apply {
                gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(6), 0, dp(6))
                addView(ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER }, LinearLayout.LayoutParams(dp(96), dp(53)))
                addView(LinearLayout(context).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, 0, 0)
                    addView(TextView(context).apply { setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f) })
                    addView(TextView(context).apply { setTextColor(0xFF9FB0C8.toInt()) })
                })
            }
            val icon = row.getChildAt(0) as ImageView
            val texts = row.getChildAt(1) as LinearLayout
            (texts.getChildAt(0) as TextView).text = e.title
            val kind = getString(when (e.kind) {
                Entry.Kind.DISC -> R.string.kind_disc
                Entry.Kind.ISO -> R.string.kind_iso
                Entry.Kind.INSTALLED -> R.string.kind_installed
                Entry.Kind.PKG -> R.string.kind_pkg
            })
            (texts.getChildAt(1) as TextView).text = listOf(e.serial, kind).filter { it.isNotEmpty() }.joinToString(" · ")
            val bmp = e.icon?.let { runCatching { BitmapFactory.decodeFile(it.path) }.getOrNull() }
            if (bmp != null) icon.setImageBitmap(bmp) else icon.setImageResource(R.drawable.ic_disc)
            return row
        }
    }

    private companion object {
        const val REQ_FIRMWARE = 1
        const val REQ_PACKAGE = 2
        const val REQ_FOLDER = 3
    }
}
