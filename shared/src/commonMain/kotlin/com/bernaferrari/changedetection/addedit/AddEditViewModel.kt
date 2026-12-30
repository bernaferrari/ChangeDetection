package com.bernaferrari.changedetection.addedit

import com.bernaferrari.changedetection.browser.CaptureNotReadyException
import com.bernaferrari.changedetection.browser.CaptureResourceFailure
import com.bernaferrari.changedetection.browser.CaptureExtent

import com.bernaferrari.changedetection.repo.PageIconShape
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.bernaferrari.changedetection.repo.usesBrowserIdentity
import com.bernaferrari.changedetection.repo.CaptureMode
import com.bernaferrari.changedetection.repo.ComparisonMethod
import com.bernaferrari.changedetection.ui.settings.SettingsViewModel
import kotlinx.coroutines.flow.first
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bernaferrari.changedetection.background.MonitoringManager
import com.bernaferrari.changedetection.extensions.normalizeUrl
import com.bernaferrari.changedetection.extensions.canonicalUrlKey
import com.bernaferrari.changedetection.repo.Site
import com.bernaferrari.changedetection.repo.source.SitesRepository
import io.ktor.http.Url
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid
import org.koin.core.annotation.InjectedParam
import org.koin.core.annotation.KoinViewModel

enum class PreviewFailure { TIMEOUT, CAPTURE_INCOMPLETE, REGION, NO_MATCH, MULTIPLE_REGIONS, TLS, CONNECTION, UNAVAILABLE }

sealed interface CapturePreviewState {
    data object Idle : CapturePreviewState
    data object Loading : CapturePreviewState
    data class Ready(val content: CapturePreview) : CapturePreviewState {
        /** When it was taken, to judge if it can still be a new page's first version; not part of equality. */
        val capturedAt: Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

        internal fun isFresh(now: Long = kotlin.time.Clock.System.now().toEpochMilliseconds()): Boolean = now - capturedAt in 0 until FIRST_VERSION_MAX_AGE_MS
    }
    data class Failed(
        val reason: PreviewFailure,
        val resources: List<CaptureResourceFailure> = emptyList(),
        val extent: CaptureExtent? = null,
    ) : CapturePreviewState
}

data class AddEditUiState(
    val preview: CapturePreviewState = CapturePreviewState.Idle,
    val legacyThreshold: Int = 0,
    val visualChangeThresholdBps: Int = 0,
    val textRegion: com.bernaferrari.changedetection.detection.TextRegion = com.bernaferrari.changedetection.detection.TextRegion(),
    val regionError: Boolean = false,
    val alertRules: com.bernaferrari.changedetection.detection.AlertRules = com.bernaferrari.changedetection.detection.AlertRules(),
    val captureMode: CaptureMode = CaptureMode.DIRECT_TEXT,
    val url: String = "",
    val title: String = "",
    /** The page's icon, from the preview capture or the saved page. */
    val iconUrl: String = "",
    val iconShape: PageIconShape = PageIconShape.AUTOMATIC,
    val selectedColors: Pair<Int, Int> = Pair(0, 0),
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val notifyOnChange: Boolean = true,
    val urlError: AddEditError? = null,
    val saveError: AddEditError? = null,
    val saveComplete: Boolean = false,
    val savedSite: Site? = null,
    val duplicateSiteId: String? = null,
    /** URL of the site as loaded in edit mode, used to detect URL changes. */
    val loadedSiteUrl: String? = null,
    val showUrlChangeDialog: Boolean = false,
)

/** One-shot events consumed by the dialog host (e.g. snackbars on MainScreen). */
sealed interface AddEditEvent {
    data object MonitorAdded : AddEditEvent
}

enum class AddEditError {
    InvalidUrl,
    SiteNotFound,
    LoadFailed,
    SaveFailed,
}

@OptIn(ExperimentalUuidApi::class)
@KoinViewModel
class AddEditViewModel(
    @InjectedParam private val siteId: String?,
    private val sitesRepository: SitesRepository,
    private val previewer: CapturePreviewer,
    private val monitoringManager: MonitoringManager,
    private val preferences: DataStore<Preferences>,
) : ViewModel() {
    private val _uiState = MutableStateFlow(AddEditUiState(isLoading = true))
    val uiState: StateFlow<AddEditUiState> = _uiState.asStateFlow()
    private val _events = Channel<AddEditEvent>(Channel.BUFFERED)
    val events: Flow<AddEditEvent> = _events.receiveAsFlow()
    private var titleEditedByUser = false
    private var captureModeEditedByUser = false
    private var previewJob: kotlinx.coroutines.Job? = null
    private var livePreviewJob: kotlinx.coroutines.Job? = null
    private var previewGeneration = 0L

    /** Finished previews for this editor, so switching back to a format shows its preview again instead of reloading the page. */
    private data class PreviewKey(val url: String, val mode: CaptureMode, val region: com.bernaferrari.changedetection.detection.TextRegion)
    private val previewCache = mutableMapOf<PreviewKey, CapturePreviewState.Ready>()

    private fun cachedPreview(state: AddEditUiState): CapturePreviewState.Ready? = state.url.normalizeUrl()?.let { previewCache[PreviewKey(it, state.captureMode, state.textRegion)]?.takeIf { preview -> preview.isFresh() } }

    fun dismissPreview() {
        previewGeneration++
        previewJob?.cancel()
        previewJob = null
        livePreviewJob = null
        _uiState.update { it.copy(preview = CapturePreviewState.Idle) }
    }

    fun requestPreview() = requestPreviewFrom(null)

    fun requestLivePreview(capture: LivePreviewCapture) = requestPreviewFrom(capture)

    private fun requestPreviewFrom(liveCapture: LivePreviewCapture?) {
        val state = _uiState.value
        if (!validateRegion(state)) return
        val url = state.url.normalizeUrl()
        if (url == null) {
            _uiState.update { it.copy(urlError = AddEditError.InvalidUrl) }
            return
        }
        dismissPreview()
        // Returning to a format may reuse its sample; explicitly capturing the open browser
        // must reflect its current state even when the URL and selectors have not changed.
        if (liveCapture == null) {
            cachedPreview(state)?.let { cached ->
                _uiState.update { it.copy(preview = cached) }
                return
            }
        }
        val key = PreviewKey(url, state.captureMode, state.textRegion)
        val generation = previewGeneration
        _uiState.update { it.copy(preview = CapturePreviewState.Loading) }
        previewJob = viewModelScope.launch {
            try {
                val live = if (liveCapture == null) {
                    null
                } else {
                    try {
                        liveCapture { content ->
                            if (generation == previewGeneration) _uiState.update { it.copy(preview = CapturePreviewState.Ready(content)) }
                        }
                    } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        null
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        appLog.w("Could not capture the open page; falling back to a fresh preview", error)
                        null
                    }
                }
                val content = live ?: previewer.capture(url, state.captureMode, state.textRegion)
                val ready = CapturePreviewState.Ready(content)
                previewCache[key] = ready
                if (generation == previewGeneration) {
                    // A page's own first heading names it better than its host; never override a typed name.
                    val heading = (content as? CapturePreview.Html)?.pageTitle ?: (content as? CapturePreview.Image)?.pageTitle
                    val icon = (content as? CapturePreview.Html)?.pageIcon ?: (content as? CapturePreview.Image)?.pageIcon
                    _uiState.update {
                        it.copy(
                            preview = ready,
                            iconUrl = icon ?: it.iconUrl,
                            title = if (!titleEditedByUser && heading != null) heading else it.title,
                        )
                    }
                }
            } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                if (generation == previewGeneration) _uiState.update { it.copy(preview = CapturePreviewState.Failed(PreviewFailure.TIMEOUT)) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation == previewGeneration) {
                    _uiState.update {
                        it.copy(
                            preview = CapturePreviewState.Failed(
                                when {
                                    error is CaptureNotReadyException -> if (error.issue == com.bernaferrari.changedetection.browser.CaptureIssue.RESOURCE_FAILED) PreviewFailure.CAPTURE_INCOMPLETE else PreviewFailure.TIMEOUT

                                    error is com.bernaferrari.changedetection.detection.TextRegionException -> when (error.issue) {
                                        com.bernaferrari.changedetection.detection.TextRegionIssue.MULTIPLE_MATCHES -> PreviewFailure.MULTIPLE_REGIONS
                                        com.bernaferrari.changedetection.detection.TextRegionIssue.NO_MATCH -> PreviewFailure.NO_MATCH
                                        else -> PreviewFailure.REGION
                                    }

                                    com.bernaferrari.changedetection.error.isTlsFailure(error) -> PreviewFailure.TLS

                                    generateSequence(error as Throwable) { it.cause }.take(6).any { it is kotlinx.io.IOException } -> PreviewFailure.CONNECTION

                                    else -> PreviewFailure.UNAVAILABLE
                                },
                                resources = (error as? CaptureNotReadyException)?.resources.orEmpty(),
                                extent = (error as? CaptureNotReadyException)?.extent,
                            ),
                        )
                    }
                }
            }
        }
        livePreviewJob = previewJob.takeIf { liveCapture != null }
    }

    init {
        viewModelScope.launch {
            if (siteId != null) {
                loadSite(siteId)
            } else {
                try {
                    val stored = preferences.data.first()[SettingsViewModel.COMPARISON_METHOD_KEY]
                    val mode = if (stored == ComparisonMethod.SCREENSHOT.name && com.bernaferrari.changedetection.repo.supportsVisualMonitoring) CaptureMode.SCREENSHOT else CaptureMode.DIRECT_TEXT
                    _uiState.update { if (captureModeEditedByUser) it else it.copy(captureMode = mode) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    appLog.w("Could not load the default capture method", error)
                } finally {
                    _uiState.update { it.copy(isLoading = false) }
                }
            }
        }
    }

    private suspend fun loadSite(id: String) {
        _uiState.update { it.copy(isLoading = true) }
        try {
            val site = sitesRepository.getSiteById(id)
            if (site != null) {
                titleEditedByUser = true
                _uiState.update { state ->
                    state.copy(
                        url = site.url,
                        title = site.title ?: "",
                        iconUrl = site.iconUrl,
                        iconShape = site.iconShape,
                        selectedColors = site.colors,
                        loadedSiteUrl = site.url,
                        legacyThreshold = site.threshold.coerceAtLeast(0),
                        textRegion = com.bernaferrari.changedetection.detection.TextRegion(site.textIncludeSelector, site.textExcludeSelector),
                        alertRules = com.bernaferrari.changedetection.detection.AlertRules.decode(site.alertRules),
                        captureMode = site.captureMode,
                        visualChangeThresholdBps = site.visualChangeThresholdBps,
                        isLoading = false,
                    )
                }
            } else {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        saveError = AddEditError.SiteNotFound,
                    )
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            appLog.e("Failed to load monitor", error)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    saveError = AddEditError.LoadFailed,
                )
            }
        } finally {
            _uiState.update { if (it.isLoading) it.copy(isLoading = false) else it }
        }
    }

    fun setUrl(url: String) {
        if (url != _uiState.value.url) dismissPreview()
        val normalized = url.normalizeUrl()

        _uiState.update { current ->
            val updatedTitle =
                if (!titleEditedByUser && normalized != null) {
                    runCatching {
                        // Until the page's own title arrives, the readable host is the honest name.
                        Url(normalized).host.removePrefix("www.")
                    }.getOrElse { current.title }
                } else if (!titleEditedByUser) {
                    ""
                } else {
                    current.title
                }
            current.copy(
                url = url,
                duplicateSiteId = null,
                urlError =
                if (url.isNotEmpty() && normalized == null) {
                    AddEditError.InvalidUrl
                } else {
                    null
                },
                title = updatedTitle,
            )
        }
    }

    fun consumeDuplicate() {
        _uiState.update { it.copy(duplicateSiteId = null) }
    }

    /** Clears the one-shot saveComplete flag once the UI has handled it. */
    fun consumeSaveComplete() {
        _uiState.update { it.copy(saveComplete = false) }
    }

    fun setCaptureMode(mode: CaptureMode) {
        if (!com.bernaferrari.changedetection.repo.supportsVisualMonitoring && mode in setOf(CaptureMode.DEFAULT, CaptureMode.SCREENSHOT)) {
            return
        }
        captureModeEditedByUser = true
        if (mode != _uiState.value.captureMode) dismissPreview()
        _uiState.update { it.copy(captureMode = mode, regionError = false) }
        // A format seen before shows its preview at once; the editor's request for a fresh one then finds it too.
        cachedPreview(_uiState.value)?.let { cached -> _uiState.update { it.copy(preview = cached) } }
    }

    fun setVisualChangeThreshold(basisPoints: Int) {
        require(basisPoints in 0..10_000)
        _uiState.update { it.copy(visualChangeThresholdBps = basisPoints) }
    }

    fun setTextRegion(region: com.bernaferrari.changedetection.detection.TextRegion) {
        dismissPreview()
        _uiState.update { it.copy(textRegion = region, regionError = false) }
    }

    /** Conditions filter notifications, not content, so the preview and its first version stay valid. */
    fun setAlertRules(rules: com.bernaferrari.changedetection.detection.AlertRules) {
        _uiState.update { it.copy(alertRules = rules) }
    }

    private fun validateRegion(state: AddEditUiState): Boolean = try {
        state.textRegion.validate()
        true
    } catch (invalid: com.bernaferrari.changedetection.detection.TextRegionException) {
        _uiState.update { it.copy(regionError = true) }
        false
    }

    fun removeLegacyThreshold() {
        _uiState.update { it.copy(legacyThreshold = 0) }
    }

    fun setIconColor(colors: com.bernaferrari.changedetection.repo.ColorGroup) {
        _uiState.update { it.copy(selectedColors = colors) }
    }

    fun setIconShape(shape: PageIconShape) {
        _uiState.update { it.copy(iconShape = shape) }
    }

    /** The open page's own name and icon, so the review shows them at once instead of after the snapshot. */
    fun useLivePage(title: String?, icon: String?) {
        val name = title?.let(::cleanTitle)
        _uiState.update {
            it.copy(
                title = if (!titleEditedByUser && name != null) name else it.title,
                iconUrl = icon ?: it.iconUrl,
            )
        }
    }

    fun setNotifyOnChange(enabled: Boolean) {
        _uiState.update { it.copy(notifyOnChange = enabled) }
    }

    fun setTitle(title: String) {
        titleEditedByUser = true
        _uiState.update { it.copy(title = title) }
    }

    fun saveSite() {
        val state = _uiState.value
        if ((state.preview as? CapturePreviewState.Failed)?.reason == PreviewFailure.MULTIPLE_REGIONS) return
        if (!validateRegion(state)) return
        val normalizedUrl = state.url.normalizeUrl()
        if (normalizedUrl == null) {
            _uiState.update { it.copy(urlError = AddEditError.InvalidUrl) }
            return
        }

        // Edit-mode URL-change trap: confirm what happens with existing snapshots first.
        val currentUrl = if (siteId != null) _uiState.value.loadedSiteUrl else null
        if (currentUrl != null && normalizedUrl.canonicalUrlKey(state.captureMode.usesBrowserIdentity()) != currentUrl.canonicalUrlKey(state.captureMode.usesBrowserIdentity())) {
            _uiState.update { it.copy(showUrlChangeDialog = true) }
            return
        }

        performSave(startFresh = false)
    }

    /** User chose "Keep history": save without touching existing snapshots. */
    fun onUrlChangeKeepHistory() {
        consumeUrlChangeDialog()
        performSave(startFresh = false)
    }

    /** User chose "Start fresh": remove old versions so the next check is a new baseline. */
    fun onUrlChangeStartFresh() {
        consumeUrlChangeDialog()
        performSave(startFresh = true)
    }

    /** Dialog dismissed without choosing: stay on the form unsaved. */
    fun onUrlChangeCancel() {
        consumeUrlChangeDialog()
    }

    private fun consumeUrlChangeDialog() {
        _uiState.update { it.copy(showUrlChangeDialog = false) }
    }

    private fun performSave(startFresh: Boolean) {
        val state = _uiState.value
        if ((state.preview as? CapturePreviewState.Failed)?.reason == PreviewFailure.MULTIPLE_REGIONS) return
        if (!validateRegion(state)) return
        val normalizedUrl = state.url.normalizeUrl()
        if (normalizedUrl == null) {
            _uiState.update { it.copy(urlError = AddEditError.InvalidUrl) }
            return
        }

        // Guard against double-submit: mark saving synchronously BEFORE launching,
        // so a rapid second tap observes isSaving and bails out.
        if (_uiState.value.isSaving || _uiState.value.isLoading) return
        _uiState.update { it.copy(isSaving = true, saveError = null) }
        val pendingLivePreview = livePreviewJob?.takeIf { it.isActive }

        viewModelScope.launch {
            try {
                val existingSite = siteId?.let { sitesRepository.getSiteById(it) }
                if (siteId != null && existingSite == null) throw com.bernaferrari.changedetection.repo.source.SiteNotFoundException(siteId)

                // Check before any destructive "Start fresh" work. This also
                // protects edit mode from being changed to another saved page.
                val duplicate = sitesRepository.findDuplicate(normalizedUrl, state.captureMode)
                if (duplicate != null && duplicate.id != siteId) {
                    _uiState.update {
                        it.copy(duplicateSiteId = duplicate.id)
                    }
                    return@launch
                }

                val resolvedTitle =
                    state.title.ifBlank {
                        try {
                            Url(normalizedUrl).host.replace("www.", "")
                        } catch (e: Exception) {
                            "Website"
                        }
                    }

                val baseSite =
                    existingSite?.copy(
                        url = normalizedUrl,
                        captureMode = state.captureMode,
                        visualChangeThresholdBps = state.visualChangeThresholdBps,
                        textIncludeSelector = state.textRegion.include.trim(),
                        textExcludeSelector = state.textRegion.exclude.trim(),
                        alertRules = state.alertRules.encode(),
                        title = resolvedTitle,
                        iconUrl = state.iconUrl.ifBlank { existingSite.iconUrl },
                        iconShape = state.iconShape,
                        colors = state.selectedColors,
                        threshold = if ((state.visualChangeThresholdBps > 0 && state.captureMode in setOf(CaptureMode.SCREENSHOT, CaptureMode.DEFAULT)) || state.captureMode.isText || state.captureMode == CaptureMode.SOURCE) 0 else state.legacyThreshold,
                        timestamp = if (startFresh) 0L else existingSite.timestamp,
                    ) ?: Site(
                        id = Uuid.random().toString(),
                        url = normalizedUrl,
                        captureMode = state.captureMode,
                        visualChangeThresholdBps = state.visualChangeThresholdBps,
                        textIncludeSelector = state.textRegion.include.trim(),
                        textExcludeSelector = state.textRegion.exclude.trim(),
                        alertRules = state.alertRules.encode(),
                        title = resolvedTitle,
                        iconUrl = state.iconUrl,
                        iconShape = state.iconShape,
                        colors = state.selectedColors,
                        isBrowser = true,
                        isSyncEnabled = true,
                        isNotificationEnabled = state.notifyOnChange,
                        timestamp = 0L,
                        isSuccessful = true,
                        isRead = false,
                        threshold = 0,
                        notes = "",
                        constraints =
                        com.bernaferrari.changedetection.repo.ConstraintsRequired(
                            false,
                            false,
                            false,
                            false,
                        ),
                    )

                // A quick Start tap should keep the in-flight browser capture, not throw it
                // away and load the page again. Configuration remains available until saving.
                pendingLivePreview?.join()
                if ((_uiState.value.preview as? CapturePreviewState.Failed)?.reason == PreviewFailure.MULTIPLE_REGIONS) {
                    return@launch
                }
                monitoringManager.updateSchedule()
                sitesRepository.saveSite(baseSite, resetHistory = startFresh && existingSite != null, requireExisting = siteId != null)
                // Any edit to the address, mode or parts discards the preview, so a ready one shows exactly this page.
                val firstVersion = ((if (pendingLivePreview != null) _uiState.value.preview else state.preview) as? CapturePreviewState.Ready)
                    ?.takeIf { siteId == null && it.isFresh() }
                    ?.content

                // The page was just captured for the preview; keep that as its first version instead of loading
                // it again. Leaving this screen must not abandon the commit halfway.
                val kept = firstVersion != null && kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                    try {
                        previewer.keepAsFirstVersion(baseSite, firstVersion)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        appLog.w("Could not keep the preview as the first version", error)
                        false
                    }
                }
                // Saving succeeded even if the best-effort initial check cannot be scheduled.
                if (!kept && baseSite.isSyncEnabled) {
                    try {
                        monitoringManager.reloadSite(baseSite)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        appLog.w("Monitor saved, but its initial check could not be scheduled", error)
                    }
                }
                if (siteId == null) {
                    _events.trySend(AddEditEvent.MonitorAdded)
                }

                _uiState.update { current ->
                    current.copy(saveComplete = true, savedSite = baseSite)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                appLog.e("Failed to save monitor", error)
                _uiState.update {
                    it.copy(
                        saveError = if (error is com.bernaferrari.changedetection.repo.source.SiteNotFoundException) AddEditError.SiteNotFound else AddEditError.SaveFailed,
                    )
                }
            } finally {
                _uiState.update { if (it.isSaving) it.copy(isSaving = false) else it }
            }
        }
    }
}

/** A preview older than this is too stale to stand in for the page's first version. */
private const val FIRST_VERSION_MAX_AGE_MS = 10 * 60 * 1000L

private val appLog = com.bernaferrari.changedetection.logging.AppLog.tagged("AddEditViewModel")
