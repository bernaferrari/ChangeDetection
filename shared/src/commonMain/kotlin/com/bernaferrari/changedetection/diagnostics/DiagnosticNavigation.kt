package com.bernaferrari.changedetection.diagnostics

import com.bernaferrari.changedetection.error.CheckFailure
import kotlinx.serialization.Serializable

@Serializable
enum class DiagnosticNavigationEngine { WEBVIEW, DIRECT_HTTP, IN_APP_BROWSER_REUSE }

@Serializable
internal enum class MainDocumentEvidence { HTTP_RESPONSE, TRANSPORT_ERROR, TLS_ERROR, TIMEOUT, NOT_OBSERVED }

@Serializable
internal enum class VerificationEvidence { CONFIRMED, UNKNOWN }

/** Export index over the bounded timeline. Missing callbacks and older logs never imply success or a specific engine. */
@Serializable
internal data class NavigationEvidence(
    val engine: DiagnosticNavigationEngine?,
    val mainDocument: MainDocumentEvidence,
    val httpStatus: Int? = null,
    val webViewErrorCode: Int? = null,
    val tlsErrorCode: Int? = null,
    val verification: VerificationEvidence,
    val renderedCaptureStartObserved: Boolean,
)

internal fun DiagnosticAttempt.navigationEvidence(): NavigationEvidence {
    val status = events.lastOrNull {
        it.stage == DiagnosticStage.NAVIGATE && it.metric == DiagnosticMetric.HTTP_STATUS && it.code?.let { code -> code in 100..599 } == true
    }?.code
    val webViewError = events.lastOrNull {
        it.stage == DiagnosticStage.NAVIGATE && it.metric == DiagnosticMetric.WEBVIEW_ERROR && it.code?.let { code -> code in -100..-1 } == true
    }?.code
    val tls = events.lastOrNull { it.tls?.let { evidence -> evidence.requestKind == TlsRequestKind.MAIN_DOCUMENT && evidence.blocking } == true }?.tls?.primary
    val navigationFailure = failure?.takeIf { it.stage == DiagnosticStage.NAVIGATE }?.category
    val mainDocument = when {
        tls != null || navigationFailure == CheckFailure.TLS -> MainDocumentEvidence.TLS_ERROR
        webViewError != null -> MainDocumentEvidence.TRANSPORT_ERROR
        status != null -> MainDocumentEvidence.HTTP_RESPONSE
        navigationFailure == CheckFailure.TIMEOUT -> MainDocumentEvidence.TIMEOUT
        navigationFailure == CheckFailure.CONNECTION -> MainDocumentEvidence.TRANSPORT_ERROR
        else -> MainDocumentEvidence.NOT_OBSERVED
    }
    return NavigationEvidence(
        engine = navigationEngine,
        mainDocument = mainDocument,
        httpStatus = status,
        webViewErrorCode = webViewError,
        tlsErrorCode = tls,
        verification = if (navigationFailure == CheckFailure.BROWSER_VERIFICATION) VerificationEvidence.CONFIRMED else VerificationEvidence.UNKNOWN,
        renderedCaptureStartObserved = events.any { it.metric == null && (it.stage == DiagnosticStage.EXTRACT_TEXT || it.stage == DiagnosticStage.CAPTURE_PIXELS) },
    )
}
