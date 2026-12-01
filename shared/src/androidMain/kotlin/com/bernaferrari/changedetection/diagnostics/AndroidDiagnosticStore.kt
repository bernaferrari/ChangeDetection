package com.bernaferrari.changedetection.diagnostics

import android.content.Context
import android.os.Build
import android.os.StatFs
import android.webkit.WebView
import com.bernaferrari.changedetection.browser.CaptureResourceFailure
import com.bernaferrari.changedetection.browser.CaptureResourceKind
import com.bernaferrari.changedetection.browser.FontProbeFailureReason
import com.bernaferrari.changedetection.browser.CaptureExtent
import com.bernaferrari.changedetection.error.CheckFailure
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.*
import java.io.File
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

@Serializable enum class DiagnosticVariant { DEBUG, RELEASE, UNKNOWN }

@Serializable enum class DiagnosticProvider { GOOGLE, SYSTEM, CHROME, OTHER, UNAVAILABLE }

@Serializable enum class DiagnosticSpace { BELOW_32_MIB, BELOW_256_MIB, AT_LEAST_256_MIB, UNKNOWN }

@Serializable data class DiagnosticRuntime(val versionCode: Long, val versionName: String, val variant: DiagnosticVariant, val revision: String, val androidApi: Int, val provider: DiagnosticProvider, val providerVersion: String, val space: DiagnosticSpace, val heapLimitMiB: Int)

@Serializable internal data class StoredDiagnostic(val runtime: DiagnosticRuntime, val attempt: DiagnosticAttempt)
internal data class CaptureAttemptDetails(val resources: List<CaptureResourceFailure>, val extent: CaptureExtent?, val attached: Boolean?)

class DiagnosticReport internal constructor(
    val json: String,
    val attemptCount: Int,
    val eventCount: Int = 0,
    internal val captureDetails: CaptureAttemptDetails? = null,
    internal val failureExplanation: String? = null,
) {
    val lines: List<String> = json.lines()
    val isEmpty: Boolean get() = attemptCount == 0 && eventCount == 0
}

/** Fixed schema limits apply on write AND read, including files left by an older process. */
class AndroidDiagnosticStore internal constructor(
    private val context: Context,
    directory: File? = null,
    private val now: () -> Long = System::currentTimeMillis,
    private val runtime: () -> DiagnosticRuntime = { diagnosticRuntime(context) },
    private val eventBuild: () -> AppEventBuild? = { diagnosticEventBuild(context) },
) : DiagnosticSink,
    AutoCloseable {
    private val explicitDirectory = directory
    private val directory: File get() = explicitDirectory ?: File(context.filesDir, "check-diagnostics")
    private val mutex = Mutex()
    private sealed interface Write {
        data class Attempt(val value: DiagnosticAttempt) : Write
        data class Event(val value: AppEvent) : Write
        data class Flush(val ready: CompletableDeferred<Unit>) : Write
    }

    // Application-owned bounded writer. Checks enqueue only; disk failure/latency cannot fail a check.
    private val writerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = kotlinx.coroutines.channels.Channel<Write>(32)
    private val dropped = java.util.concurrent.atomic.AtomicInteger()
    init {
        writerScope.launch {
            for (command in queue) {
                when (command) {
                    is Write.Attempt -> try {
                        persist(command.value)
                    } catch (_: Exception) {
                        dropped.incrementAndGet()
                    }

                    is Write.Event -> runCatching { recordEventNow(command.value) }.onFailure { dropped.incrementAndGet() }

                    is Write.Flush -> command.ready.complete(Unit)
                }
            }
        }
    }
    override fun close() {
        queue.close()
        writerScope.cancel()
    }
    private suspend fun flush() {
        // Export can still use retained records if the writer has a backlog.
        withTimeoutOrNull(2_000) {
            val ready = CompletableDeferred<Unit>()
            queue.send(Write.Flush(ready))
            ready.await()
        }
    }

    private val json = Json { prettyPrint = true }
    private val compact = Json
    private val versionPattern = Regex("[0-9][0-9A-Za-z.+_-]{0,63}")
    private val tokenPattern = Regex("[0-9a-f]{32}")

    override suspend fun watchToken(watchId: String?): String = withContext(Dispatchers.IO) {
        if (watchId == null) return@withContext ""
        mutex.withLock {
            check(directory.exists() || directory.mkdirs())
            val keyFile = File(directory, "identity-key")
            val key = if (keyFile.isFile && keyFile.length() == 32L) {
                keyFile.readBytes()
            } else {
                ByteArray(32).also {
                    SecureRandom().nextBytes(it)
                    keyFile.writeBytes(it)
                }
            }
            val mac = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }
            mac.doFinal(watchId.toByteArray()).take(16).joinToString("") { "%02x".format(it) }
        }
    }

    override suspend fun append(attempt: DiagnosticAttempt) {
        if (!queue.trySend(Write.Attempt(attempt)).isSuccess) dropped.incrementAndGet()
    }
    private suspend fun persist(attempt: DiagnosticAttempt) = withContext(Dispatchers.IO) {
        mutex.withLock {
            check(directory.exists() || directory.mkdirs())
            val stored = sanitize(StoredDiagnostic(runtime(), attempt)) ?: return@withLock
            val bytes = compact.encodeToString(stored).toByteArray()
            if (bytes.size > MAX_RECORD_BYTES) return@withLock
            val file = File(directory, "trace-${stored.attempt.attemptId}.json")
            val temporary = File(directory, file.name + ".partial")
            try {
                temporary.writeBytes(bytes)
                temporary.setLastModified(stored.attempt.startedAt)
                check(temporary.renameTo(file))
            } finally {
                temporary.delete()
            }
            // Quotas can be enforced from file metadata on each checkpoint. Only an export
            // needs to parse and sanitize each retained record.
            collectRetained { Unit }
        }
    }

    private fun sanitize(value: StoredDiagnostic): StoredDiagnostic? {
        val a = value.attempt
        if (!tokenPattern.matches(a.attemptId) || a.schema != 1 || a.startedAt < now() - RETENTION_MS || a.startedAt > now() + 60_000 || (a.watchToken.isNotEmpty() && !tokenPattern.matches(a.watchToken))) return null
        val safeRuntime = value.runtime.copy(
            versionName = value.runtime.versionName.takeIf(versionPattern::matches) ?: "unavailable",
            revision = value.runtime.revision.takeIf { Regex("[0-9a-f]{7,40}").matches(it) } ?: "unavailable",
            providerVersion = value.runtime.providerVersion.takeIf(versionPattern::matches) ?: "unavailable",
            versionCode = value.runtime.versionCode.coerceIn(0, Int.MAX_VALUE.toLong()),
            androidApi = value.runtime.androidApi.coerceIn(1, 100),
            heapLimitMiB = value.runtime.heapLimitMiB.coerceIn(0, 65_536),
        )
        val failure = a.failure?.let {
            it.copy(
                regionIssue = it.regionIssue ?: a.events.lastOrNull { event -> event.metric == DiagnosticMetric.REGION_RESULT }?.code?.let(com.bernaferrari.changedetection.detection.TextRegionIssue.entries::getOrNull),
                causes = it.causes.take(4),
                classes = it.classes.filter(::isSafeClassName).take(4),
                detail = it.detail?.let(::scrubErrorText)?.takeIf(String::isNotBlank),
                captureResources = it.captureResources.take(4).map { resource ->
                    resource.copy(httpStatus = resource.httpStatus?.takeIf { status -> !resource.certificateRejected && status in 400..599 })
                },
                captureExtent = it.captureExtent?.takeIf { size ->
                    size == CaptureExtent.Empty || (size.width in 1..32_768 && size.height in 1..32_768)
                },
            )
        }
        return StoredDiagnostic(safeRuntime, a.copy(events = a.events.take(64).map { it.copy(elapsedMs = it.elapsedMs.coerceIn(0, 600_000), durationMs = it.durationMs.coerceIn(0, 600_000), code = it.code?.coerceIn(-100, 599), capture = it.capture?.bounded(), tls = it.tls?.let { tls -> tls.copy(primary = tls.primary.coerceIn(0, 5), errors = tls.errors.filter { code -> code in 0..5 }.distinct().sorted().take(6)) }) }, failure = failure))
    }

    private fun <T : Any> collectRetained(read: (File) -> T?): List<T> {
        val candidates = directory.listFiles().orEmpty().filter { it.name.startsWith("trace-") }
            .map { it to it.lastModified() }.sortedByDescending { it.second }
        val oldest = now() - RETENTION_MS
        var bytes = 0L
        val keep = mutableListOf<T>()
        for ((file, recordedAt) in candidates) {
            val length = file.length()
            if (!file.name.endsWith(".json") || recordedAt < oldest || length > MAX_RECORD_BYTES || keep.size >= MAX_RECORDS || bytes + length > MAX_DISK_BYTES) {
                file.delete()
                continue
            }
            val record = read(file)
            if (record == null) {
                file.delete()
                continue
            }
            keep += record
            bytes += length
        }
        return keep
    }

    // App events: database changes, crashes, background failures. Small, bounded, kept longer than
    // check attempts because a bad upgrade can explain failures for weeks.
    private val eventsLock = Any()
    private val eventsFile: File get() = File(directory, "app-events.json")
    private val versionFile: File get() = File(directory, "database-version")

    override fun appEvent(event: AppEvent) {
        val stamped = event.copy(build = event.build ?: runCatching(eventBuild).getOrNull())
        if (!queue.trySend(Write.Event(stamped)).isSuccess) dropped.incrementAndGet()
    }

    override fun databaseOpened(version: Int) {
        writerScope.launch {
            runCatching {
                synchronized(eventsLock) {
                    check(directory.exists() || directory.mkdirs())
                    val previous = versionFile.takeIf { it.isFile }?.readText()?.trim()?.toIntOrNull()
                    if (previous == version) return@synchronized null
                    versionFile.writeText(version.toString())
                    if (previous == null) {
                        AppEvent(AppEventKind.DATABASE_CREATED, now(), toVersion = version)
                    } else {
                        AppEvent(AppEventKind.DATABASE_UPGRADED, now(), fromVersion = previous, toVersion = version)
                    }
                }?.let(::recordEventNow)
            }
        }
    }

    /** Synchronous so a crash handler can save the event before the process dies. */
    fun recordEventNow(event: AppEvent) = synchronized(eventsLock) {
        check(directory.exists() || directory.mkdirs())
        val stamped = event.copy(build = event.build ?: runCatching(eventBuild).getOrNull())
        val events = (readEvents() + sanitizeEvent(stamped)).filterNotNull().takeLast(MAX_EVENTS)
        val temporary = File(directory, "app-events.json.partial")
        temporary.writeText(compact.encodeToString(events))
        if (!temporary.renameTo(eventsFile)) temporary.delete()
    }

    private fun readEvents(): List<AppEvent> = synchronized(eventsLock) {
        runCatching { compact.decodeFromString<List<AppEvent>>(eventsFile.readText()) }.getOrDefault(emptyList()).mapNotNull(::sanitizeEvent)
    }

    private fun sanitizeEvent(event: AppEvent): AppEvent? {
        if (event.at < now() - EVENT_RETENTION_MS || event.at > now() + 60_000) return null
        return event.copy(
            build = event.build?.copy(versionCode = event.build.versionCode.coerceIn(0, Int.MAX_VALUE.toLong()), revision = event.build.revision.takeIf { Regex("[0-9a-f]{7,40}").matches(it) } ?: "unavailable"),
            fromVersion = event.fromVersion?.coerceIn(-1, 10_000),
            toVersion = event.toVersion?.coerceIn(-1, 10_000),
            classes = event.classes.filter(::isSafeClassName).take(4),
            detail = event.detail?.let(::scrubErrorText)?.takeIf { it.isNotBlank() },
        )
    }

    /** android.net.http.SslError's primary codes, in words. */
    private fun tlsErrorName(code: Int) = when (code) {
        0 -> "Not yet valid"
        1 -> "Expired"
        2 -> "Wrong host"
        3 -> "Untrusted"
        4 -> "Invalid date"
        else -> "Invalid"
    }

    private fun describeTls(tls: DiagnosticTlsContext): String {
        val what = when (tls.requestKind) {
            TlsRequestKind.MAIN_DOCUMENT -> "the page itself"
            TlsRequestKind.SUBRESOURCE -> "a sub-resource"
            TlsRequestKind.UNKNOWN -> "an unobserved request"
        }
        val where = tls.relation.name.lowercase().replace('_', ' ')
        return "${tlsErrorName(tls.primary)} certificate on $what ($where, ${if (tls.committed) "after" else "before"} the page committed)"
    }

    private fun explainLatestFailure(attempts: List<StoredDiagnostic>): String? {
        val attempt = attempts.filter { it.attempt.outcome == DiagnosticOutcome.FAILURE }.maxByOrNull { it.attempt.startedAt }?.attempt ?: return null
        val failure = attempt.failure ?: return null
        val status = attempt.events.lastOrNull { it.stage == DiagnosticStage.NAVIGATE && it.metric == DiagnosticMetric.HTTP_STATUS }?.code
        if (failure.stage == DiagnosticStage.NAVIGATE) {
            if (failure.category == CheckFailure.BROWSER_VERIFICATION) return "The site requested browser verification. Capture did not start."
            return if (status != null && status in 400..599) "The page returned HTTP $status. Capture did not start." else "Page navigation failed. Capture did not start."
        }
        if (failure.stage != DiagnosticStage.CAPTURE_PIXELS || failure.category != CheckFailure.CAPTURE_INCOMPLETE) return null
        val font = failure.captureResources.firstOrNull { it.kind == CaptureResourceKind.FONT }
        val explanation = when (font?.fontProbe?.reason) {
            FontProbeFailureReason.MATCH_NOT_READY -> "The font check did not find a ready match for the visible text."
            FontProbeFailureReason.INVALID_QUERY -> "The browser rejected the app's font query."
            FontProbeFailureReason.CHECK_ERROR -> "The browser returned an error during the font check."
            null -> if (font != null) "Font validation failed." else "Page resource validation failed."
        }
        val navigation = if (status != null && status in 200..299) "Page loaded (HTTP $status). " else ""
        return navigation + "Screenshot blocked. " + explanation
    }

    /** Plain sentences at the top of the report, so it can be read without decoding the JSON below. */
    private fun summary(runtime: DiagnosticRuntime, attempts: List<StoredDiagnostic>, events: List<AppEvent>): List<String> = buildList {
        add("App ${runtime.versionName} · version code ${runtime.versionCode} · revision ${runtime.revision} (${runtime.variant.name.lowercase()}) · Android API ${runtime.androidApi} · WebView ${runtime.providerVersion} (${runtime.provider.name.lowercase()}) · free storage ${runtime.space.name.lowercase().replace('_', ' ')}")
        val failures = attempts.filter { it.attempt.outcome == DiagnosticOutcome.FAILURE }
        add("${failures.size} of ${attempts.size} exported attempts failed (failure-prioritized sample, not an overall failure rate)")
        val current = attempts.filter { it.runtime.versionCode == runtime.versionCode && it.runtime.revision == runtime.revision }
        add("Current build ${runtime.versionCode}: ${current.size} exported attempts, ${current.count { it.attempt.outcome == DiagnosticOutcome.FAILURE }} failures. Other builds: ${attempts.size - current.size} exported attempts.")
        // Scheduled checks failing is a different problem from previews the user abandoned, so each kind is counted apart.
        add(
            attempts.groupBy { it.attempt.trigger }.entries.sortedBy { it.key.ordinal }.joinToString(" · ") { (trigger, group) ->
                val failed = group.count { it.attempt.outcome == DiagnosticOutcome.FAILURE }
                val cancelled = group.count { it.attempt.outcome == DiagnosticOutcome.CANCELLED }
                val label = when (trigger) {
                    DiagnosticTrigger.CHECK -> "Checks"
                    DiagnosticTrigger.PREVIEW -> "Previews"
                    DiagnosticTrigger.INTERACTIVE_PREVIEW -> "Browser previews"
                    DiagnosticTrigger.BASELINE -> "First versions"
                }
                "$label: $failed of ${group.size} failed" + if (cancelled > 0) ", $cancelled cancelled" else ""
            },
        )
        failures.firstOrNull()?.attempt?.let { attempt ->
            val f = attempt.failure
            add(
                listOfNotNull(
                    "Latest failure: ${f?.category?.name ?: "UNKNOWN"} at ${f?.stage?.name ?: "unknown stage"}",
                    f?.classes?.takeIf { it.isNotEmpty() }?.joinToString(" → "),
                    f?.detail,
                    f?.regionIssue?.let { "Region: ${it.name}" },
                    "${((now() - attempt.startedAt) / 60_000).coerceAtLeast(0)} min ago",
                ).joinToString(" · "),
            )
        }
        failures.firstOrNull { stored -> stored.attempt.events.any { it.tls?.blocking == true } }?.let { stored ->
            val tls = stored.attempt.events.last { it.tls?.blocking == true }.tls!!
            val age = ((now() - stored.attempt.startedAt) / 60_000).coerceAtLeast(0)
            val historical = stored.runtime.versionCode != runtime.versionCode || stored.runtime.revision != runtime.revision
            add("${if (historical) "Historical" else "Current-build"} TLS failure: ${describeTls(tls)} · version code ${stored.runtime.versionCode} · revision ${stored.runtime.revision} · $age min ago")
        }
        // A refused resource need not abort navigation; watched-content validation may still reject capture.
        val refused = attempts.sumOf { stored -> stored.attempt.events.count { it.tls?.blocking == false } }
        if (refused > 0) add("$refused sub-resource certificate errors were refused without aborting navigation; capture validation ran separately")
        events.asReversed().forEach { e ->
            val ago = ((now() - e.at) / 3_600_000).let { if (it < 1) "under 1 h ago" else "$it h ago" }
            add(
                listOfNotNull(
                    when (e.kind) {
                        AppEventKind.DATABASE_CREATED -> "Database created at version ${e.toVersion}"
                        AppEventKind.DATABASE_UPGRADED -> "Database upgraded ${e.fromVersion} → ${e.toVersion}"
                        AppEventKind.DATABASE_RESET -> "Database was reset (no migration path; history was cleared)"
                        AppEventKind.CRASH -> "Crash"
                        AppEventKind.BACKGROUND_FAILURE -> "Background check failed"
                    },
                    e.classes.takeIf { it.isNotEmpty() }?.joinToString(" → "),
                    e.detail,
                    e.stage?.let { "stage ${it.name}" },
                    e.build?.let { "version code ${it.versionCode} · revision ${it.revision} (${it.variant.name.lowercase()})" } ?: "Build not recorded (older event)",
                    ago,
                ).joinToString(" · "),
            )
        }
    }

    suspend fun report(watchId: String? = null): DiagnosticReport = withContext(Dispatchers.IO) {
        flush()
        val selected = watchId?.let { watchToken(it) }
        mutex.withLock {
            val header = sanitize(StoredDiagnostic(runtime(), DiagnosticAttempt(startedAt = now(), mode = com.bernaferrari.changedetection.repo.CaptureMode.DEFAULT, selected = false, excluded = false, trigger = DiagnosticTrigger.CHECK, outcome = DiagnosticOutcome.INCOMPLETE, events = emptyList())))!!.runtime
            val events = readEvents()
            val retained = collectRetained { file -> runCatching { sanitize(compact.decodeFromString<StoredDiagnostic>(file.readText())) }.getOrNull() }
            val eligible = retained.filter { selected == null || it.attempt.watchToken == selected }.sortedByDescending { it.attempt.startedAt }
            val failures = eligible.filter { it.attempt.outcome == DiagnosticOutcome.FAILURE }
            // Give each failing watch a chance before spending the bounded export on repeated failures of one watch.
            val representatives = failures.distinctBy { it.attempt.watchToken }
            val ranked = (representatives + failures + eligible.filter { it.attempt.outcome == DiagnosticOutcome.INCOMPLETE } + eligible).distinctBy { it.attempt.attemptId }
            val kept = mutableListOf<StoredDiagnostic>()
            val rows = mutableListOf<JsonElement>()
            val aliases = mutableMapOf<String, String>()
            var byteOmissions = 0
            var recordOmissions = 0
            fun envelope(values: List<StoredDiagnostic>, content: List<JsonElement>, byBytes: Int, byCount: Int) = buildJsonObject {
                val omitted = eligible.size - values.size
                val omittedFailures = failures.size - values.count { it.attempt.outcome == DiagnosticOutcome.FAILURE }
                val descriptions = summary(header, values.sortedByDescending { it.attempt.startedAt }, events)
                put("schema", 1)
                put(
                    "summary",
                    JsonArray(
                        (
                            descriptions.take(1) + listOfNotNull(explainLatestFailure(values)) + listOf(
                                "Failure-first export for ${if (selected == null) "all pages" else "this page"}: ${values.size} of ${eligible.size} retained attempts included; $omitted omitted ($omittedFailures failures).",
                                "Counts cover locally retained valid attempts. Older expired or rotated records are not counted. App events are app-wide; droppedRecords counts queue/write failures in this process, not export omissions.",
                            ) + descriptions.drop(1)
                            ).map(::JsonPrimitive),
                    ),
                )
                put("runtime", compact.encodeToJsonElement(header))
                put("droppedRecords", dropped.get().coerceIn(0, 100_000))
                put(
                    "export",
                    buildJsonObject {
                        put("scope", if (selected == null) "ALL" else "WATCH")
                        put("policy", "FAILURE_FIRST_PER_WATCH")
                        put("retainedAttempts", retained.size)
                        put("eligibleAttempts", eligible.size)
                        put("excludedOtherWatchAttempts", retained.size - eligible.size)
                        put("exportedAttempts", values.size)
                        put("omittedAttempts", omitted)
                        put("omittedFailures", omittedFailures)
                        put("omittedByByteLimit", byBytes)
                        put("omittedByRecordLimit", byCount)
                        put("maxAttempts", MAX_REPORT_RECORDS)
                        put("maxBytes", MAX_REPORT_BYTES)
                        put("retentionMaxAttempts", MAX_RECORDS)
                        put("retentionMaxBytes", MAX_DISK_BYTES)
                        put("retentionDays", RETENTION_MS / 86_400_000)
                        put("olderRetentionEvictions", "NOT_COUNTED")
                        put("appEventsScope", "ALL")
                    },
                )
                put("appEvents", compact.encodeToJsonElement(events))
                put("attempts", JsonArray(content))
            }
            for (value in ranked) {
                if (rows.size >= MAX_REPORT_RECORDS) {
                    recordOmissions++
                    continue
                }
                val alias = if (value.attempt.watchToken.isEmpty()) "preview" else aliases[value.attempt.watchToken] ?: "watch-${aliases.size + 1}"
                val encoded = compact.encodeToJsonElement(value).jsonObject
                val attempt = encoded.getValue("attempt").jsonObject.toMutableMap().apply {
                    remove("watchToken")
                    remove("startedAt")
                    remove("attemptId")
                    remove("navigationEngine")
                    put("navigation", compact.encodeToJsonElement(value.attempt.navigationEvidence()))
                    put("watch", JsonPrimitive(alias))
                    put("ageMinutes", JsonPrimitive(((now() - value.attempt.startedAt) / 60_000).coerceIn(0, 10_080)))
                }
                val row = JsonObject(encoded.toMutableMap().apply { put("attempt", JsonObject(attempt)) })
                // Include the candidate in summary/accounting, and reserve the widest possible omission counters.
                // A large record must not prevent smaller, older evidence from fitting later in the report.
                val candidate = envelope(kept + value, rows + row, MAX_RECORDS, MAX_RECORDS)
                if (json.encodeToString(candidate).toByteArray().size > MAX_REPORT_BYTES) {
                    byteOmissions++
                    continue
                }
                if (value.attempt.watchToken.isNotEmpty()) aliases[value.attempt.watchToken] = alias
                rows += row
                kept += value
            }
            val report = json.encodeToString(envelope(kept, rows, byteOmissions, recordOmissions))
            check(report.toByteArray().size <= MAX_REPORT_BYTES)
            val latestCheck = eligible.firstOrNull {
                it.attempt.trigger == DiagnosticTrigger.CHECK && it.attempt.outcome in setOf(DiagnosticOutcome.FAILURE, DiagnosticOutcome.SUCCESS)
            }?.attempt
            val captureDetails = latestCheck?.failure?.takeIf { it.category == CheckFailure.CAPTURE_INCOMPLETE }?.let { failure ->
                val attached = latestCheck.events.lastOrNull { it.metric == DiagnosticMetric.ATTACHED }?.code
                CaptureAttemptDetails(failure.captureResources, failure.captureExtent, attached?.takeIf { it in 0..1 }?.let { it == 1 })
            }
            DiagnosticReport(report, rows.size, events.size, captureDetails, explainLatestFailure(kept))
        }
    }

    suspend fun prepareShare(report: DiagnosticReport): File = withContext(Dispatchers.IO) {
        require(report.json.toByteArray().size <= MAX_REPORT_BYTES)
        // Only schema-produced report data should be passed here; never share stored raw files.
        mutex.withLock {
            val dir = File(context.cacheDir, "shares").apply { check(exists() || mkdirs()) }
            val old = dir.listFiles().orEmpty().filter { it.name.startsWith("diagnostics-") }.sortedByDescending { it.lastModified() }
            old.forEachIndexed { index, file -> if (index >= 7 || file.lastModified() < now() - 24 * 3_600_000L) file.delete() }
            File(dir, "diagnostics-${java.util.UUID.randomUUID()}.json").apply { writeText(report.json) }
        }
    }

    companion object {
        const val MAX_RECORDS = 100
        const val MAX_RECORD_BYTES = 16 * 1024
        const val MAX_DISK_BYTES = 1024 * 1024
        const val MAX_REPORT_BYTES = 64 * 1024
        const val MAX_REPORT_RECORDS = 10
        const val RETENTION_MS = 7 * 24 * 3_600_000L
        const val MAX_EVENTS = 30
        const val EVENT_RETENTION_MS = 30 * 24 * 3_600_000L
    }
}

object AndroidDiagnostics {
    @Volatile private var store: AndroidDiagnosticStore? = null

    @Volatile internal var variant = DiagnosticVariant.UNKNOWN

    @Volatile internal var revision = "unavailable"

    @Synchronized fun install(context: Context, buildType: String? = null, buildRevision: String? = null): AndroidDiagnosticStore {
        buildType?.let {
            variant = when (it) {
                "release" -> DiagnosticVariant.RELEASE
                "debug" -> DiagnosticVariant.DEBUG
                else -> DiagnosticVariant.UNKNOWN
            }
        }
        buildRevision?.let { revision = it }
        return (
            store ?: AndroidDiagnosticStore(context.applicationContext).also { created ->
                store = created
                // Save a crash's class names and scrubbed message, then let Android handle it as usual.
                val previous = Thread.getDefaultUncaughtExceptionHandler()
                Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                    runCatching { created.recordEventNow(AppEvent(AppEventKind.CRASH, System.currentTimeMillis(), classes = errorClasses(error), detail = errorDetail(error))) }
                    previous?.uncaughtException(thread, error)
                }
            }
            ).also { DiagnosticLog.sink = it }
    }
}

@Suppress("DEPRECATION")
private fun diagnosticRuntime(context: Context): DiagnosticRuntime {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    val web = WebView.getCurrentWebViewPackage()
    val provider = when (web?.packageName) {
        null -> DiagnosticProvider.UNAVAILABLE
        "com.google.android.webview" -> DiagnosticProvider.GOOGLE
        "com.android.webview" -> DiagnosticProvider.SYSTEM
        "com.android.chrome" -> DiagnosticProvider.CHROME
        else -> DiagnosticProvider.OTHER
    }
    val available = runCatching { StatFs(context.filesDir.path).availableBytes }.getOrNull()
    val space = when {
        available == null -> DiagnosticSpace.UNKNOWN
        available < 32L * 1024 * 1024 -> DiagnosticSpace.BELOW_32_MIB
        available < 256L * 1024 * 1024 -> DiagnosticSpace.BELOW_256_MIB
        else -> DiagnosticSpace.AT_LEAST_256_MIB
    }
    return DiagnosticRuntime(if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong(), info.versionName.orEmpty(), AndroidDiagnostics.variant, AndroidDiagnostics.revision, Build.VERSION.SDK_INT, provider, web?.versionName.orEmpty(), space, (Runtime.getRuntime().maxMemory() / (1024 * 1024)).toInt())
}

/** App-event attribution is captured when the event occurs; old files remain unattributed. */
@Suppress("DEPRECATION")
private fun diagnosticEventBuild(context: Context): AppEventBuild {
    val info = context.packageManager.getPackageInfo(context.packageName, 0)
    return AppEventBuild(
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong(),
        AndroidDiagnostics.revision,
        when (AndroidDiagnostics.variant) {
            DiagnosticVariant.DEBUG -> AppBuildVariant.DEBUG
            DiagnosticVariant.RELEASE -> AppBuildVariant.RELEASE
            DiagnosticVariant.UNKNOWN -> AppBuildVariant.UNKNOWN
        },
    )
}
