package com.musichub.app.playback

import androidx.media3.common.Player
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/** "Next" on the lock screen, the notification and headphones. */
class SessionPlayerTest {
    private val next = listOf(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
    private val onlyPause = Player.Commands.Builder().add(Player.COMMAND_PLAY_PAUSE).build()

    /** A player that notes what's called on it. */
    private class Fake(var hasNext: Boolean, private val commands: Player.Commands) {
        val calls = ArrayList<String>()
        val listeners = ArrayList<Player.Listener>()
        val player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, m, args ->
            when (m.name) {
                "hasNextMediaItem" -> hasNext
                "getAvailableCommands" -> commands
                "addListener" -> { listeners += args[0] as Player.Listener; null }
                "removeListener" -> { listeners.remove(args[0]); null }
                else -> { calls += m.name; null }
            }
        } as Player
    }

    private open class Heard : Player.Listener {
        val got = ArrayList<String>()
        var commands: Player.Commands? = null
        override fun onAvailableCommandsChanged(availableCommands: Player.Commands) { commands = availableCommands }
        override fun onPlaybackStateChanged(playbackState: Int) { got += "state $playbackState" }
        override fun onIsPlayingChanged(isPlaying: Boolean) { got += "playing $isPlaying" }
    }

    @Test fun nextGoesToTheNextSongWhenThereIsOne() {
        var waited = 0
        val f = Fake(hasNext = true, onlyPause)
        val p = SessionPlayer(f.player) { waited++ }
        p.seekToNext(); p.seekToNextMediaItem()
        assertEquals(listOf("seekToNext", "seekToNextMediaItem"), f.calls)
        assertEquals(0, waited)
    }

    @Test fun nextWaitsForTheRadioWhenNothingIsReady() {
        var waited = 0
        val f = Fake(hasNext = false, onlyPause)
        val p = SessionPlayer(f.player) { waited++ }
        p.seekToNext(); p.seekToNextMediaItem()
        assertEquals(emptyList<String>(), f.calls)
        assertEquals(2, waited)
    }

    @Test fun nextStaysOnForTheLastSong() {
        val f = Fake(hasNext = false, onlyPause)
        val p = SessionPlayer(f.player) {}
        next.forEach { assertTrue(p.isCommandAvailable(it)); assertTrue(p.availableCommands.contains(it)) }
        assertTrue(p.isCommandAvailable(Player.COMMAND_PLAY_PAUSE))
        assertFalse(p.isCommandAvailable(Player.COMMAND_SET_VOLUME))       // (nothing else is added)

        val heard = Heard()
        p.addListener(heard)
        f.listeners.single().onAvailableCommandsChanged(onlyPause)          // the player turns "next" off…
        next.forEach { assertTrue(heard.commands!!.contains(it)) }          // …but the lock screen keeps it
        assertTrue(heard.commands!!.contains(Player.COMMAND_PLAY_PAUSE))
    }

    @Test fun everythingElseIsPassedOnAndListenersCanBeRemoved() {
        val f = Fake(hasNext = false, onlyPause)
        val p = SessionPlayer(f.player) {}
        val a = Heard(); val b = Heard()
        p.addListener(a); p.addListener(b)
        f.listeners.forEach { it.onPlaybackStateChanged(Player.STATE_READY); it.onIsPlayingChanged(true) }
        assertEquals(listOf("state 3", "playing true"), a.got)
        assertEquals(a.got, b.got)

        p.removeListener(a)
        assertEquals(1, f.listeners.size)
        f.listeners.forEach { it.onIsPlayingChanged(false) }
        assertEquals(2, a.got.size); assertEquals("playing false", b.got.last())
    }
}
