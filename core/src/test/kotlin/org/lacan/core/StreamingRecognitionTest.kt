package org.lacan.core

import org.junit.Assert.*
import org.junit.Test

class StreamingRecognitionTest {
    // Repeated words, numeric revisions and punctuation must come from the model unchanged.
    @Test fun replacesSnapshotsWithoutMergingOrRemovingRealRepeatedWords() {
        val decoder = RecordingDecoder(listOf("Я жду 30", "Я жду тридцать минут. Да да"), "Я жду тридцать минут. Да да!")
        StreamingRecognition(decoder).use { stream ->
            stream.accept(AudioSegment(0, 2), floatArrayOf(.1f, .2f))
            stream.accept(AudioSegment(2, 3), floatArrayOf(.3f))
            assertEquals("Я жду тридцать минут. Да да", stream.text)
            assertEquals("Я жду тридцать минут. Да да!", stream.finish())
            assertEquals(stream.text, stream.finish())
        }
        assertEquals(listOf(.1f, .2f, .3f), decoder.audio)
        assertEquals(1, decoder.finishes)
        assertEquals(1, decoder.closes)
    }
    @Test fun cancellationDoesNotDrainOrAcceptMoreAudio() {
        val decoder = RecordingDecoder(listOf("готово"), "лишний хвост")
        val stream = StreamingRecognition(decoder)
        stream.accept(AudioSegment(0, 1), floatArrayOf(.1f))
        stream.cancel()
        stream.accept(AudioSegment(1, 2), floatArrayOf(.2f))
        assertEquals("готово", stream.finish())
        stream.close(); stream.close()
        assertEquals(listOf(.1f), decoder.audio)
        assertEquals(0, decoder.finishes)
        assertEquals(1, decoder.closes)
    }
    @Test fun rejectsDuplicateOrMissingAudioBeforeCallingDecoder() {
        val decoder = RecordingDecoder(listOf("раз"), "раз")
        StreamingRecognition(decoder).use { stream ->
            stream.accept(AudioSegment(0, 1), floatArrayOf(.1f))
            assertThrows(IllegalArgumentException::class.java) { stream.accept(AudioSegment(0, 1), floatArrayOf(.1f)) }
            assertThrows(IllegalArgumentException::class.java) { stream.accept(AudioSegment(2, 3), floatArrayOf(.2f)) }
            assertThrows(IllegalArgumentException::class.java) { stream.accept(AudioSegment(1, 3), floatArrayOf(.2f)) }
            assertEquals(listOf(.1f), decoder.audio)
        }
    }
    @Test fun newSessionStartsEmptyAndFinishWithNoAudioDoesNotHallucinate() {
        val decoder = RecordingDecoder(emptyList(), "музыка")
        StreamingRecognition(decoder).use { stream ->
            assertEquals("", stream.text)
            assertEquals("", stream.finish())
            assertEquals(0, decoder.finishes)
        }
    }
    @Test fun cancellationDuringNativeCallRejectsLateSnapshot() {
        for (duringFinish in listOf(false, true)) {
            lateinit var session: StreamingRecognition
            var closes = 0
            val decoder = object : StreamingDecoder {
                override fun accept(samples: FloatArray): String {
                    if (!duringFinish) session.cancel()
                    return "предварительный текст"
                }
                override fun finish(): String { session.cancel(); return "поздний результат" }
                override fun close() { closes++ }
            }
            session = StreamingRecognition(decoder)
            session.accept(AudioSegment(0, 1), floatArrayOf(.1f))
            session.finish()
            assertEquals(if (duringFinish) "предварительный текст" else "", session.text)
            session.close(); session.close()
            assertEquals(1, closes)
        }
    }
    private class RecordingDecoder(val partials: List<String>, val finalText: String) : StreamingDecoder {
        val audio = mutableListOf<Float>()
        var pushes = 0; var finishes = 0; var closes = 0
        override fun accept(samples: FloatArray): String {
            audio.addAll(samples.toList()); return partials[pushes++]
        }
        override fun finish(): String { finishes++; return finalText }
        override fun close() { closes++ }
    }
}
