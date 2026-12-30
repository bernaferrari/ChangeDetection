@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)

package com.bernaferrari.changedetection.ui.detail

import com.bernaferrari.changedetection.addedit.CapturePreviewer
import com.bernaferrari.changedetection.ui.kit.avatarIcon

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PauseCircle
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarDuration
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bernaferrari.changedetection.background.MonitoringSchedule
import com.bernaferrari.changedetection.background.TurboState
import com.bernaferrari.changedetection.background.MonitoringExecution
import com.bernaferrari.changedetection.background.monitoringCapabilities
import com.bernaferrari.changedetection.error.CheckFailure
import com.bernaferrari.changedetection.error.textMayWork
import com.bernaferrari.changedetection.repo.CaptureMode
import com.bernaferrari.changedetection.repo.Site
import com.bernaferrari.changedetection.repo.SiteAndLastSnap
import com.bernaferrari.changedetection.repo.Snap
import com.bernaferrari.changedetection.repo.source.SnapsRepository
import com.bernaferrari.changedetection.shared.generated.resources.*
import com.bernaferrari.changedetection.ui.components.checkFailureTitle
import com.bernaferrari.changedetection.ui.components.monitoringCadenceLabel
import com.bernaferrari.changedetection.ui.kit.Callout
import com.bernaferrari.changedetection.ui.kit.ChangePreviewBlock
import com.bernaferrari.changedetection.ui.kit.GroupRow
import com.bernaferrari.changedetection.ui.kit.ListGroup
import com.bernaferrari.changedetection.ui.kit.NewBadge
import androidx.compose.foundation.interaction.MutableInteractionSource
import com.bernaferrari.changedetection.ui.components.rememberPageIconMotion
import com.bernaferrari.changedetection.ui.kit.PageAvatar
import com.bernaferrari.changedetection.ui.kit.tileColor
import androidx.compose.ui.text.style.TextAlign
import com.bernaferrari.changedetection.ui.kit.SectionHeader
import com.bernaferrari.changedetection.ui.kit.cadence
import com.bernaferrari.changedetection.ui.kit.friendlyDateTime
import com.bernaferrari.changedetection.ui.kit.localDate
import com.bernaferrari.changedetection.ui.kit.name
import com.bernaferrari.changedetection.ui.kit.previewLabel
import com.bernaferrari.changedetection.ui.kit.rememberLatestPreview
import com.bernaferrari.changedetection.ui.kit.rememberPairPreview
import com.bernaferrari.changedetection.ui.main.MainViewModel
import com.bernaferrari.changedetection.ui.theme.marks
import com.bernaferrari.changedetection.util.displayPageAddress
import com.bernaferrari.changedetection.util.getCurrentTimeMillis
import com.bernaferrari.changedetection.util.getRelativeTimeLabel
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.minus
import com.bernaferrari.changedetection.localization.pluralStringResource
import com.bernaferrari.changedetection.ui.comparison.isImageSnapshot
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.automirrored.outlined.TextSnippet
import com.bernaferrari.changedetection.localization.stringResource
import com.bernaferrari.changedetection.addedit.PageIconShapePicker
import com.bernaferrari.changedetection.repo.PageIconShape
import org.koin.compose.koinInject

@Composable
internal fun PageDetailScreen(
    siteId: String,
    viewModel: MainViewModel,
    onBack: () -> Unit,
    onCompare: (String) -> Unit,
    onEdit: () -> Unit,
    onTurbo: () -> Unit,
    onSchedule: () -> Unit,
    onOpenUrl: (String) -> Unit,
    onHistory: (String) -> Unit,
    onEnableNotifications: (onGranted: () -> Unit) -> Unit = { it() },
    repository: SnapsRepository = koinInject(),
    previewer: CapturePreviewer = koinInject(),
    onSignIn: () -> Unit = onEdit,
) {
    val rows by viewModel.sitesFlow.collectAsStateWithLifecycle()
    val schedule by viewModel.monitoringSchedule.collectAsStateWithLifecycle()
    val turbo by viewModel.quickMonitorState.collectAsStateWithLifecycle()
    val versions by remember(siteId) { repository.getSnaps(siteId) }.collectAsStateWithLifecycle(null)
    val item = rows?.firstOrNull { it.site.id == siteId }
    var confirmDelete by remember(siteId) { mutableStateOf(false) }
    val snackbar = remember(siteId) { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val markedRead = stringResource(Res.string.comparison_marked_read)
    val undo = stringResource(Res.string.undo)
    PageDetailContent(
        snackbar = snackbar,
        item = item,
        isLoading = rows == null,
        versions = versions.orEmpty(),
        schedule = schedule,
        turbo = turbo,
        onBack = onBack,
        onCompare = onCompare,
        onEdit = onEdit,
        onTurbo = onTurbo,
        onSchedule = onSchedule,
        onOpenUrl = { item?.site?.url?.let(onOpenUrl) },
        onHistory = onHistory,
        onCheck = { item?.site?.let(viewModel::reloadSite) },
        onMarkRead = {
            if (item != null) {
                scope.launch {
                    viewModel.markRead(item) {
                        snackbar.showSnackbar(
                            markedRead,
                            actionLabel = undo,
                            duration = SnackbarDuration.Short,
                        ) == SnackbarResult.ActionPerformed
                    }
                }
            }
        },
        onSetPaused = { paused -> item?.site?.let { viewModel.setMonitoringEnabled(it.id, !paused) } },
        onSetNotify = { on ->
            item?.site?.id?.let { id ->
                val apply = { viewModel.setNotificationsEnabled(id, on) }
                if (on) onEnableNotifications(apply) else apply()
            }
        },
        onDelete = { confirmDelete = true },
        onSignIn = onSignIn.takeIf { monitoringCapabilities.browserText },
        // Where Text is fetched the same way as everything else, it is not another route and would only repeat the failure.
        textRecovery = if (monitoringCapabilities.browserText) {
            TextRecovery(
                works = { item?.site?.let { viewModel.textWorks(it, previewer) } ?: false },
                switch = { item?.site?.let { viewModel.switchToText(it) } ?: false },
            )
        } else {
            null
        },
        onIconShapeChange = { shape -> item?.site?.let { viewModel.updateIconShape(it.id, shape) } },
        onIconColorChange = { colors -> item?.site?.let { viewModel.updateIconColor(it.id, colors) } },
    )
    if (confirmDelete && item != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            icon = { Icon(Icons.Outlined.DeleteOutline, null) },
            title = { Text(stringResource(Res.string.detail_delete_title, item.site.name())) },
            text = { Text(pluralStringResource(Res.plurals.detail_delete_body, item.snapshotCount, item.snapshotCount)) },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        val ticket = viewModel.onDeleteSite(item.site)
                        onBack()
                        viewModel.commitDeletion(ticket)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                ) { Text(stringResource(Res.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text(stringResource(Res.string.dialog_cancel)) } },
        )
    }
}

/** A second route for a failing page: tried quietly first, taken only when the person chooses it. */
internal class TextRecovery(val works: suspend () -> Boolean, val switch: suspend () -> Boolean)

/** Latest change first, then the page's rhythm, its versions, and finally how it is watched. */
@Composable
internal fun PageDetailContent(
    item: SiteAndLastSnap?,
    isLoading: Boolean,
    versions: List<Snap>,
    schedule: MonitoringSchedule,
    turbo: TurboState,
    onBack: () -> Unit,
    onCompare: (String) -> Unit,
    onEdit: () -> Unit,
    onTurbo: () -> Unit,
    onSchedule: () -> Unit,
    onOpenUrl: () -> Unit,
    onCheck: () -> Unit,
    onMarkRead: () -> Unit,
    onSetPaused: (Boolean) -> Unit,
    onSetNotify: (Boolean) -> Unit,
    onDelete: () -> Unit,
    textRecovery: TextRecovery? = null,
    onSignIn: (() -> Unit)? = onEdit,
    onHistory: (String) -> Unit = onCompare,
    onIconShapeChange: (PageIconShape) -> Unit = {},
    onIconColorChange: (com.bernaferrari.changedetection.repo.ColorGroup) -> Unit = {},
    notificationsAvailable: Boolean = monitoringCapabilities.notifications,
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    errorContent: @Composable () -> Unit = {},
) {
    val site = item?.site
    var verifying by remember(site?.id, site?.url, site?.captureMode) { mutableStateOf(false) }
    var pending by remember(site?.id, site?.url) { mutableStateOf<Site?>(null) }
    val scope = rememberCoroutineScope()
    val success = stringResource(Res.string.detail_check_succeeded)
    val failed = stringResource(Res.string.check_failure_unknown)
    val delayed = stringResource(Res.string.detail_check_delayed)
    val switchFailed = stringResource(Res.string.capture_text_switch_failed)
    val latest by rememberUpdatedState(site)
    LaunchedEffect(pending) {
        val before = pending ?: return@LaunchedEffect
        // A queued check may stop showing a spinner before its result reaches Room.
        val result = kotlinx.coroutines.withTimeoutOrNull(120_000) {
            androidx.compose.runtime.snapshotFlow { latest }.first { current ->
                current != null && if (current.isSuccessful) {
                    current.lastSuccessfulCheck != null && current.lastSuccessfulCheck != before.lastSuccessfulCheck
                } else {
                    current.timestamp != before.timestamp || current.failureCount != before.failureCount
                }
            }
        }
        pending = null
        scope.launch {
            // The wait expired, but the scheduled check may still finish.
            when (result?.isSuccessful) {
                true -> snackbar.showSnackbar(success)

                false -> snackbar.showSnackbar(failed)

                null -> snackbar.showSnackbar(
                    delayed,
                    duration = SnackbarDuration.Long,
                    withDismissAction = true,
                )
            }
        }
    }
    val listState = rememberLazyListState()
    if (verifying && site != null) {
        VerificationBrowser(
            url = site.url,
            switchToText = site.captureMode.requiresBrowserTextSwitch,
            onClose = { verifying = false },
            onCheck = {
                verifying = false
                pending = site
                if (site.captureMode.requiresBrowserTextSwitch) {
                    scope.launch {
                        val switched = try {
                            textRecovery?.switch() == true
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            false
                        }
                        if (!switched) {
                            pending = null
                            snackbar.showSnackbar(switchFailed)
                        }
                    }
                } else {
                    onCheck()
                }
            },
        )
        return
    }
    var nameBottom by remember(item?.site?.id) { mutableIntStateOf(Int.MAX_VALUE) }
    val showBarTitle by remember(listState, item?.site?.id) {
        derivedStateOf { listState.firstVisibleItemIndex > 0 || listState.firstVisibleItemScrollOffset >= nameBottom }
    }
    var choosingShape by remember(item?.site?.id) { mutableStateOf(false) }
    if (choosingShape && item != null) {
        PageIconShapePicker(item.site.name(), item.site.id, item.site.avatarIcon(), item.site.iconShape, onSelect = onIconShapeChange, colors = item.site.colors, onColorSelect = onIconColorChange, onDismiss = { choosingShape = false })
    }
    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            com.bernaferrari.changedetection.ui.navigation.AppTopBar(
                title = item?.site?.name()?.takeIf { showBarTitle },
                onBack = onBack,
                actions = if (item != null) listOf(com.bernaferrari.changedetection.ui.navigation.BarAction(stringResource(Res.string.edit), Icons.Outlined.Edit, "pencil", onClick = onEdit)) else emptyList(),
                menu = buildList {
                    if (item != null) {
                        if (item.site.isSyncEnabled && !item.site.isSuccessful) {
                            if (!item.isSyncing) add(com.bernaferrari.changedetection.ui.navigation.BarAction(stringResource(Res.string.home_check_now), Icons.Rounded.Refresh, "arrow.clockwise", onClick = onCheck))
                            if (monitoringCapabilities.turbo) add(com.bernaferrari.changedetection.ui.navigation.BarAction(stringResource(Res.string.turbo_mode), Icons.Rounded.Bolt, "bolt", onClick = onTurbo))
                        }
                        add(com.bernaferrari.changedetection.ui.navigation.BarAction(stringResource(Res.string.detail_delete), Icons.Outlined.DeleteOutline, "trash", destructive = true, onClick = onDelete))
                    }
                },
            )
        },
    ) { insets ->
        Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.TopCenter) {
            when {
                isLoading -> LoadingIndicator(Modifier.padding(48.dp))

                item == null -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    errorContent()
                    Text(stringResource(Res.string.detail_missing), style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = onBack) { Text(stringResource(Res.string.nav_home)) }
                }

                else -> DetailList(
                    item,
                    versions,
                    schedule,
                    turbo,
                    onCompare,
                    onEdit,
                    onTurbo,
                    onSchedule,
                    onOpenUrl,
                    onCheck,
                    onMarkRead,
                    onSetPaused,
                    onSetNotify,
                    onHistory,
                    notificationsAvailable,
                    errorContent,
                    onChooseShape = { choosingShape = true },
                    listState = listState,
                    onNameMeasured = { nameBottom = it },
                    textRecovery = textRecovery,
                    onSignIn = onSignIn,
                    onVerify = {
                        pending = null
                        verifying = true
                    },
                )
            }
        }
    }
}

/** Keep action labels readable on compact windows and with large system text. */
@Composable
private fun DetailActions(
    modifier: Modifier = Modifier,
    first: @Composable (Modifier) -> Unit,
    second: (@Composable (Modifier) -> Unit)? = null,
) {
    BoxWithConstraints(modifier) {
        if (maxWidth < 300.dp || LocalDensity.current.fontScale > 1.3f) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                first(Modifier.fillMaxWidth())
                second?.invoke(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                first(Modifier.weight(1f))
                second?.invoke(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun DetailList(
    item: SiteAndLastSnap,
    versions: List<Snap>,
    schedule: MonitoringSchedule,
    turbo: TurboState,
    onCompare: (String) -> Unit,
    onEdit: () -> Unit,
    onTurbo: () -> Unit,
    onSchedule: () -> Unit,
    onOpenUrl: () -> Unit,
    onCheck: () -> Unit,
    onMarkRead: () -> Unit,
    onSetPaused: (Boolean) -> Unit,
    onSetNotify: (Boolean) -> Unit,
    onHistory: (String) -> Unit,
    notificationsAvailable: Boolean,
    errorContent: @Composable () -> Unit,
    onChooseShape: () -> Unit,
    listState: LazyListState,
    onNameMeasured: (Int) -> Unit,
    textRecovery: TextRecovery?,
    onSignIn: (() -> Unit)?,
    onVerify: () -> Unit,
) {
    val site = item.site
    val paused = !site.isSyncEnabled
    // A manual check can fail while automatic checks for this page are paused.
    val failing = !site.isSuccessful
    LazyColumn(
        Modifier.widthIn(max = 720.dp).fillMaxSize().testTag("page-details"),
        contentPadding = PaddingValues(bottom = 32.dp),
        state = listState,
    ) {
        item(key = "identity") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val iconInteractions = remember { MutableInteractionSource() }
                val iconMotion = rememberPageIconMotion(iconInteractions)
                Box(Modifier.clickable(interactionSource = iconInteractions, indication = null, role = Role.Button, onClickLabel = stringResource(Res.string.editor_icon_shape_title), onClick = onChooseShape).padding(8.dp)) {
                    PageAvatar(site.name(), site.id, modifier = iconMotion.modifier, size = if (failing) 40.dp else 88.dp, dimmed = paused, icon = site.avatarIcon(), iconShape = site.iconShape, colors = site.colors, selectionProgress = iconMotion.outlineProgress, selectionColor = if (iconMotion.focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    site.name(),
                    modifier = Modifier.testTag("page-name").onGloballyPositioned { onNameMeasured((it.positionInParent().y + it.size.height).roundToInt()) },
                    style = MaterialTheme.typography.headlineMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                Text(
                    site.url.displayPageAddress(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Row(
                    Modifier.padding(top = 12.dp).testTag("page-check-status"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val dot = when {
                        paused -> MaterialTheme.colorScheme.outline
                        failing -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.marks.healthy
                    }
                    if (item.isSyncing) LoadingIndicator(Modifier.size(16.dp)) else Box(Modifier.size(8.dp).background(dot, CircleShape))
                    Text(
                        when {
                            item.isSyncing -> stringResource(Res.string.home_row_checking)
                            paused -> stringResource(Res.string.detail_status_paused)
                            failing -> stringResource(Res.string.detail_status_failed, getRelativeTimeLabel(site.timestamp).replaceFirstChar { it.lowercase() })
                            site.timestamp <= 0 -> stringResource(Res.string.home_row_waiting)
                            schedule.enabled -> stringResource(Res.string.detail_status_checked, getRelativeTimeLabel(site.timestamp).replaceFirstChar { it.lowercase() }, cadence(schedule.intervalMinutes))
                            else -> stringResource(Res.string.detail_status_checked_manual, getRelativeTimeLabel(site.timestamp).replaceFirstChar { it.lowercase() })
                        },
                        style = MaterialTheme.typography.labelLarge,
                        color = if (failing && !paused) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (failing) {
                    Spacer(Modifier.height(12.dp))
                } else {
                    Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        HeroAction(Icons.Rounded.Refresh, stringResource(if (item.isSyncing) Res.string.home_row_checking else Res.string.home_check_now), onCheck, Modifier.weight(1f), enabled = !item.isSyncing, filled = true, busy = item.isSyncing)
                        if (paused) {
                            HeroAction(Icons.Rounded.PlayArrow, stringResource(Res.string.home_resume_checks), { onSetPaused(false) }, Modifier.weight(1f), filled = true)
                        } else if (monitoringCapabilities.turbo) {
                            val running = turbo.isActive && site.id in turbo.siteIds
                            HeroAction(Icons.Rounded.Bolt, stringResource(if (running) Res.string.detail_turbo_on else Res.string.turbo_mode), onTurbo, Modifier.weight(1f), filled = running)
                        }
                        HeroAction(Icons.AutoMirrored.Outlined.OpenInNew, stringResource(Res.string.detail_open_short), onOpenUrl, Modifier.weight(1f))
                    }
                }
                errorContent()
            }
        }
        if (failing) {
            item(key = "failure") {
                val failure = CheckFailure.fromCode(site.lastFailureCode)
                Column {
                    FailureCallout(
                        failure,
                        site.captureMode,
                        site.lastSuccessfulCheck,
                        site.failureCount,
                        item.isSyncing,
                        onCheck,
                        onOpenUrl,
                        onEdit,
                        onSchedule,
                        onSignIn,
                        onVerify.takeIf { onSignIn != null },
                    )
                    if (textRecovery != null && textMayWork(site.captureMode, failure, repeated = site.failureCount > 1)) TextRecoveryOffer(site.id, site.captureMode, failure, item.isSyncing, textRecovery)
                    com.bernaferrari.changedetection.diagnostics.DiagnosticsEntry(
                        site.id,
                        captureDetails = failure == CheckFailure.CAPTURE_INCOMPLETE,
                        onTryText = textRecovery?.takeIf { site.captureMode == CaptureMode.SCREENSHOT || site.captureMode == CaptureMode.DEFAULT }?.let { recovery -> { recovery.works() && recovery.switch() } },
                    )
                }
            }
        }
        item(key = "latest") {
            LatestChange(item, onCompare, onMarkRead)
        }
        if (versions.size > 1) {
            item(key = "calendar") { ChangeCalendar(versions) }
            item(key = "versions-h") {
                SectionHeader(
                    stringResource(Res.string.detail_versions),
                    count = versions.size,
                    actionLabel = stringResource(Res.string.detail_see_all),
                    onAction = { versions.firstOrNull()?.snapId?.let(onHistory) },
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            item(key = "versions") {
                ListGroup {
                    versions.take(4).forEachIndexed { index, snap ->
                        VersionRow(snap, versions.getOrNull(index + 1), latest = index == 0, showDivider = index > 0, onClick = { onCompare(snap.snapId) })
                    }
                }
            }
        }
        item(key = "watch-h") { SectionHeader(stringResource(Res.string.detail_how_watched), actionLabel = stringResource(Res.string.edit), onAction = onEdit, modifier = Modifier.padding(top = 8.dp)) }
        item(key = "watch") {
            ListGroup {
                GroupRow(
                    title = stringResource(Res.string.detail_what),
                    supporting = run {
                        // Picked parts apply to every mode, so the summary always says what is watched and what is ignored.
                        val ignored = site.textExcludeSelector.split(", ").count { it.isNotBlank() }
                        val method = when (site.captureMode) {
                            CaptureMode.DIRECT_TEXT -> Res.string.check_direct_text
                            CaptureMode.TEXT -> if (monitoringCapabilities.browserText) Res.string.check_browser_text else Res.string.check_direct_text
                            CaptureMode.DEFAULT -> Res.string.mode_default
                            CaptureMode.SCREENSHOT -> if (site.textIncludeSelector.isBlank()) Res.string.detail_what_page_screenshot else Res.string.mode_screenshot
                            CaptureMode.SOURCE -> Res.string.capture_mode_source
                            CaptureMode.HTML -> Res.string.capture_mode_html
                        }
                        listOfNotNull(
                            stringResource(method),
                            if (site.textIncludeSelector.isNotBlank()) stringResource(Res.string.detail_what_part) else null,
                            if (ignored > 0) {
                                pluralStringResource(
                                    Res.plurals.parts_ignored,
                                    ignored,
                                    ignored,
                                )
                            } else {
                                null
                            },
                        ).joinToString(" · ")
                    },
                    icon = if (site.captureMode == CaptureMode.SCREENSHOT) Icons.Outlined.Image else Icons.AutoMirrored.Outlined.TextSnippet,
                    onClick = onEdit,
                ) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline) }
                GroupRow(
                    title = stringResource(Res.string.detail_how_often),
                    supporting = if (schedule.enabled) cadence(schedule.intervalMinutes).replaceFirstChar { it.uppercase() } else stringResource(Res.string.settings_background_sync_disabled),
                    icon = Icons.Outlined.Schedule,
                    showDivider = true,
                    onClick = onSchedule,
                ) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline) }
                if (notificationsAvailable) {
                    GroupRow(
                        title = stringResource(Res.string.detail_notify),
                        supporting = if (site.isNotificationEnabled && !site.activeAlertRules().isEmpty) stringResource(Res.string.alert_rules_active) else null,
                        icon = Icons.Outlined.Notifications,
                        showDivider = true,
                        onClick = { onSetNotify(!site.isNotificationEnabled) },
                        role = Role.Switch,
                        checked = site.isNotificationEnabled,
                    ) { Switch(site.isNotificationEnabled, onCheckedChange = null, modifier = Modifier.clearAndSetSemantics { }) }
                }
                GroupRow(
                    title = stringResource(Res.string.detail_paused),
                    supporting = stringResource(Res.string.detail_paused_body),
                    icon = Icons.Outlined.PauseCircle,
                    showDivider = true,
                    onClick = { onSetPaused(!paused) },
                    role = Role.Switch,
                    checked = paused,
                ) { Switch(paused, onCheckedChange = null, modifier = Modifier.clearAndSetSemantics { }) }
            }
        }
    }
}

/** What went wrong, how long it has been going on, and the one thing most likely to fix it. */
@Composable
internal fun FailureCallout(
    failure: CheckFailure,
    mode: CaptureMode,
    lastSuccess: Long?,
    failedInARow: Int,
    checking: Boolean,
    onCheck: () -> Unit,
    onOpenUrl: () -> Unit,
    onEdit: () -> Unit,
    onSchedule: () -> Unit,
    onSignIn: (() -> Unit)?,
    onVerify: (() -> Unit)?,
) {
    val canChangeSchedule = monitoringCapabilities.execution != MonitoringExecution.Unavailable
    val verify = onVerify?.takeIf { failure == CheckFailure.BROWSER_VERIFICATION }
    val advice = when {
        verify != null -> stringResource(
            Res.string.detail_verify_in_app,
            stringResource(if (mode.requiresBrowserTextSwitch) Res.string.use_browser_text else Res.string.home_check_now),
        )

        failure == CheckFailure.LOGIN && onSignIn == null -> stringResource(Res.string.text_http_capability_note)

        else -> stringResource(failureAdvice(failure))
    }
    Callout(
        title = checkFailureTitle(failure.name),
        body = advice +
            (if (failure == CheckFailure.RATE_LIMITED && canChangeSchedule) "\n" + stringResource(Res.string.checks_own_schedule_note) else "") +
            (lastSuccess?.let { "\n" + stringResource(Res.string.detail_last_success, friendlyDateTime(it)) } ?: "") +
            // One failed check is an event; a run of them is a page that is no longer being watched.
            (if (failedInARow > 1) "\n" + stringResource(Res.string.detail_failed_in_a_row, failedInARow) else ""),
        icon = Icons.Outlined.ErrorOutline,
        iconTint = MaterialTheme.colorScheme.error,
        container = tileColor,
        modifier = Modifier.padding(bottom = 12.dp),
        actions = {
            if (verify != null) {
                Button(onClick = verify, enabled = !checking) {
                    Text(stringResource(if (checking) Res.string.home_row_checking else Res.string.detail_verify_action))
                }
                return@Callout
            }
            when (failure) {
                CheckFailure.REGION, CheckFailure.MULTIPLE_VISUAL_REGIONS, CheckFailure.CONTENT, CheckFailure.CONTENT_TOO_LARGE, CheckFailure.CAPTURE_UNAVAILABLE ->
                    Button(onClick = onEdit) { Text(stringResource(Res.string.detail_fix_settings)) }

                CheckFailure.RATE_LIMITED -> if (canChangeSchedule) {
                    Button(onClick = onSchedule) { Text(stringResource(Res.string.detail_how_often)) }
                }

                CheckFailure.LOGIN -> if (onSignIn != null) Button(onClick = onSignIn) { Text(stringResource(Res.string.detail_sign_in)) }

                else -> Button(onClick = onCheck, enabled = !checking) { Text(stringResource(if (checking) Res.string.home_row_checking else Res.string.retry)) }
            }
            // A refusal is often a wall for automated visits, not a missing sign-in, so signing in is offered, not urged.
            if (failure == CheckFailure.ACCESS_DENIED && onSignIn != null) OutlinedButton(onClick = onSignIn) { Text(stringResource(Res.string.detail_sign_in)) }
            OutlinedButton(onClick = onOpenUrl) { Text(stringResource(Res.string.open_in_browser)) }
        },
    )
}

private enum class RecoveryTrial { OFFER, LOOKING, WORKS, NONE }

/** Opening a direct watch must not load scripts or send a browser session on its own. */
@Composable
private fun TextRecoveryOffer(siteId: String, mode: CaptureMode, failure: CheckFailure, checking: Boolean, recovery: TextRecovery) {
    val direct = mode == CaptureMode.DIRECT_TEXT
    var trial by remember(
        siteId,
        mode,
        failure,
    ) { mutableStateOf(if (direct) RecoveryTrial.OFFER else RecoveryTrial.LOOKING) }
    var switching by remember(siteId) { mutableStateOf(false) }
    val current by rememberUpdatedState(recovery)
    val scope = rememberCoroutineScope()
    LaunchedEffect(siteId, mode, failure, checking, trial) {
        // A running check holds the page; a trial beside it would compete for the same browser.
        if (checking || trial != RecoveryTrial.LOOKING) return@LaunchedEffect
        trial = if (current.works()) RecoveryTrial.WORKS else RecoveryTrial.NONE
    }
    when (trial) {
        RecoveryTrial.OFFER -> Column(Modifier.padding(horizontal = 32.dp, vertical = 8.dp)) {
            Text(
                stringResource(Res.string.editor_text_body),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(enabled = !checking, onClick = { trial = RecoveryTrial.LOOKING }) {
                Text(
                    stringResource(Res.string.try_browser_text),
                )
            }
        }

        RecoveryTrial.LOOKING -> if (!checking) {
            Row(Modifier.padding(start = 36.dp, end = 24.dp, bottom = 12.dp).testTag("recovery-looking"), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Text(stringResource(Res.string.recovery_looking), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        RecoveryTrial.WORKS -> Callout(
            title = stringResource(Res.string.recovery_text_title),
            body = stringResource(Res.string.recovery_text_body),
            icon = Icons.AutoMirrored.Outlined.TextSnippet,
            iconTint = MaterialTheme.colorScheme.primary,
            container = tileColor,
            modifier = Modifier.padding(bottom = 12.dp).testTag("recovery-text"),
            actions = {
                Button(
                    enabled = !switching,
                    onClick = {
                        switching = true
                        scope.launch {
                            try {
                                current.switch()
                            } finally {
                                switching = false
                            }
                        }
                    },
                ) { Text(stringResource(if (mode == CaptureMode.DIRECT_TEXT) Res.string.use_browser_text else Res.string.recovery_text_switch)) }
            },
        )

        RecoveryTrial.NONE -> if (direct) {
            Text(
                stringResource(Res.string.browser_load_error_body),
                Modifier.padding(horizontal = 32.dp, vertical = 8.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

private fun failureAdvice(failure: CheckFailure) = when (failure) {
    CheckFailure.SERVER, CheckFailure.TIMEOUT -> Res.string.advice_temporary

    CheckFailure.BACKGROUND_RESTRICTED -> Res.string.check_failure_background_restricted_detail

    CheckFailure.TLS -> Res.string.check_failure_tls_detail

    CheckFailure.CONNECTION -> Res.string.advice_connection

    CheckFailure.LOGIN -> Res.string.advice_login

    CheckFailure.BROWSER_VERIFICATION -> Res.string.check_failure_browser_verification_detail

    CheckFailure.ACCESS_DENIED -> Res.string.advice_access_denied

    // "Usually temporary" would be false comfort: a page that never holds still fails the same way next time.
    CheckFailure.PAGE_UNSETTLED -> Res.string.check_failure_unsettled_detail

    CheckFailure.NOT_FOUND -> Res.string.advice_not_found

    CheckFailure.RATE_LIMITED -> Res.string.advice_rate

    CheckFailure.MULTIPLE_VISUAL_REGIONS -> Res.string.preview_single_visual_region

    CheckFailure.REGION -> Res.string.advice_region

    CheckFailure.CONTENT, CheckFailure.CONTENT_TOO_LARGE -> Res.string.advice_content

    CheckFailure.CAPTURE_INCOMPLETE -> Res.string.check_failure_capture_incomplete_detail

    CheckFailure.CAPTURE_UNAVAILABLE -> Res.string.advice_capture

    // The app knows these causes; say them instead of the catch-all.
    CheckFailure.STORAGE_FULL -> Res.string.check_failure_storage_full_detail

    CheckFailure.SAVED_CONTENT_UNAVAILABLE -> Res.string.check_failure_saved_content_unavailable_detail

    CheckFailure.SAVE_FAILED -> Res.string.check_failure_save_failed_detail

    else -> Res.string.advice_generic
}

@Composable
private fun LatestChange(item: SiteAndLastSnap, onCompare: (String) -> Unit, onMarkRead: () -> Unit) {
    val snap = item.snap
    val unread = !item.site.isRead && item.snapshotCount > 1
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        shape = MaterialTheme.shapes.extraLarge,
        color = tileColor,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when {
                snap == null -> {
                    Text(stringResource(Res.string.detail_no_version), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(Res.string.detail_first_check), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }

                item.snapshotCount <= 1 -> {
                    if (snap.isImageSnapshot()) {
                        com.bernaferrari.changedetection.ui.kit.CaptureTop(
                            snap.snapId,
                            Modifier.fillMaxWidth().height(180.dp).clip(MaterialTheme.shapes.large)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.large)
                                .clickable(onClickLabel = stringResource(Res.string.detail_view_saved)) { onCompare(snap.snapId) },
                        )
                    }
                    Text(stringResource(Res.string.detail_first_saved_title), style = MaterialTheme.typography.titleMedium)
                    Text(stringResource(Res.string.detail_first_saved_body, friendlyDateTime(snap.timestamp)), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { onCompare(snap.snapId) }) { Text(stringResource(Res.string.detail_view_saved)) }
                }

                else -> {
                    val preview = rememberLatestPreview(item.site.id, snap.snapId)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(Res.string.detail_latest_change), style = MaterialTheme.typography.titleMedium)
                            Text(friendlyDateTime(snap.timestamp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (unread) NewBadge(text = stringResource(Res.string.badge_new))
                    }
                    ChangePreviewBlock(preview)
                    val compareButton: @Composable (Modifier) -> Unit = { buttonModifier ->
                        Button(onClick = { onCompare(snap.snapId) }, modifier = buttonModifier.heightIn(min = 48.dp)) { Text(stringResource(Res.string.detail_compare_action)) }
                    }
                    DetailActions(
                        first = if (unread) {
                            { buttonModifier ->
                                FilledTonalButton(onClick = onMarkRead, modifier = buttonModifier.heightIn(min = 48.dp)) {
                                    Icon(Icons.Rounded.Check, null, Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(Res.string.mark_read_short))
                                }
                            }
                        } else {
                            compareButton
                        },
                        second = if (unread) compareButton else null,
                    )
                }
            }
        }
    }
}

/** Native expressive buttons keep primary actions distinct from idle secondary actions. */
@Composable
private fun HeroAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, filled: Boolean = false, busy: Boolean = false) {
    val content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterVertically)) {
            if (busy) LoadingIndicator(Modifier.size(24.dp), color = LocalContentColor.current) else Icon(icon, null, Modifier.size(24.dp))
            Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center, maxLines = 2)
        }
    }
    if (filled) {
        Button(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = 76.dp),
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
            content = content,
        )
    } else {
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier.heightIn(min = 76.dp),
            shapes = ButtonDefaults.shapes(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 12.dp),
            content = content,
        )
    }
}

/** Thirty squares, one per day; filled on days a new version was saved. */
@Composable
private fun ChangeCalendar(versions: List<Snap>) {
    val today = getCurrentTimeMillis().localDate()
    val start = today.minus(DatePeriod(days = 29))
    val changes = remember(versions, today) { versions.dropLast(1).filter { it.timestamp.localDate() in start..today } }
    val changedDays = remember(changes) { changes.mapTo(mutableSetOf()) { it.timestamp.localDate() } }
    // One active day is already explained by the versions list.
    if (changedDays.size < 2) return
    SectionHeader(
        stringResource(Res.string.detail_last_30),
        trailingText = pluralStringResource(
            Res.plurals.detail_changes_count,
            changes.size,
            changes.size,
        ),
    )
    val latestDay = versions.firstOrNull()?.timestamp?.localDate()
    val summary = stringResource(Res.string.detail_calendar_summary, pluralStringResource(Res.plurals.detail_changes_count, changes.size, changes.size), pluralStringResource(Res.plurals.detail_calendar_days, changedDays.size, changedDays.size))
    Surface(Modifier.fillMaxWidth().padding(horizontal = 16.dp).clearAndSetSemantics { contentDescription = summary }, shape = MaterialTheme.shapes.extraLarge, color = tileColor) {
        Column(Modifier.padding(20.dp)) {
            for (week in 0 until 2) {
                Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (i in 0 until 15) {
                        val day = today.minus(DatePeriod(days = 29 - (week * 15 + i)))
                        val changed = day in changedDays
                        Box(
                            Modifier.weight(1f).aspectRatio(1f).clip(if (changed) CircleShape else RoundedCornerShape(6.dp)).background(
                                when {
                                    changed && day == latestDay -> MaterialTheme.marks.highlight
                                    changed -> MaterialTheme.colorScheme.primary
                                    else -> MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ),
                        )
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(stringResource(Res.string.detail_30_days_ago), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(Res.string.today), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun VersionRow(snap: Snap, previous: Snap?, latest: Boolean, showDivider: Boolean, onClick: () -> Unit) {
    val preview = rememberPairPreview(previous?.snapId, snap.snapId)
    GroupRow(
        title = friendlyDateTime(snap.timestamp),
        supporting = previewLabel(preview),
        showDivider = showDivider,
        onClick = onClick,
    ) {
        if (latest) {
            com.bernaferrari.changedetection.ui.kit.StatusTag(stringResource(Res.string.detail_latest), strong = false)
        } else {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.outline)
        }
    }
}
