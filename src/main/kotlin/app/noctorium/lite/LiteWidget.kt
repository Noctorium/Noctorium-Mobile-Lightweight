package app.noctorium.lite

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews

/**
 * The small home-screen widget: play or pause, and the song, in Lite's theme. Redrawn by [PlayerService] whenever it
 * shows its notification, which is whenever the song or whether it plays changes.
 */
class LiteWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = update(context)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action != TOGGLE) return
        Player.init(context)
        if (Player.current == null) {
            // Nothing to play: Lite opens, rather than a music service started with nothing in it.
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        Player.toggle()
        // The service holds the music in the foreground, and may have gone while it was paused.
        if (Player.playing || Player.loading) {
            val service = Intent(context, PlayerService::class.java)
            runCatching { if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(service) else context.startService(service) }
        }
        update(context)
    }

    companion object {
        private const val TOGGLE = "app.noctorium.lite.widget.TOGGLE"

        fun update(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, LiteWidget::class.java))
            if (ids.isEmpty()) return
            Store.init(context)
            val theme = Looks.theme(Store.theme)
            val accent = Looks.accents.firstOrNull { it.first == Store.accent }?.second ?: theme.accent
            val track = Player.current
            val toggle = PendingIntent.getBroadcast(
                context, 0, Intent(context, LiteWidget::class.java).setAction(TOGGLE),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val views = RemoteViews(context.packageName, R.layout.widget).apply {
                setInt(R.id.widget_background, "setColorFilter", theme.card)
                setTextViewText(R.id.widget_title, track?.title ?: "Noctorium Lite")
                setTextColor(R.id.widget_title, theme.text)
                setTextViewText(R.id.widget_artist, track?.artist ?: "Nothing playing")
                setTextColor(R.id.widget_artist, theme.muted)
                setImageViewResource(R.id.widget_play, if (Player.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play)
                setInt(R.id.widget_play, "setColorFilter", accent)
                setContentDescription(R.id.widget_play, if (Player.playing) "Pause" else "Play")
                setOnClickPendingIntent(R.id.widget_play, toggle)
                setOnClickPendingIntent(R.id.widget_body, open)
            }
            manager.updateAppWidget(ids, views)
        }
    }
}
