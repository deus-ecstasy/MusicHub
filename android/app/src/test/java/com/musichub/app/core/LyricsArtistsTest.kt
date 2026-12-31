package com.musichub.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsArtistsTest {
    @Test fun parsesLrcAndFindsTheCurrentLine() {
        val lrc = "[ar: someone]\n[00:01.50] first\n[00:04.2] second\n[00:07.123][00:20.00] chorus\n\nno tag here\n[01:00] last"
        val lines = Lyrics.parseLrc(lrc)
        assertEquals(listOf(1500L, 4200L, 7123L, 20000L, 60000L), lines.map { it.timeMs })
        assertEquals(listOf("first", "second", "chorus", "chorus", "last"), lines.map { it.text })
        val l = Lyrics(lines, "")
        assertEquals(-1, l.lineAt(1000))
        assertEquals(0, l.lineAt(1500))
        assertEquals(1, l.lineAt(6999))
        assertEquals(3, l.lineAt(59_999))
        assertEquals(4, l.lineAt(999_999))
    }

    @Test fun fetchesSyncedLyricsForRealSongs() {
        // (only counts are printed – lyrics text isn't reproduced)
        for ((artist, title, dur) in listOf(Triple("BTS", "Dynamite", 199.0), Triple("The Weeknd", "Blinding Lights", 200.0),
                                            Triple("Playboi Carti", "Sky", 0.0))) {
            val l = LyricsSource.fetch(artist, title, dur)
            println("$artist - $title: ${l.synced.size} synced lines, plain=${l.plain.isNotBlank()}")
            assertTrue("$artist - $title has no synced lyrics", l.synced.size > 10)
        }
        assertTrue(LyricsSource.fetch("Nobody Real Zzq", "No Such Song Qqx").isEmpty)
    }

    @Test fun artistPageAndMixes() {
        val artists = Artists(RadioBrain(Search(null)), Search(null))
        val p = artists.page("Playboi Carti")!!
        println("${p.name}: ${p.fans} fans, top=${p.top.take(3).map { it.title }}, related=${p.related.take(4).map { it.name }}")
        assertTrue(p.picture.startsWith("http") && p.top.size >= 5 && p.related.size >= 5)
        val mixes = artists.mixes(listOf("BTS", "Moneybagg Yo"))
        println(mixes.joinToString(" | ") { "Daily Mix ${it.number}: ${it.artists.joinToString()}" })
        assertEquals(2, mixes.size)
        assertTrue(mixes.all { it.artists.size >= 3 && it.picture.isNotEmpty() })
    }
}
