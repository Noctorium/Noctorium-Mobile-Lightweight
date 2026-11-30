package app.noctorium.lite

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Listen Together: a room with other people, hearing the same song at the same moment. The rules are the full
 * Noctorium's TogetherManager: a room says where its song was and when, by the server's clock, and the player is put
 * where that makes it now. The queue and the buttons are the room's while in one.
 */
object Together {
    interface Watcher { fun togetherChanged() }

    class Song(val item: String, val track: Track)
    class Member(val name: String, val host: Boolean)
    class Room(
        val code: String, val version: Int, val hostId: Long, val everyone: Boolean, val queue: List<Song>, val at: Int,
        val playing: Boolean, val positionMs: Long, val since: Long, val members: List<Member>,
    ) {
        val song: Song? get() = queue.getOrNull(at)
        fun positionAt(serverNow: Long): Long = (if (playing) positionMs + (serverNow - since) else positionMs).coerceAtLeast(0)
    }

    /** A room said no. [over]: being in it is, too. */
    private class Refused(message: String, val over: Boolean) : IOException(message)

    const val BASE = "https://listen.noctorium.xyz"
    private const val CLOSE_ENOUGH_MS = 350L
    private const val SETTLE_MS = 3_000L

    private val main = Handler(Looper.getMainLooper())
    private val sending = Executors.newSingleThreadExecutor()
    private val watchers = mutableSetOf<Watcher>()

    var room: Room? = null; private set
    var busy = false; private set
    var live = false; private set
    var message: String? = null; private set
    private var me = 0L
    private var offset = 0L
    /** Which joining is current: word from one already left is let go. */
    @Volatile private var attempt = 0
    @Volatile private var connection: HttpURLConnection? = null

    private var loaded: String? = null
    private var wasPlaying = false
    private var seekAt = 0L
    private var measured = true
    private var lag = 0L

    val active: Boolean get() = room != null
    val isHost: Boolean get() = room?.hostId == me
    val mayControl: Boolean get() = isHost || room?.everyone == true
    val link: String? get() = room?.let { "$BASE/${it.code}" }

    val says: String get() {
        val r = room ?: return if (busy) "Joining…" else "Hear the same song at the same moment as your friends."
        if (!live) return "Reconnecting to the room…"
        val who = when (val others = r.members.size - 1) {
            in Int.MIN_VALUE..0 -> "Just you so far. Send the code to your friends."
            1 -> "You and 1 other."
            else -> "You and $others others."
        }
        val controls = when {
            isHost && !r.everyone -> "You have the controls. Anyone can add songs."
            mayControl -> "Everyone has the controls."
            else -> "The host has the controls. You can add songs."
        }
        return "$who $controls"
    }

    fun watch(w: Watcher) { watchers += w }
    fun forget(w: Watcher) { watchers -= w }
    private fun tell() = watchers.toList().forEach { it.togetherChanged() }

    /** The room code in what somebody typed or pasted -- the code, spaced or dashed, or the room's address. */
    fun codeIn(text: String): String? =
        text.trim().trimEnd('/').substringAfterLast('/').substringBefore('?').uppercase().filter { it.isLetterOrDigit() }
            .takeIf { code -> code.length == 6 && code.all { it in "ABCDEFGHJKMNPQRSTUVWXYZ23456789" } }

    // --- The server. Off the main thread ---

    private fun open(method: String, path: String, body: String? = null, token: String? = Account.roomToken): HttpURLConnection {
        val c = URL(BASE + path).openConnection() as HttpURLConnection
        c.connectTimeout = 10_000
        c.readTimeout = 15_000
        c.requestMethod = method
        c.setRequestProperty("Accept", "application/json")
        token?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        return c
    }

    private fun refusal(c: HttpURLConnection): Refused {
        val said = runCatching { JSONObject(c.errorStream?.use { it.readBytes().decodeToString() }.orEmpty()).optString("error") }.getOrDefault("")
        return Refused(said.ifEmpty { "Listen Together answered ${c.responseCode}" }, c.responseCode == 401 || c.responseCode == 404)
    }

    private fun ask(method: String, path: String, body: String? = null): JSONObject {
        val c = try { open(method, path, body).also { it.responseCode } } catch (e: IOException) { throw IOException("The room could not be reached. Check your connection.") }
        if (c.responseCode !in 200..299) throw refusal(c)
        return JSONObject(c.inputStream.use { it.readBytes().decodeToString() })
    }

    private fun clockOffset(): Long {
        var best = Long.MAX_VALUE
        var found = 0L
        repeat(5) {
            val sent = System.currentTimeMillis()
            val server = ask("GET", "/api/time").getLong("now")
            val received = System.currentTimeMillis()
            if (received - sent < best) { best = received - sent; found = server - (sent + received) / 2 }
        }
        return found
    }

    private fun read(o: JSONObject): Room {
        val r = o.getJSONObject("room")
        val queue = r.getJSONArray("queue")
        val songs = (0 until queue.length()).map { i ->
            val s = queue.getJSONObject(i)
            Song(
                s.getString("item"),
                Track(s.getString("provider"), s.getString("id"), s.getString("title"), s.optString("artist"),
                    if (s.isNull("artwork")) null else s.optString("artwork"), if (s.isNull("durationMs")) 0 else s.optLong("durationMs"), s.getString("url")),
            )
        }
        val members = o.optJSONArray("members")?.let { a -> (0 until a.length()).map { i -> a.getJSONObject(i).let { Member(it.optString("name"), it.optBoolean("host")) } } }.orEmpty()
        return Room(o.getString("code"), o.getInt("version"), r.getLong("hostId"), r.optBoolean("everyone"), songs, r.optInt("at"),
            r.optBoolean("playing"), r.optLong("positionMs"), r.optLong("since"), members)
    }

    // --- Joining and leaving. On the main thread ---

    /** A new room, with the song that is on here as its first. */
    fun start() {
        val on = Player.current
        val at = Player.positionMs
        enter(on?.let { it to at }) { ask("POST", "/api/rooms", "{}").getString("code") }
    }

    fun join(text: String) {
        val code = codeIn(text)
        if (code == null) { message = "A room's code is six letters and numbers."; tell() } else enter(null) { code }
    }

    private fun enter(first: Pair<Track, Int>?, find: () -> String) {
        leave()
        val mine = attempt
        busy = true; message = null
        tell()
        var bring = first
        Thread {
            var wait = 1_000L
            var joined = false
            try {
                val id = ask("GET", "/api/me").getJSONObject("user").getLong("id")
                val code = find()
                val clock = clockOffset()
                main.post { if (mine == attempt) { me = id; offset = clock } }
                while (mine == attempt) {
                    try {
                        listen(code, mine) { view ->
                            joined = true; wait = 1_000
                            main.post {
                                if (mine != attempt) return@post
                                live = true
                                val empty = view.queue.isEmpty()
                                take(view)
                                bring?.let { (track, at) ->
                                    bring = null
                                    if (empty) { add(track); if (at > 0) act(JSONObject().put("type", "seek").put("positionMs", at)) }
                                }
                            }
                        }
                        Thread.sleep(500)
                    } catch (e: Refused) {
                        if (e.over || !joined) throw e
                    } catch (e: IOException) {
                        if (!joined) throw e
                        main.post { if (mine == attempt) { live = false; tell() } }
                        Thread.sleep(wait)
                        wait = (wait * 2).coerceAtMost(15_000)
                    }
                }
            } catch (e: Exception) {
                main.post { if (mine == attempt) { leave(); message = e.message ?: "The room could not be joined."; tell() } }
            }
        }.start()
    }

    private fun listen(code: String, mine: Int, onView: (Room) -> Unit) {
        val c = open("GET", "/api/rooms/$code/events")
        connection = c
        try {
            // The server says it is there every twenty seconds.
            c.readTimeout = 45_000
            if (c.responseCode !in 200..299) throw refusal(c)
            var event = ""
            c.inputStream.bufferedReader().use { lines ->
                while (mine == attempt) {
                    val line = lines.readLine() ?: return
                    when {
                        line.startsWith("event:") -> event = line.substringAfter(':').trim()
                        line.startsWith("data:") -> {
                            if (event == "ended") throw Refused("The room has ended.", true)
                            runCatching { read(JSONObject(line.substringAfter(':'))) }.getOrNull()?.let(onView)
                        }
                        line.isEmpty() -> event = ""
                    }
                }
            }
        } finally {
            connection = null
            c.disconnect()
        }
    }

    /** The music plays on here, as this listener's own. */
    fun leave() {
        val code = room?.code
        attempt++
        val open = connection
        room = null; busy = false; live = false; message = null
        loaded = null; wasPlaying = false
        main.removeCallbacks(keeping)
        Thread {
            runCatching { open?.disconnect() }
            if (code != null) runCatching { ask("DELETE", "/api/rooms/$code") }
        }.start()
        tell()
    }

    // --- In the room. On the main thread ---

    private val keeping = object : Runnable {
        override fun run() {
            keep()
            main.postDelayed(this, 500)
        }
    }

    private fun take(view: Room) {
        val before = room
        if (before != null && view.version < before.version) return
        room = view
        busy = false
        if (before == null) main.postDelayed(keeping, 500)
        if (before == null || before.queue.map { it.item } != view.queue.map { it.item } || before.at != view.at) {
            Player.roomQueue(view.queue.map { it.track }, if (view.song == null) -1 else view.at)
        }
        keep()
        tell()
    }

    /** Makes the player what the room is. */
    private fun keep() {
        val r = room ?: return
        val now = System.currentTimeMillis()
        val song = r.song
        if (song == null) {
            if (loaded != null) Player.stop()
            loaded = null; wasPlaying = false
            return
        }
        val wanted = r.positionAt(now + offset)
        if (song.item != loaded) {
            if (!r.playing) {
                if (loaded != null || Player.playing) Player.pause()
                wasPlaying = false
                return
            }
            loaded = song.item; wasPlaying = true; seekAt = now; measured = true
            Player.roomStart(r.at)
            return
        }
        if (r.playing != wasPlaying) {
            wasPlaying = r.playing
            if (!r.playing) {
                Player.pause()
                if (abs(Player.positionMs - wanted) > CLOSE_ENOUGH_MS) Player.roomSeek(wanted.toInt())
                return
            }
            seekAt = now - SETTLE_MS
            Player.roomResume()
        }
        // Paused here alone -- a call, headphones pulled out -- is left paused.
        if (!r.playing || !Player.playing) return
        val actual = Player.positionMs.toLong()
        if (!measured && now - seekAt > 1_500) {
            lag = (lag + (wanted - actual) / 2).coerceIn(0, 1_500)
            measured = true
        }
        if (now - seekAt < SETTLE_MS || abs(wanted - actual) < CLOSE_ENOUGH_MS) return
        if (song.track.durationMs > 0 && wanted >= song.track.durationMs - 1_000) return
        seekAt = now; measured = false
        Player.roomSeek((wanted + lag).toInt())
    }

    private fun act(action: JSONObject, quiet: Boolean = false) {
        val code = room?.code ?: return
        // One at a time, so that a room is told things in the order they were pressed.
        sending.execute {
            try {
                val view = read(ask("POST", "/api/rooms/$code", action.toString()))
                main.post { if (room?.code == code) take(view) }
            } catch (e: Exception) {
                if (!quiet) main.post { message = e.message; tell() }
            }
        }
    }

    fun control(type: String, fill: JSONObject.() -> Unit = {}) {
        if (mayControl) act(JSONObject().put("type", type).apply(fill))
        else { message = "Only the host has the controls in this room. You can still add songs."; tell() }
    }

    fun item(index: Int, type: String) {
        room?.queue?.getOrNull(index)?.let { song -> control(type) { put("item", song.item) } }
    }

    fun add(track: Track, next: Boolean = false, now: Boolean = false) {
        val song = JSONObject().put("provider", track.provider).put("id", track.id).put("title", track.title).put("artist", track.artist)
            .put("durationMs", if (track.durationMs > 0) track.durationMs else JSONObject.NULL).put("artwork", track.artworkUrl ?: JSONObject.NULL).put("url", track.sourceUrl)
        act(JSONObject().put("type", "add").put("track", song).put("next", next).put("now", now))
    }

    fun everyone(on: Boolean) = act(JSONObject().put("type", "everyone").put("on", on))

    fun toggle() {
        val r = room ?: return
        when {
            r.song == null -> { message = "Add a song to start."; tell() }
            !r.playing -> control("play")
            // Paused here and not in the room: this listener's own pause, undone.
            !Player.playing && !Player.loading -> if (Player.durationMs > 0 && Player.error == null) { seekAt = 0; Player.roomResume() } else { loaded = null; keep() }
            mayControl -> act(JSONObject().put("type", "pause"))
            else -> Player.pause()
        }
    }

    fun ended() {
        loaded?.let { act(JSONObject().put("type", "ended").put("item", it), quiet = true) }
    }
}
