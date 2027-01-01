package com.musichub.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/** The radio's song picking (pool from Deezer's public API, like the app). */
class RadioBrainTest {
    @Test fun aBusyCatalogueIsNotAnEmptyAnswer() {
        assertTrue(Search.isBusy("""{"error":{"type":"Exception","message":"Quota limit exceeded","code":4}}"""))
        assertFalse(Search.isBusy("""{"data":[],"total":0}"""))
    }

    private val brain = RadioBrain(Search(null), Random(7))

    private fun c(artist: String, title: String, order: Int = 0, rank: Int = 100, source: String = "radio") =
        Candidate(title, artist, "", 180.0, "", false, rank, source, order)

    @Test fun poolIsInTheMoodOfTheArtist() {
        val pool = brain.pool("Playboi Carti")
        println("pool ${pool.size}: " + pool.take(12).joinToString(" | ") { "${it.artist} - ${it.title}" })
        assertTrue("pool too small: ${pool.size}", pool.size >= 25)
        assertTrue(pool.any { it.artist.contains("Playboi Carti") })
        assertTrue("should include other artists", pool.map { Recommend.artistKey(it.artist) }.toSet().size >= 5)
    }

    @Test fun simulatedSessionHasVarietyAndFollowsSkips() {
        val pool = brain.pool("BTS")
        val taste = Taste().apply { chose("BTS") }
        val played = mutableListOf<Candidate>()
        val exclude = HashSet<Pair<String, String>>()
        repeat(8) {
            val next = brain.pick(pool, taste, played.reversed().map { it.artist }, exclude, emptySet()) { false }!!
            played += next; exclude += next.key
            // the listener skips every Stray Kids song quickly, finishes the rest
            if (next.artist.contains("Stray Kids")) taste.skipped(next.artist) else taste.finished(next.artist)
        }
        println("session: " + played.joinToString(" → ") { "${it.artist} - ${it.title}" })
        for (i in 1 until played.size)
            assertNotEquals("same artist twice in a row at $i", Recommend.artistKey(played[i - 1].artist), Recommend.artistKey(played[i].artist))
        assertTrue("same song twice", played.map { it.key }.toSet().size == played.size)
        assertTrue("Stray Kids should stop after two quick skips", played.count { it.artist.contains("Stray Kids") } <= 2)
    }

    @Test fun skipsAndRecentArtistsChangeTheOrder() {
        val pool = listOf(c("Artist A", "One", 0), c("Artist B", "Two", 1), c("Artist C", "Three", 2))
        val taste = Taste()
        val noJitter = RadioBrain(Search(null), Random(1))
        // just heard Artist A → something else first
        val r1 = noJitter.rank(pool, taste, listOf("Artist A"), emptySet(), emptySet()) { false }
        assertNotEquals("Artist A", r1.first().first.artist)
        // Artist B skipped twice → left out entirely
        taste.skipped("Artist B"); taste.skipped("Artist B")
        val r2 = noJitter.rank(pool, taste, emptyList(), emptySet(), emptySet()) { false }
        assertTrue(r2.none { it.first.artist == "Artist B" })
        // owned songs get a nudge (they play instantly)
        val r3 = noJitter.rank(listOf(c("X", "a", 0), c("Y", "b", 0)), Taste(), emptyList(), emptySet(), emptySet()) { it.artist == "Y" }
        assertEquals("Y", r3.first().first.artist)
    }

    @Test fun skitsAndJunkAreLeftOut() {
        val pool = listOf(Candidate("Intro", "A", "", 40.0, "", false, 1, "radio", 0),
                          Candidate("Song (Live)", "B", "", 200.0, "", false, 1, "radio", 1),
                          Candidate("Real Song", "C", "", 200.0, "", false, 1, "radio", 2))
        assertEquals(listOf("Real Song"), brain.rank(pool, Taste(), emptyList(), emptySet(), emptySet()) { false }.map { it.first.title })
    }

    @Test fun toTrackUsesTheCatalogueWhenItMatches() {
        val t = brain.toTrack(Candidate("DNA", "BTS", "Love Yourself", 223.0, "", false, 1, "radio", 0), "")
        println("toTrack: ${t.display} [${t.genre}] ${t.category} › ${t.subcategory} via ${t.source}")
        assertEquals("Pop" to "K-Pop", t.category to t.subcategory)
    }
}
