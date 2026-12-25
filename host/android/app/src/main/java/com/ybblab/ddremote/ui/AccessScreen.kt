// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ybblab.ddremote.InputDiagnostics
import com.ybblab.ddremote.R
import com.ybblab.ddremote.access.AccessController
import com.ybblab.ddremote.access.AccessMethod
import com.ybblab.ddremote.access.RootShell
import com.ybblab.ddremote.ui.icons.RemoteIcons
import com.ybblab.ddremote.ui.theme.AppIconSize
import com.ybblab.ddremote.ui.theme.AppShapes
import com.ybblab.ddremote.ui.theme.Ink
import com.ybblab.ddremote.ui.theme.StatusWarning
import com.ybblab.ddremote.adb.AirModePairingManager.PairingState
import com.ybblab.ddremote.adb.AirModePairingManager.PairingTrustState
import com.ybblab.ddremote.adb.AirPairingFailure
import com.ybblab.ddremote.adb.NetworkAdb
import com.ybblab.ddremote.adb.messageRes
import java.text.DateFormat
import java.util.Date

/**
 * How the engine gets the shell identity: the four ways as cards, then what the chosen way needs a step at a
 * time, in the order the phone needs it. Each step ticks itself off when the user comes back from the
 * system's pages, and the action at the foot of the page always does the step at hand. Shared by the guided
 * setup ([header] carries its progress) and Settings.
 */
@Composable
fun AccessContent(
    controller: AccessController,
    onPair: () -> Unit,
    onOpenPairingOptions: () -> Unit,
    onOpenWirelessDebugging: () -> Unit,
    onOpenNetwork: () -> Unit,
    onBack: (() -> Unit)?,
    title: String,
    doneLabel: String,
    onDone: () -> Unit,
    engineRunning: kotlinx.coroutines.flow.StateFlow<Boolean>,
    lastInputDenial: kotlinx.coroutines.flow.StateFlow<InputDiagnostics.Denial?>? = null,
    setupStep: Int? = null,
    header: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val state by controller.state.collectAsStateWithLifecycle()
    val method = state.method
    val checkingRoot = method == AccessMethod.ROOT && state.root == RootShell.State.CHECKING
    val networkCheck by controller.networkCheck.collectAsStateWithLifecycle()
    val network = method == AccessMethod.NETWORK
    val checkingNetwork = network && networkCheck.result == null
    if (network) LaunchedEffect(Unit) { controller.ensureNetworkAdbChecked() }
    val ready = if (network) networkCheck.result is NetworkAdb.Result.Ready else state.ready
    val inFlow = method == AccessMethod.WIRELESS && state.pairingState in setOf(
        PairingState.DISCOVERING, PairingState.AWAITING_CODE, PairingState.PAIRING, PairingState.CONNECTING,
    )
    var refresh by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) { refresh++; controller.refresh() }
        }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
    val notifications = remember(refresh) {
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }
    val developer = remember(refresh) { isDeveloperOptionsEnabled(context) }
    val batteryUnrestricted = remember(refresh) { isBatteryUnrestricted(context) }
    var showBatteryWarning by rememberSaveable { mutableStateOf(false) }
    if (showBatteryWarning && !batteryUnrestricted) {
        BatteryRestrictionDialog { showBatteryWarning = false }
    }
    val shizuku = state.shizuku
    val reconnectWireless = method == AccessMethod.WIRELESS && state.trust == PairingTrustState.PAIRED && !ready
    val wirelessOff = state.pairingFailure == AirPairingFailure.WIRELESS_DEBUGGING_OFF
    val steps = when (method) {
        AccessMethod.NETWORK -> {
            val result = networkCheck.result
            val auth = result as? NetworkAdb.Result.NeedsAuthorization
            val action = when {
                checkingNetwork -> R.string.network_adb_searching
                auth != null -> R.string.action_authorize
                else -> R.string.network_adb_connection_settings
            }
            listOf(Step(R.string.network_adb_setup_step, networkAdbProblem(result) ?: R.string.access_network_desc, action, done = ready) {
                if (auth != null) controller.checkNetworkAdb(auth.port, authorize = true) else onOpenNetwork()
            })
        }
        AccessMethod.ROOT -> listOf(
            Step(R.string.setup_step_root_title, R.string.setup_step_root_desc, rootAction(state.root), done = ready) {
                controller.authorizeRoot()
            },
        )
        AccessMethod.SHIZUKU -> listOf(
            Step(
                R.string.setup_step_shizuku_run_title, R.string.setup_step_shizuku_run_desc,
                if (!shizuku.installed && !shizuku.running) R.string.action_get_shizuku else R.string.action_open_shizuku,
                done = ready || (shizuku.running && shizuku.supportedVersion && shizuku.usableIdentity),
            ) {
                if (!shizuku.installed && !shizuku.running) controller.access.shizuku.openDownload()
                else controller.access.shizuku.openManager()
            },
            Step(
                R.string.setup_step_shizuku_auth_title, R.string.setup_step_shizuku_auth_desc,
                if (shizuku.permissionBlocked) R.string.action_open_shizuku else R.string.action_authorize, done = ready,
            ) {
                if (shizuku.permissionBlocked) controller.access.shizuku.openManager() else controller.authorizeShizuku()
            },
        )
        AccessMethod.WIRELESS -> listOf(
            Step(R.string.setup_step_developer_title, R.string.setup_step_developer_desc, R.string.setup_step_developer_action,
                done = developer || ready) { openAboutPhone(context) },
            if (reconnectWireless) Step(
                R.string.access_wireless, R.string.wireless_reconnect_desc,
                if (wirelessOff) R.string.action_open_wireless_debugging else R.string.ui_retry,
                done = false,
            ) {
                if (wirelessOff) onOpenWirelessDebugging() else controller.refresh()
            } else Step(
                R.string.setup_step_pair_title, R.string.setup_step_pair_desc,
                when {
                    setupStep != null -> R.string.ui_setup_begin_wireless
                    inFlow -> R.string.action_open_wireless_debugging
                    !notifications -> R.string.action_allow_pairing_notifications
                    else -> R.string.action_start_pairing
                }, done = ready,
            ) {
                if (setupStep != null) onOpenPairingOptions() else if (inFlow) onOpenWirelessDebugging() else onPair()
            },
        )
    }
    // The steps always follow the way chosen on this page. An engine already running (started another way, or from a
    // computer over USB) lets the owner go on without them, but never hides them: switching ways must stay possible.
    val engine by engineRunning.collectAsStateWithLifecycle()
    val current = steps.indexOfFirst { !it.done }
    var opened by rememberSaveable { mutableStateOf<Int?>(null) }
    val expanded = opened?.takeIf { it < steps.size } ?: current
    var comparing by rememberSaveable { mutableStateOf(false) }
    if (comparing) MethodComparison(onClose = { comparing = false })
    val inSettings = title.isNotEmpty()
    val inSetup = setupStep != null
    val inputDenial = lastInputDenial?.collectAsStateWithLifecycle()?.value

    val checking = checkingRoot || checkingNetwork || (reconnectWireless && state.pairingState == PairingState.CONNECTING)
    SubScreen(
        title, onBack = onBack,
        setupStep = setupStep,
        actions = {
            IconButton(onClick = { comparing = true }) {
                Icon(RemoteIcons.Info, stringResource(R.string.setup_method_compare), modifier = Modifier.size(AppIconSize.Bar))
            }
        },
        bottomBar = {
            val primaryLabel = if (current < 0) doneLabel else stringResource(steps[current].action)
            val primaryClick: () -> Unit = if (current < 0) onDone else ({ opened = null; steps[current].run() })
            val skipText = if (current >= 0 && engine) {
                stringResource(if (inSettings) R.string.ui_access_keep_current else R.string.ui_setup_access_already_running)
            } else null
            if (inSetup) {
                SetupBottomBar(
                    primaryText = primaryLabel,
                    busy = current >= 0 && checking,
                    onPrimary = primaryClick,
                    secondaryText = skipText,
                    onSecondary = if (skipText != null) onDone else null,
                )
            } else {
                Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
                    BottomAction(primaryLabel, busy = current >= 0 && checking, includeNavPadding = false, onClick = primaryClick)
                    if (skipText != null) Box(Modifier.fillMaxWidth().padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
                        ActionText(skipText, color = Ink.secondary, onClick = onDone)
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (inSetup) SETUP_PADDING else 16.dp, vertical = if (inSetup) SETUP_TOP_PADDING else 8.dp),
        ) {
            header()
            if (inSettings && inputDenial != null) {
                InputDenialNotice(inputDenial) { openDeveloperOptions(context) }
                Spacer(Modifier.height(16.dp))
            }
            if (inSetup) SetupGroupTitle(stringResource(R.string.ui_access_method_group))
            // In the guided setup the recommended way comes first and the three for people who already use those
            // tools stay folded away; in Settings all four are listed with clean leading dots.
            var showOthers by rememberSaveable { mutableStateOf(inSettings || method != AccessMethod.WIRELESS) }
            Card {
                Column(Modifier.selectableGroup().animateContentSize()) {
                    val shown = AccessMethod.entries.filter { it == AccessMethod.WIRELESS || showOthers || it == method }
                    shown.forEachIndexed { i, m ->
                        if (i > 0) InsetDivider(46.dp)
                        val choose = {
                            opened = null
                            controller.selectAccess(m)
                            if (inSetup && m == AccessMethod.WIRELESS) onOpenPairingOptions()
                        }
                        if (inSetup && m == AccessMethod.WIRELESS) {
                            SetupOption(accessName(m), stringResource(R.string.ui_setup_wireless_hint),
                                RemoteIcons.Network, onClick = choose, status = stringResource(R.string.setup_recommended))
                        } else {
                            MethodRow(
                                method = m,
                                selected = m == method,
                                ready = m == method && ready,
                                checking = m == method && checking,
                                onboarding = inSetup,
                                onSelect = choose,
                            )
                        }
                    }
                    if (!showOthers) {
                        InsetDivider(46.dp)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable { showOthers = true }
                                .heightIn(min = 56.dp)
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (inSetup) SetupIcon(RemoteIcons.Sliders)
                            else Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
                                Icon(RemoteIcons.MoreHorizontal, null, Modifier.size(14.dp), tint = Ink.tertiary)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    stringResource(if (inSetup) R.string.ui_setup_access_other else R.string.ui_access_others),
                                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = if (inSetup) SETUP_LABEL_SIZE else 14.sp),
                                    fontWeight = FontWeight.Medium,
                                    color = Ink.primary,
                                )
                                Text(
                                    stringResource(if (inSetup) R.string.ui_setup_access_other_desc else R.string.ui_access_others_desc),
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = if (inSetup) 12.sp else 12.5.sp, lineHeight = 17.sp),
                                    color = Ink.secondary,
                                    modifier = Modifier.padding(top = 2.dp),
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Icon(RemoteIcons.ChevronDown, null, Modifier.size(16.dp), tint = Ink.tertiary)
                        }
                    }
                }
            }
            if (method == AccessMethod.NETWORK) {
                if (inSetup) SetupFooter(stringResource(R.string.ui_access_network_warning), warning = true)
                else GroupFooter(stringResource(R.string.ui_access_network_warning), warning = true)
            } else if (!inSettings && method != AccessMethod.WIRELESS) {
                SetupFooter(stringResource(R.string.ui_access_change_later))
            }
            val stepsTitle = if (current < 0) stringResource(R.string.ui_access_ready)
            else stringResource(R.string.ui_access_steps, accessName(method), steps.count { it.done }, steps.size)
            if (inSetup && method == AccessMethod.WIRELESS) {
                if (!ready) {
                    SetupGroupTitle(stringResource(R.string.ui_setup_wireless_prepare), Modifier.padding(top = 24.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        NumberedLine(1, stringResource(R.string.ui_setup_wireless_developer))
                        NumberedLine(2, stringResource(R.string.ui_setup_wireless_enable))
                    }
                }
                Spacer(Modifier.height(16.dp))
                return@Column
            }
            if (inSetup) SetupGroupTitle(stepsTitle, Modifier.padding(top = 24.dp))
            else GroupTitle(stepsTitle, Modifier.padding(top = 22.dp))
            Card {
                Column(Modifier.animateContentSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    steps.forEachIndexed { i, step ->
                        StepItem(
                            index = i, step = step,
                            status = when { step.done -> StepStatus.DONE; i == current -> StepStatus.CURRENT; else -> StepStatus.LATER },
                            expanded = i == expanded, previousDone = i > 0 && steps[i - 1].done, last = i == steps.lastIndex,
                            onToggle = { opened = if (expanded == i) -1 else i },
                        ) {
                            if (i == steps.lastIndex && !ready) PairingProgress(state.pairingState, inFlow, onCancel = controller::cancelPairing)
                            if (method == AccessMethod.ROOT) rootError(state.root)?.let { Warning(stringResource(it)) }
                            if (!ready && method == AccessMethod.SHIZUKU && i == current &&
                                (state.problem == AccessController.Problem.SHIZUKU ||
                                    (i == 0 && shizuku.running && (!shizuku.supportedVersion || !shizuku.usableIdentity)) ||
                                    (i == 1 && shizuku.permissionBlocked))
                            ) Warning(stringResource(R.string.error_shizuku))
                            if (i == steps.lastIndex && method == AccessMethod.WIRELESS) state.pairingFailure?.let { Warning(stringResource(it.messageRes())) }
                            if (i == steps.lastIndex && method == AccessMethod.WIRELESS && !ready && !reconnectWireless) PairInputChoice(onOpenPairingOptions)
                        }
                    }
                }
            }
            if (inSettings) {
                if (method != AccessMethod.ROOT) {
                    GroupFooter(stringResource(R.string.ui_access_input_hint))
                }
                GroupTitle(stringResource(R.string.ui_battery_group), Modifier.padding(top = 24.dp))
                Card {
                    ListRow(
                        title = stringResource(R.string.ui_battery_title),
                        subtitle = stringResource(R.string.ui_battery_desc),
                        leading = { IconTile(RemoteIcons.Battery) },
                        onClick = {
                            if (batteryUnrestricted) openBatterySettings(context)
                            else showBatteryWarning = true
                        },
                    ) {
                        StatusPill(
                            text = stringResource(if (batteryUnrestricted) R.string.ui_battery_ok else R.string.ui_battery_restricted),
                            color = if (batteryUnrestricted) Ink.live else StatusWarning,
                        )
                        Chevron()
                    }
                }
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun InputDenialNotice(denial: InputDiagnostics.Denial, onOpenDeveloperOptions: () -> Unit) {
    val timeText = remember(denial.atMs) {
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(denial.atMs))
    }
    val screenText = stringResource(
        if (denial.screenInteractive) R.string.ui_access_input_screen_on else R.string.ui_access_input_screen_off,
    )
    Card {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(RemoteIcons.Warning, null, tint = StatusWarning, modifier = Modifier.size(22.dp))
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    stringResource(R.string.ui_access_input_denied_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = Ink.primary,
                )
                Text(
                    stringResource(R.string.ui_access_input_denied_meta, timeText, screenText),
                    style = MaterialTheme.typography.labelMedium,
                    color = StatusWarning,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    stringResource(R.string.ui_access_input_denied_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = Ink.secondary,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Box(Modifier.padding(top = 10.dp)) {
                    PillButton(stringResource(R.string.ui_open_developer_options), onClick = onOpenDeveloperOptions)
                }
            }
        }
    }
}

@Composable
private fun Warning(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = StatusWarning, modifier = Modifier.padding(top = 8.dp))
}

/**
 * Where to type the system's pairing code: the notification (the usual way), or, when the notification can't take
 * it, a split screen or a Quick Settings tile. Choosing one says what to do and opens it.
 */
@Composable
private fun PairInputChoice(onOpenOtherWays: () -> Unit) {
    var where by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.padding(top = 14.dp)) {
        Text(stringResource(R.string.ui_pair_where), style = MaterialTheme.typography.labelMedium, color = Ink.secondary)
        Segmented(
            listOf(stringResource(R.string.ui_pair_where_notification), stringResource(R.string.ui_pair_where_split),
                stringResource(R.string.ui_pair_where_tile)),
            where, { where = it }, Modifier.padding(top = 8.dp),
        )
        Row(Modifier.fillMaxWidth().padding(top = 10.dp).background(MaterialTheme.colorScheme.background, AppShapes.Control).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(when (where) { 0 -> RemoteIcons.Notifications; 1 -> RemoteIcons.SplitScreen; else -> RemoteIcons.Tiles }, null,
                tint = Ink.primary, modifier = Modifier.size(18.dp))
            Text(stringResource(when (where) { 0 -> R.string.ui_pair_where_notification_how; 1 -> R.string.ui_pair_where_split_how
                else -> R.string.ui_pair_where_tile_how }), style = MaterialTheme.typography.bodySmall, color = Ink.primary,
                modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
            if (where != 0) PillButton(stringResource(R.string.ui_pair_where_open), onClick = onOpenOtherWays)
        }
    }
}

private class Step(val title: Int, val desc: Int, val action: Int, val done: Boolean, val run: () -> Unit)

private enum class StepStatus { DONE, CURRENT, LATER }

/** One way to get the permission. A quiet dot leads every row: hollow when unselected, solid ink when chosen, green once ready. */
@Composable
private fun MethodRow(
    method: AccessMethod,
    selected: Boolean,
    ready: Boolean,
    checking: Boolean,
    onboarding: Boolean,
    onSelect: () -> Unit,
) {
    val hint = when (method) {
        AccessMethod.WIRELESS -> R.string.access_wireless_hint
        AccessMethod.NETWORK -> R.string.access_network_hint
        AccessMethod.ROOT -> R.string.ui_access_root_hint
        AccessMethod.SHIZUKU -> R.string.access_shizuku_hint
    }
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) {
            when {
                selected && checking -> CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.6.dp, color = Ink.primary)
                selected -> StateDot(if (ready) Ink.live else Ink.primary, size = 8.dp)
                else -> Box(Modifier.size(8.dp).border(1.3.dp, Ink.tertiary, CircleShape))
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    accessName(method),
                    style = MaterialTheme.typography.bodyLarge.copy(fontSize = if (onboarding) SETUP_LABEL_SIZE else 14.5.sp),
                    color = Ink.primary,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                )
                if (method == AccessMethod.WIRELESS) Text(
                    stringResource(R.string.setup_recommended),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = Ink.secondary,
                    modifier = Modifier
                        .padding(start = 8.dp)
                        .background(Ink.fill, CircleShape)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                )
            }
            Text(
                stringResource(hint),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = if (onboarding) 12.sp else 12.5.sp, lineHeight = 17.sp),
                color = Ink.secondary,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** What each way does in full, kept off the page until asked for. */
@Composable
private fun MethodComparison(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.action_done)) } },
        title = { Text(stringResource(R.string.setup_method_compare), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                AccessMethod.entries.forEach { m ->
                    Column {
                        Text(accessName(m), style = MaterialTheme.typography.titleMedium, color = Ink.primary)
                        Text(accessDescription(m), style = MaterialTheme.typography.bodySmall, color = Ink.secondary,
                            modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        },
    )
}

/** One step on a line: a numbered dot (a check once done), joined to the next by a rule. Only the open step says what to do. */
@Composable
private fun StepItem(
    index: Int, step: Step, status: StepStatus, expanded: Boolean, previousDone: Boolean, last: Boolean,
    onToggle: () -> Unit, extra: @Composable () -> Unit,
) {
    val ink = MaterialTheme.colorScheme.onSurface
    val doneLine = ink.copy(alpha = 0.25f)
    val lineAbove = if (previousDone) doneLine else Ink.track
    val lineBelow = if (status == StepStatus.DONE) doneLine else Ink.track
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(AppShapes.Control).clickable(onClick = onToggle).padding(horizontal = 4.dp)) {
        Column(Modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(1.5.dp).height(8.dp).background(if (index == 0) Color.Transparent else lineAbove))
            Box(Modifier.size(24.dp).background(if (status == StepStatus.CURRENT) ink else Ink.fill, CircleShape), contentAlignment = Alignment.Center) {
                when (status) {
                    StepStatus.DONE -> Icon(RemoteIcons.Check, null, tint = ink, modifier = Modifier.size(13.dp))
                    StepStatus.CURRENT -> Text((index + 1).toString(), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.surface)
                    StepStatus.LATER -> Text((index + 1).toString(), style = MaterialTheme.typography.labelMedium, color = Ink.tertiary)
                }
            }
            if (!last) Box(Modifier.width(1.5.dp).weight(1f).background(lineBelow))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(top = 10.dp, bottom = if (last) 8.dp else 14.dp)) {
            Text(stringResource(step.title),
                style = if (status == StepStatus.CURRENT) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
                color = if (status == StepStatus.CURRENT) Ink.primary else Ink.secondary)
            if (expanded) {
                Text(stringResource(step.desc), style = MaterialTheme.typography.bodySmall, color = Ink.secondary, modifier = Modifier.padding(top = 4.dp))
                extra()
            }
        }
    }
}

/** While pairing runs: what to do now on the system's page, and a way to stop. */
@Composable
private fun PairingProgress(pairing: PairingState, inFlow: Boolean, onCancel: () -> Unit) {
    if (!inFlow) return
    val text = when (pairing) {
        PairingState.PAIRING -> R.string.pairing_in_progress
        PairingState.CONNECTING -> R.string.pairing_connecting
        else -> R.string.pairing_hint
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp).background(Ink.fill, AppShapes.Control).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (pairing == PairingState.AWAITING_CODE) Icon(RemoteIcons.Notifications, null, tint = Ink.primary, modifier = Modifier.size(16.dp))
        else CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Ink.secondary)
        Text(stringResource(text), style = MaterialTheme.typography.bodySmall, color = Ink.primary, modifier = Modifier.weight(1f))
        if (pairing == PairingState.DISCOVERING || pairing == PairingState.AWAITING_CODE) Text(
            stringResource(R.string.action_cancel), style = MaterialTheme.typography.labelLarge, color = Ink.secondary,
            modifier = Modifier.clip(CircleShape).clickable(onClick = onCancel).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

internal fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        )
    }
}

internal fun isBatteryUnrestricted(context: Context): Boolean =
    context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

@Composable
internal fun BatteryRestrictionDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var settingsUnavailable by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ui_battery_warning_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Text(
                stringResource(if (settingsUnavailable) R.string.ui_battery_manual else R.string.ui_battery_warning),
                style = MaterialTheme.typography.bodyMedium,
            )
        },
        confirmButton = {
            TextButton(onClick = {
                if (settingsUnavailable || openBatterySettings(context, appFirst = true)) onDismiss()
                else settingsUnavailable = true
            }) {
                Text(stringResource(if (settingsUnavailable) R.string.action_done else R.string.ui_open_settings))
            }
        },
        dismissButton = {
            if (!settingsUnavailable) TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.ui_battery_later))
            }
        },
    )
}

private fun openBatterySettings(context: Context, appFirst: Boolean = false): Boolean {
    val appDetails = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
    val batteryList = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    val destinations = if (appFirst) listOf(appDetails, batteryList) else listOf(batteryList, appDetails)
    return destinations.any { intent ->
        runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        }.isSuccess
    }
}
