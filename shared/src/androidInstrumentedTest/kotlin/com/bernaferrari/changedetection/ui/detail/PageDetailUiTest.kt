package com.bernaferrari.changedetection.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import com.bernaferrari.changedetection.browser.TestPageServer
import com.bernaferrari.changedetection.repo.CaptureMode
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.bernaferrari.changedetection.background.MonitoringSchedule
import com.bernaferrari.changedetection.background.TurboState
import com.bernaferrari.changedetection.repo.Site
import com.bernaferrari.changedetection.repo.SiteAndLastSnap
import com.bernaferrari.changedetection.repo.Snap
import com.bernaferrari.changedetection.ui.theme.ChangeDetectionTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class PageDetailUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val now = System.currentTimeMillis()
    private val site = Site("Conference program", "https://example.test/program", now - 60_000, "", "page", 0 to 0)
        .copy(isSyncEnabled = true, isSuccessful = false, isRead = false, lastFailureCode = "CONNECTION")
    private val older = Snap("older", "page", now - 3 * 86_400_000L, "text/html", "UTF-8", 100)
    private val latest = Snap("latest", "page", now - 3_600_000L, "text/html", "UTF-8", 100)
    private var opened: String? = null
    private var edited = 0
    private var checks = 0
    private var paused: Boolean? = null
    private var notify: Boolean? = null
    private var schedules = 0
    private var read = 0

    private fun show(item: SiteAndLastSnap?, versions: List<Snap> = listOf(latest, older), fontScale: Float = 1f, schedule: MonitoringSchedule = MonitoringSchedule()) {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale)) {
                ChangeDetectionTheme(darkTheme = false, dynamicColor = false) {
                    Box(Modifier.width(400.dp).height(1600.dp)) {
                        PageDetailContent(
                            item = item, isLoading = false, versions = versions, schedule = schedule, turbo = TurboState(),
                            onBack = {}, onCompare = { opened = it }, onEdit = { edited++ }, onTurbo = {}, onSchedule = { schedules++ },
                            onOpenUrl = {}, onCheck = { checks++ }, onMarkRead = { read++ }, onSetPaused = { paused = it },
                            onSetNotify = { notify = it }, onDelete = {},
                        )
                    }
                }
            }
        }
    }

    @Test
    fun verificationReturnsToTheWatchAndWaitsForASuccessfulCheck() = verifyPage(true)

    @Test
    fun verificationReportsAnotherFailureAfterTheBrowserCloses() = verifyPage(false)

    @Test
    fun directWatchSwitchesOnlyWhenBrowserTextIsChosen() = verifyPage(true, direct = true)

    @Test
    fun verificationExplainsWhenNoCheckResultArrives() = verifyPage(null)

    private fun verifyPage(succeeds: Boolean?, direct: Boolean = false) {
        TestPageServer(200, "<title>Example</title><p>Test page</p>").use { server ->
            val action = if (direct) "Use browser text" else "Check now"
            val failed = site.copy(
                url = server.url,
                captureMode = if (direct) CaptureMode.DIRECT_TEXT else CaptureMode.TEXT,
                lastFailureCode = "BROWSER_VERIFICATION",
            )
            val row = mutableStateOf(SiteAndLastSnap(failed, latest, 2))
            compose.setContent {
                ChangeDetectionTheme(darkTheme = false, dynamicColor = false) {
                    PageDetailContent(
                        item = row.value,
                        isLoading = false,
                        versions = listOf(latest, older),
                        schedule = MonitoringSchedule(),
                        turbo = TurboState(),
                        onBack = {},
                        onCompare = {},
                        onEdit = { error("Opened editor") },
                        onTurbo = {},
                        onSchedule = {},
                        textRecovery = TextRecovery(
                            works = { error("Unexpected preview") },
                            switch = {
                                check(direct)
                                checks++
                                row.value =
                                    row.value.copy(site = failed.copy(captureMode = CaptureMode.TEXT))
                                true
                            },
                        ),
                        onOpenUrl = { error("Opened external browser") },
                        onCheck = {
                            check(!direct)
                            checks++
                        },
                        onMarkRead = {},
                        onSetPaused = {},
                        onSetNotify = {},
                        onDelete = {},
                    )
                }
            }
            compose.onNodeWithText("Verify in app").performClick()
            compose.onNodeWithContentDescription("Close").performClick()
            compose.runOnIdle { assertEquals(0, checks) }
            compose.onNodeWithText("Verify in app").performClick()
            compose.waitUntil(20_000) {
                compose.onAllNodes(hasText(action) and isEnabled()).fetchSemanticsNodes()
                    .isNotEmpty()
            }
            compose.onNodeWithText(action).performClick()
            compose.onNodeWithText("Page checked successfully").assertDoesNotExist()
            if (succeeds == null) {
                compose.mainClock.advanceTimeBy(120_100)
                compose.onNodeWithText("No check result after 2 minutes. Check the page status again later.")
                    .assertIsDisplayed()
                compose.onNodeWithText("Page checked successfully").assertDoesNotExist()
                compose.onNodeWithText("Check failed").assertDoesNotExist()
                compose.runOnIdle { assertEquals(1, checks) }
                return
            }
            compose.runOnIdle {
                assertEquals(1, checks)
                assertEquals(CaptureMode.TEXT, row.value.site.captureMode)
                val result = if (succeeds) {
                    row.value.site.copy(
                        timestamp = now,
                        lastSuccessfulCheck = now,
                        isSuccessful = true,
                        lastFailureCode = null,
                    )
                } else {
                    failed.copy(timestamp = now, failureCount = 2)
                }
                row.value = row.value.copy(site = result)
            }
            compose.onNodeWithText(if (succeeds) "Page checked successfully" else "Check failed")
                .assertIsDisplayed()
            if (!succeeds) compose.onNodeWithText("Verify in app").assertIsDisplayed()
        }
    }

    @Test fun failingPageExplainsAndRetriesWhileKeepingHistory() {
        show(SiteAndLastSnap(site, latest, 2))
        compose.onNodeWithText("Retry").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(1, checks) }
        compose.onNodeWithText("Latest change").assertIsDisplayed()
        compose.onAllNodesWithText("Compare").onFirst().performClick()
        compose.runOnIdle { assertEquals(latest.snapId, opened) }
    }

    @Test fun regionFailureLeadsToSettingsInsteadOfARetry() {
        show(SiteAndLastSnap(site.copy(lastFailureCode = "REGION"), latest, 2))
        compose.onNodeWithText("Retry").assertDoesNotExist()
        compose.onNodeWithText("Fix settings").performClick()
        compose.runOnIdle { assertEquals(1, edited) }
    }

    @Test fun unreadChangeCanBeMarkedRead() {
        show(SiteAndLastSnap(site.copy(isSuccessful = true, lastFailureCode = null), latest, 2))
        compose.onNodeWithText("New").assertIsDisplayed()
        compose.onNodeWithText("Mark read").performClick()
        compose.runOnIdle { assertEquals(1, read) }
    }

    @Test fun newPageOffersAFirstCheckInsteadOfAnInventedPreview() {
        show(SiteAndLastSnap(site.copy(isSuccessful = true, lastFailureCode = null), null), versions = emptyList())
        compose.onNodeWithText("No saved version yet").assertIsDisplayed()
        compose.onNodeWithText("Mark read").assertDoesNotExist()
        compose.onAllNodesWithText("Check now").onFirst().performClick()
        compose.runOnIdle {
            assertEquals(1, checks)
            assertNull(opened)
        }
    }

    @Test fun settingsRowsToggleNotificationsPauseAndOpenSchedule() {
        show(SiteAndLastSnap(site.copy(isSuccessful = true, lastFailureCode = null, isNotificationEnabled = true), latest, 2), fontScale = 1.6f)
        compose.onNodeWithTag("page-details").performScrollToKey("watch")
        compose.onNodeWithText("Notify me").performScrollTo().performClick()
        compose.onNodeWithText("Pause checks").performScrollTo().performClick()
        compose.onNodeWithText("App check schedule").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(false, notify)
            assertEquals(true, paused)
            assertEquals(1, schedules)
        }
    }

    @Test fun deletedPageDoesNotOfferStaleControls() {
        show(null)
        compose.onNodeWithText("This page is no longer in your watchlist.").assertIsDisplayed()
        compose.onNodeWithText("Quick Monitor").assertDoesNotExist()
        compose.onNodeWithText("Compare").assertDoesNotExist()
    }
}
