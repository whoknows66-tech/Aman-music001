package com.aman.music.playback

import android.content.Intent
import android.os.SystemClock
import androidx.datastore.preferences.core.edit
import androidx.media3.common.*
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder.DefaultShuffleOrder
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.aman.music.data.Keys
import com.aman.music.data.MusicDb
import com.aman.music.data.settings
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first

/** Owns the player. Runs as a foreground media service so music continues with the screen off or the app closed. */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var lastCounted: String? = null
    private var errorStreak = 0

    override fun onCreate() {
        super.onCreate()
        val attrs = AudioAttributes.Builder().setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).setUsage(C.USAGE_MEDIA).build()
        player = ExoPlayer.Builder(this)
            .setAudioAttributes(attrs, /* handleAudioFocus = */ true)   // pauses/ducks for calls and other apps, resumes after short interruptions
            .setHandleAudioBecomingNoisy(true)                          // pauses when headphones are unplugged / Bluetooth disconnects
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .setSeekBackIncrementMs(10_000).setSeekForwardIncrementMs(10_000)
            .build()
        player.addListener(listener)
        session = MediaSession.Builder(this, player).build()   // handles notification, lock screen and headset buttons
        scope.launch {
            val p = applicationContext.settings.data.first()
            player.shuffleModeEnabled = p[Keys.SHUFFLE] ?: false
            player.repeatMode = p[Keys.REPEAT] ?: Player.REPEAT_MODE_OFF
        }
        scope.launch { SleepTimer.active.collectLatest { spec -> if (spec != null) runSleepTimer(spec) } }
    }

    /** One delay until the fade starts, then a 2-per-second volume ramp for the last 15 s (if enabled). No polling otherwise. */
    private suspend fun runSleepTimer(spec: SleepTimer.Spec) {
        try {
            val fadeMs = if (spec.fade) 15_000L else 0L
            var left = spec.endAtMs - SystemClock.elapsedRealtime()
            if (left > fadeMs) delay(left - fadeMs)
            if (fadeMs > 0) while (true) {
                left = spec.endAtMs - SystemClock.elapsedRealtime()
                if (left <= 0) break
                player.volume = (left.toFloat() / fadeMs).coerceIn(0f, 1f)
                delay(500)
            }
            player.pause()
            SleepTimer.finish(spec)
        } finally {
            player.volume = 1f   // always restore, also when the timer is cancelled mid-fade
        }
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) { errorStreak = 0; count(player.currentMediaItem?.mediaId, false) }
        }
        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
            when (reason) {
                Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED -> { lastCounted = null; if (player.shuffleModeEnabled) reshuffle() }
                Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> if (player.playWhenReady) count(item?.mediaId, true)
                else -> if (player.playWhenReady) count(item?.mediaId, false)
            }
        }
        override fun onShuffleModeEnabledChanged(enabled: Boolean) {
            if (enabled) reshuffle()
            scope.launch(Dispatchers.IO) { applicationContext.settings.edit { it[Keys.SHUFFLE] = enabled } }
        }
        override fun onRepeatModeChanged(mode: Int) {
            scope.launch(Dispatchers.IO) { applicationContext.settings.edit { it[Keys.REPEAT] = mode } }
        }
        override fun onPlayerError(error: PlaybackException) {
            // Missing/corrupt/unreadable file: skip it, never delete anything. Stop if every song in the queue fails.
            errorStreak++
            if (errorStreak <= player.mediaItemCount && player.hasNextMediaItem()) {
                player.seekToNextMediaItem(); player.prepare(); player.play()
            } else { player.pause() }
        }
    }

    /** History update: lastPlayedAt + playCount. Favorites and metadata are untouched. */
    private fun count(id: String?, force: Boolean) {
        val songId = id?.toLongOrNull() ?: return
        if (!force && id == lastCounted) return
        lastCounted = id
        scope.launch(Dispatchers.IO) { runCatching { MusicDb.get(applicationContext).dao().markPlayed(songId, System.currentTimeMillis()) } }
    }

    /** Smart shuffle: random order, current song first, every song once before any repeats. */
    private fun reshuffle() {
        val n = player.mediaItemCount
        if (n < 2) return
        val cur = player.currentMediaItemIndex
        val order = listOf(cur) + (0 until n).filter { it != cur }.shuffled()
        player.setShuffleOrder(DefaultShuffleOrder(order.toIntArray(), System.nanoTime()))
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep playing if the user swipes the app away mid-song; otherwise shut the service down.
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        SleepTimer.cancel()
        scope.cancel()
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}
