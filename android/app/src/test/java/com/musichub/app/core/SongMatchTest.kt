package com.musichub.app.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/** The song that plays must be the song you tapped (real YouTube results, saved in testdata/picks.json). */
class SongMatchTest {
    private fun objects(a: JSONArray) = (0 until a.length()).map { a.getJSONObject(it) }
    private fun saved(name: String) = objects(JSONArray(File("../../testdata/$name").readText()))

    /** A YouTube that always answers with [results]. */
    private fun youtube(results: List<JSONObject>, asked: MutableList<String> = mutableListOf()) = Search(object : VideoBackend {
        override fun search(query: String, n: Int): JSONObject {
            asked += query
            return JSONObject().put("entries", JSONArray(results))
        }
        override fun info(url: String) = JSONObject()
    })

    private fun video(id: String, title: String, channel: String, seconds: Int) =
        JSONObject().put("id", id).put("title", title).put("channel", channel).put("duration", seconds)

    @Test fun picksTheSongYouTapped() {
        for (s in saved("picks.json")) {
            val t = Track(title = s.getString("title"), artist = s.getString("artist"), album = s.getString("album"),
                duration = s.getDouble("duration"), explicit = s.getString("explicit"))
            val url = youtube(objects(s.getJSONArray("results"))).resolveSource(t)
            assertEquals(t.display, s.getString("pick"), url.substringAfter("v="))
        }
    }

    @Test fun neverPlaysADifferentSong() {
        val asked = mutableListOf<String>()
        val yt = youtube(listOf(
            video("a", "SZA - Open Arms (Official Audio) ft. Travis Scott", "SZA", 240),       // same artist, another song
            video("b", "Usher - U R (Official Audio)", "Usher", 236),                          // same title, another artist
            video("c", "SZA - Ur (Karaoke Version)", "Sing King", 236)), asked)
        try {
            yt.resolveSource(Track(title = "Ur", artist = "SZA", duration = 236.0))
            fail("picked something else")
        } catch (_: NoSuchElementException) { }
        assertEquals("should search more widely before giving up", 4, asked.size)
    }

    @Test fun connectionProblemsAreNotCalledNotFound() {
        val offline = Search(object : VideoBackend {
            override fun search(query: String, n: Int): JSONObject =
                throw RuntimeException("ERROR: <urlopen error [Errno 7] No address associated with hostname>")
            override fun info(url: String) = JSONObject()
        })
        try {
            offline.resolveSource(Track(title = "Hello", artist = "Adele"))
            fail("no error")
        } catch (e: java.io.IOException) { assertEquals(Search.OFFLINE, e.message) }
    }

    private fun same(a1: String, t1: String, a2: String, t2: String) = SongMatch.same(SongMatch.id(a1, t1), SongMatch.id(a2, t2))

    @Test fun knowsWhenTwoListingsAreTheSameSong() {
        assertTrue(same("The Weeknd", "Blinding Lights", "Weeknd", "Blinding Lights (Official Audio)"))
        assertTrue(same("Kanye West", "Runaway (feat. Pusha T)", "Kanye West, Pusha T", "Runaway"))
        assertTrue(same("Lil Nas X & Jack Harlow", "INDUSTRY BABY", "Lil Nas X", "Industry Baby"))
        assertTrue(same("Tyler, The Creator", "See You Again (feat. Kali Uchis)", "Tyler, The Creator & Kali Uchis", "See You Again"))
        assertTrue(same("Someone", "Some Song Pt. 2", "Someone", "Some Song (Part II)"))
        assertTrue(same("Queen", "Bohemian Rhapsody - Remastered 2011", "Queen", "Bohemian Rhapsody"))
        assertFalse(same("BTS", "Boy With Luv", "BTS", "Boy In Luv"))
        assertFalse(same("NF", "Intro", "NF", "Intro 2"))
        assertFalse(same("Taylor Swift", "Love Story", "Taylor Swift", "Love Story (Taylor's Version)"))
        assertFalse(same("Mike Posner", "I Took a Pill in Ibiza", "Mike Posner", "I Took a Pill in Ibiza (Seeb Remix)"))
        assertFalse(same("Future", "Low Life", "Future Islands", "Low Life"))
        assertFalse(same("", "Hello", "", "Hello"))
        assertFalse(same("Ken Carson", "overseas", "Ken Carson", "overseas (𝙎𝙡𝙤𝙬𝙚𝙙 + 𝙧𝙚𝙫𝙚𝙧𝙗)"))
    }

    @Test fun actsWithASeparatorInTheirNameStayWhole() {
        assertEquals("Tyler, The Creator", Recommend.mainArtist("Tyler, The Creator & Kali Uchis"))
        assertEquals("Earth, Wind & Fire", Recommend.mainArtist("Earth, Wind & Fire"))
        assertEquals("Lil Nas X", Recommend.mainArtist("Lil Nas X & Jack Harlow"))
        assertEquals("Drake", Recommend.mainArtist("Drake & The Weeknd"))
        assertEquals("Travis Scott", Recommend.mainArtist("Travis Scott x Quavo"))
        assertTrue(SongMatch.isBy("Tyler, The Creator", "Tyler, The Creator & Kali Uchis"))
        assertTrue(SongMatch.isBy("The Weeknd", "Metro Boomin, The Weeknd & 21 Savage"))
        assertFalse(SongMatch.isBy("Future", "Future Islands"))
        assertFalse(SongMatch.isBy("Tyler, The Creator", "Tyler Childers"))
    }

    @Test fun differentVersionsHaveTheirOwnKey() {
        assertEquals("adele|hello", SongMatch.songKey("Adele", "Hello (Official Video)"))
        assertEquals("taylor swift|love story|ver:taylors", SongMatch.songKey("Taylor Swift", "Love Story (Taylor's Version)"))
    }
}
