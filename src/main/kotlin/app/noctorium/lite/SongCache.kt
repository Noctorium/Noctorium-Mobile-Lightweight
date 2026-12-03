package app.noctorium.lite

import android.content.Context
import android.net.ConnectivityManager
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Songs kept on the phone once played, so the next play starts at once and needs no signal: on by default, at most
 * [MAX_BYTES], the songs played longest ago going first.
 *
 * Android's MediaPlayer cannot hand over what it fetched, so a song is fetched a second time to keep it, and only on
 * a network that is not metered: mobile data is never spent twice. shortcut: a second download on Wi-Fi; a player that
 * writes as it plays (the full app's Media3 cache) would need Media3, which Lite leaves out to stay small.
 */
object SongCache {
    const val MAX_BYTES = 512L * 1024 * 1024
    private const val MIN_BYTES = 16 * 1024L
    private lateinit var folder: File
    private lateinit var app: Context

    var on: Boolean
        get() = app.getSharedPreferences("noctorium", Context.MODE_PRIVATE).getBoolean("songCache", true)
        set(value) = app.getSharedPreferences("noctorium", Context.MODE_PRIVATE).edit().putBoolean("songCache", value).apply()

    fun init(context: Context) {
        app = context.applicationContext
        folder = File(app.cacheDir, "songs")
    }

    private fun name(track: Track) = track.key.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }.joinToString("").take(90)

    /** The kept song, marked as just played; null when there is none. */
    fun file(track: Track): File? {
        if (!on) return null
        return File(folder, name(track)).takeIf { it.isFile }?.also { it.setLastModified(System.currentTimeMillis()) }
    }

    /** Fetches [url] into the cache for [track], off the main thread, when it is wanted and the network allows. */
    fun keep(track: Track, url: String, headers: Map<String, String>) {
        if (!on || !url.startsWith("http") || url.contains(".m3u8") || file(track) != null) return
        val network = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        if (network.isActiveNetworkMetered) return
        Thread {
            val part = File(folder, name(track) + ".part")
            runCatching {
                folder.mkdirs()
                val connection = URL(url).openConnection() as HttpURLConnection
                connection.connectTimeout = 10_000
                connection.readTimeout = 20_000
                headers.forEach { (k, v) -> connection.setRequestProperty(k, v) }
                try {
                    connection.inputStream.use { input -> part.outputStream().use { input.copyTo(it) } }
                } finally {
                    connection.disconnect()
                }
                if (part.length() >= MIN_BYTES) part.renameTo(File(folder, name(track)))
                trim()
            }
            part.delete()
        }.apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    private fun songs() = folder.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }.orEmpty()

    fun trim() {
        var total = songs().sumOf { it.length() }
        for (song in songs().sortedBy { it.lastModified() }) {
            if (total <= MAX_BYTES) break
            val size = song.length()
            if (song.delete()) total -= size
        }
    }

    fun bytes(): Long = songs().sumOf { it.length() }

    fun clear() {
        folder.listFiles()?.forEach { it.delete() }
    }
}
