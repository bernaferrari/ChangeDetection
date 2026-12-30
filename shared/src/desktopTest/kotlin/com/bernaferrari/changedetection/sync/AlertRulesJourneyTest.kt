package com.bernaferrari.changedetection.sync

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import com.bernaferrari.changedetection.detection.AlertCondition
import com.bernaferrari.changedetection.detection.AlertInput
import com.bernaferrari.changedetection.detection.AlertRules
import com.bernaferrari.changedetection.diagnostics.DiagnosticAttempt
import com.bernaferrari.changedetection.diagnostics.DiagnosticLog
import com.bernaferrari.changedetection.diagnostics.DiagnosticOutcome
import com.bernaferrari.changedetection.diagnostics.DiagnosticSink
import com.bernaferrari.changedetection.diagnostics.DiagnosticStage
import com.bernaferrari.changedetection.diagnostics.DiagnosticTrigger
import com.bernaferrari.changedetection.diagnostics.recordDiagnostic
import com.bernaferrari.changedetection.error.ErrorHandler
import com.bernaferrari.changedetection.repo.CaptureMode
import com.bernaferrari.changedetection.repo.Site
import com.bernaferrari.changedetection.repo.source.local.ChangeDatabase
import com.bernaferrari.changedetection.repo.source.local.getRoomDatabase
import com.bernaferrari.changedetection.util.DesktopFileStorage
import io.ktor.client.HttpClient
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertRulesJourneyTest {
    private val oakStreet = AlertRules(conditions = listOf(AlertCondition(AlertInput.CURRENT, phrase = "oak street")))

    @Test fun onlyMatchingChangesNotifyButEveryChangeIsSaved() = journey(oakStreet) {
        check("Elm Street")
        check("Mill Road")
        assertEquals(emptyList<String>(), delivered)
        assertFalse("a quiet change is still new in the app", requireNotNull(db.siteDao().getSiteById("page")).isRead)
        val matching = check("Mill Road", "Oak Street 5")
        assertEquals(listOf(matching), delivered)
        check("Mill Road")
        assertEquals(listOf(matching), delivered)
        assertEquals(4, db.snapsDao().getAllSnapsForSiteId("page").size)
    }

    @Test fun conditionsRestWhileThePageIsComparedBySource() = journey(oakStreet, CaptureMode.SOURCE) {
        check("Elm Street")
        assertEquals(listOf(check("Mill Road")), delivered)
    }

    @Test fun aMissingPreviousVersionAlertsInsteadOfStayingQuiet() = journey(oakStreet) {
        val first = check("Elm Street")
        assertTrue(files.deleteFile(first))
        val attempts = mutableListOf<DiagnosticAttempt>()
        val previousSink = DiagnosticLog.sink
        DiagnosticLog.sink = object : DiagnosticSink {
            override suspend fun watchToken(watchId: String?) = "page"
            override suspend fun append(attempt: DiagnosticAttempt) {
                attempts += attempt
            }
        }
        try {
            val saved = recordDiagnostic(CaptureMode.DIRECT_TEXT, selected = false, excluded = false, trigger = DiagnosticTrigger.CHECK) { check("Mill Road") }
            assertEquals(listOf(saved), delivered)
        } finally {
            DiagnosticLog.sink = previousSink
        }
        val attempt = attempts.last()
        assertEquals("the check itself succeeded", DiagnosticOutcome.SUCCESS, attempt.outcome)
        assertTrue("the unreadable version is still on record", attempt.events.any { it.stage == DiagnosticStage.READ_BASELINE && it.failed })
    }

    @Test fun aQuietChangeCarriesAnAlertThatWasNotDelivered() = journey(oakStreet) {
        check("Elm Street")
        failing = true
        check("Oak Street 5")
        assertEquals(emptyList<String>(), delivered)
        failing = false
        assertEquals(listOf(check("Mill Road")), delivered)
    }

    private class Journey(val db: ChangeDatabase, val files: DesktopFileStorage, private val client: HttpClient) {
        val delivered = mutableListOf<String>()
        var failing = false
        private val notifier = ChangeNotifier { _, id ->
            if (failing) error("Notifier unavailable")
            delivered.add(id)
        }
        private val outbox = ChangeAlertOutbox(db.pendingChangeAlertDao(), db.siteDao(), db.snapsDao(), notifier)
        private val engine = SyncEngine(client, db, db.siteDao(), db.snapsDao(), files, ErrorHandler(), alertOutbox = outbox)

        suspend fun check(vararg lines: String): String {
            val site = requireNotNull(db.siteDao().getSiteById("page"))
            val html = lines.joinToString("", "<ul>", "</ul>") { "<li>$it</li>" }
            val result = engine.processFetchResult(site, SyncEngine.FetchResult.Success("text/html", html.encodeToByteArray()))
            return requireNotNull((result as SyncResult.Success).snapId)
        }
    }

    private fun journey(rules: AlertRules, mode: CaptureMode = CaptureMode.DIRECT_TEXT, block: suspend Journey.() -> Unit) = runBlocking {
        val directory: File = Files.createTempDirectory("alert-rules").toFile()
        val db = getRoomDatabase(Room.databaseBuilder<ChangeDatabase>(name = directory.resolve("test.db").path), BundledSQLiteDriver())
        val client = HttpClient()
        try {
            db.siteDao().insertSite(Site("Page", "https://example.test", 0L, "", "page", 0 to 0).copy(captureMode = mode, alertRules = rules.encode()))
            Journey(db, DesktopFileStorage(directory.resolve("files").also { it.mkdirs() }), client).block()
        } finally {
            client.close()
            db.close()
            directory.deleteRecursively()
        }
    }
}
