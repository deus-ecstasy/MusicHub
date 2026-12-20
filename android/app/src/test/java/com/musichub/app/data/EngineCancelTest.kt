package com.musichub.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Stopping a download stops all of its steps (the yt-dlp runs themselves need a phone). */
class EngineCancelTest {
    private fun id() = "test-${System.nanoTime()}"

    @Test
    fun cancelledDownloadDoesNotStartItsNextStep() {
        val id = id()
        var nextStepRan = false
        Engine.cancel(id)
        val e = runCatching { Engine.asPartOf(id) { Engine.checkCancelled(id); nextStepRan = true } }.exceptionOrNull()
        assertTrue("stopped with DownloadCancelled, got $e", e is Engine.DownloadCancelled)
        assertFalse(nextStepRan)
        Engine.forget(id)
        assertFalse(Engine.isCancelled(id))
    }

    @Test
    fun failureOfAStoppedStepCountsAsCancelled() {
        val id = id()
        Engine.cancel(id)
        // e.g. the upload search failing because its yt-dlp run was killed
        val e = runCatching { Engine.asPartOf(id) { throw NoSuchElementException("No downloadable source found") } }.exceptionOrNull()
        assertTrue("reported as cancelled, not 'no source', got $e", e is Engine.DownloadCancelled)
        Engine.forget(id)
    }

    @Test
    fun otherDownloadsKeepGoing() {
        val stopped = id(); val other = id()
        Engine.cancel(stopped)
        assertTrue(Engine.asPartOf(other) { Engine.checkCancelled(other); "done" } == "done")
        assertFalse(Engine.isCancelled(other))
        Engine.forget(stopped)
    }

    @Test
    fun realErrorsStayRealErrors() {
        val id = id()
        val e = runCatching { Engine.asPartOf(id) { throw IllegalStateException("HTTP Error 403") } }.exceptionOrNull()
        assertTrue("a genuine failure isn't hidden as 'cancelled', got $e", e is IllegalStateException)
    }
}
