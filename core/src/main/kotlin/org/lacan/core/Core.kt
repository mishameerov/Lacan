package org.lacan.core

import java.io.File
import java.io.RandomAccessFile
import java.util.Locale

private const val SAMPLE_RATE = 16000
private const val MAX_WINDOW = 20 * SAMPLE_RATE
private const val MAX_SESSION = 600L * SAMPLE_RATE

/** Sample offsets are half-open and refer to the session PCM spool. */
data class AudioSegment(val start: Long, val end: Long, val overlapSamples: Int = 0)

/** Private, little-endian PCM16 storage. Memory use is bounded by a single ASR window. */
class AudioSpool(private val file: File) : AutoCloseable {
    private val storage = RandomAccessFile(file, "rw").apply { setLength(0) }
    private var closed = false
    private var size = 0L
    val sampleCount: Long @Synchronized get() = size

    @Synchronized
    fun append(samples: ShortArray, count: Int = samples.size) {
        check(!closed) { "Audio spool is closed" }
        require(count in 0..samples.size)
        require(size + count <= MAX_SESSION) { "Recording exceeds ten minutes" }
        storage.seek(size * 2)
        val bytes = ByteArray(minOf(count * 2L, 8192L).toInt())
        var offset = 0
        while (offset < count) {
            val length = minOf(count - offset, bytes.size / 2)
            repeat(length) { index ->
                val value = samples[offset + index].toInt()
                bytes[index * 2] = value.toByte()
                bytes[index * 2 + 1] = (value shr 8).toByte()
            }
            storage.write(bytes, 0, length * 2)
            // Publish only complete writes. Any I/O failure must stop capture at the caller.
            size += length
            offset += length
        }
    }

    @Synchronized
    fun read(start: Long, end: Long): FloatArray {
        check(!closed) { "Audio spool is closed" }
        require(start >= 0 && end >= start && end <= size)
        require(end - start <= MAX_WINDOW) { "ASR windows cannot exceed twenty seconds" }
        val output = FloatArray((end - start).toInt())
        val bytes = ByteArray(minOf(output.size * 2, 8192))
        storage.seek(start * 2)
        var offset = 0
        while (offset < output.size) {
            val length = minOf(output.size - offset, bytes.size / 2)
            storage.readFully(bytes, 0, length * 2)
            repeat(length) { index ->
                val pcm = ((bytes[index * 2].toInt() and 255) or
                    (bytes[index * 2 + 1].toInt() shl 8)).toShort()
                output[offset + index] = pcm / 32768f
            }
            offset += length
        }
        return output
    }

    @Synchronized
    override fun close() {
        if (!closed) {
            closed = true
            storage.close()
        }
    }

    @Synchronized
    fun delete() {
        try { close() } finally {
            check(!file.exists() || file.delete()) { "Cannot delete temporary audio" }
        }
    }
}

/**
 * Energy selects convenient cut points; it never decides whether audio is speech.
 * Keep every nonzero window, including arbitrarily quiet words. Pause cuts need
 * eight seconds of context; forced cuts use 18s with 750ms overlap. Hold each
 * candidate for two seconds so a short final remainder can be decoded together
 * with it, within the 20s input limit. No samples or quiet words are discarded.
 * Only digital silence is skipped. A speech VAD can later avoid noise work without
 * reintroducing volume-based loss. Sample payloads remain in AudioSpool.
 */
class Segmenter(private val finalizationGuardSamples: Int = 32000) {
    init { require(finalizationGuardSamples in 0..32000) }
    private val windowLimit = MAX_WINDOW - finalizationGuardSamples
    private var pending: AudioSegment? = null

    private fun emit(segment: AudioSegment, result: MutableList<AudioSegment>) {
        pending?.let { result += it }
        pending = segment
    }

    private fun releaseReady(result: MutableList<AudioSegment>) {
        pending?.let {
            if (position - it.end >= finalizationGuardSamples) {
                result += it
                pending = null
            }
        }
    }

    private var position = 0L
    private var frameSamples = 0
    private var frameEnergy = 0L
    private var start = 0L
    private var lastLoudEnd = 0L
    private var lastSignalEnd = 0L
    private var overlap = 0
    private var novelSignal = false
    private var finished = false

    @Synchronized
    fun accept(samples: ShortArray, count: Int = samples.size): List<AudioSegment> {
        require(count in 0..samples.size)
        if (finished) return emptyList()
        val result = mutableListOf<AudioSegment>()
        val available = minOf(count.toLong(), MAX_SESSION - position).toInt()
        repeat(available) { index ->
            val value = samples[index].toLong()
            if (value != 0L) { novelSignal = true; lastSignalEnd = position + 1 }
            frameEnergy += value * value
            frameSamples++
            position++
            if (frameSamples == 160) processFrame(result)
            releaseReady(result)
        }
        if (position == MAX_SESSION) {
            flush(result)
            finished = true
        }
        return result
    }

    @Synchronized
    fun finish(): List<AudioSegment> {
        if (finished) return emptyList()
        val result = mutableListOf<AudioSegment>()
        flush(result)
        finished = true
        return result
    }

    private fun processFrame(result: MutableList<AudioSegment>) {
        if (frameSamples == 0) return
        if (frameEnergy >= 500L * 500 * frameSamples) lastLoudEnd = position
        frameSamples = 0
        frameEnergy = 0
        val length = position - start
        val pause = position - lastLoudEnd >= 9600
        if (length >= windowLimit || (length >= 128000 && pause)) {
            if (novelSignal) emit(AudioSegment(start, position, overlap), result)
            // Low volume is not proof of a real pause: overlap quiet words too.
            val digitalSilence = position - lastSignalEnd >= 9600
            val nextOverlap = if (novelSignal && (length >= windowLimit || !digitalSilence)) 12000 else 0
            start = position - nextOverlap
            overlap = nextOverlap
            novelSignal = false
        }
    }

    private fun flush(result: MutableList<AudioSegment>) {
        processFrame(result)
        val tail = if (novelSignal && position > start) AudioSegment(start, position, overlap) else null
        val held = pending
        if (held != null) {
            // Reserve two seconds inside the 20s ASR limit. A short final remainder
            // is decoded once with its full preceding context, never as a tiny replay.
            check(position - held.start <= MAX_WINDOW)
            result += if (tail != null) held.copy(end = tail.end) else held
            pending = null
        } else if (tail != null) result += tail
        start = position
        novelSignal = false
    }
}

/** Only compare the small known temporal overlap; never globally remove repeats. */
class TranscriptAssembler {
    var text: String = ""
        private set

    @Synchronized
    fun append(text: String, overlap: Boolean): String {
        val incoming = text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (incoming.isEmpty()) return this.text
        val previous = this.text.split(' ').filter { it.isNotEmpty() }
        var skip = 0
        if (overlap) {
            val limit = minOf(8, previous.size, incoming.size)
            for (length in limit downTo 1) {
                val old = previous.takeLast(length).map(::word)
                val fresh = incoming.take(length).map(::word)
                if (sameBoundary(old, fresh)) {
                    skip = length
                    break
                }
            }
        }
        if (skip > 0) {
            // Only recover sentence punctuation at an actually matched audio boundary.
            // Never infer a sentence boundary from capitalization (names, acronyms).
            val oldEnd = previous.last().takeLastWhile { !it.isLetterOrDigit() }
            val newEnd = incoming[skip - 1].takeLastWhile { !it.isLetterOrDigit() }
            val sentenceEnd = newEnd.takeWhile { it in ".!?…" }
            if (oldEnd.isEmpty() && sentenceEnd.isNotEmpty()) this.text += sentenceEnd
        }
        val added = incoming.drop(skip).joinToString(" ")
        if (added.isNotEmpty()) this.text = listOf(this.text, added).filter { it.isNotEmpty() }.joinToString(" ")
        return this.text
    }

    private fun word(value: String) = value.trim { !it.isLetterOrDigit() }
        .lowercase(Locale.ROOT).replace('ё', 'е')

    /** Compare only equal-length boundary spans. Never infer missing words or remove a phrase globally. */
    private fun sameBoundary(old: List<String>, fresh: List<String>): Boolean {
        if (old.any(String::isEmpty) || fresh.any(String::isEmpty)) return false
        val differences = old.indices.filter { old[it] != fresh[it] }
        if (differences.isEmpty()) return true
        // A single uncertain long word needs two exact neighbours, including one substantial anchor.
        // Short words, negation and numbers must never become fuzzy matches.
        if (old.size < 3 || differences.size != 1) return false
        val changed = differences.single()
        if (old.indices.none { it != changed && old[it].length >= 4 && old[it].all(Char::isLetter) }) return false
        val a = old[changed]
        val b = fresh[changed]
        if (minOf(a.length, b.length) < 5 || !a.all(Char::isLetter) || !b.all(Char::isLetter)) return false
        return oneLetterEdit(a, b)
    }

    private fun oneLetterEdit(a: String, b: String): Boolean {
        if (kotlin.math.abs(a.length - b.length) > 1) return false
        var left = 0
        var right = 0
        var edits = 0
        while (left < a.length && right < b.length) {
            if (a[left] == b[right]) { left++; right++; continue }
            if (++edits > 1) return false
            when {
                a.length > b.length -> left++
                b.length > a.length -> right++
                else -> { left++; right++ }
            }
        }
        return edits + (a.length - left) + (b.length - right) <= 1
    }
}

/** Cancel rejects callbacks immediately but remains busy until native work returns and finish runs. */
class SessionGate {
    private var nextId = 0L
    private var activeId: Long? = null
    private var cancelled = false

    @Synchronized
    fun start(): Long? {
        if (activeId != null) return null
        check(nextId < Long.MAX_VALUE) { "Session identifiers exhausted" }
        val id = ++nextId
        activeId = id
        cancelled = false
        return id
    }

    @Synchronized
    fun stop(id: Long) {
        // Capture stops at the caller. Final results still belong to this session.
        if (activeId != id) return
    }

    @Synchronized
    fun cancel(id: Long) { if (activeId == id) cancelled = true }

    @Synchronized
    fun accepts(id: Long): Boolean = activeId == id && !cancelled

    @Synchronized
    fun finish(id: Long) { if (activeId == id) activeId = null }
}
