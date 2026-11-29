package net.wzmn.wrappli.shell

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder

/**
 * Android's "now playing" card for what the page plays ([MediaWatch]): a media session and its
 * notification, with play/pause (and next/previous when the site offers them). While playing it
 * is a foreground service of type mediaPlayback, which also keeps Android from stopping the app
 * while it plays in the background. Media notifications need no notification permission.
 * Its buttons go to [control], set by the activity.
 */
class MediaService : Service() {
    private var session: MediaSession? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_UPDATE -> show(intent)
            ACTION_STOP -> { stopForeground(STOP_FOREGROUND_REMOVE); stopSelf() }
            ACTION_PLAY, ACTION_PAUSE, ACTION_NEXT, ACTION_PREVIOUS -> control?.invoke(
                when (intent.action) { ACTION_PLAY -> "play"; ACTION_PAUSE -> "pause"; ACTION_NEXT -> "nexttrack"; else -> "previoustrack" },
            )
        }
        return START_NOT_STICKY
    }

    private fun show(intent: Intent) {
        val playing = intent.getBooleanExtra(EXTRA_PLAYING, false)
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifEmpty { applicationInfo.loadLabel(packageManager).toString() }
        val artist = intent.getStringExtra(EXTRA_ARTIST).orEmpty()
        val s = session ?: MediaSession(this, "wrappli").also { ms ->
            ms.setCallback(object : MediaSession.Callback() {
                override fun onPlay() { control?.invoke("play") }
                override fun onPause() { control?.invoke("pause") }
                override fun onSkipToNext() { control?.invoke("nexttrack") }
                override fun onSkipToPrevious() { control?.invoke("previoustrack") }
            })
            ms.isActive = true
            session = ms
        }
        val next = intent.getBooleanExtra(EXTRA_NEXT, false)
        val previous = intent.getBooleanExtra(EXTRA_PREVIOUS, false)
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE
        if (next) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (previous) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        s.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f)
                .build(),
        )
        s.setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, title).putString(MediaMetadata.METADATA_KEY_ARTIST, artist).build())

        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.media_channel), NotificationManager.IMPORTANCE_LOW))
        }
        fun action(icon: Int, label: Int, act: String) = Notification.Action.Builder(
            Icon.createWithResource(this, icon), getString(label),
            PendingIntent.getService(this, act.hashCode(), Intent(this, MediaService::class.java).setAction(act), PendingIntent.FLAG_IMMUTABLE),
        ).build()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_play)
            .setContentTitle(title)
            .setContentText(artist.ifEmpty { applicationInfo.loadLabel(packageManager).toString() })
            .setContentIntent(open)
            .setOngoing(playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
        val compact = mutableListOf<Int>()
        if (previous) { b.addAction(action(R.drawable.ic_skip_previous, R.string.media_previous, ACTION_PREVIOUS)); compact += 0 }
        b.addAction(
            if (playing) action(R.drawable.ic_pause, R.string.media_pause, ACTION_PAUSE)
            else action(R.drawable.ic_play, R.string.media_play, ACTION_PLAY),
        )
        compact += compact.size
        if (next) { b.addAction(action(R.drawable.ic_skip_next, R.string.media_next, ACTION_NEXT)); compact += compact.size }
        b.setStyle(Notification.MediaStyle().setMediaSession(s.sessionToken).setShowActionsInCompactView(*compact.toIntArray()))
        val n = b.build()
        if (playing) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            else startForeground(NOTIFICATION_ID, n)
        } else {
            // Paused: the card stays (to play again) but can be swiped away, and Android may stop the app.
            stopForeground(STOP_FOREGROUND_DETACH)
            nm.notify(NOTIFICATION_ID, n)
        }
    }

    override fun onDestroy() {
        session?.release()
        session = null
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "media"
        private const val NOTIFICATION_ID = 7
        private const val ACTION_UPDATE = "update"
        private const val ACTION_STOP = "stop"
        private const val ACTION_PLAY = "play"
        private const val ACTION_PAUSE = "pause"
        private const val ACTION_NEXT = "next"
        private const val ACTION_PREVIOUS = "previous"
        private const val EXTRA_PLAYING = "playing"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_ARTIST = "artist"
        private const val EXTRA_NEXT = "next"
        private const val EXTRA_PREVIOUS = "previous"

        /** Set by the activity: what the card's buttons do in the page. */
        var control: ((String) -> Unit)? = null

        fun update(context: Context, s: MediaWatch.State) {
            val i = Intent(context, MediaService::class.java).setAction(ACTION_UPDATE)
                .putExtra(EXTRA_PLAYING, s.playing).putExtra(EXTRA_TITLE, s.title).putExtra(EXTRA_ARTIST, s.artist)
                .putExtra(EXTRA_NEXT, s.hasNext).putExtra(EXTRA_PREVIOUS, s.hasPrevious)
            // Starting it is allowed while the app is in front (where playback starts).
            runCatching { if (s.playing) context.startForegroundService(i) else context.startService(i) }
        }

        fun stop(context: Context) {
            runCatching { context.startService(Intent(context, MediaService::class.java).setAction(ACTION_STOP)) }
            context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
        }
    }
}
