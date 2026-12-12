package com.musichub.app.playback

import android.app.PendingIntent
import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.musichub.app.MainActivity
import com.musichub.app.data.Graph
import com.musichub.app.data.TempStore

/** Plays music in the background with lock-screen / notification controls. */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)       // pause when headphones are unplugged
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        session = MediaSession.Builder(this, player).setSessionActivity(open).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) {
            stoppedListening()      // app closed and nothing playing
            stopSelf()
        }
    }

    override fun onDestroy() {
        val wasPlaying = session?.player?.playWhenReady == true
        session?.run { player.release(); release() }
        session = null
        if (!wasPlaying) stoppedListening()
        super.onDestroy()
    }

    /** You stopped listening: end the radio and empty the temp folder (songs you didn't keep). */
    private fun stoppedListening() {
        val ctx = applicationContext
        runCatching { Graph.radio.stop(); Graph.radio.forgetTemp() }
        Thread { runCatching { TempStore.clear(ctx, Graph.settings.value) } }.start()
    }
}
