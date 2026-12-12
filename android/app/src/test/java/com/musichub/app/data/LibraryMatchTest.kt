package com.musichub.app.data

import com.musichub.app.core.Search
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** "If the song is already in your MusicHub folder, play that instead of downloading it." */
class LibraryMatchTest {
    private fun lib(artist: String, title: String) =
        LibTrack("content://media/$artist/$title", title, artist, "", "Hip-Hop", "Rap", 0, 0, "Phone", "$artist - $title.mp3")

    @Test fun radioPicksYouOwnAreFoundInTheLibrary() {
        val carti = lib("Playboi Carti", "wokeuplikethis ft. Lil Uzi Vert")
        val noTime = lib("Playboi Carti, Gunna", "No Time")
        val huncho = lib("Travis Scott & Quavo", "How U Feel (Huncho Jack, Jack Huncho)")
        Graph.setLibrary(listOf(carti, noTime, huncho, lib("Moneybagg Yo", "Wockesha")))

        // spelled the way the catalogue / Deezer spell them
        assertEquals(carti, Graph.findInLibrary("Playboi Carti", "wokeuplikethis* (feat. Lil Uzi Vert)"))
        assertEquals(noTime, Graph.findInLibrary("Playboi Carti", "No Time"))
        assertEquals(huncho, Graph.findInLibrary("Travis Scott", "How U Feel"))
        assertEquals(huncho, Graph.findInLibrary("Quavo & Travis Scott", "How U Feel"))   // artists in another order
        // a different song with the same title isn't a match
        assertNull(Graph.findInLibrary("The Guess Who", "No Time"))
        assertNull(Graph.findInLibrary("Playboi Carti", "Sky"))
    }

    @Test fun exactMatchStaysOnTopOfTheResultsList() {
        val search = Search(null)
        val o = search.findSmart("dynamite bts")
        val list = search.searchWide("dynamite bts", o.results)
        assertEquals(true, o.exact)
        assertEquals("BTS - Dynamite", list.first().display)
        assert(list.size >= 15) { "list too short: ${list.size}" }
    }
}
