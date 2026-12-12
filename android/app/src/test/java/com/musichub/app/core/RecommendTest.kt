package com.musichub.app.core

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Same checks as the desktop recommend.py run (hits the public iTunes API). */
class RecommendTest {
    private val now = System.currentTimeMillis()
    private val library = listOf(
        Song("Playboi Carti", "wokeuplikethis ft. Lil Uzi Vert", "Hip-Hop", "Underground", now - 100),
        Song("Playboi Carti, Gunna", "No Time", "Hip-Hop", "Underground", now - 200),
        Song("Moneybagg Yo", "Wockesha", "Hip-Hop", "Rap", now - 300),
        Song("Rio Da Yung Og", "Easy Kill", "Hip-Hop", "Rap", now - 400),
        Song("Rio Da Yung OG", "Legendary", "Hip-Hop", "Rap", now - 500),
        Song("Philip Bailey & Phil Collins", "Easy Lover", "Pop", "Adult Contemporary", now - 600),
        Song("Travis Scott & Quavo", "How U Feel", "Hip-Hop", "Rap", now - 700),
    )
    private val rec = Recommend(Search(null))

    @Test fun localSectionsMatchPython() {
        val artists = Recommend.topArtists(library)
        assertEquals(listOf("Playboi Carti" to 2, "Rio Da Yung Og" to 2, "Moneybagg Yo" to 1, "Philip Bailey" to 1, "Travis Scott" to 1),
            artists.map { it.name to it.count })
        assertEquals(listOf(18 to "Hip-Hop", 14 to "Pop"), Recommend.topGenres(library))
        assertEquals("wokeuplikethis", Recommend.titleKey("wokeuplikethis ft. Lil Uzi Vert"))
        assertEquals("how u feel", Recommend.titleKey("How U Feel (Huncho Jack, Jack Huncho)"))
    }

    @Test fun onlineSectionsSkipSongsYouOwn() = runBlocking {
        val sections = rec.onlineSections(library)
        sections.forEach { s -> println("== ${s.title}: " + (s as HomeSection.Tracks).tracks.take(5).joinToString(" | ") { it.display }) }
        val titles = sections.map { it.title }
        assertTrue(titles.toString(), "More from Playboi Carti" in titles && "Top Hip-Hop right now" in titles)
        val owned = setOf("wokeuplikethis", "no time", "wockesha", "easy kill", "legendary", "easy lover", "how u feel")
        val leaked = sections.flatMap { (it as HomeSection.Tracks).tracks }.filter { Recommend.titleKey(it.title) in owned &&
            library.any { s -> Recommend.artistKey(s.artist) in Text.clean(it.artist) } }
        assertTrue("owned songs recommended: ${leaked.map { it.display }}", leaked.isEmpty())
    }

    @Test fun emptyLibraryShowsPopular() = runBlocking {
        val s = rec.onlineSections(emptyList())
        assertEquals(listOf("Popular right now"), s.map { it.title })
        assertTrue((s[0] as HomeSection.Tracks).tracks.size >= 10)
    }
}
