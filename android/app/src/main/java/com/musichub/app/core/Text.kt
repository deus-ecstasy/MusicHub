package com.musichub.app.core

/** String helpers ported from search.py (same regexes, Unicode-aware like Python's re). */
object Text {
    private val OFFICIAL_PAREN = Regex("""\((official|lyrics?|audio|video|music video|mv|visualizer|hd|4k)[^)]*\)""")
    private val OFFICIAL_BRACKET = Regex("""\[(official|lyrics?|audio|video|music video|mv|visualizer|hd|4k)[^\]]*\]""")
    // NB: Android's regex engine (ICU) rejects Java's Unicode-class flag, so spell out "Unicode word
    // character" as letters/digits/underscore – same meaning as Python's \w, on both engines.
    private val NON_WORD = Regex("""[^\p{L}\p{N}_\s&']""")
    private val SPACES = Regex("""\s+""")
    private val FEAT = Regex("""(?i)\s*[(\[](feat|ft|with)\.?\s[^)\]]*[)\]]""")

    fun clean(s: String?): String {
        var t = (s ?: "").lowercase()
        t = OFFICIAL_PAREN.replace(t, " ")
        t = OFFICIAL_BRACKET.replace(t, " ")
        t = NON_WORD.replace(t, " ")
        return SPACES.replace(t, " ").trim()
    }

    fun words(s: String?): Set<String> = clean(s).split(" ").filter { it.isNotEmpty() }.toSet()

    fun stripFeat(title: String?): String = FEAT.replace(title ?: "", "").trim()

    fun sim(a: String?, b: String?): Double = ratio(clean(a), clean(b))

    /** Python's str.count: non-overlapping occurrences. */
    fun count(haystack: String, needle: String): Int {
        if (needle.isEmpty()) return 0
        var n = 0; var i = haystack.indexOf(needle)
        while (i >= 0) { n++; i = haystack.indexOf(needle, i + needle.length) }
        return n
    }

    /** difflib.SequenceMatcher(None, a, b).ratio() – Ratcliff/Obershelp, same tie-breaking. */
    fun ratio(a: String, b: String): Double {
        val total = a.length + b.length
        if (total == 0) return 1.0
        var matches = 0
        val queue = ArrayDeque<IntArray>()
        queue.add(intArrayOf(0, a.length, 0, b.length))
        while (queue.isNotEmpty()) {
            val (alo, ahi, blo, bhi) = queue.removeLast()
            val (i, j, k) = longestMatch(a, b, alo, ahi, blo, bhi)
            if (k > 0) {
                matches += k
                if (alo < i && blo < j) queue.add(intArrayOf(alo, i, blo, j))
                if (i + k < ahi && j + k < bhi) queue.add(intArrayOf(i + k, ahi, j + k, bhi))
            }
        }
        return 2.0 * matches / total
    }

    private fun longestMatch(a: String, b: String, alo: Int, ahi: Int, blo: Int, bhi: Int): Triple<Int, Int, Int> {
        var besti = alo; var bestj = blo; var bestk = 0
        var prev = IntArray(b.length + 1)
        for (i in alo until ahi) {
            val cur = IntArray(b.length + 1)
            for (j in blo until bhi) {
                if (a[i] == b[j]) {
                    val k = (if (j > 0) prev[j - 1] else 0) + 1
                    cur[j] = k
                    if (k > bestk) { besti = i - k + 1; bestj = j - k + 1; bestk = k }
                }
            }
            prev = cur
        }
        return Triple(besti, bestj, bestk)
    }
}
