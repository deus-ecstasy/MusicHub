package com.musichub.app.playback

import androidx.annotation.OptIn
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy

/**
 * The player as the lock screen, notification and headphones see it. Android turns "next" off on the last
 * song of a queue, but the radio may still be downloading the one after it: so "next" stays on, and
 * [onNothingNext] is called when there's no song to go to yet.
 */
@OptIn(UnstableApi::class)
class SessionPlayer(player: Player, private val onNothingNext: () -> Unit) : ForwardingPlayer(player) {
    private val listeners = HashMap<Player.Listener, Player.Listener>()

    override fun getAvailableCommands(): Player.Commands = withNext(super.getAvailableCommands())
    override fun isCommandAvailable(command: Int) = availableCommands.contains(command)

    override fun seekToNext() { if (hasNextMediaItem()) super.seekToNext() else onNothingNext() }
    override fun seekToNextMediaItem() { if (hasNextMediaItem()) super.seekToNextMediaItem() else onNothingNext() }

    override fun addListener(listener: Player.Listener) = super.addListener(listeners.getOrPut(listener) { hearingNext(listener) })
    override fun removeListener(listener: Player.Listener) = super.removeListener(listeners.remove(listener) ?: listener)

    private fun withNext(c: Player.Commands) =
        c.buildUpon().addAll(Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM).build()

    /** Passes everything on to [l], but a change of the available commands always includes "next". */
    private fun hearingNext(l: Player.Listener): Player.Listener {
        val type = Player.Listener::class.java
        return Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { self, method, args ->
            when (method.name) {
                "equals" -> self === args[0]
                "onAvailableCommandsChanged" -> l.onAvailableCommandsChanged(withNext(args[0] as Player.Commands))
                else -> try { method.invoke(l, *(args ?: emptyArray())) } catch (e: InvocationTargetException) { throw e.targetException }
            }
        } as Player.Listener
    }
}
