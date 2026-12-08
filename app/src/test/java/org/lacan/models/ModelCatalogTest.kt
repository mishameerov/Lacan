package org.lacan.models

import org.junit.Assert.*
import org.junit.Test

class ModelCatalogTest {
    @Test fun resumedQueueDropsRetiredAndUnknownModelsWithoutDuplicatingActiveDownload() {
        assertEquals(listOf("gigaam-v4-streaming"), ModelCatalog.resumableDownloads(listOf(
            "gigaam-v3-fp32", "gigaam-v4-streaming", "unknown", "parakeet-tdt-0-6b-v3", "gigaam-v4-streaming")))
    }

    @Test fun streamingGigaAmIsTheOnlyDailyChoiceAndOldSelectionsMigrate() {
        val id = "gigaam-v4-streaming"
        assertEquals(listOf(id), ModelCatalog.activeModels.map { it.id })
        val model = ModelCatalog.activeModels.single()
        assertEquals("GigaAM v4 · Сбер", model.title)
        assertEquals("sherpa-gigaam-streaming", model.engine)
        assertTrue(model.description.contains("Русский"))
        assertTrue(model.description.contains("английский"))
        assertEquals("gigaam-v4-streaming", ModelCatalog.activeSelection("gigaam-v3-fp32"))
        assertEquals("gigaam-v4-streaming", ModelCatalog.activeSelection("parakeet-tdt-0-6b-v3"))
        assertEquals("gigaam-v4-streaming", ModelCatalog.activeSelection("whisper-medium-onnx"))
        assertEquals(id, ModelCatalog.activeSelection(id))
    }

    @Test fun streamingGigaAmHasPinnedMatchingInt8Package() {
        val model = ModelCatalog.models.single { it.id == "gigaam-v4-streaming" }
        val revision = "00936113c4ccdb679da0212ebdef8e52b73aac48"
        val base = "https://huggingface.co/ai-babai/gigaam-v4-onnx/resolve/$revision/rnnt-streaming-640ms/"
        assertEquals("sherpa-gigaam-streaming", model.engine)
        assertEquals(64, model.featureDim)
        assertEquals(setOf(
            "v4_rnnt_640ms_stream_step.int8.onnx",
            "v4_rnnt_640ms_stream_frontend.onnx",
            "v4_rnnt_640ms_e2e_decoder.onnx",
            "v4_rnnt_640ms_e2e_joint.onnx",
            "tokens.e2e.txt"
        ), model.files.map { it.name }.toSet())
        assertEquals(251_696_297L, model.totalBytes)
        model.files.forEach { assertTrue(it.url!!.startsWith(base)) }
        assertEquals("c0eb2185b884ceaef5f0ab79d01f6032591577f1aabbf04b85e7e157436ed69c", model.files.single { it.name == "v4_rnnt_640ms_stream_step.int8.onnx" }.sha256)
        assertEquals("ace0f495c4f57cf8c09e1c961e7b811693b26066627bd7e2dddb46548fe2a570", model.files.single { it.name == "v4_rnnt_640ms_stream_frontend.onnx" }.sha256)
        assertEquals("9d670e5d65660991c9b4bc634ebbbb1833b7ae2e591bcdf02b64087742fc9012", model.files.single { it.name == "v4_rnnt_640ms_e2e_decoder.onnx" }.sha256)
        assertEquals("2562c6928dddd340910e8fec75094417d7cbadea7dcea7d4df99892397a19cff", model.files.single { it.name == "v4_rnnt_640ms_e2e_joint.onnx" }.sha256)
        assertEquals("4af4f59269ff664ea6a55838b12fa0cb5e07bd5e019202b4d38b3fbc9275e923", model.files.single { it.name == "tokens.e2e.txt" }.sha256)
    }

    @Test fun multilingualWhisperOnnxChoicesHaveEncoderDecoderAndTokens() {
        listOf("whisper-base-onnx", "whisper-small-onnx", "whisper-medium-onnx", "whisper-large-v3-onnx").forEach { id ->
            val model = ModelCatalog.models.single { it.id == id }
            assertEquals("sherpa-whisper", model.engine)
            assertEquals(3, model.files.size)
            assertEquals(1, model.files.count { it.name.endsWith("-encoder.int8.onnx") })
            assertEquals(1, model.files.count { it.name.endsWith("-decoder.int8.onnx") })
            assertEquals(1, model.files.count { it.name.endsWith("-tokens.txt") })
            assertFalse(model.files.any { it.name.contains(".en-") })
        }
    }

    @Test fun requestedLargerExportsHavePinnedCompleteArtifactSetsAndLegacyModelsRemain() {
        val medium = ModelCatalog.models.single { it.id == "whisper-medium-onnx" }
        val large = ModelCatalog.models.single { it.id == "whisper-large-v3-onnx" }
        val parakeet = ModelCatalog.models.single { it.id == "parakeet-tdt-0-6b-v3" }
        assertEquals(946072270L, medium.totalBytes)
        assertEquals(1775753918L, large.totalBytes)
        assertFalse(large.files.any { it.url?.contains("turbo") == true || it.url?.contains("distil") == true })
        assertEquals(670478772L, parakeet.totalBytes)
        assertEquals(setOf("encoder.int8.onnx", "decoder.int8.onnx", "joiner.int8.onnx", "tokens.txt"), parakeet.files.map { it.name }.toSet())
        ModelCatalog.models.filter { it.engine == "whisper" }.forEach {
            assertTrue(it.title.contains("legacy"))
            assertEquals(1, it.files.size)
            assertTrue(it.files.single().name.endsWith(".bin"))
        }
    }

    @Test fun downloadsArePinnedAndModelIdentifiersRemainUnique() {
        val models = ModelCatalog.models
        assertEquals(models.size, models.map { it.id }.distinct().size)
        assertTrue(models.map { it.id }.containsAll(listOf("whisper-tiny", "whisper-base", "gigaam-v3")))
        models.filter { it.downloadable }.flatMap { it.files }.forEach { file ->
            assertTrue("Unpinned artifact: ${file.url}", file.url!!.matches(Regex("https://huggingface\\.co/[^/]+/[^/]+/resolve/[a-f0-9]{40}/.+")))
        }
    }

    @Test fun sherpaChoicesHaveExactlyOneCtcModelAndTokenFile() {
        ModelCatalog.models.filter { it.engine == "sherpa" }.forEach { model ->
            assertEquals(1, model.files.count { it.name.endsWith(".onnx") })
            assertEquals(1, model.files.count { it.name.endsWith("_tokens.txt") })
            assertEquals(2, model.files.size)
            assertEquals(64, model.featureDim)
        }
        assertEquals("gigaam_v3_e2e_ctc.onnx", ModelCatalog.models.single { it.id == "gigaam-v3-fp32" }.files.first().name)
    }
    @Test fun localGpuModelHasPinnedArtifactsWithoutInventedDownloadUrl() {
        val model = ModelCatalog.models.single { it.id == "gigaam-v3-fp32-gpu" }
        assertEquals("mnn-gigaam-gpu", model.engine)
        assertEquals(64, model.featureDim)
        assertFalse(model.downloadable)
        assertEquals("gigaam_v3_e2e_ctc_fp32.mnn", model.localImportFile?.name)
        assertEquals(886031144L, model.localImportFile?.sizeBytes)
        assertEquals("bdebf9ad1f4e5221096c723fbafbe0c726a4903ea623dc33557d51bed5f5e76c", model.localImportFile?.sha256)
        assertTrue(model.files.all { it.url == null })
        assertThrows(IllegalArgumentException::class.java) { model.requireDownloadable() }
        assertTrue(ModelCatalog.models.filter { it.id != model.id }.all { it.downloadable })
    }

    @Test fun nullableLocalUrlStillRejectsInsecureRemoteUrl() {
        val hash = "a".repeat(64)
        assertNull(ModelFile("local.mnn", null, hash, 1).url)
        assertThrows(IllegalArgumentException::class.java) { ModelFile("remote.mnn", "http://example.org/model", hash, 1) }
    }
}
