package org.lacan.asr

import com.k2fsa.sherpa.onnx.*
import org.lacan.core.StreamingDecoder
import org.lacan.models.ModelSpec
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

/** Pinned GigaAM v4 RNN-T fork; full-context/offline decoding is deliberately unavailable. */
internal class GigaAmStreamingEngine(spec: ModelSpec, directory: File) : AsrEngine {
    override val allowsSpeculativePreviews = false
    private val cancelled = AtomicBoolean(false)
    private var closed = false
    private var active: OnlineStream? = null
    private fun path(spec: ModelSpec, directory: File, suffix: String): String =
        File(directory, spec.files.single { it.name.endsWith(suffix) }.name).also {
            require(it.isFile) { "Streaming model file is missing: ${it.name}" }
        }.absolutePath
    private val recognizer: OnlineRecognizer

    init {
        // Native loader derives this name from the encoder path; keep upstream filenames.
        path(spec, directory, "_stream_frontend.onnx")
        recognizer = OnlineRecognizer(
            assetManager = null,
            config = OnlineRecognizerConfig(
                featConfig = FeatureConfig(sampleRate = 16000, featureDim = 64),
                modelConfig = OnlineModelConfig(
                    transducer = OnlineTransducerModelConfig(
                        encoder = path(spec, directory, "_stream_step.int8.onnx"),
                        decoder = path(spec, directory, "_e2e_decoder.onnx"),
                        joiner = path(spec, directory, "_e2e_joint.onnx")
                    ),
                    tokens = path(spec, directory, "tokens.e2e.txt"),
                    modelType = "gigaam_v4", provider = "cpu", numThreads = 3, debug = false
                ),
                enableEndpoint = false,
                decodingMethod = "greedy_search"
            )
        )
    }

    override fun openStream(language: String): StreamingDecoder {
        check(!closed && active == null)
        cancelled.set(false)
        val stream = recognizer.createStream()
        active = stream
        return object : StreamingDecoder {
            private var ended = false
            private var released = false
            private fun checkActive() {
                if (cancelled.get()) throw CancellationException("Dictation cancelled")
                check(!closed && !released && active === stream)
            }
            private fun drain(): String {
                checkActive()
                while (recognizer.isReady(stream)) {
                    checkActive()
                    recognizer.decode(stream)
                }
                checkActive()
                return recognizer.getResult(stream).text.trim()
            }
            override fun accept(samples: FloatArray): String {
                checkActive(); check(!ended)
                require(samples.size <= 10240 && samples.all { it.isFinite() })
                stream.acceptWaveform(samples, 16000)
                return drain()
            }
            override fun finish(): String {
                checkActive()
                if (!ended) { ended = true; stream.inputFinished() }
                return drain()
            }
            override fun close() {
                if (released) return
                released = true
                if (active === stream) { active = null; stream.release() }
            }
        }
    }

    override fun transcribe(samples: FloatArray, language: String): String =
        error("GigaAM v4 requires a persistent streaming session")
    override fun cancel() { cancelled.set(true) }
    override fun close() {
        if (closed) return
        closed = true
        cancelled.set(true)
        active?.release(); active = null
        recognizer.release()
    }
}
