# GigaAM 4 streaming (local test build)

The live dictation path now uses a single stateful GigaAM v4 RNN-T E2E stream on CPU. It does not call `Segmenter`, `TranscriptAssembler`, or speculative offline recognition. Legacy engines and tests remain in source for reference; they cannot be selected for live dictation.

Audio remains 16 kHz mono PCM. `StreamingChunker` emits consecutive 10,240-sample ranges (640 ms) plus one short final range. The app reads each range once from its bounded ten-minute disk spool. An `OnlineStream` retains frontend, encoder and predictor state. Its complete transcript replaces the bubble preview, including punctuation supplied by the model. On EOF, `inputFinished` drains that same stream, then releases it. No final re-recognition and no word-matching cleanup is performed. The existing optional hesitation filter and final-period setting apply once to the completed text.

Cancellation may arrive from the UI during native inference. Atomic cancellation and the session gate reject late snapshots and delivery; stream destruction stays on the serialized native worker. Interrupted sessions retain the last accepted text via the existing history/manual-copy path.

## Dependencies and download

- Android arm64-v8a, minSdk 31 (Android 12), same CPU path on supported vendors.
- Sherpa streaming fork: `ai-babai/sherpa-onnx@411c7c3ed6232348add92537fdfd61f7f5b6588d`.
- Build: `sh tools/prepare-sherpa-streaming.sh`; produces ignored `app/libs/sherpa-onnx-gigaam-v4.aar`. The recipe verifies the source checksum, uses pinned upstream archives, and checks 16 KB ELF alignment. It also applies a documented JNI exception boundary patch so recoverable inference exceptions reach Kotlin.
- Model: `ai-babai/gigaam-v4-onnx@00936113c4ccdb679da0212ebdef8e52b73aac48/rnnt-streaming-640ms`, INT8 encoder with E2E decoder/joint, frontend and token table; 251,696,297 bytes total. Exact filenames, sizes and SHA-256 values live in `ModelCatalog.kt`.
- Model cards: https://huggingface.co/ai-sage/GigaAM-v4 and https://huggingface.co/ai-babai/gigaam-v4-onnx . Native integration recipe: https://github.com/ai-babai/sherpa-onnx/tree/411c7c3ed6232348add92537fdfd61f7f5b6588d/scripts/gigaam-v4-streaming .

## Upgrade behavior

The test build selects GigaAM v4 and requires its separate download. Old model files are not deleted automatically: installed and partial legacy downloads appear as delete-only entries in Settings → Models. Obsolete queued downloads are not resumed. History and preferences remain. No fallback to legacy stitching occurs if streaming initialization fails.

## Validation

Pure JVM tests cover sample coverage, partial EOF, silence transport, ten minutes of ranges, duplicate/gap rejection, cumulative snapshots with repeated words and numeric revisions, idempotent finalization, cancellation including late native results, and queue migration. An opt-in `GigaStreamingSmokeTest` exercises two public RU/EN recordings and stream reuse on Android. Run that class alone with `-PlacanTestRunner=org.lacan.asr.IsolatedAsrRunner`; it requires model/audio fixtures in the app's private `files/test-fixtures` directory.

Full ten-minute real-model performance, phone battery/thermal behavior and field punctuation quality still require testing. Streaming avoids overlap-merge defects, but does not guarantee perfect punctuation from the model.
