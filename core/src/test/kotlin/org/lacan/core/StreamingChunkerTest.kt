package org.lacan.core

import org.junit.Assert.*
import org.junit.Test

class StreamingChunkerTest {
    @Test fun deliversEverySampleOnceIncludingShortTail() {
        val chunks = StreamingChunker()
        val ranges = (listOf(137, 4096, 20000, 1, 999).flatMap { chunks.accept(it) } + chunks.finish())
        assertEquals(0L, ranges.first().start)
        assertEquals(25233L, ranges.last().end)
        ranges.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start) }
        assertTrue(ranges.all { it.overlapSamples == 0 && it.end - it.start <= 10240 })
        assertTrue(chunks.finish().isEmpty())
    }
    @Test fun noEmptyOrDuplicateTailAtExactBoundary() {
        val chunks = StreamingChunker()
        assertEquals(listOf(AudioSegment(0, 10240)), chunks.accept(10240))
        assertTrue(chunks.finish().isEmpty())
        assertTrue(StreamingChunker().finish().isEmpty())
    }
    @Test fun handlesTenMinutesWithoutOverlapOrDroppingSilence() {
        val chunks = StreamingChunker()
        val ranges = (1..2400).flatMap { chunks.accept(4000) } + chunks.finish()
        assertEquals(9_600_000L, ranges.sumOf { it.end - it.start })
        ranges.zipWithNext().forEach { (a, b) -> assertEquals(a.end, b.start) }
    }
    @Test(expected = IllegalStateException::class) fun rejectsInputAfterFinish() {
        val chunks = StreamingChunker(); chunks.finish(); chunks.accept(1)
    }
}
