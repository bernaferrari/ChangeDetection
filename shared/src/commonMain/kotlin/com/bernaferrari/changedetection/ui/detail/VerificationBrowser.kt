package com.bernaferrari.changedetection.ui.detail

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bernaferrari.changedetection.addedit.createWatchWebView
import com.bernaferrari.changedetection.browser.BROWSER_RENDERER_GONE
import com.bernaferrari.changedetection.browser.BrowserRuntimeHost
import com.bernaferrari.changedetection.browser.rememberBrowserPlatformParams
import com.bernaferrari.changedetection.localization.stringResource
import com.bernaferrari.changedetection.shared.generated.resources.*
import com.bernaferrari.changedetection.util.BackHandler
import com.multiplatform.webview.web.LoadingState
import com.multiplatform.webview.web.WebView
import com.multiplatform.webview.web.rememberWebViewState

/** The visited page can redirect. Only the original watch is ever checked. */
@Composable
internal fun VerificationBrowser(
    url: String,
    switchToText: Boolean,
    onClose: () -> Unit,
    onCheck: () -> Unit,
) {
    BackHandler { onClose() }
    var generation by remember { mutableIntStateOf(0) }
    key(url, generation) {
        val state = rememberWebViewState(url)
        remember(state) {
            state.webSettings.androidWebSettings.domStorageEnabled = true
            state.webSettings.androidWebSettings.useWideViewPort = true
        }
        val crashed = state.errorsForCurrentRequest.any { it.code == BROWSER_RENDERER_GONE }
        Scaffold(
            topBar = {
                Row(
                    Modifier.statusBarsPadding().fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = onClose) {
                        Icon(
                            Icons.Rounded.Close,
                            stringResource(Res.string.a11y_close),
                        )
                    }
                    Text(
                        state.lastLoadedUrl ?: url,
                        Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    IconButton(onClick = { generation++ }) {
                        Icon(
                            Icons.Rounded.Refresh,
                            stringResource(Res.string.retry),
                        )
                    }
                }
            },
            bottomBar = {
                Column(
                    Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (switchToText) {
                        Text(
                            stringResource(Res.string.editor_text_body),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    Button(
                        onClick = onCheck,
                        enabled = !crashed && state.loadingState is LoadingState.Finished,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(stringResource(if (switchToText) Res.string.use_browser_text else Res.string.home_check_now))
                    }
                }
            },
        ) { padding ->
            Box(Modifier.fillMaxSize().padding(padding)) {
                // An HTTP error response can itself contain the interactive verification page.
                if (crashed) {
                    Button(
                        onClick = { generation++ },
                        modifier = Modifier.align(Alignment.Center),
                    ) { Text(stringResource(Res.string.retry)) }
                } else {
                    BrowserRuntimeHost(Modifier.fillMaxSize()) {
                        WebView(
                            state = state,
                            modifier = Modifier.fillMaxSize(),
                            factory = ::createWatchWebView,
                            platformWebViewParams = rememberBrowserPlatformParams(),
                        )
                    }
                }
                if (state.loadingState is LoadingState.Loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
}
