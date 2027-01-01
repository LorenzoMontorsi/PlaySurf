package io.github.lorenzomontorsi.playsurf

import android.content.Context
import android.os.Environment
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** A game, a disc image or a package found in the game folders. */
data class Entry(
    val kind: Kind,
    val title: String,
    val serial: String,
    /** What boot() or install() gets. */
    val path: String,
    val icon: File?,
) {
    enum class Kind { DISC, ISO, INSTALLED, PKG }
}

/**
 * Finds games. Folders the user keeps games in (default /sdcard/PlaySurf/games) are read
 * directly, which needs the all-files permission; installed titles are read from dev_hdd0.
 *
 * A disc dump is a folder holding PS3_GAME/PARAM.SFO; a PSN or installed title is a folder
 * with PARAM.SFO and USRDIR/EBOOT.BIN; an .iso is a disc image; a .pkg is offered for install.
 */
object Library {
    fun defaultFolder(): File = File(Environment.getExternalStorageDirectory(), "PlaySurf/games")

    fun folders(ctx: Context): List<File> {
        val extra = ctx.getSharedPreferences("playsurf", Context.MODE_PRIVATE)
            .getStringSet("folders", emptySet()).orEmpty().map(::File)
        return (listOf(defaultFolder()) + extra).distinctBy { it.absolutePath }
    }

    fun addFolder(ctx: Context, dir: File) {
        val p = ctx.getSharedPreferences("playsurf", Context.MODE_PRIVATE)
        val set = p.getStringSet("folders", emptySet()).orEmpty().toMutableSet()
        set.add(dir.absolutePath)
        p.edit().putStringSet("folders", set).apply()
    }

    fun scan(ctx: Context): List<Entry> {
        val out = ArrayList<Entry>()
        for (dir in folders(ctx)) scanFolder(dir, out, 0)
        // disc images the core installed (extracted) into its own games folder
        scanFolder(File(Core.dataDir(ctx), "config/games"), out, 1)
        val hdd = File(Core.dataDir(ctx), "config/dev_hdd0/game")
        hdd.listFiles()?.sortedBy { it.name }?.forEach { d ->
            val sfo = Sfo.read(File(d, "PARAM.SFO")) ?: return@forEach
            // HG: a game installed on the hard disk; GD is a disc game's update, not bootable alone
            if (sfo["CATEGORY"] != "HG") return@forEach
            val eboot = File(d, "USRDIR/EBOOT.BIN")
            if (eboot.exists()) out.add(Entry(Entry.Kind.INSTALLED, sfo["TITLE"] ?: d.name, sfo["TITLE_ID"] ?: d.name, eboot.path, File(d, "ICON0.PNG").takeIf { it.exists() }))
        }
        return out.distinctBy { it.path }
    }

    private fun scanFolder(dir: File, out: MutableList<Entry>, depth: Int) {
        val files = dir.listFiles() ?: return
        for (f in files.sortedBy { it.name.lowercase() }) {
            when {
                f.isDirectory && File(f, "PS3_GAME/PARAM.SFO").exists() -> {
                    val sfo = Sfo.read(File(f, "PS3_GAME/PARAM.SFO")).orEmpty()
                    out.add(Entry(Entry.Kind.DISC, sfo["TITLE"] ?: f.name, sfo["TITLE_ID"] ?: "", f.path,
                        File(f, "PS3_GAME/ICON0.PNG").takeIf { it.exists() }))
                }
                f.isDirectory && File(f, "PARAM.SFO").exists() && File(f, "USRDIR/EBOOT.BIN").exists() -> {
                    val sfo = Sfo.read(File(f, "PARAM.SFO")).orEmpty()
                    out.add(Entry(Entry.Kind.DISC, sfo["TITLE"] ?: f.name, sfo["TITLE_ID"] ?: "", File(f, "USRDIR/EBOOT.BIN").path,
                        File(f, "ICON0.PNG").takeIf { it.exists() }))
                }
                f.isDirectory && depth < 5 && !f.name.startsWith(".") -> scanFolder(f, out, depth + 1)
                f.isFile && f.name.endsWith(".iso", true) ->
                    out.add(Entry(Entry.Kind.ISO, f.nameWithoutExtension, "", f.path, null))
                f.isFile && f.name.endsWith(".pkg", true) ->
                    out.add(Entry(Entry.Kind.PKG, f.nameWithoutExtension, "", f.path, null))
            }
        }
    }
}

/** PARAM.SFO reader: the string and integer entries, by key. */
object Sfo {
    fun read(file: File): Map<String, String>? = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            if (raf.length() > 1 shl 20) return null
            val data = ByteArray(raf.length().toInt()).also { raf.readFully(it) }
            val b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
            if (b.getInt(0) != 0x46535000) return null // "\0PSF"
            val keys = b.getInt(8); val values = b.getInt(12); val count = b.getInt(16)
            val out = HashMap<String, String>()
            for (i in 0 until count) {
                val e = 20 + i * 16
                val keyOff = b.getShort(e).toInt() and 0xffff
                val fmt = b.getShort(e + 2).toInt() and 0xffff
                val len = b.getInt(e + 4)
                val off = values + b.getInt(e + 12)
                var k = keys + keyOff
                val sb = StringBuilder()
                while (k < data.size && data[k] != 0.toByte()) sb.append(data[k++].toInt().toChar())
                out[sb.toString()] = when (fmt) {
                    0x0404 -> b.getInt(off).toString()
                    else -> String(data, off, len, Charsets.UTF_8).trimEnd('\u0000')
                }
            }
            out
        }
    }.getOrNull()
}
