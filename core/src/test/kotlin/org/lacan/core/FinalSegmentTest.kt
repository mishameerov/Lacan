package org.lacan.core

import org.junit.Assert.*
import org.junit.Test

class FinalSegmentTest {
    private fun segments(audio: ShortArray, block: Int = 1600): List<AudioSegment> {
        val segmenter = Segmenter()
        val result = mutableListOf<AudioSegment>()
        var offset = 0
        while (offset < audio.size) {
            val end = minOf(offset + block, audio.size)
            result += segmenter.accept(audio.copyOfRange(offset, end))
            offset = end
        }
        result += segmenter.finish()
        assertTrue(segmenter.finish().isEmpty())
        return result
    }

    @Test fun keepsARealQuietWordAfterTheCutWithoutSeparateTinyDecode() {
        val audio = ShortArray(128017) { if (it < 128000) 100 else 1 }
        assertEquals(listOf(AudioSegment(0, 128017)), segments(audio))
    }

    @Test fun forcedCutRetainsTheEntireLastPhonemeAndContext() {
        assertEquals(listOf(AudioSegment(0, 288017)), segments(ShortArray(288017) { 2000 }))
        assertEquals(listOf(AudioSegment(0, 319999)), segments(ShortArray(319999) { 2000 }))
    }

    @Test fun releaseAfterGuardKeepsNewAudioAndBoundedWindows() {
        val chunks = segments(ShortArray(400000) { 2000 })
        assertEquals(listOf(AudioSegment(0, 288000), AudioSegment(276000, 400000, 12000)), chunks)
    }

    @Test fun isIndependentOfCaptureBufferSize() {
        val audio = ShortArray(600017) { if (it % 16000 < 8000) 2000 else 20 }
        assertEquals(segments(audio, 1600), segments(audio, 997))
        assertEquals(segments(audio, 1600), segments(audio, audio.size))
    }

    @Test fun tenMinuteLimitDoesNotLoseSamplesOrExceedDecoderWindow() {
        val segmenter = Segmenter()
        val chunks = mutableListOf<AudioSegment>()
        repeat(600) { chunks += segmenter.accept(ShortArray(16000) { 2000 }) }
        chunks += segmenter.finish()
        assertEquals(0L, chunks.first().start)
        assertEquals(9600000L, chunks.last().end)
        chunks.forEach { assertTrue(it.end - it.start <= 320000) }
        chunks.zipWithNext().forEach { (a, b) ->
            assertEquals(a.end - b.overlapSamples, b.start)
            assertTrue(b.end > a.end)
        }
    }

    @Test fun silenceDoesNotCauseAnOverlapReplay() {
        val segmenter = Segmenter()
        val chunks = segmenter.accept(ShortArray(128000) { 100 }).toMutableList()
        chunks += segmenter.accept(ShortArray(16000))
        chunks += segmenter.finish()
        assertEquals(listOf(AudioSegment(0, 128000)), chunks)
    }
}
