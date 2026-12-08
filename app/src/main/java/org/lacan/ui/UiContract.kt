package org.lacan.ui

data class ModelCard(val id: String, val title: String, val description: String, val sizeMb: Int, val installed: Boolean, val selected: Boolean, val localImportSupported: Boolean = false, val downloadable: Boolean = true)
data class HistoryCard(val id: String, val date: String, val text: String, val detail: String)
data class ScreenState(
    val microphoneGranted: Boolean = false,
    val notificationsGranted: Boolean = false,
    val overlayGranted: Boolean = false,
    val accessibilityEnabled: Boolean = false,
    val enabled: Boolean = true,
    val finalPeriod: Boolean = true,
    val removeHesitations: Boolean = true,
    val buttonColor: DictationButtonColor = DictationButtonColor.Orange,
    val busy: Boolean = false,
    val recording: Boolean = false,
    val cancelling: Boolean = false,
    val readyToRecord: Boolean = false,
    val modelLoading: Boolean = false,
    val modelLoadingVisible: Boolean = false,
    val audioLevel: Float = 0f,
    val recordingStartedAtMillis: Long = 0L,
    val recordingElapsedMillis: Long = 0L,
    val status: String = "Выберите и установите модель",
    val preview: String = "",
    val result: String = "",
    val models: List<ModelCard> = emptyList(),
    val retiredModels: List<ModelCard> = emptyList(),
    val downloadingId: String? = null,
    val downloadProgress: Float = 0f,
    val queuedDownloadIds: Set<String> = emptySet(),
    val downloadProgressById: Map<String, Float> = emptyMap(),
    val downloadErrors: Map<String, String> = emptyMap(),
    val setupModelId: String? = null,
    val language: String = "ru",
    val history: List<HistoryCard> = emptyList()
)
interface UiActions {
    fun microphone(); fun notifications(); fun overlay(); fun accessibility()
    fun setEnabled(value: Boolean); fun setLanguage(value: String)
    fun setFinalPeriod(value: Boolean) {}
    fun setRemoveHesitations(value: Boolean) {}
    fun setButtonColor(value: DictationButtonColor) {}
    fun importModel(id: String)
    fun downloadForSetup(id: String) = download(id)
    fun cancelDownload(id: String) = cancelDownload()
    fun download(id: String); fun cancelDownload(); fun selectModel(id: String); fun removeModel(id: String)
    fun start(); fun stop(); fun cancel(); fun copy(text: String)
    fun deleteHistory(id: String); fun clearHistory(); fun dismissResult()
}
