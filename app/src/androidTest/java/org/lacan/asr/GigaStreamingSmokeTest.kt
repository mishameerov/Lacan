package org.lacan.asr

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.lacan.core.StreamingChunker
import org.lacan.core.StreamingRecognition
import org.lacan.models.ModelCatalog
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Opt-in, public speech fixtures only. No microphone or personal dictation is accessed. */
class GigaStreamingSmokeTest {
    @Test fun incrementalRussianThenEnglishWithShortEofAndFreshState() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(context.filesDir, "test-fixtures")
        val spec = ModelCatalog.activeModels.single()
        assertEquals("sherpa-gigaam-streaming", spec.engine)
        val report = StringBuilder()
        EngineFactory.create(spec, File(root, "test-models/${spec.id}"), "auto").use { engine ->
            for ((fixture, reference) in listOf("gigaam-example" to "любви", "jfk" to "country")) {
                val bytes = File(root, "test-audio/$fixture.pcm").readBytes()
                val pcm = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                val samples = FloatArray(pcm.remaining()) { pcm.get() / 32768f }
                val chunks = StreamingChunker()
                val packets = chunks.accept(samples.size) + chunks.finish()
                var previews = 0
                val started = System.nanoTime()
                StreamingRecognition(engine.openStream("auto")).use { session ->
                    assertEquals("", session.text)
                    for (packet in packets) {
                        session.accept(packet, samples.copyOfRange(packet.start.toInt(), packet.end.toInt()))
                        if (session.text.isNotBlank()) previews++
                    }
                    val text = session.finish()
                    assertEquals(samples.size.toLong(), session.processedSamples)
                    assertTrue("No partial transcript before EOF", previews > 0)
                    assertTrue("Missing reference '$reference': $text", text.contains(reference, true))
                    assertEquals(text, session.finish())
                    report.append("$fixture: ${(System.nanoTime() - started) / 1_000_000} ms, previews=$previews, tail=${packets.last().end - packets.last().start}\n$text\n")
                }
            }
            // Cancel a fresh stream, release it, and ensure the warm model can start again.
            engine.openStream("auto").use { decoder ->
                engine.cancel()
                assertThrows(java.util.concurrent.CancellationException::class.java) { decoder.accept(FloatArray(10240)) }
            }
            StreamingRecognition(engine.openStream("auto")).use { assertEquals("", it.finish()) }
        }
        File(root, "gigaam-v4-streaming-result.txt").writeText(report.toString())
    }
}
