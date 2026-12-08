package org.lacan.core

import java.util.concurrent.atomic.AtomicBoolean

/** Every result is the model's complete current transcript, never a text delta. */
interface StreamingDecoder : AutoCloseable {
    fun accept(samples: FloatArray): String
    fun finish(): String
}

/** One utterance. Serial worker owns inference and close; cancellation may come from UI. */
class StreamingRecognition(private val decoder: StreamingDecoder) : AutoCloseable {
    private val cancelled = AtomicBoolean(false)
    private var finished = false
    private var closed = false
    var processedSamples = 0L
        private set
    var text = ""
        private set

    fun accept(range: AudioSegment, samples: FloatArray): String {
        if (cancelled.get()) return text
        check(!finished && !closed) { "Stream already ended" }
        require(range.start == processedSamples && range.overlapSamples == 0 &&
            range.end > range.start && range.end - range.start == samples.size.toLong()) {
            "Streaming audio must be contiguous and delivered exactly once"
        }
        val snapshot = decoder.accept(samples)
        processedSamples = range.end
        if (!cancelled.get()) text = snapshot
        return text
    }

    fun finish(): String {
        if (cancelled.get() || finished) return text
        check(!closed)
        finished = true
        if (processedSamples > 0) {
            val snapshot = decoder.finish()
            if (!cancelled.get()) text = snapshot
        }
        return text
    }

    fun cancel() { cancelled.set(true) }

    override fun close() {
        if (closed) return
        closed = true
        cancelled.set(true)
        decoder.close()
    }
}
