package org.lacan.core

/** Contiguous transport packets; no VAD, audio overlap, or independent utterances. */
class StreamingChunker {
    private var received = 0L
    private var emitted = 0L
    private var finished = false

    @Synchronized fun accept(count: Int): List<AudioSegment> {
        check(!finished) { "Audio input already finished" }
        require(count >= 0)
        received += count
        return buildList {
            while (received - emitted >= PACKET_SAMPLES) {
                add(AudioSegment(emitted, emitted + PACKET_SAMPLES))
                emitted += PACKET_SAMPLES
            }
        }
    }

    @Synchronized fun finish(): List<AudioSegment> {
        if (finished) return emptyList()
        finished = true
        return if (emitted < received) listOf(AudioSegment(emitted, received)).also { emitted = received }
        else emptyList()
    }

    companion object { const val PACKET_SAMPLES = 10240 } // 640 ms at 16 kHz
}
