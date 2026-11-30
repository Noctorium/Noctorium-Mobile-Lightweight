package app.noctorium.lite

import org.json.JSONObject
import java.net.URLEncoder

/**
 * Somebody on Noctorium, as the account service says them, in the words every Noctorium says them in. Two people who
 * follow each other are friends.
 */
class Person(said: JSONObject) {
    val username: String = said.optString("username")
    val name: String = said.optString("name")
    val avatarUrl: String? = if (said.isNull("avatarUrl")) null else said.optString("avatarUrl")
    val following = said.optBoolean("following")
    val followsYou = said.optBoolean("followsYou")

    val line = "@$username" + when {
        said.optBoolean("friends") -> " · Friends"
        followsYou -> " · Follows you"
        said.optBoolean("private") -> " · Private"
        else -> ""
    }
    val followLabel = if (following) "Following" else if (followsYou) "Follow back" else "Follow"
    val about = when {
        !said.optBoolean("visible", true) -> "This account is private. Follow each other to be friends and see the rest."
        said.isNull("followers") -> ""
        else -> said.optInt("followers").let { "$it follower${if (it == 1) "" else "s"}" } + " · follows ${said.optInt("followed")}"
    }
}

/** Finding and following people. Everything here is on the main thread; [changed] hears of every change. */
object People {
    val LISTS = listOf("friends", "followers", "following")

    var query = ""; private set
    var list = "friends"; private set
    var found = emptyList<Person>(); private set
    var opened: Person? = null; private set
    var loading = false; private set
    var error: String? = null; private set
    var changed: (() -> Unit)? = null
    private var asked = 0

    val searching get() = query.trim().removePrefix("@").length >= 2
    val nobody get() = when {
        searching -> "Nobody by that name."
        list == "friends" -> "No friends yet. Follow somebody; when they follow you back, they are here."
        else -> "Nobody yet."
    }

    private fun path(username: String) = "/api/people/" + URLEncoder.encode(username, "UTF-8")

    /** Looks for [query], or with none shows [list]. */
    fun show(query: String, list: String = this.list) {
        this.query = query; this.list = list
        found = emptyList(); opened = null; error = null; loading = true
        val mine = ++asked
        changed?.invoke()
        Account.ask(if (searching) "/api/people?q=" + URLEncoder.encode(query.trim(), "UTF-8") else "/api/people?list=$list") { said, wrong ->
            if (mine != asked) return@ask
            loading = false
            error = wrong
            found = said?.optJSONArray("people")?.let { all -> List(all.length()) { Person(all.getJSONObject(it)) } }.orEmpty()
            changed?.invoke()
        }
    }

    fun open(username: String) = person(username, null) { opened = it }
    fun close() { opened = null; changed?.invoke() }

    /** `follow`, `unfollow` or `remove`. */
    fun act(username: String, action: String) = person(username, action) { now ->
        found = found.map { if (it.username == now.username) now else it }
        if (opened?.username == now.username) opened = now
        Account.refresh()
    }

    private fun person(username: String, action: String?, then: (Person) -> Unit) {
        val mine = asked
        Account.ask(path(username), action?.let { JSONObject().put("action", it).toString() }) { said, wrong ->
            error = wrong
            // Somebody opened before another search was made is not opened over it.
            said?.optJSONObject("person")?.let { if (action != null || mine == asked) then(Person(it)) }
            changed?.invoke()
        }
    }

    fun clear() {
        asked++
        query = ""; list = "friends"; found = emptyList(); opened = null; loading = false; error = null
    }
}
