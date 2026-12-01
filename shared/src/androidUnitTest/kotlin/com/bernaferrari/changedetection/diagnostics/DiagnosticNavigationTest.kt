package com.bernaferrari.changedetection.diagnostics

import com.bernaferrari.changedetection.error.CheckFailure
import com.bernaferrari.changedetection.repo.CaptureMode
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class DiagnosticNavigationTest {
    private val base = DiagnosticAttempt(
        startedAt = 1,
        mode = CaptureMode.TEXT,
        selected = false,
        excluded = false,
        trigger = DiagnosticTrigger.CHECK,
        outcome = DiagnosticOutcome.FAILURE,
        events = emptyList(),
    )

    private fun http(status: Int) = DiagnosticEvent(DiagnosticStage.NAVIGATE, 10, metric = DiagnosticMetric.HTTP_STATUS, code = status)

    @Test fun refusalAndConfirmedVerificationAreDifferentEvenWithTheSameStatus() {
        val refusal = base.copy(
            events = listOf(http(403)),
            navigationEngine = DiagnosticNavigationEngine.WEBVIEW,
            failure = DiagnosticFailure(DiagnosticStage.NAVIGATE, CheckFailure.ACCESS_DENIED),
        )
        val challenge = refusal.copy(failure = DiagnosticFailure(DiagnosticStage.NAVIGATE, CheckFailure.BROWSER_VERIFICATION))
        assertEquals(VerificationEvidence.UNKNOWN, refusal.navigationEvidence().verification)
        assertEquals(VerificationEvidence.CONFIRMED, challenge.navigationEvidence().verification)
        val raw = Json.parseToJsonElement(Json.encodeToString(challenge.navigationEvidence())).jsonObject
        assertEquals(setOf("engine", "mainDocument", "httpStatus", "verification", "renderedCaptureStartObserved"), raw.keys)
        assertEquals("403", raw.getValue("httpStatus").toString())
        assertEquals("\"WEBVIEW\"", raw.getValue("engine").toString())
    }

    @Test fun transportErrorDoesNotInventAnHttpStatusOrCountAReadinessCallbackAsCapture() {
        val transport = base.copy(
            events = listOf(
                DiagnosticEvent(DiagnosticStage.NAVIGATE, 3, metric = DiagnosticMetric.WEBVIEW_ERROR, code = -2),
                DiagnosticEvent(DiagnosticStage.EXTRACT_TEXT, 4, metric = DiagnosticMetric.CALLBACK_NULL, code = 1),
            ),
        ).navigationEvidence()
        assertEquals(MainDocumentEvidence.TRANSPORT_ERROR, transport.mainDocument)
        assertEquals(-2, transport.webViewErrorCode)
        assertNull(transport.httpStatus)
        assertFalse(transport.renderedCaptureStartObserved)
    }

    @Test fun loadedDocumentAndCaptureFailureKeepSeparateEvidence() {
        val result = base.copy(
            events = listOf(http(200), DiagnosticEvent(DiagnosticStage.CAPTURE_PIXELS, 40, failed = true)),
            failure = DiagnosticFailure(DiagnosticStage.CAPTURE_PIXELS, CheckFailure.CAPTURE_INCOMPLETE),
        ).navigationEvidence()
        assertEquals(MainDocumentEvidence.HTTP_RESPONSE, result.mainDocument)
        assertEquals(200, result.httpStatus)
        assertTrue(result.renderedCaptureStartObserved)
    }

    @Test fun aBlockedSubresourceDoesNotTurnIntoAMainDocumentFailure() {
        val tls = DiagnosticTlsContext(
            3,
            listOf(3),
            TlsRequestKind.SUBRESOURCE,
            TlsUrlRelation.SAME_ORIGIN,
            navigationStarted = true,
            committed = true,
            finished = false,
            blocking = false,
        )
        val evidence = base.copy(events = listOf(http(200), DiagnosticEvent(DiagnosticStage.NAVIGATE, 20, tls = tls))).navigationEvidence()
        assertEquals(MainDocumentEvidence.HTTP_RESPONSE, evidence.mainDocument)
        assertNull(evidence.tlsErrorCode)
    }

    @Test fun olderRecordsAndIncompleteChecksDoNotGuessTheEngineOrState() {
        val restored = Json.decodeFromString<DiagnosticAttempt>(Json.encodeToString(base))
        val evidence = restored.navigationEvidence()
        assertNull(evidence.engine)
        assertEquals(MainDocumentEvidence.NOT_OBSERVED, evidence.mainDocument)
        assertEquals(VerificationEvidence.UNKNOWN, evidence.verification)
    }
}
