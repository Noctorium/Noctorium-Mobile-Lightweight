package app.noctorium.lite

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.PopupMenu
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayOutputStream
import java.io.IOException

// The theme's colours, put on as the activity is made and left until it is made again: see wearTheme.
private var BG = 0
private var CARD = 0
private var TEXT = 0
private var MUTED = 0
private var ACCENT = 0
/** What is written on the accent. */
private var ON_ACCENT = 0
private var ERROR = 0
private const val PICK_PICTURE = 7

/**
 * Every screen of Noctorium Lite, drawn in code from Android's own views: Home, Search, Library, a playlist, and
 * Now playing over them, with the mini player and the three tabs along the bottom.
 */
class MainActivity : Activity(), Player.Listener, Account.Watcher, Together.Watcher {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var content: FrameLayout
    private lateinit var mini: LinearLayout
    private lateinit var miniCover: ImageView
    private lateinit var miniTitle: TextView
    private lateinit var miniArtist: TextView
    private lateinit var miniPlay: ImageButton
    private lateinit var miniProgress: ProgressBar
    private val tabs = mutableListOf<TextView>()
    private var tab = 0

    /** The screens opened on top of a tab, for Back. */
    private val stack = mutableListOf<View>()
    private var nowPlaying: NowPlaying? = null
    private var searchState = SearchScreenState()
    private var homeAvatar: FrameLayout? = null
    private var account: AccountScreen? = null
    private var roomCard: LinearLayout? = null
    private var lastRoomMessage: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        Store.init(this)
        wearTheme()
        super.onCreate(savedInstanceState)
        Player.init(this)
        Account.init(this)
        window.statusBarColor = BG
        window.navigationBarColor = CARD

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG) }
        content = FrameLayout(this).apply { setBackgroundColor(BG) }
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(BG))
        root.addView(content, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(buildMini(), LinearLayout.LayoutParams(-1, -2))
        root.addView(buildTabs(), LinearLayout.LayoutParams(-1, dp(56)))
        setContentView(root)
        // Android 15 draws every app under the status and navigation bars; keep the screens clear of them.
        root.setOnApplyWindowInsetsListener { view, insets ->
            @Suppress("DEPRECATION")
            view.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        selectTab(0)
        // Made again for a new theme, it has already done what it was opened for.
        if (savedInstanceState == null) handleShare(intent)
    }

    /** Takes the colours of the theme chosen, before anything is drawn in them. */
    private fun wearTheme() {
        val theme = Looks.theme(Store.theme)
        BG = theme.page
        CARD = theme.card
        TEXT = theme.text
        MUTED = theme.muted
        ACCENT = Looks.accents.firstOrNull { it.first == Store.accent }?.second ?: theme.accent
        ON_ACCENT = if (bright(ACCENT)) 0xFF0B0A10.toInt() else Color.WHITE
        ERROR = if (theme.light) 0xFFC62828.toInt() else 0xFFFF8A80.toInt()
        setTheme(if (theme.light) android.R.style.Theme_Material_Light_NoActionBar else android.R.style.Theme_Material_NoActionBar)
        if (theme.light) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = (if (Build.VERSION.SDK_INT >= 23) View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR else 0) or
                (if (Build.VERSION.SDK_INT >= 26) View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR else 0)
        }
    }

    /** Whether dark writing reads on [colour] better than white does. */
    private fun bright(colour: Int): Boolean {
        fun part(value: Int) = (value / 255.0).let { if (it <= 0.03928) it / 12.92 else Math.pow((it + 0.055) / 1.055, 2.4) }
        return 0.2126 * part(Color.red(colour)) + 0.7152 * part(Color.green(colour)) + 0.0722 * part(Color.blue(colour)) > 0.18
    }

    /** The themes and the accents, each shown in its own colours; choosing one draws everything again in it. */
    private fun appearanceScreen(): View {
        fun choose(change: () -> Unit) { change(); recreate() }
        val column = column()
        column.addView(heading("Appearance"))
        column.addView(subheading("Accent"))
        for ((name, colour) in Looks.accents) {
            val on = Store.accent.ifEmpty { Looks.accents[0].first } == name
            column.addView(swatchRow(name, BG, colour ?: Looks.theme(Store.theme).accent, TEXT, on) { choose { Store.accent = if (colour == null) "" else name } })
        }
        column.addView(subheading("Theme"))
        for (theme in Looks.themes) {
            column.addView(swatchRow(theme.name, theme.page, theme.accent, theme.text, theme.key == Store.theme) { choose { Store.theme = theme.key } })
        }
        // Here, as Lite's one page of choices: songs kept as they play, on Wi-Fi, to play again with no signal.
        column.addView(subheading("Song cache"))
        column.addView(swatchRow("Keep songs as they play, on Wi-Fi", BG, ACCENT, TEXT, SongCache.on) { choose { SongCache.on = true } })
        column.addView(swatchRow("Don't keep songs", BG, ACCENT, TEXT, !SongCache.on) { choose { SongCache.on = false } })
        val kept = SongCache.bytes() / (1024 * 1024)
        column.addView(swatchRow("Empty the cache ($kept MB of ${SongCache.MAX_BYTES / (1024 * 1024)} MB)", BG, ERROR, TEXT, false) { choose { SongCache.clear() } })
        // The home screen's icon: one launcher entry per icon (the manifest's aliases), exactly one switched on.
        column.addView(subheading("App icon"))
        val classicIcon = android.content.ComponentName(this, "app.noctorium.lite.IconClassic")
        val newIcon = android.content.ComponentName(this, "app.noctorium.lite.IconNew")
        val classic = packageManager.getComponentEnabledSetting(classicIcon) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        fun useIcon(useClassic: Boolean) {
            for ((name, on) in listOf(newIcon to !useClassic, classicIcon to useClassic)) {
                packageManager.setComponentEnabledSetting(
                    name,
                    if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                    PackageManager.DONT_KILL_APP,
                )
            }
        }
        column.addView(swatchRow("New: the purple drawing", BG, ACCENT, TEXT, !classic) { choose { useIcon(false) } })
        column.addView(swatchRow("Classic: the winged picture", BG, ACCENT, TEXT, classic) { choose { useIcon(true) } })
        // Other sites' links: Android 12 and later open them here only once allowed on the app's Open by default page.
        column.addView(subheading("Open music links in Noctorium Lite"))
        column.addView(text("YouTube, YouTube Music and SoundCloud links tapped in a chat or a browser can open here and play. Android only allows it once you turn on Open supported links and tick the addresses.", 14, MUTED).apply { setPadding(dp(16), 0, dp(16), dp(8)) })
        column.addView(swatchRow("Open by default", BG, ACCENT, TEXT, false) {
            val page = if (Build.VERSION.SDK_INT >= 31) android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS else android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
            runCatching { startActivity(Intent(page, Uri.parse("package:$packageName"))) }
                .recoverCatching { startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
        })
        return scroll(column)
    }

    private fun swatchRow(name: String, page: Int, accent: Int, ink: Int, on: Boolean, choose: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        background = rounded(page, 14).apply { setStroke(dp(if (on) 2 else 1), if (on) ACCENT else CARD) }
        setPadding(dp(14), dp(12), dp(14), dp(12))
        addView(View(context).apply { background = rounded(accent, 9) }, LinearLayout.LayoutParams(dp(18), dp(18)))
        addView(text(name, 15, ink, bold = on).apply { setPadding(dp(12), 0, 0, 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        if (on) addView(text("\u2713", 16, accent, bold = true))
        contentDescription = if (on) "$name, chosen" else name
        isClickable = true
        isFocusable = true
        setOnClickListener { if (!on) choose() }
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), dp(4), dp(16), dp(4)) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShare(intent)
    }

    override fun onStart() { super.onStart(); Player.listen(this); Account.watch(this); Together.watch(this); changed(); tick() }
    override fun onStop() { Player.forget(this); Account.forget(this); Together.forget(this); main.removeCallbacksAndMessages(null); super.onStop() }

    /** The account card is on Library: drawn again when signing in moves on, unless a playlist is open over it. */
    override fun accountChanged() {
        homeAvatar?.let { fillAvatar(it) }
        account?.takeIf { it.view.parent != null }?.refresh()
        if (tab == 2 && stack.isEmpty() && nowPlaying == null) selectTab(2)
    }

    /** The room's card is on Library, filled again as it changes; why something was refused is said wherever it was pressed. */
    override fun togetherChanged() {
        roomCard?.let { fillRoom(it) }
        val said = Together.message
        if (said != null && said != lastRoomMessage) toast(said)
        lastRoomMessage = said
    }

    override fun changed() {
        val track = Player.current
        mini.visibility = if (track == null) View.GONE else View.VISIBLE
        if (track != null) {
            miniTitle.text = track.title
            miniArtist.text = Player.error ?: if (Player.loading) "Loading…" else track.artist
            if (miniCover.tag != track.artworkUrl) Images.into(miniCover, track.artworkUrl, dp(44))
            miniPlay.setImageResource(if (Player.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
        }
        nowPlaying?.refresh()
    }

    /** The seek bars move twice a second while something plays. */
    private fun tick() {
        main.removeCallbacksAndMessages(null)
        main.postDelayed(object : Runnable {
            override fun run() {
                val d = Player.durationMs
                miniProgress.progress = if (d > 0) (Player.positionMs * 1000L / d).toInt() else 0
                nowPlaying?.tick()
                main.postDelayed(this, 500)
            }
        }, 500)
    }

    @Deprecated("Back, before predictive back")
    override fun onBackPressed() {
        when {
            nowPlaying != null -> closeNowPlaying()
            stack.isNotEmpty() -> { content.removeView(stack.removeAt(stack.size - 1)); stack.lastOrNull()?.visibility = View.VISIBLE }
            else -> @Suppress("DEPRECATION") super.onBackPressed()
        }
    }

    // --- Bottom: the mini player and the tabs ---

    private fun buildMini(): View {
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(CARD) }
        miniProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 1000; progressTintList = ColorStateList.valueOf(ACCENT); progressBackgroundTintList = ColorStateList.valueOf(0x33FFFFFF)
        }
        column.addView(miniProgress, LinearLayout.LayoutParams(-1, dp(2)))
        val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(10), dp(8), dp(4), dp(8)) }
        miniCover = cover(44)
        row.addView(miniCover, LinearLayout.LayoutParams(dp(44), dp(44)))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
        miniTitle = text("", 15, TEXT, bold = true); miniArtist = text("", 13, MUTED)
        texts.addView(miniTitle); texts.addView(miniArtist)
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        miniPlay = iconButton(android.R.drawable.ic_media_play) { Player.toggle() }
        row.addView(miniPlay)
        row.addView(iconButton(android.R.drawable.ic_media_next) { Player.next() })
        row.setOnClickListener { openNowPlaying() }
        column.addView(row)
        // Shown, progress line and all, only once something is in the queue.
        mini = column
        mini.visibility = View.GONE
        return column
    }

    private fun buildTabs(): View {
        val bar = LinearLayout(this).apply { setBackgroundColor(CARD) }
        listOf("Home", "Search", "Library").forEachIndexed { i, name ->
            val tab = text(name, 14, MUTED, bold = true).apply {
                gravity = Gravity.CENTER
                setOnClickListener { selectTab(i) }
            }
            tabs += tab
            bar.addView(tab, LinearLayout.LayoutParams(0, -1, 1f))
        }
        return bar
    }

    private fun selectTab(i: Int) {
        closeNowPlaying()
        stack.clear()
        content.removeAllViews()
        tab = i
        tabs.forEachIndexed { j, t -> t.setTextColor(if (i == j) ACCENT else MUTED) }
        content.addView(
            when (i) {
                0 -> homeScreen()
                1 -> searchScreen()
                else -> libraryScreen()
            },
        )
    }

    /** A screen on top of the tab, such as a playlist; Back takes it off again. */
    private fun push(view: View) {
        closeNowPlaying()
        content.getChildAt(content.childCount - 1)?.visibility = View.GONE
        stack += view
        content.addView(view)
    }

    // --- Home ---

    private fun homeScreen(): View {
        val column = column()
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(16), 0, dp(4)) }
        // The picture opens a choice of the account or its Stats, as in the other apps.
        homeAvatar = avatar(40).apply {
            contentDescription = "Noctorium account"
            setOnClickListener { picture ->
                PopupMenu(this@MainActivity, picture).apply {
                    menu.add("Account").setOnMenuItemClickListener { openAccount(); true }
                    menu.add("Stats").setOnMenuItemClickListener { push(StatsScreen().view); true }
                    menu.add("Appearance").setOnMenuItemClickListener { push(appearanceScreen()); true }
                }.show()
            }
        }
        top.addView(homeAvatar, LinearLayout.LayoutParams(dp(40), dp(40)))
        top.addView(heading("Noctorium").apply { setPadding(dp(12), 0, dp(16), 0) }, LinearLayout.LayoutParams(0, -2, 1f))
        column.addView(top)
        val recent = Store.recent
        if (recent.isNotEmpty()) {
            column.addView(subheading("Played lately"))
            recent.take(5).forEachIndexed { i, t -> column.addView(trackRow(t) { Player.play(recent, i) }) }
        }
        val loading = text("Loading what is on…", 14, MUTED).apply { setPadding(dp(16), dp(16), dp(16), dp(16)) }
        column.addView(loading)
        fun failed(why: String) {
            loading.text = "$why. Tap to try again."
            loading.setOnClickListener { selectTab(0) }
        }
        background({ Api.home() }, ::failed) { sections ->
            column.removeView(loading)
            sections.forEach { section ->
                column.addView(subheading(section.title))
                if (section.playlists.isNotEmpty()) column.addView(playlistShelf(section.playlists))
                section.tracks.take(6).forEachIndexed { i, t -> column.addView(trackRow(t) { Player.play(section.tracks, i) }) }
            }
        }
        return scroll(column)
    }

    // --- Search ---

    private class SearchScreenState(var query: String = "", var tracks: List<Track> = emptyList(), var playlists: List<Playlist> = emptyList())

    private fun searchScreen(): View {
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val box = EditText(this).apply {
            hint = "Songs, artists, or a link"
            setText(searchState.query)
            setSingleLine()
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setTextColor(TEXT); setHintTextColor(MUTED)
            background = rounded(CARD, 12)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        column.addView(box, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(12), dp(12), dp(12), dp(6)) })
        val modes = LinearLayout(this).apply { setPadding(dp(12), 0, dp(12), dp(6)) }
        val list = ListView(this).apply { divider = null; selector = rounded(0x22FFFFFF, 8) }
        val status = text("", 14, MUTED).apply { setPadding(dp(16), dp(8), dp(16), dp(8)) }
        val names = listOf("HYBRID" to "Both", "YOUTUBE_MUSIC" to "YouTube Music", "SOUNDCLOUD" to "SoundCloud")
        fun show() {
            val rows = searchState.playlists.map<Playlist, Any> { it } + searchState.tracks
            list.adapter = Rows(rows)
        }
        fun run() {
            val q = box.text.toString().trim()
            if (q.isEmpty()) return
            searchState.query = q
            (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(box.windowToken, 0)
            status.text = "Searching…"
            if (q.startsWith("http://") || q.startsWith("https://") || q.contains("youtu.be/") || q.contains("soundcloud.com/")) {
                return openLink(q) { status.text = it }
            }
            background({ Api.search(q, Store.searchMode) }, { status.text = it }) { (tracks, playlists) ->
                searchState.tracks = tracks; searchState.playlists = playlists.take(6)
                status.text = if (tracks.isEmpty() && playlists.isEmpty()) "Nothing found for “$q”." else ""
                show()
            }
        }
        names.forEach { (mode, label) ->
            val chip = text(label, 13, if (Store.searchMode == mode) ON_ACCENT else TEXT, bold = true).apply {
                setPadding(dp(12), dp(6), dp(12), dp(6))
                background = rounded(if (Store.searchMode == mode) ACCENT else CARD, 14)
                setOnClickListener {
                    Store.searchMode = mode
                    for (k in 0 until modes.childCount) (modes.getChildAt(k) as TextView).let { c ->
                        val on = names[k].first == mode
                        c.setTextColor(if (on) ON_ACCENT else TEXT); c.background = rounded(if (on) ACCENT else CARD, 14)
                    }
                    run()
                }
            }
            modes.addView(chip, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        }
        column.addView(modes)
        column.addView(status)
        column.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        box.setOnEditorActionListener { _, action, event ->
            if (action == EditorInfo.IME_ACTION_SEARCH || event?.keyCode == KeyEvent.KEYCODE_ENTER) { run(); true } else false
        }
        if (searchState.tracks.isNotEmpty() || searchState.playlists.isNotEmpty()) show() else box.requestFocus()
        return column
    }

    /** A link typed or shared: a song plays at once, a playlist opens. */
    private fun openLink(url: String, failed: (String) -> Unit = { toast(it) }) {
        background({ Api.link(url) }, failed) { opened ->
            when {
                opened.track != null -> { Player.play(listOf(opened.track), 0); failed("") }
                opened.playlistKey != null -> { failed(""); openPlaylist(Playlist(opened.playlistKey, "Playlist", "", null, 0)) }
                else -> failed("That link has nothing to play")
            }
        }
    }

    private fun handleShare(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) { intent.dataString?.let { openLink(it) }; return } // a link tapped anywhere
        if (intent?.action != Intent.ACTION_SEND) return
        val shared = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        Regex("""https?://\S+""").find(shared)?.value?.let { openLink(it) }
    }

    // --- Library ---

    private fun libraryScreen(): View {
        val column = column()
        column.addView(heading("Library"))
        column.addView(accountCard())
        column.addView(roomCard(), LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(16), dp(10), dp(16), 0) })
        val liked = Store.liked
        column.addView(subheading("Liked songs · ${liked.size}"))
        if (liked.isEmpty()) column.addView(text("Long-press a song and choose Like to keep it here.", 14, MUTED).apply { setPadding(dp(16), 0, dp(16), dp(12)) })
        else {
            column.addView(actionRow({ Player.play(liked, 0) }, { Player.play(liked.shuffled(), 0) }))
            liked.forEachIndexed { i, t -> column.addView(trackRow(t) { Player.play(liked, i) }) }
        }
        val recent = Store.recent
        if (recent.isNotEmpty()) {
            column.addView(subheading("Played lately"))
            recent.forEachIndexed { i, t -> column.addView(trackRow(t) { Player.play(recent, i) }) }
        }
        return scroll(column)
    }

    /**
     * The Noctorium account: sign in with a code on the service's page -- Discord, Telegram or email -- and
     * what plays here is counted, and shown as your Discord status and Telegram bio.
     */
    /** Listen together: making or joining a room, and, in one, its code, who is there and whose the controls are. */
    private fun roomCard(): View = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(CARD, 14)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        roomCard = this
        fillRoom(this)
    }

    private var roomShown: String? = null

    private fun fillRoom(card: LinearLayout) {
        val room = Together.room
        // Drawn again only when it would look different, so that a code being typed is not taken away.
        val shown = listOf(Together.says, room?.code, room?.members?.map { it.name to it.host }, room?.everyone, Together.busy, Account.signedIn).toString()
        if (card.childCount > 0 && shown == roomShown) return
        roomShown = shown
        card.removeAllViews()
        fun row(vararg views: View) = card.addView(LinearLayout(this).apply {
            setPadding(0, dp(10), 0, 0)
            gravity = Gravity.CENTER_VERTICAL
            views.forEach { addView(it, LinearLayout.LayoutParams(if (it is EditText) 0 else -2, -2, if (it is EditText) 1f else 0f).apply { rightMargin = dp(8) }) }
        }, LinearLayout.LayoutParams(-1, -2))
        card.addView(text("Listen together", 16, TEXT, bold = true))
        card.addView(text(if (Account.signedIn || room != null) Together.says else "Rooms are for people with a Noctorium account. Sign in above.", 13, MUTED).apply { maxLines = 3 })
        when {
            room != null -> {
                card.addView(text(room.code, 28, ACCENT, bold = true))
                card.addView(text(room.members.joinToString { if (it.host) "${it.name} (host)" else it.name }, 14, TEXT).apply { maxLines = 3 })
                if (Together.isHost) row(pill(if (room.everyone) "Controls: everyone" else "Controls: only you", false) { Together.everyone(!room.everyone) })
                row(
                    pill("Send the link", true) {
                        runCatching { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, Together.link), null)) }
                    },
                    pill("Leave", false) { Together.leave() },
                )
            }
            Account.signedIn && !Together.busy -> {
                val code = EditText(this).apply { hint = "Room code or link"; setTextColor(TEXT); setHintTextColor(MUTED); textSize = 15f; maxLines = 1; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS }
                row(pill("Start a room", true) { Together.start() })
                row(code, pill("Join", false) { Together.join(code.text.toString()) })
            }
        }
    }

    private fun accountCard(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(CARD, 14)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        fun line(value: String, sp: Int, color: Int, bold: Boolean = false) =
            text(value, sp, color, bold).apply { maxLines = 4; setPadding(0, 0, 0, dp(6)) }
        val button = ::pill
        val buttons = LinearLayout(this).apply { setPadding(0, dp(4), 0, 0) }
        fun add(b: View) = buttons.addView(b, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
        val open = { link: String -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) }.onFailure { toast("No browser to open the page in") }; Unit }
        val code = Account.code
        when {
            Account.signedIn -> {
                card.addView(line("Noctorium account", 16, TEXT, bold = true))
                card.addView(line("Signed in as ${Account.name} · ${Account.streams} listens", 14, MUTED))
                add(button("Sign out", false) { Account.signOut() })
            }
            code != null -> {
                card.addView(line("Allow Noctorium Lite in your browser. Check it shows this code:", 14, MUTED))
                card.addView(line(code, 26, TEXT, bold = true).apply { letterSpacing = 0.1f })
                card.addView(line("Waiting for you to allow it…", 13, MUTED))
                add(button("Open page", true) { Account.url?.let(open) })
                add(button("Cancel", false) { Account.cancel() })
            }
            else -> {
                card.addView(line("Noctorium account", 16, TEXT, bold = true))
                card.addView(line(Account.message ?: "Sign in with Discord, Telegram or email to count your listening, show what you play on Discord and Telegram, and scrobble to the Last.fm and ListenBrainz linked to your account.", 14, MUTED))
                add(button("Sign in", true) { Account.signIn(open) })
            }
        }
        card.addView(buttons)
        return FrameLayout(this).apply {
            setPadding(dp(16), dp(4), dp(16), dp(8))
            addView(card)
        }
    }

    private fun pill(label: String, filled: Boolean, onClick: () -> Unit) = text(label, 14, if (filled) ON_ACCENT else TEXT, bold = true).apply {
        setPadding(dp(16), dp(9), dp(16), dp(9))
        background = rounded(if (filled) ACCENT else BG, 18)
        setOnClickListener { onClick() }
    }

    // --- The Noctorium account screen, opened from the picture on Home ---

    private fun openAccount() {
        val screen = AccountScreen()
        account = screen
        push(screen.view)
    }

    /** The listener's round picture, over the initial of their name, which shows until it loads or when there is none. */
    private fun avatar(sizeDp: Int) = FrameLayout(this).apply {
        background = rounded(CARD, sizeDp / 2)
        clipToOutline = true
        tag = sizeDp
        addView(text("", sizeDp * 2 / 5, ACCENT, bold = true).apply { gravity = Gravity.CENTER }, FrameLayout.LayoutParams(-1, -1))
        addView(ImageView(this@MainActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP }, FrameLayout.LayoutParams(-1, -1))
        fillAvatar(this)
    }

    private fun fillAvatar(frame: FrameLayout) {
        (frame.getChildAt(0) as TextView).text = Account.name.take(1).uppercase().ifEmpty { "?" }
        val image = frame.getChildAt(1) as ImageView
        if (image.tag != Account.avatarUrl) Images.into(image, Account.avatarUrl, dp(frame.tag as Int))
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (requestCode == PICK_PICTURE && resultCode == RESULT_OK && uri != null) account?.upload(uri)
    }

    /** The picture at [uri] as the 256-pixel square JPEG the account service keeps, cropped from its middle. */
    // shortcut: a photo's EXIF rotation is not applied, so a sideways phone photo stays sideways; fix if people hit it.
    private fun squareJpeg(uri: Uri): ByteArray {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 256) sample *= 2
        val full = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: throw IOException("That picture could not be opened")
        val side = minOf(full.width, full.height)
        val square = Bitmap.createScaledBitmap(Bitmap.createBitmap(full, (full.width - side) / 2, (full.height - side) / 2, side, side), 256, 256, true)
        return ByteArrayOutputStream().also { square.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }

    /**
     * Signing in and out, and once signed in what the account page on the service offers: the picture, the name,
     * the email, the password and deleting, with the password and two-step code a change asks for.
     */
    private inner class AccountScreen {
        val view = FrameLayout(this@MainActivity).apply { setBackgroundColor(BG); isClickable = true }
        private var shown = ""
        private var busy = false
        private var picture: FrameLayout? = null
        private var who: TextView? = null
        private var status: TextView? = null

        init { refresh() }

        /** Built again when what it offers changes; otherwise only the picture and name move, keeping what is typed. */
        fun refresh() {
            val state = listOf(Account.signedIn, Account.code, Account.message, Account.avatarUrl == null, Account.hasPassword,
                Account.totp, Account.telegramCodes, Account.discordLinked, Account.telegramLinked, Account.username, Account.isPrivate).joinToString("|")
            if (state != shown) {
                shown = state
                view.removeAllViews()
                view.addView(scroll(build()))
            }
            picture?.let { fillAvatar(it) }
            fillPeople()
            who?.text = listOf(Account.name, Account.email, "${Account.streams} listens").filter { it.isNotEmpty() }.joinToString(" · ")
        }

        fun upload(uri: Uri) = run("Sending the picture") { done ->
            background({ squareJpeg(uri) }, { done(it) }) { Account.upload(it, done) }
        }

        /** One change at a time, its outcome said under the picture. */
        private fun run(doing: String, work: ((String?) -> Unit) -> Unit) {
            if (busy) return
            busy = true
            status?.apply { text = "$doing…"; setTextColor(MUTED) }
            work { error ->
                busy = false
                status?.apply { text = error ?: "Saved."; setTextColor(if (error == null) MUTED else ERROR) }
            }
        }

        private fun build(): View {
            val column = column()
            column.addView(text("‹  Noctorium account", 18, TEXT, bold = true).apply {
                setPadding(dp(16), dp(18), dp(16), dp(10))
                setOnClickListener { @Suppress("DEPRECATION") onBackPressed() }
            })
            picture = null; who = null; status = null
            if (!Account.signedIn) return column.apply { addView(accountCard()) }

            val head = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(dp(16), 0, dp(16), dp(8))
            }
            picture = avatar(96).also { head.addView(it, LinearLayout.LayoutParams(dp(96), dp(96))) }
            who = text("", 14, MUTED).apply { gravity = Gravity.CENTER; setPadding(0, dp(10), 0, 0) }
                .also { head.addView(it, LinearLayout.LayoutParams(-1, -2)) }
            status = text("", 14, MUTED).apply { gravity = Gravity.CENTER; maxLines = 4; setPadding(0, dp(6), 0, 0) }
                .also { head.addView(it, LinearLayout.LayoutParams(-1, -2)) }
            column.addView(head)

            val choices = mutableListOf<View>(pill("Choose…", true) {
                runCatching { startActivityForResult(Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE), PICK_PICTURE) }
                    .onFailure { toast("No app to choose a picture with") }
            })
            if (Account.discordLinked) choices += pill("Discord's", false) { run("Taking Discord's picture") { Account.change("avatar-discord", done = it) } }
            if (Account.telegramLinked) choices += pill("Telegram's", false) { run("Taking Telegram's picture") { Account.change("avatar-telegram", done = it) } }
            if (Account.avatarUrl != null) choices += pill("Remove", false) { run("Removing the picture") { Account.change("avatar-remove", done = it) } }
            column.addView(section("Picture", row(choices)))

            val name = field("Name", Account.name)
            column.addView(section("Name", name, row(listOf(pill("Save", true) {
                run("Saving the name") { Account.change("name", mapOf("name" to name.text.toString().trim()), it) }
            }))))

            people = null
            Account.username?.let { column.addView(peopleSection(it)) }

            // The proofs a change of email or password, or deleting, asks for: the password and the two-step code.
            val password = field("Your password", type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
            val code = field("Two-step code", type = InputType.TYPE_CLASS_NUMBER)
            fun proofs() = mapOf("password" to password.text.toString(), "code" to code.text.toString().trim())
            if (Account.hasPassword || Account.totp || Account.telegramCodes) {
                val rows = mutableListOf<View>(text("Changing the email or password, or deleting the account, asks for these.", 13, MUTED).apply { maxLines = 3 })
                if (Account.hasPassword) rows += password
                if (Account.totp || Account.telegramCodes) rows += code
                if (Account.telegramCodes) rows += row(listOf(pill("Send a code by Telegram", false) { run("Asking Telegram for a code") { Account.telegramCode(it) } }))
                column.addView(section("Proof", *rows.toTypedArray()))
            }

            val email = field("Email", Account.email, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
            column.addView(section("Email", email, row(listOf(pill("Change email", true) {
                run("Changing the email") { Account.change("email", proofs() + ("email" to email.text.toString().trim()), it) }
            }))))

            val fresh = field("New password", type = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)
            column.addView(section(if (Account.hasPassword) "Password" else "Add a password", fresh, row(listOf(pill("Set password", true) {
                val proof = mapOf("current" to password.text.toString(), "code" to code.text.toString().trim(), "password" to fresh.text.toString())
                run("Setting the password") { Account.change("password", proof, it) }
            }))))

            val confirm = field("Type “delete my account”")
            val delete = text("Delete", 14, BG, bold = true).apply {
                setPadding(dp(16), dp(9), dp(16), dp(9))
                background = rounded(ERROR, 18)
                setOnClickListener { run("Deleting the account") { Account.change("delete", proofs() + ("confirm" to confirm.text.toString()), it) } }
            }
            column.addView(section("Delete the account",
                text("Everything on the account goes, for good, and every device is signed out.", 13, MUTED).apply { maxLines = 3 },
                confirm, row(listOf(delete))))

            column.addView(row(listOf(pill("Sign out", false) { Account.signOut() })).apply { setPadding(dp(16), dp(8), dp(16), dp(16)) })
            return column
        }

        // --- People: the username, who may see the profile, and finding and following others ---

        private var people: LinearLayout? = null
        private var tabs = emptyList<Pair<String, TextView>>()

        private fun peopleSection(username: String): View {
            val typed = field("Username", username)
            val look = field("Find people by username or name")
            val find = { People.show(look.text.toString()) }
            look.isSingleLine = true
            look.imeOptions = EditorInfo.IME_ACTION_SEARCH
            look.setOnEditorActionListener { _, action, _ -> (action == EditorInfo.IME_ACTION_SEARCH).also { if (it) find() } }
            tabs = People.LISTS.map { list -> list to (pill("", false) { look.setText(""); People.show("", list) } as TextView) }
            people = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL }
            People.changed = { if (view.parent != null) fillPeople() }
            if (People.found.isEmpty() && !People.loading) People.show("")
            return section("People",
                typed,
                row(listOf(
                    pill("Save username", true) { run("Saving the username") { Account.change("username", mapOf("username" to typed.text.toString().trim()), it) } },
                    pill(if (Account.isPrivate) "Make public" else "Make private", false) {
                        run("Changing who sees your profile") { Account.change("privacy", mapOf("private" to "${!Account.isPrivate}"), it) }
                    },
                )),
                text(if (Account.isPrivate) "Only friends see the rest of your profile. People can still find you." else "Public: everyone on Noctorium sees your profile.", 13, MUTED)
                    .apply { maxLines = 3 },
                look, row(listOf(pill("Find", true) { find() }) + tabs.map { it.second }), people!!)
        }

        private fun fillPeople() {
            val into = people ?: return
            tabs.forEach { (list, pill) ->
                pill.text = "${list.replaceFirstChar { it.uppercase() }} ${Account.people[list] ?: 0}"
                pill.setTextColor(if (!People.searching && People.list == list) ACCENT else TEXT)
            }
            into.removeAllViews()
            People.error?.let { into.addView(text(it, 14, ERROR).apply { maxLines = 3 }) }
            People.opened?.let { into.addView(personRow(it, true)) }
            People.found.forEach { into.addView(personRow(it, false)) }
            if (People.loading) into.addView(text("Loading…", 14, MUTED))
            else if (People.found.isEmpty() && People.error == null) into.addView(text(People.nobody, 14, MUTED).apply { maxLines = 3 })
        }

        private fun personRow(person: Person, opened: Boolean): View {
            val size = if (opened) 56 else 40
            val line = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(8)) }
            val picture = ImageView(this@MainActivity).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = rounded(BG, size / 2); clipToOutline = true }
            Images.into(picture, person.avatarUrl, dp(size))
            line.addView(picture, LinearLayout.LayoutParams(dp(size), dp(size)))
            val words = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
            words.addView(text(person.name, 15, TEXT, bold = true))
            words.addView(text(person.line, 13, MUTED))
            if (opened && person.about.isNotEmpty()) words.addView(text(person.about, 13, MUTED).apply { maxLines = 3 })
            if (opened && person.followsYou) words.addView(text("Remove follower", 13, ERROR).apply {
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener { People.act(person.username, "remove") }
            })
            line.addView(words, LinearLayout.LayoutParams(0, -2, 1f))
            line.addView(pill(person.followLabel, !person.following) { People.act(person.username, if (person.following) "unfollow" else "follow") })
            line.setOnClickListener { if (opened) People.close() else People.open(person.username) }
            return line
        }

        private fun field(hint: String, value: String = "", type: Int = InputType.TYPE_CLASS_TEXT) = EditText(this@MainActivity).apply {
            this.hint = hint
            setText(value)
            inputType = type
            setTextColor(TEXT); setHintTextColor(MUTED)
            background = rounded(BG, 12)
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }

        private fun row(views: List<View>): View {
            val line = LinearLayout(this@MainActivity)
            views.forEach { line.addView(it, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) }) }
            return HorizontalScrollView(this@MainActivity).apply { isHorizontalScrollBarEnabled = false; addView(line) }
        }

        private fun section(title: String, vararg rows: View): View {
            val card = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; background = rounded(CARD, 14); setPadding(dp(16), dp(14), dp(16), dp(14))
                addView(text(title, 16, TEXT, bold = true))
                rows.forEach { addView(it, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) }) }
            }
            return FrameLayout(this@MainActivity).apply { setPadding(dp(16), dp(4), dp(16), dp(8)); addView(card) }
        }
    }


    // --- A playlist ---

    private fun openPlaylist(playlist: Playlist) {
        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val title = heading(playlist.title)
        column.addView(title)
        val status = text("Loading…", 14, MUTED).apply { setPadding(dp(16), 0, dp(16), dp(8)) }
        column.addView(status)
        val list = ListView(this).apply { divider = null; selector = rounded(0x22FFFFFF, 8) }
        column.addView(list, LinearLayout.LayoutParams(-1, 0, 1f))
        push(column)
        background({ Api.playlist(playlist.key) }, { status.text = it }) { (name, tracks) ->
            if (name.isNotEmpty()) title.text = name
            status.text = "${tracks.size} songs" + if (playlist.owner.isNotEmpty()) " · ${playlist.owner}" else ""
            column.addView(actionRow({ Player.play(tracks, 0) }, { Player.play(tracks.shuffled(), 0) }), 2)
            list.adapter = Rows(tracks)
        }
    }

    // --- Now playing ---

    private fun openNowPlaying() {
        if (nowPlaying != null || Player.current == null) return
        val screen = NowPlaying()
        nowPlaying = screen
        content.addView(screen.view)
    }

    private fun closeNowPlaying() {
        nowPlaying?.let { content.removeView(it.view) }
        nowPlaying = null
    }

    private inner class NowPlaying {
        val view: View
        private val art = cover(300)
        private val title = text("", 22, TEXT, bold = true).apply { gravity = Gravity.CENTER; maxLines = 2 }
        private val artist = text("", 15, MUTED).apply { gravity = Gravity.CENTER }
        private val seek = SeekBar(this@MainActivity).apply {
            max = 1000; progressTintList = ColorStateList.valueOf(ACCENT); thumbTintList = ColorStateList.valueOf(ACCENT)
        }
        private val elapsed = text("0:00", 12, MUTED)
        private val total = text("0:00", 12, MUTED)
        private val play = iconButton(android.R.drawable.ic_media_play, 64) { Player.toggle() }
        private val like = text("♡", 26, TEXT).apply { setPadding(dp(16), dp(8), dp(16), dp(8)) }
        private val queue = ListView(this@MainActivity).apply { divider = null }
        private var dragging = false
        private var shownKey: String? = null

        init {
            val column = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL; setBackgroundColor(BG); gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(20), dp(12), dp(20), 0)
                isClickable = true
            }
            val top = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL }
            top.addView(text("⌄  Now playing", 14, MUTED, bold = true).apply { setOnClickListener { closeNowPlaying() }; setPadding(0, dp(8), 0, dp(8)) }, LinearLayout.LayoutParams(0, -2, 1f))
            top.addView(like)
            column.addView(top, LinearLayout.LayoutParams(-1, -2))
            column.addView(art, LinearLayout.LayoutParams(dp(260), dp(260)).apply { topMargin = dp(8) })
            column.addView(title, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(16) })
            column.addView(artist, LinearLayout.LayoutParams(-1, -2))
            column.addView(seek, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(12) })
            val times = LinearLayout(this@MainActivity).apply { setPadding(dp(16), 0, dp(16), 0) }
            times.addView(elapsed, LinearLayout.LayoutParams(0, -2, 1f)); times.addView(total)
            column.addView(times, LinearLayout.LayoutParams(-1, -2))
            val controls = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER }
            controls.addView(iconButton(android.R.drawable.ic_media_previous, 48) { Player.previous() })
            controls.addView(play, LinearLayout.LayoutParams(dp(80), dp(80)).apply { setMargins(dp(24), 0, dp(24), 0) })
            controls.addView(iconButton(android.R.drawable.ic_media_next, 48) { Player.next() })
            column.addView(controls, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(4) })
            column.addView(text("Up next", 14, MUTED, bold = true), LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
            column.addView(queue, LinearLayout.LayoutParams(-1, 0, 1f))
            like.setOnClickListener { Player.current?.let { t -> toast(if (Store.toggleLike(t)) "Liked" else "Not liked any more"); refresh() } }
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, value: Int, fromUser: Boolean) {
                    if (fromUser) elapsed.text = time(value.toLong() * Player.durationMs / 1000)
                }
                override fun onStartTrackingTouch(bar: SeekBar) { dragging = true }
                override fun onStopTrackingTouch(bar: SeekBar) {
                    dragging = false
                    Player.seek((bar.progress.toLong() * Player.durationMs / 1000).toInt())
                }
            })
            view = column
            refresh()
        }

        fun refresh() {
            val track = Player.current ?: return closeNowPlaying()
            title.text = track.title
            artist.text = Player.error ?: if (Player.loading) "Loading…" else track.artist
            play.setImageResource(if (Player.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
            like.text = if (Store.isLiked(track)) "♥" else "♡"
            like.setTextColor(if (Store.isLiked(track)) ACCENT else TEXT)
            if (shownKey != track.key) {
                shownKey = track.key
                Images.into(art, track.artworkUrl, dp(300))
            }
            val upNext = Player.queue.drop(Player.index + 1)
            queue.adapter = Rows(upNext) { i -> Player.jump(Player.index + 1 + i) }
            tick()
        }

        fun tick() {
            val d = Player.durationMs
            total.text = time(d.toLong())
            if (!dragging) {
                elapsed.text = time(Player.positionMs.toLong())
                seek.progress = if (d > 0) (Player.positionMs * 1000L / d).toInt() else 0
            }
        }
    }

    // --- Rows ---

    /** A list of songs and playlists, recycled as it scrolls. Songs play from the list they are in. */
    private inner class Rows(private val items: List<Any>, private val play: ((Int) -> Unit)? = null) : BaseAdapter() {
        private val tracks = items.filterIsInstance<Track>()
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View = when (val item = items[position]) {
            is Track -> trackRow(item) {
                val i = tracks.indexOf(item)
                play?.invoke(i) ?: Player.play(tracks, i)
            }
            is Playlist -> playlistRow(item)
            else -> View(this@MainActivity)
        }
    }

    private fun trackRow(track: Track, onClick: () -> Unit): View {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(12), dp(8))
            isClickable = true
            setOnClickListener { onClick() }
            setOnLongClickListener { songMenu(it, track); true }
        }
        val art = cover(48)
        Images.into(art, track.artworkUrl, dp(48))
        row.addView(art, LinearLayout.LayoutParams(dp(48), dp(48)))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
        texts.addView(text(track.title, 15, if (Player.current?.key == track.key) ACCENT else TEXT, bold = true))
        texts.addView(text(listOf(track.artist, service(track)).filter { it.isNotEmpty() }.joinToString(" · "), 13, MUTED))
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        if (track.durationMs > 0) row.addView(text(time(track.durationMs), 12, MUTED))
        return row
    }

    private fun playlistRow(playlist: Playlist): View {
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(8), dp(12), dp(8))
            setOnClickListener { openPlaylist(playlist) }
        }
        val art = cover(48)
        Images.into(art, playlist.artworkUrl, dp(48))
        row.addView(art, LinearLayout.LayoutParams(dp(48), dp(48)))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
        texts.addView(text(playlist.title, 15, TEXT, bold = true))
        texts.addView(text(listOf("Playlist", playlist.owner, if (playlist.count > 0) "${playlist.count} songs" else "").filter { it.isNotEmpty() }.joinToString(" · "), 13, MUTED))
        row.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        return row
    }

    /** Playlists side by side, as covers, along a row of Home. */
    private fun playlistShelf(playlists: List<Playlist>): View {
        val row = LinearLayout(this).apply { setPadding(dp(12), 0, dp(12), dp(8)) }
        playlists.take(10).forEach { p ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(4), dp(4), dp(4), dp(4))
                setOnClickListener { openPlaylist(p) }
            }
            val art = cover(132)
            Images.into(art, p.artworkUrl, dp(132))
            card.addView(art, LinearLayout.LayoutParams(dp(132), dp(132)))
            card.addView(text(p.title, 13, TEXT, bold = true).apply { maxWidth = dp(132) }, LinearLayout.LayoutParams(dp(132), -2).apply { topMargin = dp(6) })
            card.addView(text(p.owner, 12, MUTED), LinearLayout.LayoutParams(dp(132), -2))
            row.addView(card)
        }
        return HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }

    private fun songMenu(anchor: View, track: Track) {
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, "Play next")
            menu.add(0, 2, 1, "Add to queue")
            menu.add(0, 3, 2, if (Store.isLiked(track)) "Unlike" else "Like")
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> { Player.playNext(track); toast("Playing next") }
                    2 -> { Player.addToQueue(track); toast("Added to the queue") }
                    3 -> toast(if (Store.toggleLike(track)) "Liked" else "Not liked any more")
                }
                true
            }
        }.show()
    }

    private fun actionRow(play: () -> Unit, shuffle: () -> Unit): View {
        val row = LinearLayout(this).apply { setPadding(dp(16), dp(4), dp(16), dp(8)) }
        fun button(label: String, filled: Boolean, onClick: () -> Unit) = text(label, 14, if (filled) ON_ACCENT else TEXT, bold = true).apply {
            setPadding(dp(18), dp(10), dp(18), dp(10))
            background = rounded(if (filled) ACCENT else CARD, 20)
            setOnClickListener { onClick() }
        }
        row.addView(button("▶  Play", true, play), LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(10) })
        row.addView(button("Shuffle", false, shuffle))
        return row
    }

    // --- Small things ---

    /** Runs [work] off the main thread and hands its answer back on it, or [failed] what went wrong. */
    private fun <T> background(work: () -> T, failed: (String) -> Unit = { toast(it) }, done: (T) -> Unit) {
        Thread {
            val result = runCatching(work)
            main.post {
                if (isDestroyed) return@post
                result.onSuccess(done).onFailure {
                    android.util.Log.w("NoctoriumLite", "A request failed", it)
                    failed(it.message ?: "The service could not be reached")
                }
            }
        }.start()
    }

    private fun service(track: Track) = when {
        track.provider == "SOUNDCLOUD" -> "SoundCloud"
        track.provider == "YOUTUBE_VIDEO" -> "YouTube"
        track.isYouTube -> "YouTube Music"
        else -> ""
    }

    private fun time(ms: Long): String { val s = ms / 1000; return "${s / 60}:${(s % 60).toString().padStart(2, '0')}" }
    private fun toast(message: String) { if (message.isNotEmpty()) Toast.makeText(this, message, Toast.LENGTH_SHORT).show() }
    private fun dp(v: Int) = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply { setColor(color); cornerRadius = dp(radiusDp).toFloat() }

    private fun text(value: String, sp: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value; textSize = sp.toFloat(); setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        maxLines = 1; ellipsize = TextUtils.TruncateAt.END
    }

    private fun heading(value: String) = text(value, 26, TEXT, bold = true).apply { setPadding(dp(16), dp(20), dp(16), dp(8)) }
    private fun subheading(value: String) = text(value, 18, TEXT, bold = true).apply { setPadding(dp(16), dp(18), dp(16), dp(6)) }
    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, 0, 0, dp(12)) }
    private fun scroll(child: View) = ScrollView(this).apply { addView(child) }

    private fun cover(sizeDp: Int) = ImageView(this).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = rounded(CARD, if (sizeDp > 100) 12 else 6)
        clipToOutline = true
    }

    private fun iconButton(icon: Int, sizeDp: Int = 44, onClick: () -> Unit) = ImageButton(this).apply {
        setImageResource(icon)
        imageTintList = ColorStateList.valueOf(if (sizeDp >= 64) ON_ACCENT else TEXT)
        background = if (sizeDp >= 64) rounded(ACCENT, sizeDp / 2) else rounded(Color.TRANSPARENT, 0)
        scaleType = ImageView.ScaleType.CENTER_INSIDE
        setPadding(dp(10), dp(10), dp(10), dp(10))
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        setOnClickListener { onClick() }
    }

    // --- Stats, opened from the picture on Home ---

    /**
     * Noctorium Stats inside Noctorium: the account's listens from every device, with its streaks and charts, over a
     * week, a month, three months, a year or all of it. Read as the service sends it, with no model in between.
     */
    private inner class StatsScreen {
        val view = FrameLayout(this@MainActivity).apply { setBackgroundColor(BG); isClickable = true }
        private val column = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(24)) }
        private var range = "30d"

        init {
            view.addView(scroll(column))
            show()
        }

        private fun show() {
            column.removeAllViews()
            column.addView(text("Stats", 24, TEXT, bold = true).apply { setPadding(0, 0, 0, dp(10)) })
            if (!Account.signedIn) {
                column.addView(text("Your stats come from your Noctorium account: every song played on any device signed in to it, with your streaks and charts. Sign in from your picture's Account.", 14, MUTED))
                return
            }
            val chips = LinearLayout(this@MainActivity)
            listOf("7d" to "7 days", "30d" to "30 days", "90d" to "90 days", "365d" to "Year", "all" to "All time").forEach { (code, label) ->
                chips.addView(pill(label, code == range) { if (range != code) { range = code; show() } }, LinearLayout.LayoutParams(-2, -2).apply { rightMargin = dp(8) })
            }
            column.addView(HorizontalScrollView(this@MainActivity).apply { isHorizontalScrollBarEnabled = false; addView(chips) })
            val loading = text("Loading…", 14, MUTED).apply { setPadding(0, dp(12), 0, 0) }
            column.addView(loading)
            val asked = range
            Account.fullStats(asked) { stats ->
                if (asked != range) return@fullStats
                column.removeView(loading)
                if (stats == null) column.addView(text("Your stats could not be reached. Try again in a moment.", 14, MUTED).apply { setPadding(0, dp(12), 0, 0) })
                else figures(stats)
            }
        }

        private fun figures(s: org.json.JSONObject) {
            val streams = s.optInt("streams")
            val streak = s.optJSONObject("streak")
            val minutes = s.optLong("msPlayed") / 60_000
            fun days(n: Int) = if (n == 1) "1 day" else "$n days"
            fun plays(n: Int) = if (n == 1) "1 play" else "$n plays"
            listOf(
                "Listens" to "$streams",
                "Listened" to if (minutes < 60) "$minutes min" else "${minutes / 60} h ${minutes % 60} min",
                "Songs" to "${s.optInt("uniqueTracks")}",
                "Artists" to "${s.optInt("artists")}",
                "Current streak" to days(streak?.optInt("current") ?: 0),
                "Longest streak" to days(streak?.optInt("longest") ?: 0),
            ).chunked(2).forEach { pair ->
                val row = LinearLayout(this@MainActivity).apply { setPadding(0, dp(10), 0, 0) }
                pair.forEachIndexed { i, (label, value) ->
                    val tile = LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        background = rounded(CARD, 14)
                        setPadding(dp(14), dp(12), dp(14), dp(12))
                        addView(text(value, 20, TEXT, bold = true).apply { maxLines = 1 })
                        addView(text(label, 12, MUTED))
                    }
                    row.addView(tile, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i == 0) rightMargin = dp(10) })
                }
                column.addView(row)
            }
            if (streams == 0) {
                column.addView(text("Nothing played in this span yet.", 14, MUTED).apply { setPadding(0, dp(12), 0, 0) })
                return
            }
            fun heading(value: String) = column.addView(text(value, 18, TEXT, bold = true).apply { setPadding(0, dp(20), 0, dp(8)) })
            fun labels(under: List<String>) = column.addView(LinearLayout(this@MainActivity).apply {
                setPadding(0, dp(4), 0, 0)
                under.forEach { addView(text(it, 10, MUTED).apply { maxLines = 1 }, LinearLayout.LayoutParams(0, -2, 1f)) }
            })
            fun minutesOf(key: String) = s.optJSONArray(key)?.let { a -> List(a.length()) { a.getJSONObject(it).optInt("minutes") } } ?: emptyList()
            val timeline = s.optJSONObject("timeline")
            heading(if (timeline?.optString("bucket") == "month") "Month by month" else "Day by day")
            column.addView(Bars(timeline?.optJSONArray("points")?.let { a -> List(a.length()) { a.getJSONObject(it).optInt("minutes") } } ?: emptyList()), LinearLayout.LayoutParams(-1, dp(110)))
            heading("Hour of the day")
            column.addView(Bars(minutesOf("hourly")), LinearLayout.LayoutParams(-1, dp(80)))
            labels(List(24) { if (it % 6 == 0) "$it" else "" })
            heading("Day of the week")
            column.addView(Bars(minutesOf("weekdays")), LinearLayout.LayoutParams(-1, dp(80)))
            labels(listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"))
            fun line(rank: Int?, title: String, under: String, end: String) {
                val row = LinearLayout(this@MainActivity).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(5), 0, dp(5)) }
                if (rank != null) row.addView(text("$rank", 13, MUTED), LinearLayout.LayoutParams(dp(26), -2))
                row.addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    addView(text(title, 14, TEXT).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                    addView(text(under, 12, MUTED).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                }, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(text(end, 12, MUTED))
                column.addView(row)
            }
            heading("Top songs")
            s.optJSONArray("topTracks")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { line(i + 1, it.optString("title"), it.optString("artist"), plays(it.optInt("streams"))) } }
            heading("Top artists")
            s.optJSONArray("topArtists")?.let { a ->
                for (i in 0 until a.length()) a.getJSONObject(i).let {
                    val songs = it.optInt("tracks")
                    line(i + 1, it.optString("artist"), "$songs ${if (songs == 1) "song" else "songs"} · ${it.optInt("minutes")} min", plays(it.optInt("streams")))
                }
            }
            heading("By service")
            val services = linkedMapOf<String, Int>()
            s.optJSONArray("byProvider")?.let { a -> for (i in 0 until a.length()) a.getJSONObject(i).let { services.merge(serviceName(it.optString("provider")), it.optInt("streams"), Int::plus) } }
            services.entries.sortedByDescending { it.value }.forEach { (name, count) -> line(null, name, "", "${count * 100 / streams}%") }
            val recent = s.optJSONArray("recent")
            if (recent != null && recent.length() > 0) heading("Recently played")
            val at = java.text.SimpleDateFormat("d MMM, HH:mm", java.util.Locale.getDefault())
            for (i in 0 until (recent?.length() ?: 0)) recent!!.getJSONObject(i).let {
                val time = runCatching {
                    at.format(java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSX", java.util.Locale.ROOT).parse(it.optString("playedAt"))!!)
                }.getOrDefault("")
                line(null, it.optString("title"), "${it.optString("artist")} · ${serviceName(it.optString("provider"))}", time)
            }
        }

        private fun serviceName(code: String) = when (code) {
            "YOUTUBE_MUSIC", "YOUTUBE_VIDEO" -> "YouTube Music"
            "SOUNDCLOUD" -> "SoundCloud"
            "SPOTIFY" -> "Spotify"
            "BANDCAMP" -> "Bandcamp"
            "VK" -> "VK"
            "LOCAL" -> "Your files"
            else -> code.lowercase().replace('_', ' ').replaceFirstChar(Char::uppercase)
        }
    }

    /** Bars as tall as their share of the tallest, side by side. */
    private inner class Bars(private val values: List<Int>) : View(this@MainActivity) {
        private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = ACCENT }
        override fun onDraw(canvas: android.graphics.Canvas) {
            if (values.isEmpty()) return
            val most = (values.maxOrNull() ?: 0).coerceAtLeast(1).toFloat()
            val gap = dp(2).toFloat()
            val each = (width - gap * (values.size - 1)) / values.size
            values.forEachIndexed { i, value ->
                val left = i * (each + gap)
                val tall = (value / most * height).coerceAtLeast(dp(2).toFloat())
                canvas.drawRoundRect(left, height - tall, left + each, height.toFloat(), dp(2).toFloat(), dp(2).toFloat(), paint)
            }
        }
    }
}
