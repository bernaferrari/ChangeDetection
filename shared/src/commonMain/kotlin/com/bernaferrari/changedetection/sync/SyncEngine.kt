package com.bernaferrari.changedetection.sync

import com.bernaferrari.changedetection.diagnostics.*
import com.bernaferrari.changedetection.error.*
import com.bernaferrari.changedetection.repo.CaptureMode
import com.bernaferrari.changedetection.repo.capturePolicy
import com.bernaferrari.changedetection.repo.Site
import com.bernaferrari.changedetection.repo.Snap
import com.bernaferrari.changedetection.repo.source.local.ChangeDatabase
import com.bernaferrari.changedetection.repo.source.local.SitesDao
import com.bernaferrari.changedetection.repo.source.local.SnapsDao
import com.bernaferrari.changedetection.util.ContentHasher
import com.bernaferrari.changedetection.util.FileStorage
import com.bernaferrari.changedetection.util.decodeByteArray
import com.bernaferrari.changedetection.util.isTextContentType
import com.bernaferrari.changedetection.util.readableSnapshotText
import io.ktor.client.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.ByteReadChannel
import io.ktor.utils.io.readRemaining
import kotlinx.io.readByteArray
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.room3.withWriteTransaction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * Result of a sync operation with detailed error information.
 */
sealed class SyncResult {
    data class Success(
        val siteId: String,
        val hadChanges: Boolean,
        val snapId: String? = null,
        val contentSize: Int = 0,
    ) : SyncResult()

    data class Failed(
        val siteId: String,
        val error: ErrorResult,
        val exception: Throwable? = null,
    ) : SyncResult()

    data class Skipped(
        val siteId: String,
        val reason: String,
    ) : SyncResult()
}

/**
 * Shared Sync Engine for fetching website content.
 *
 * This class contains the core sync logic using:
 * - Ktor for networking (multiplatform)
 * - FileStorage for content persistence (platform-specific)
 */
@OptIn(ExperimentalUuidApi::class)
open class SyncEngine(
    private val httpClient: HttpClient,
    private val database: ChangeDatabase,
    private val sitesDao: SitesDao,
    private val snapsDao: SnapsDao,
    private val fileStorage: FileStorage,
    private val errorHandler: ErrorHandler,
    private val changeNotifier: ChangeNotifier = NoOpChangeNotifier,
    private val progressTracker: SyncProgressTracker = SyncProgressTracker(),
    private val maintenance: com.bernaferrari.changedetection.storage.SnapshotMaintenance? = null,
    private val alertOutbox: ChangeAlertOutbox? = null,
    private val failureNotifier: FailureNotifier = NoOpFailureNotifier,
) {
    private val pageLocks = PageCheckLocks()

    internal suspend fun isChecking(siteId: String): Boolean = pageLocks.isLocked(siteId)

    private suspend fun <T> withSiteLock(siteId: String, block: suspend () -> T): T = pageLocks.withLock(siteId) {
        progressTracker.track(siteId, block)
    }

    /** Holds one lock across capture and persistence, including platform browser checks. */
    internal suspend fun checkPage(siteId: String, allowPaused: Boolean = false, check: suspend LockedPageCheck.() -> SyncResult): SyncResult = pageLocks.tryWithLock(siteId, onBusy = { SyncResult.Skipped(siteId, "Already checking") }) {
        progressTracker.track(siteId) { LockedPageCheck(siteId, allowPaused).check() }
    }

    internal inner class LockedPageCheck(private val siteId: String, private val allowPaused: Boolean) {
        suspend fun syncSource(): SyncResult = syncSiteInternal(siteId, allowPaused)

        suspend fun save(site: Site, result: FetchResult): SyncResult {
            require(site.id == siteId)
            return processFetchResultUnlocked(site, result, site.threshold, allowPaused = allowPaused)
        }

        suspend fun timeout(site: Site, error: Throwable): SyncResult {
            require(site.id == siteId)
            return recordTimeoutUnlocked(site, error, allowPaused)
        }
    }

    /**
     * Fetch result for internal use.
     */
    sealed class FetchResult {
        data class Success(val contentType: String, val data: ByteArray, val capturedWithBrowser: Boolean = false, val validateCapture: suspend () -> Unit = {}) : FetchResult() {
            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (other == null || this::class != other::class) return false
                other as Success
                if (contentType != other.contentType) return false
                if (capturedWithBrowser != other.capturedWithBrowser) return false
                if (!data.contentEquals(other.data)) return false
                return true
            }

            override fun hashCode(): Int {
                var result = contentType.hashCode()
                result = 31 * result + data.contentHashCode()
                result = 31 * result + capturedWithBrowser.hashCode()
                return result
            }
        }

        data class Error(
            val message: String,
            val throwable: Throwable? = null,
            val errorResult: ErrorResult? = null,
        ) : FetchResult()
    }

    /**
     * Sync a specific site by ID.
     * Uses per-site locking to prevent concurrent syncs of the same site.
     *
     * @return SyncResult with success/failure details
     */
    suspend fun syncSite(siteId: String): SyncResult = withSiteLock(siteId) {
        syncSiteInternal(siteId)
    }

    /**
     * Try to sync a site, returning immediately if already syncing.
     *
     * @return SyncResult with success/failure details, or Skipped if already syncing
     */
    suspend fun trySyncSite(siteId: String, allowPaused: Boolean = false): SyncResult = pageLocks.tryWithLock(
        siteId,
        onBusy = { SyncResult.Skipped(siteId, "Already syncing") },
    ) {
        progressTracker.track(siteId) { syncSiteInternal(siteId, allowPaused) }
    }

    private suspend fun syncSiteInternal(siteId: String, allowPaused: Boolean = false): SyncResult = withContext(Dispatchers.Default) {
        val site = sitesDao.getSiteById(siteId)

        if (site == null) {
            appLog.w("Site not found: $siteId")
            return@withContext SyncResult.Skipped(siteId, "Site not found")
        }

        if (!site.isSyncEnabled && !allowPaused) {
            appLog.d("Sync disabled for site: ${site.title}")
            return@withContext SyncResult.Skipped(siteId, "Sync disabled")
        }

        if (!com.bernaferrari.changedetection.repo.supportsVisualMonitoring && site.captureMode == com.bernaferrari.changedetection.repo.CaptureMode.SCREENSHOT) {
            val error = ContentError(ContentError.Reason.CAPTURE_UNAVAILABLE, "Screenshot monitoring is unavailable on this platform")
            return@withContext processErrorResult(site, FetchResult.Error(error.message.orEmpty(), error))
        }

        appLog.i("Syncing: ${site.title ?: site.url}")

        val fetchResult = fetchFromServer(site)
        processFetchResultUnlocked(site, fetchResult, site.threshold, allowPaused = allowPaused)
    }

    suspend fun processFetchResult(
        site: Site,
        result: FetchResult,
        threshold: Int = 0,
    ): SyncResult = withSiteLock(site.id) {
        withContext(Dispatchers.Default) {
            processFetchResultUnlocked(site, result, threshold)
        }
    }

    /**
     * Records a check that ran out of time. The limit can fire after the same check already committed its
     * result (the commit cannot be cancelled; the alert and maintenance steps after it can), so a status row
     * that moved since [site] was read means a newer result exists and this failure is stale.
     *
     * @param site the page exactly as it was read when the timed-out check began.
     */
    suspend fun recordTimeout(site: Site, timeout: Throwable): SyncResult = withSiteLock(site.id) {
        recordTimeoutUnlocked(site, timeout)
    }

    private suspend fun recordTimeoutUnlocked(site: Site, timeout: Throwable, allowPaused: Boolean = false): SyncResult {
        val current = sitesDao.getSiteById(site.id)
            ?: return SyncResult.Skipped(site.id, "Page deleted during check")
        if (current.timestamp != site.timestamp) {
            return SyncResult.Skipped(site.id, "A newer result was recorded before the timeout")
        }
        return processFetchResultUnlocked(site, FetchResult.Error("Page check timed out", timeout), site.threshold, allowPaused = allowPaused)
    }

    /** Reuses an editor preview only while history is empty; a newer check always wins. */
    suspend fun establishFirstVersion(site: Site, result: FetchResult.Success): SyncResult = recordDiagnostic(site.captureMode, site.textIncludeSelector.isNotBlank(), site.textExcludeSelector.isNotBlank(), DiagnosticTrigger.BASELINE, site.id) {
        withSiteLock(site.id) {
            processFetchResultUnlocked(site, result, site.threshold, firstVersionOnly = true)
        }
    }

    /**
     * Core change-detection path. Callers MUST hold the per-site lock
     * (via [processFetchResult], [establishFirstVersion], [syncSite] or [trySyncSite]).
     */
    private suspend fun processFetchResultUnlocked(
        site: Site,
        result: FetchResult,
        threshold: Int = 0,
        firstVersionOnly: Boolean = false,
        allowPaused: Boolean = false,
    ): SyncResult = withContext(Dispatchers.Default) {
        val currentSite = sitesDao.getSiteById(site.id)
            ?: return@withContext SyncResult.Skipped(site.id, "Page deleted during check")
        if ((!site.isSyncEnabled && !allowPaused) || !captureStillApplies(currentSite, site)) {
            return@withContext SyncResult.Skipped(site.id, "Page changed or paused during check")
        }
        try {
            maintenance?.beforeCheck()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            appLog.w("Orphan cleanup will retry on a later check", error)
        }
        when (result) {
            is FetchResult.Success -> {
                diagnosticMetric(DiagnosticStage.PREPARE_CONTENT, DiagnosticMetric.BYTES_BUCKET, if (result.data.isEmpty()) 0 else 32 - result.data.size.countLeadingZeroBits())
                if (result.data.size > com.bernaferrari.changedetection.util.MAX_SNAPSHOT_BYTES) {
                    processErrorResult(currentSite, FetchResult.Error("Captured content exceeds the supported size", SyncError(SyncError.Reason.CONTENT_TOO_LARGE)))
                } else if (result.data.isEmpty()) {
                    processErrorResult(currentSite, FetchResult.Error("The page returned no content"))
                } else if (site.captureMode.isText && result.contentType.startsWith("image/", true)) {
                    processErrorResult(currentSite, FetchResult.Error("This address returns an image. Choose screenshots or source monitoring."))
                } else if (site.captureMode == CaptureMode.DIRECT_TEXT && !result.contentType.isTextContentType()) {
                    processErrorResult(currentSite, FetchResult.Error("This address did not return text"))
                } else {
                    try {
                        result.validateCapture()
                        processSuccessResult(currentSite, result, threshold, firstVersionOnly)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (stale: BaselineChangedDuringCheck) {
                        SyncResult.Skipped(site.id, "History changed during check")
                    } catch (error: Exception) {
                        processErrorResult(currentSite, FetchResult.Error("Could not process captured content", error))
                    }
                }
            }

            is FetchResult.Error -> {
                processErrorResult(currentSite, result)
            }
        }
    }

    private suspend fun readBaseline(id: String): ByteArray = diagnosticStage(DiagnosticStage.READ_BASELINE) {
        try {
            withContext(com.bernaferrari.changedetection.util.fileIoDispatcher) { fileStorage.readBytes(id) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw BaselineIntegrityError(e)
        }
    }

    /** Verify immutable bytes, rather than treating a metadata hash as proof that its file is healthy. */
    private suspend fun verifiedBaseline(snap: Snap): ByteArray {
        val bytes = try {
            readBaseline(snap.snapId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (snapsDao.getLastSnapForSiteId(snap.siteId)?.snapId != snap.snapId) throw BaselineChangedDuringCheck()
            throw error
        }
        val digest = snap.contentHash.substringAfterLast(':')
        val legacyExpected = try {
            if (snap.payloadHash.isEmpty() && digest.matches(Regex("[0-9a-fA-F]{64}"))) {
                when {
                    snap.contentHash.startsWith("image-v2:") || snap.contentHash.startsWith("image-v3:") || snap.contentHash.startsWith("screenshot-v1:") || snap.contentHash.startsWith("source-v1:") -> ContentHasher.hashContent(bytes)

                    snap.contentHash.startsWith("text-v1:") || snap.contentHash.startsWith("text-region-v2:") ||
                        snap.contentHash.startsWith("text-http-v1:") || snap.contentHash.startsWith("text-http-region-v1:") -> ContentHasher.detectionHash(bytes, snap.contentType, CaptureMode.TEXT).substringAfterLast(':')

                    ':' !in snap.contentHash -> if (snap.contentType.contains("html", true)) ContentHasher.hashHtmlContent(bytes) else ContentHasher.hashContent(bytes)

                    else -> null // Unknown old policy has no trustworthy original byte checksum.
                }
            } else {
                null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (snapsDao.getLastSnapForSiteId(snap.siteId)?.snapId != snap.snapId) throw BaselineChangedDuringCheck()
            throw BaselineIntegrityError(error)
        }
        if (bytes.isEmpty() || bytes.size != snap.contentSize ||
            (snap.payloadHash.isNotEmpty() && ContentHasher.hashContent(bytes) != snap.payloadHash) ||
            (snap.payloadHash.isEmpty() && legacyExpected != null && !legacyExpected.equals(digest, ignoreCase = true))
        ) {
            if (snapsDao.getLastSnapForSiteId(snap.siteId)?.snapId != snap.snapId) throw BaselineChangedDuringCheck()
            throw BaselineIntegrityError()
        }
        return bytes
    }

    private suspend fun retryPendingAlerts(siteId: String) {
        try {
            diagnosticStage(DiagnosticStage.NOTIFY) { alertOutbox?.drain(siteId) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            appLog.w("Saved alert remains queued for retry", error)
        }
    }

    /**
     * Pixel evidence first: identical captures are never a change. A page renders the same pixels every time when
     * nothing moves, so if no content moved, every differing pixel is a real change (a faint colour, a one-row line, a
     * small icon). Movement is what makes text re-draw differently (a page pushed down by an ad slot reads as
     * "everything changed" pixel by pixel), so then only verified areas count. If areas cannot be computed, pixels decide.
     */
    private suspend fun visiblyChanged(before: ByteArray, after: ByteArray, opaqueWhiteBackdrop: Boolean): Boolean {
        val difference = diagnosticStage(DiagnosticStage.COMPARE) { com.bernaferrari.changedetection.image.PlatformImageDiff.compare(before, after, includeDiffImage = false, opaqueWhiteBackdrop = opaqueWhiteBackdrop) }
        check(difference.error == null && (difference.totalPixels > 0 || difference.dimensionMismatch != null)) { "Could not compare screenshots" }
        if (difference.dimensionMismatch == null && difference.differentPixels == 0L) return false
        val areas = diagnosticStage(DiagnosticStage.COMPARE) { difference.visualChange ?: com.bernaferrari.changedetection.image.computeVisualChange(before, after, opaqueWhiteBackdrop = opaqueWhiteBackdrop) }
        return areas == null || !areas.moved || areas.visible
    }

    private suspend fun processSuccessResult(
        site: Site,
        incoming: FetchResult.Success,
        threshold: Int,
        firstVersionOnly: Boolean,
    ): SyncResult {
        val lastSnap = diagnosticStage(DiagnosticStage.READ_BASELINE) {
            try {
                snapsDao.getLastSnapForSiteId(site.id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw DatabaseError(DatabaseError.Operation.READ, "Could not read baseline metadata", e)
            }
        }
        diagnosticMetric(DiagnosticStage.READ_BASELINE, DiagnosticMetric.BASELINE_PRESENT, if (lastSnap == null) 0 else 1)
        if (firstVersionOnly && lastSnap != null) return SyncResult.Success(site.id, hadChanges = false)
        var checkedBaseline: ByteArray? = null
        suspend fun baselineContent(): ByteArray = checkedBaseline ?: verifiedBaseline(requireNotNull(lastSnap)).also { checkedBaseline = it }

        // When reusing a preview, the commit below must still see this empty history.
        // Pages added before icons were captured get their real (high-resolution) icon from the HTML they already served.
        if (site.iconUrl.isBlank() && incoming.contentType.contains("html", true)) {
            saveIconFromHtml(site, incoming.data)
        }
        val prepared = try {
            if (site.captureMode.isText) {
                diagnosticStage(DiagnosticStage.PREPARE_CONTENT) { com.bernaferrari.changedetection.detection.prepareTextCapture(incoming.data, incoming.contentType, site.textRegion(), site.captureMode) }
            } else {
                null
            }
        } catch (selection: com.bernaferrari.changedetection.detection.TextRegionException) {
            diagnosticMetric(DiagnosticStage.PREPARE_CONTENT, DiagnosticMetric.REGION_RESULT, selection.issue?.ordinal ?: (100 + selection.failure.ordinal))
            return processErrorResult(site, FetchResult.Error(selection.message.orEmpty(), selection))
        }
        val result = if (prepared != null) incoming.copy(data = prepared.data) else incoming
        val contentHash = diagnosticStage(DiagnosticStage.PREPARE_CONTENT) {
            if (result.contentType.startsWith("image/", true)) {
                // A new browser renderer establishes a silent baseline, rather than a website-change alert.
                val renderer = if (result.capturedWithBrowser) "image-v3" else "image-v2"
                "$renderer:${site.capturePolicy().imageIdentity(result.capturedWithBrowser)}:${ContentHasher.hashContent(result.data)}"
            } else {
                prepared?.contentHash ?: ContentHasher.detectionHash(result.data, result.contentType, site.captureMode)
            }
        }
        val isFirstSnap = lastSnap == null ||
            lastSnap.contentType.startsWith("image/", true) != result.contentType.startsWith("image/", true) ||
            ContentHasher.detectionPolicy(lastSnap.contentHash) != ContentHasher.detectionPolicy(contentHash)

        // A stored normalized hash avoids loading and parsing the previous document
        // on every 30-second check. Legacy rows have no hash, so compare their bytes.
        val hasContentChanged = diagnosticStage(DiagnosticStage.COMPARE) {
            when {
                isFirstSnap -> true
                lastSnap.contentHash.isNotEmpty() -> lastSnap.contentHash != contentHash
                else -> ContentHasher.contentChanged(result.data, baselineContent(), result.contentType)
            }
        }
        if (!hasContentChanged && lastSnap != null) baselineContent()
        val explicitRule = site.captureMode.isText || site.captureMode == CaptureMode.SOURCE
        val visualThreshold = site.visualFilterBasisPoints().takeIf { result.contentType.startsWith("image/", true) } ?: 0
        val meetsThreshold = diagnosticStage(DiagnosticStage.COMPARE) {
            if (visualThreshold > 0 && !isFirstSnap && hasContentChanged) {
                try {
                    val baseline = baselineContent()
                    val difference = com.bernaferrari.changedetection.image.PlatformImageDiff.compare(
                        baseline,
                        result.data,
                        includeDiffImage = false,
                        opaqueWhiteBackdrop = result.capturedWithBrowser,
                    )
                    if (difference.error != null || (difference.totalPixels <= 0 && difference.dimensionMismatch == null)) {
                        throw ContentError(ContentError.Reason.UNKNOWN)
                    }
                    val areas = difference.visualChange ?: com.bernaferrari.changedetection.image.computeVisualChange(baseline, result.data, opaqueWhiteBackdrop = result.capturedWithBrowser)
                    if (areas != null && (areas.moved || difference.dimensionMismatch != null)) {
                        areas.alignedTotalPixels > 0 && areas.alignedDifferentPixels * 10_000 >= areas.alignedTotalPixels * visualThreshold
                    } else {
                        check(areas != null || difference.dimensionMismatch == null) { "Could not align resized screenshots" }
                        difference.totalPixels > 0 && difference.differentPixels * 10_000 >= difference.totalPixels * visualThreshold
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    throw error
                }
            } else if (result.contentType.startsWith("image/", true) && !isFirstSnap && hasContentChanged && !explicitRule) {
                // Encoding changes and pixel differences below the perceptual tolerance do not create a version.
                // Region trimming must never discard the underlying pixel evidence.
                visiblyChanged(baselineContent(), result.data, result.capturedWithBrowser)
            } else {
                visualThreshold > 0 || explicitRule || isFirstSnap || threshold <= 0 || !hasContentChanged ||
                    ContentHasher.changedByteCount(result.data, baselineContent(), result.contentType) >= threshold
            }
        }
        if (hasContentChanged && meetsThreshold) {
            val wantsAlert = isFirstSnap || matchesAlertRules(site, result, lastSnap) { baselineContent() }
            return saveNewSnap(site, result, contentHash, lastSnap, isFirstSnap, wantsAlert)
        } else {
            result.validateCapture()
            val updated = updateStatusIfCurrent(site, successful = true, isBrowser = result.isImage(), expectedSnapshot = lastSnap)
            if (!updated) return SyncResult.Skipped(site.id, "Page changed or paused during check")
            withdrawFailureAlert(site)
            retryPendingAlerts(site.id)
            appLog.d("No changes for ${site.url}")
            return SyncResult.Success(site.id, hadChanges = false)
        }
    }

    /** When the conditions cannot be evaluated the change alerts as usual; a watch must never go quiet by accident. */
    private suspend fun matchesAlertRules(site: Site, result: FetchResult.Success, previous: Snap, previousContent: suspend () -> ByteArray): Boolean {
        val rules = site.activeAlertRules()
        if (rules.isEmpty) return true
        return try {
            recoverableDiagnostics {
                diagnosticStage(DiagnosticStage.COMPARE) {
                    rules.matches(
                        previous = readableSnapshotText(previousContent().decodeToString(), previous.contentType.contains("html", true)),
                        current = readableSnapshotText(result.data.decodeToString(), result.contentType.contains("html", true)),
                    )
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            appLog.w("Could not evaluate alert conditions for ${site.id}; alerting", error)
            true
        }
    }

    /** @param wantsAlert false when the page's conditions rule out a notification; the version is saved either way. */
    private suspend fun saveNewSnap(
        site: Site,
        result: FetchResult.Success,
        contentHash: String,
        previousSnap: Snap?,
        isFirstSnap: Boolean,
        wantsAlert: Boolean,
    ): SyncResult {
        val previousSnapId = previousSnap?.snapId
        // History and retention order must survive a wall-clock correction on this device.
        val checkedAt = currentTimeMillis()
        val timestamp = maxOf(
            checkedAt,
            previousSnap?.let {
                check(it.timestamp < Long.MAX_VALUE) { "Snapshot timestamp is out of range" }
                it.timestamp + 1
            } ?: Long.MIN_VALUE,
        )
        val snapId = Uuid.random().toString()
        var committed = false
        var notify = false
        val notificationSite: Site
        try {
            val snap = Snap(
                snapId = snapId,
                siteId = site.id,
                timestamp = timestamp,
                contentType = result.contentType,
                contentCharset = "UTF-8",
                contentSize = result.data.size,
                contentHash = contentHash,
                processedContentHash = contentHash,
                payloadHash = ContentHasher.hashContent(result.data),
            )
            result.validateCapture()
            diagnosticStage(DiagnosticStage.WRITE_FILE) { fileStorage.writeBytes(snapId, result.data) }
            currentCoroutineContext().ensureActive()

            // Complete this short commit even if Stop arrives at the suspension boundary.
            // The committed flag must be set before cancellation can be delivered on return.
            notificationSite = withContext(NonCancellable) {
                val savedSite = diagnosticStage(DiagnosticStage.COMMIT_DATABASE) {
                    inWriteTransaction {
                        result.validateCapture()
                        val current = currentCaptureSite(site) ?: return@inWriteTransaction null
                        // A fresh start or history edit invalidates the comparison we just made.
                        if (snapsDao.getLastSnapForSiteId(site.id)?.snapId != previousSnapId) return@inWriteTransaction null
                        // Conditions edited during this check were not the ones evaluated. An undelivered alert points at the
                        // version being replaced, so the new version has to carry it.
                        notify = !isFirstSnap && (wantsAlert || current.alertRules != site.alertRules || alertOutbox?.owesAlert(current) == true)
                        snapsDao.insertSnap(snap)
                        if (notify) alertOutbox?.enqueue(current, snap)
                        sitesDao.updateSyncMetadata(
                            siteId = site.id,
                            timestamp = checkedAt,
                            successful = true,
                            isBrowser = result.isImage(),
                            isRead = if (!isFirstSnap) {
                                false
                            } else if (previousSnapId == null) {
                                true
                            } else {
                                null
                            },
                        )
                        result.validateCapture()
                        current
                    }
                }
                committed = savedSite != null
                savedSite
            } ?: return SyncResult.Skipped(site.id, "Page or history changed during check")
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            val errorResult = errorHandler.handleError(
                if (error is SnapshotStorageError) error else DatabaseError(DatabaseError.Operation.WRITE, "Failed to save snapshot", error),
                ErrorContext.SYNC_WORKER,
                "save_snap",
                site.id,
            )
            diagnosticFailure(error, CheckFailure.from(errorResult, error))
            try {
                updateStatusIfCurrent(site, successful = false, isBrowser = site.isBrowser, failureCode = CheckFailure.from(errorResult, error).name)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (statusError: Exception) {
                appLog.w("Could not record failed snapshot status for ${site.id}", statusError)
            }
            return SyncResult.Failed(site.id, errorResult, error)
        } finally {
            if (!committed) {
                // Room rolls back failed transactions. Never delete a committed row here.
                // A failed write can leave a partial file even when writeBytes did not return.
                withContext(NonCancellable) {
                    runCatching {
                        if (!fileStorage.deleteFile(snapId) && fileStorage.fileExists(snapId)) {
                            if (!fileStorage.deleteFile(snapId)) appLog.w("Orphan cleanup will retry snapshot $snapId")
                        }
                    }.onFailure { appLog.w("Could not clean up incomplete snapshot $snapId", it) }
                }
            }
        }

        // Side effects after the commit can never remove durable history.
        withdrawFailureAlert(site)
        if (alertOutbox != null) {
            retryPendingAlerts(site.id)
        } else if (notify && notificationSite.isNotificationEnabled) {
            try {
                diagnosticStage(DiagnosticStage.NOTIFY) { changeNotifier.notifyChange(notificationSite, snapId) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                appLog.w("Saved change, but notification delivery failed for ${site.id}", error)
            }
        }
        try {
            maintenance?.afterSavedVersion()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            appLog.w("Saved version retained; history maintenance will retry", error)
        }
        return SyncResult.Success(site.id, hadChanges = !isFirstSnap, snapId = snapId, contentSize = result.data.size)
    }

    /**
     * True while [stored] is still the page this check captured: same address, same capture settings and the same pause state.
     * Every place that decides whether a finished check may be recorded must use this one rule.
     */
    private fun captureStillApplies(stored: Site, captured: Site): Boolean = stored.url == captured.url && stored.isSyncEnabled == captured.isSyncEnabled && stored.threshold == captured.threshold && stored.visualChangeThresholdBps == captured.visualChangeThresholdBps && stored.captureMode == captured.captureMode && stored.capturePolicy() == captured.capturePolicy()

    private fun FetchResult.Success.isImage(): Boolean = contentType.startsWith("image/", ignoreCase = true)

    /** Best effort: a page's icon is cosmetic, so a failure is ignored, but cancellation still propagates. */
    private suspend fun saveIconFromHtml(site: Site, html: ByteArray) {
        val icon = runCatching { com.bernaferrari.changedetection.addedit.htmlIcon(html.decodeToString(), site.url) }.getOrNull() ?: return
        try {
            sitesDao.updateIcon(site.id, icon)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
        }
    }

    /** Must be read under the same write transaction as the status or snapshot commit. */
    private suspend fun currentCaptureSite(site: Site): Site? = sitesDao.getSiteById(site.id)?.takeIf { captureStillApplies(it, site) }

    private suspend fun updateStatusIfCurrent(site: Site, successful: Boolean, isBrowser: Boolean, expectedSnapshot: Snap? = null, failureCode: String? = null): Boolean = diagnosticStage(DiagnosticStage.UPDATE_STATUS) {
        inWriteTransaction {
            currentCaptureSite(site) ?: return@inWriteTransaction false
            if (expectedSnapshot != null && snapsDao.getLastSnapForSiteId(site.id)?.snapId != expectedSnapshot.snapId) return@inWriteTransaction false
            sitesDao.updateSyncMetadata(site.id, currentTimeMillis(), successful, isBrowser, isRead = null, failureCode = failureCode)
            true
        }
    }

    private suspend fun processErrorResult(site: Site, result: FetchResult.Error): SyncResult {
        val errorResult = result.errorResult ?: errorHandler.handleError(
            result.throwable ?: Exception(result.message),
            ErrorContext.SYNC_WORKER,
            "fetch_content",
            site.id,
        )

        diagnosticFailure(result.throwable ?: Exception(), CheckFailure.from(errorResult, result.throwable))
        if (!updateStatusIfCurrent(site, successful = false, isBrowser = site.isBrowser, failureCode = CheckFailure.from(errorResult, result.throwable).name)) {
            return SyncResult.Skipped(site.id, "Page changed or paused during check")
        }
        appLog.e("✗ Sync failed for ${site.url}: ${result.message}", result.throwable)
        alertIfWatchingStopped(site.id)

        return SyncResult.Failed(site.id, errorResult, result.throwable)
    }

    /** A page that keeps failing is no longer being watched; say so once, after the failure is on record. */
    private suspend fun alertIfWatchingStopped(siteId: String) {
        try {
            val current = sitesDao.getSiteById(siteId) ?: return
            if (!shouldAlertFailure(current, currentTimeMillis())) return
            // Claimed before it is posted: a repeated alert is worse than a missed one, and the page shows the failure either way.
            if (sitesDao.claimFailureAlert(siteId) == 0) return
            failureNotifier.notifyStoppedWatching(current, CheckFailure.fromCode(current.lastFailureCode))
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            appLog.w("Failure recorded, but its alert could not be delivered for $siteId", error)
        }
    }

    /** [site] is the row as it was when this check began; an alert sent for its failures is now out of date. */
    private suspend fun withdrawFailureAlert(site: Site) {
        if (!site.failureAlerted) return
        try {
            failureNotifier.clear(site.id)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            appLog.w("Could not withdraw the failure alert for ${site.id}", error)
        }
    }

    internal suspend fun syncPeriodicSites(cursor: String?, saveCursor: suspend (String?) -> Unit): Int = checkResumableBatch(sitesDao.getSitesList(), cursor, saveCursor, check = ::trySyncSite)

    /**
     * Fetch content from a website URL using Ktor.
     */
    suspend fun fetchFromServer(site: Site): FetchResult = diagnosticStage(DiagnosticStage.NAVIGATE) {
        diagnosticNavigationEngine(DiagnosticNavigationEngine.DIRECT_HTTP)
        withContext(Dispatchers.Default) {
            try {
                httpClient.prepareGet(site.url) {
                    headers {
                        append(HttpHeaders.UserAgent, USER_AGENT)
                        append(HttpHeaders.Accept, "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                    }
                    timeout {
                        requestTimeoutMillis = REQUEST_TIMEOUT_MS
                        connectTimeoutMillis = CONNECT_TIMEOUT_MS
                    }
                }.execute { response ->
                    diagnosticMetric(DiagnosticStage.NAVIGATE, DiagnosticMetric.HTTP_STATUS, response.status.value)
                    val verification = response.headers[BROWSER_VERIFICATION_HEADER]
                    if (!response.status.isSuccess() || verification.equals("challenge", ignoreCase = true)) {
                        val error = httpFailure(response.status.value, verification)
                        val errorResult = errorHandler.handleError(
                            error,
                            ErrorContext.SYNC_WORKER,
                            "fetch_${site.id}",
                            site.id,
                        )
                        return@execute FetchResult.Error(
                            "HTTP ${response.status.value}: ${response.status.description}",
                            throwable = error,
                            errorResult = errorResult,
                        )
                    }

                    val declaredType = response.contentType()?.toString()

                    // Check content size before loading
                    val contentLength = response.headers[HttpHeaders.ContentLength]?.toLongOrNull() ?: 0
                    if (contentLength > MAX_CONTENT_SIZE) {
                        val errorResult = errorHandler.handleError(
                            SyncError(SyncError.Reason.CONTENT_TOO_LARGE, "Content size: $contentLength"),
                            ErrorContext.SYNC_WORKER,
                            "fetch_${site.id}",
                            site.id,
                        )
                        return@execute FetchResult.Error(
                            "Content too large (${contentLength / 1024 / 1024}MB)",
                            throwable = SyncError(SyncError.Reason.CONTENT_TOO_LARGE),
                            errorResult = errorResult,
                        )
                    }
                    // Stream the body so the size cap is enforced even without a
                    // Content-Length header, and keep binary payloads intact
                    // (decoding everything as text corrupted images and other binaries).
                    val bodyBytes = readCappedBody(response.bodyAsChannel())
                    // A response without a Content-Type is identified by its first bytes before it is assumed to be a page.
                    val contentType = declaredType ?: sniffContentType(bodyBytes)
                    val data = if (contentType.isTextContentType()) {
                        // Normalize text payloads to UTF-8 bytes (decodeByteArray falls
                        // back to UTF-8 when the label is unknown).
                        decodeByteArray(bodyBytes, responseCharset(contentType, bodyBytes)).encodeToByteArray()
                    } else {
                        bodyBytes
                    }
                    FetchResult.Success(contentType, data)
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (e: Exception) {
                val errorResult = errorHandler.handleError(
                    e,
                    ErrorContext.SYNC_WORKER,
                    "fetch_${site.id}",
                    site.id,
                )
                FetchResult.Error(
                    e.message ?: "Unknown error",
                    e,
                    errorResult,
                )
            }
        }
    }

    /**
     * Reads the response body enforcing MAX_CONTENT_SIZE during the read, so
     * chunked responses without a Content-Length header cannot balloon memory.
     */
    private suspend fun readCappedBody(channel: ByteReadChannel): ByteArray {
        val source = channel.readRemaining(MAX_CONTENT_SIZE.toLong() + 1)
        val bytes = source.readByteArray()
        if (bytes.size > MAX_CONTENT_SIZE) {
            throw SyncError(
                SyncError.Reason.CONTENT_TOO_LARGE,
                "Response exceeded ${MAX_CONTENT_SIZE / 1024 / 1024}MB",
            )
        }
        return bytes
    }

    /**
     * Runs [block] inside a database write transaction. Extracted as an open
     * hook so tests can substitute a no-op transaction around mocked DAOs
     * (Room's withWriteTransaction extension cannot be stubbed by Mockito).
     */
    protected open suspend fun <T> inWriteTransaction(block: suspend () -> T): T = database.withWriteTransaction { block() }

    private fun currentTimeMillis(): Long = kotlin.time.Clock.System.now().toEpochMilliseconds()

    companion object {
        const val USER_AGENT = "Mozilla/5.0 (compatible; ChangeDetection/2.0)"
        const val REQUEST_TIMEOUT_MS = 30_000L
        const val CONNECT_TIMEOUT_MS = 15_000L
        const val MAX_CONTENT_SIZE = com.bernaferrari.changedetection.util.MAX_SNAPSHOT_BYTES
    }
}

private val appLog = com.bernaferrari.changedetection.logging.AppLog.tagged("SyncEngine")

private class BaselineChangedDuringCheck : Exception()
