package com.musichub.app.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Checks the Kotlin port against the desktop (Python) behaviour. The search tests hit the
 *  public iTunes API, like the desktop test runs did; YouTube isn't used (no backend). */
class SearchTest {
    private val search = Search(backend = null)

    @Test fun sequenceMatcherMatchesPython() {
        val expected = mapOf(
            ("dynamite bts" to "bts dynamite") to 0.666667,
            ("blinding lights" to "the weeknd blinding lights") to 0.731707,
            ("wap cardi b" to "cardi b wap") to 0.636364,
            ("abcabc" to "cabcab") to 0.833333,
            ("hello world" to "yellow word") to 0.818182,
            ("as it was" to "hozier as it was") to 0.720000,
        )
        for ((pair, want) in expected) assertEquals("$pair", want, Text.ratio(pair.first, pair.second), 1e-5)
    }

    @Test fun cleanKeepsAccentedLettersLikePython() {
        // python: _clean("ROSALÍA – DESPECHÁ (Official Video)!") == "rosalía despechá"
        assertEquals("rosalía despechá", Text.clean("ROSALÍA – DESPECHÁ (Official Video)!"))
        assertEquals("beyoncé & jay z don't", Text.clean("Beyoncé & JAY Z – Don't [Lyrics]"))
    }

    /** Android's regex engine (ICU) rejects some Java-only syntax; the JVM tests wouldn't notice. */
    @Test fun noJavaOnlyRegexSyntaxInAppCode() {
        val src = java.io.File("src/main/java").walk().filter { it.extension == "kt" }
        val bad = src.flatMap { f -> f.readLines().mapIndexedNotNull { i, line ->
            if (Regex("""\(\?[a-zA-Z]*U""").containsMatchIn(line) || "UNICODE_CHARACTER_CLASS" in line) "${f.name}:${i + 1}" else null
        } }.toList()
        assertTrue("Java-only regex flags (crash on Android): $bad", bad.isEmpty())
    }

    @Test fun categorizeMatchesPython() {
        assertEquals("Pop" to "K-Pop", Categorize.categorize("Pop", "Dynamite", "BTS"))
        assertEquals("Hip-Hop" to "Rap", Categorize.categorize("Hip-Hop/Rap", "HUMBLE.", "Kendrick Lamar"))
        assertEquals("Rock" to "Alternative", Categorize.categorize("Alternative Rap"))  // same as Python
        assertEquals("Hip-Hop" to "Rap", Categorize.categorize("Underground Hip-Hop/Rap"))
        assertEquals("Electronic" to "Phonk", Categorize.categorize("", "Murder In My Mind phonk", "Kordhell"))
        assertEquals("Vaporwave Dreams" to "Vaporwave Dreams", Categorize.categorize("vaporwave dreams"))
        assertEquals(Categorize.FALLBACK, Categorize.categorize(""))
        assertTrue(Categorize.allCategories().getValue("Pop").contains("K-Pop"))
    }

    @Test fun censoredPenaltyIgnoresArtistNames() {
        assertEquals(0.6, Search.censoredPenalty("HUMBLE. (Clean)", "Kendrick Lamar HUMBLE."), 1e-9)
        assertEquals(0.0, Search.censoredPenalty("Clean Bandit - Rather Be", "Clean Bandit Rather Be"), 1e-9)
    }

    @Test fun exactVersusWideDecisions() {
        val cases = linkedMapOf(
            "dynamite bts" to true, "blinding lights the weeknd" to true, "humble kendrick lamar" to true,
            "wap cardi b" to true, "bad guy billie eilish" to true, "21 savage a lot" to true,
            "shape of you ed sheeran" to true, "the weeknd blinding lights" to true,
            "blinding lights" to false, "dynamite" to false, "taylor swift" to false, "drake" to false,
            "bts" to false, "as it was" to false, "hello" to false, "kendrick lamar" to false,
        )
        val wrong = mutableListOf<String>()
        for ((q, wantExact) in cases) {
            val o = search.findSmart(q)
            val top = o.results.firstOrNull()?.display
            println("${if (o.exact == wantExact) "OK " else "BAD"} '$q' exact=${o.exact} wide=${o.wide?.size ?: 0} top=$top")
            if (!o.exact) println("      " + o.wide!!.take(5).joinToString(" | ") { it.display })
            if (o.exact != wantExact) wrong += q
            if (!wantExact) assertTrue("wide list for '$q' too small", (o.wide?.size ?: 0) >= 15)
        }
        assertTrue("wrong decisions: $wrong", wrong.isEmpty())
    }

    @Test fun bestMatchesAreTheOriginals() {
        val cases = mapOf(
            "dynamite bts" to "BTS", "humble kendrick lamar" to "Kendrick Lamar", "wap cardi b" to "Cardi B",
            "bad guy billie eilish" to "Billie Eilish", "blinding lights" to "The Weeknd",
            "shape of you" to "Ed Sheeran", "hello adele" to "Adele", "levitating dua lipa" to "Dua Lipa",
        )
        val wrong = cases.filter { (q, artist) ->
            val top = search.searchByName(q).firstOrNull()
            println("'$q' -> ${top?.display}  [${top?.category} › ${top?.subcategory}]")
            top == null || !top.artist.startsWith(artist)
        }
        assertTrue("wrong best matches: ${wrong.keys}", wrong.isEmpty())
    }
}
