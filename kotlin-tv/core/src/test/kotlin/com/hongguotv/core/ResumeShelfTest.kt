package com.hongguotv.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumeShelfTest {
    private fun series(id: String) = Series(id, "剧$id")
    private fun local(id: String, at: Long, episode: Int = 0) =
        BackupProgress(series(id), "e$episode", episode, 10_000, 60_000, false, at)
    private fun cloud(id: String, at: Long, episode: Int = 0, position: Long = 10_000, count: Int = 0) =
        CloudProgress(series(id), "c$episode", episode, position, 60_000, at, count)

    @Test fun cloudOnlySeriesJoinTheShelfSortedByRecency() {
        val rows = ResumeShelf.merge(listOf(local("a", 100)), listOf(cloud("b", 300), cloud("c", 50)))
        assertEquals(listOf("b", "a", "c"), rows.map { it.series.id })
    }

    @Test fun newerSideWinsForTheSameSeries() {
        val rows = ResumeShelf.merge(listOf(local("a", 100, episode = 2)), listOf(cloud("a", 200, episode = 5)))
        assertEquals(1, rows.size)
        assertEquals(5, rows.single().episodeIndex)
        val keep = ResumeShelf.merge(listOf(local("a", 300, episode = 2)), listOf(cloud("a", 200, episode = 5)))
        assertEquals(2, keep.single().episodeIndex)
    }

    @Test fun watchedSeriesAreHiddenEvenWhenOnlyInTheCloud() {
        val rows = ResumeShelf.merge(listOf(local("a", 100)), listOf(cloud("b", 200)), watched = { it == "b" })
        assertEquals(listOf("a"), rows.map { it.series.id })
    }

    @Test fun finishedLastEpisodeDropsTheSeries() {
        val rows = ResumeShelf.merge(emptyList(), listOf(cloud("a", 100, episode = 9, position = 59_000, count = 10)))
        assertTrue(rows.isEmpty())
    }

    @Test fun finishedMiddleEpisodeOffersTheNextOne() {
        val row = ResumeShelf.merge(emptyList(), listOf(cloud("a", 100, episode = 3, position = 59_000, count = 10))).single()
        assertTrue(row.completed)
        val halfway = ResumeShelf.merge(emptyList(), listOf(cloud("b", 100, position = 30_000))).single()
        assertFalse(halfway.completed)
    }

    @Test fun unknownEpisodeCountNeverDropsAFinishedEpisode() {
        val rows = ResumeShelf.merge(emptyList(), listOf(cloud("a", 100, episode = 9, position = 60_000)))
        assertEquals(1, rows.size)
    }
}
