package io.github.lorenzomontorsi.playsurf

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * The PS3 system software, downloaded from Sony's own update server, the same place a PS3
 * gets it. The update list names the current PS3UPDAT.PUP; the file's signatures are checked
 * by the core when it decrypts it. Sony serves both over plain HTTP only.
 */
object Firmware {
    private const val LIST = "http://fus01.ps3.update.playstation.net/update/ps3/list/us/ps3-updatelist.txt"

    data class Release(val version: String, val url: String)

    /** The current full update (PS3UPDAT.PUP) from Sony's update list. */
    fun latest(): Release {
        val text = get(LIST).bufferedReader().use { it.readText() }
        for (line in text.lineSequence()) {
            val fields = line.split(';').mapNotNull { f ->
                val i = f.indexOf('='); if (i > 0) f.substring(0, i) to f.substring(i + 1) else null
            }.toMap()
            val cdn = fields["CDN"] ?: continue
            if (!cdn.endsWith("/PS3UPDAT.PUP")) continue
            val v = fields["SystemSoftwareVersion"]?.let { trimVersion(it) } ?: "?"
            return Release(v, cdn)
        }
        throw IOException("no PS3UPDAT.PUP in Sony's update list")
    }

    /** "4.9300" → "4.93" */
    private fun trimVersion(v: String) = v.trimEnd('0').let { if (it.endsWith('.')) it + "0" else it }

    /** Downloads [r] to [dest]; [progress] gets (bytes, total or -1). Returns false if cancelled. */
    fun download(r: Release, dest: File, progress: (Long, Long) -> Boolean): Boolean {
        val c = open(r.url)
        val total = c.contentLengthLong
        val tmp = File(dest.path + ".part")
        c.inputStream.use { input ->
            tmp.outputStream().use { out ->
                val buf = ByteArray(1 shl 16)
                var n = 0L
                var last = 0L
                while (true) {
                    val k = input.read(buf)
                    if (k < 0) break
                    out.write(buf, 0, k)
                    n += k
                    if (n - last >= 1 shl 20) { last = n; if (!progress(n, total)) { tmp.delete(); return false } }
                }
                if (total > 0 && n != total) throw IOException("download truncated: $n of $total bytes")
            }
        }
        if (!tmp.renameTo(dest)) throw IOException("cannot write $dest")
        return true
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20_000
        c.readTimeout = 60_000
        c.setRequestProperty("User-Agent", "PlaySurf")
        if (c.responseCode != 200) throw IOException("HTTP ${c.responseCode} from ${URL(url).host}")
        return c
    }

    private fun get(url: String) = open(url).inputStream
}
