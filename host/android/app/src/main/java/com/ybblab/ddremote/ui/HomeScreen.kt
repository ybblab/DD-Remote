// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.ui

import android.Manifest
import android.app.KeyguardManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ybblab.ddremote.NotificationGate
import com.ybblab.ddremote.R
import com.ybblab.ddremote.RemoteApp
import com.ybblab.ddremote.RemoteService
import com.ybblab.ddremote.Sessions
import com.ybblab.ddremote.access.AccessMethod
import com.ybblab.ddremote.adb.messageRes
import com.ybblab.ddremote.tailnet.TailnetState
import com.ybblab.ddremote.tailnet.TailcatInvitations
import com.ybblab.ddremote.ui.icons.RemoteIcons
import com.ybblab.ddremote.ui.theme.AppShapes
import com.ybblab.ddremote.ui.theme.Ink
import com.ybblab.ddremote.ui.theme.LiveBorder
import com.ybblab.ddremote.ui.theme.LiveEnd
import com.ybblab.ddremote.ui.theme.LiveGlow
import com.ybblab.ddremote.ui.theme.LiveGlowBlue
import com.ybblab.ddremote.ui.theme.LiveStart
import com.ybblab.ddremote.ui.theme.StatusWarning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Home screen after setup: an explicit owner-controlled master switch with live runtime duration,
 * instant viewer controls, quick access to pairing & timeline logs, and trusted devices.
 */
@Composable
fun HomeScreen(app: RemoteApp, onOpenSettings: () -> Unit, onAddDevice: () -> Unit, onOpenDevices: () -> Unit,
               onOpenDevice: (String) -> Unit, onOpenLog: () -> Unit, onOpenAccess: () -> Unit, onOpenPassword: () -> Unit,
               batteryUnrestricted: Boolean = true, onFixBattery: () -> Unit = {}) {
    val context = LocalContext.current
    val snapshot by app.sessions.snapshot.collectAsStateWithLifecycle()
    val remoteEnabled by app.sessions.enabled.collectAsStateWithLifecycle()
    val tailnet by app.tailnet.state.collectAsStateWithLifecycle()
    val starting by app.sessions.starting.collectAsStateWithLifecycle()
    val access by app.accessController.state.collectAsStateWithLifecycle()
    val trustVersion by app.trust.version.collectAsStateWithLifecycle()
    val logVersion by app.connectionLog.version.collectAsStateWithLifecycle()
    val problem by app.sessions.problem.collectAsStateWithLifecycle()
    val running = remoteEnabled && snapshot.state == RemoteService.State.RUNNING && snapshot.engineReady
    val online = rememberOnline()
    val devices = remember(trustVersion, snapshot.viewers.size) { app.trust.listDevices() }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        app.sessions.retry()
    }

    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(running, snapshot.startedAtMs) {
        if (running && snapshot.startedAtMs > 0L) {
            while (true) {
                nowMs = System.currentTimeMillis()
                delay(1_000L)
            }
        }
    }
    val elapsedMs = if (running && snapshot.startedAtMs > 0L) (nowMs - snapshot.startedAtMs).coerceAtLeast(0L) else 0L

    val toggleRemote: (Boolean) -> Unit = { on ->
        app.sessions.setEnabled(on)
        if (on && NotificationGate.needsPermission(context)) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    val fixNotifications: () -> Unit = {
        if (NotificationGate.needsPermission(context)) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        else runCatching { context.startActivity(NotificationGate.settingsIntent(context)) }
    }

    val zone = java.time.ZoneId.systemDefault()
    val today = java.time.LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
    val todayUses by produceState(0, today, logVersion) {
        value = withContext(Dispatchers.IO) { runCatching { app.connectionLog.useCountSince(today) }.getOrDefault(0) }
    }
    val name = phoneName(context, tailnet)
    val locked by app.lock.isSet.collectAsStateWithLifecycle()

    androidx.compose.material3.Scaffold(containerColor = MaterialTheme.colorScheme.background) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge,
                    color = Ink.primary, modifier = Modifier.weight(1f))
                Surface(
                    onClick = onOpenSettings,
                    shape = CircleShape,
                    color = Ink.fill,
                    modifier = Modifier.size(34.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(RemoteIcons.Sliders, stringResource(R.string.ui_settings), tint = Ink.primary, modifier = Modifier.size(16.dp))
                    }
                }
            }

            when {
                !locked -> Card {
                    SettingRow(RemoteIcons.Lock, stringResource(R.string.ui_password_new_title), onClick = onOpenPassword) { Chevron() }
                    Box(Modifier.padding(bottom = 12.dp)) { GroupFooter(stringResource(R.string.ui_password_required_home)) }
                }
                !remoteEnabled -> OffCard(
                    name = name,
                    onTurnOn = { toggleRemote(true) },
                    onCopyName = { copy(context, name, R.string.ui_copied) },
                )
                running -> LiveCard(
                    viewers = snapshot.viewers.map { viewer ->
                        val device = devices.firstOrNull { it.id == viewer.deviceId }
                        LiveViewer(device?.let { deviceLabel(it.name, it.model) } ?: viewer.name, deviceIcon(device?.platform.orEmpty()),
                            viewer.app, viewer.appPackage,
                            onOpen = { onOpenDevice(viewer.deviceId) }, onDisconnect = { app.sessions.disconnect(viewer.session) })
                    },
                    elapsedMs = elapsedMs,
                    online = online,
                    name = name,
                    model = Build.MODEL,
                    onTurnOff = { toggleRemote(false) },
                    onCopyName = { copy(context, name, R.string.ui_copied) },
                )
                else -> StatusCard(
                    pending = when {
                        problem == Sessions.StartProblem.NOTIFICATIONS -> Pending.NOTIFICATIONS
                        problem == Sessions.StartProblem.WIRELESS_OFF -> Pending.WIRELESS_OFF
                        problem == Sessions.StartProblem.WIFI_REQUIRED -> Pending.WIFI_REQUIRED
                        problem == Sessions.StartProblem.NEEDS_ACCESS -> Pending.NEEDS_ACCESS
                        problem == null && !starting && !access.ready && !snapshot.engineReady -> Pending.NEEDS_ACCESS
                        problem != null -> Pending.FAILED
                        else -> Pending.STARTING
                    },
                    detail = when {
                        problem == Sessions.StartProblem.SHIZUKU_SERVICE -> R.string.error_shizuku_service
                        problem == Sessions.StartProblem.SHIZUKU_SHELL -> R.string.error_shizuku_shell
                        problem != null && problem != Sessions.StartProblem.NEEDS_ACCESS -> null
                        access.method == AccessMethod.ROOT -> rootError(access.root)
                        access.method == AccessMethod.WIRELESS -> access.pairingFailure?.messageRes()
                        access.method == AccessMethod.SHIZUKU && !access.ready -> R.string.error_shizuku
                        else -> null
                    },
                    name = name,
                    onTurnOff = { toggleRemote(false) },
                    onOpenAccess = onOpenAccess,
                    onRetry = app.sessions::retry,
                    onFixNotifications = fixNotifications,
                    onCopyName = { copy(context, name, R.string.ui_copied) },
                )
            }

            if (locked && remoteEnabled && !batteryUnrestricted) {
                Card(Modifier.padding(top = 10.dp)) {
                    ListRow(
                        title = stringResource(R.string.ui_battery_warning_title),
                        subtitle = stringResource(R.string.ui_battery_desc),
                        leading = { IconTile(RemoteIcons.Battery) },
                        onClick = onFixBattery,
                    ) {
                        StatusPill(stringResource(R.string.ui_battery_restricted), StatusWarning)
                        Chevron()
                    }
                }
            }

            // Two everyday doors, side by side: matched height, compact icon tile, title and optional today's count.
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                QuickTile(RemoteIcons.Add, stringResource(R.string.ui_add_device), null, Modifier.weight(1f).fillMaxHeight(), onAddDevice)
                QuickTile(RemoteIcons.History, stringResource(R.string.ui_log_title),
                    if (todayUses > 0) stringResource(R.string.ui_log_today, todayUses) else null, Modifier.weight(1f).fillMaxHeight(), onOpenLog)
            }

            if (devices.isNotEmpty()) {
                GroupTitle(stringResource(R.string.ui_home_devices), Modifier.padding(top = 24.dp)) {
                    if (devices.size > HOME_DEVICES) ActionText(stringResource(R.string.ui_devices_all, devices.size), onClick = onOpenDevices)
                }
                Card {
                    devices.take(HOME_DEVICES).forEachIndexed { i, device ->
                        if (i > 0) InsetDivider()
                        val active = snapshot.viewers.any { it.deviceId == device.id }
                        ListRow(
                            title = deviceLabel(device.name, device.model),
                            subtitle = if (active) stringResource(R.string.ui_in_use_now) else lastSeen(device.lastSeenAtMs),
                            subtitleColor = if (active) Ink.live else Ink.secondary,
                            leading = { IconTile(deviceIcon(device.platform)) },
                            onClick = { onOpenDevice(device.id) },
                        ) {
                            Chevron()
                        }
                    }
                }
            }
            Spacer(Modifier.padding(bottom = 32.dp))
        }
    }
}

private const val HOME_DEVICES = 4

private class LiveViewer(val name: String, val icon: ImageVector, val app: String?, val appPackage: String?,
                         val onOpen: () -> Unit, val onDisconnect: () -> Unit)

private fun formatElapsedTimer(ms: Long): String {
    val total = (ms / 1_000L).coerceAtLeast(0L)
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return "%02d:%02d:%02d".format(h, m, s)
}

/** Remote is explicitly turned off: zero open ports, zero background tunnel, calm neutral state card. */
@Composable
private fun OffCard(name: String, onTurnOn: () -> Unit, onCopyName: () -> Unit) {
    Card(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                StatusPill(stringResource(R.string.ui_remote_off_badge), Ink.secondary, showDot = false)
                Spacer(Modifier.weight(1f))
                RemoteSwitch(checked = false, onCheckedChange = { if (it) onTurnOn() })
            }
            Text(
                stringResource(R.string.ui_remote_off_title),
                style = MaterialTheme.typography.titleLarge,
                color = Ink.primary,
                modifier = Modifier.padding(top = 16.dp),
            )
            Text(
                stringResource(R.string.ui_remote_off_desc),
                style = MaterialTheme.typography.bodySmall,
                color = Ink.secondary,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(
                Modifier.padding(top = 12.dp).clip(AppShapes.Small).clickable(onClick = onCopyName).padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    name,
                    style = MaterialTheme.typography.labelMedium,
                    color = Ink.tertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(5.dp))
                Icon(RemoteIcons.Lock, stringResource(R.string.ui_password_on_home), tint = Ink.tertiary, modifier = Modifier.size(12.dp))
            }
    }
}

/**
 * Remote is on: a light, airy ambient card with emerald-sky luminance, live elapsed session duration,
 * explicit master switch, and active viewer controls.
 */
@Composable
private fun LiveCard(
    viewers: List<LiveViewer>,
    elapsedMs: Long,
    online: Boolean,
    name: String,
    model: String,
    onTurnOff: () -> Unit,
    onCopyName: () -> Unit,
) {
    val offline = !online && viewers.isEmpty()
    val brush = Brush.linearGradient(listOf(LiveStart, LiveEnd))
    val border = LiveBorder
    val glowPrimary = LiveGlow
    val glowSecondary = LiveGlowBlue
    val line = MaterialTheme.colorScheme.outlineVariant
    val pillTint = if (offline) StatusWarning else Ink.live
    val pillBg = if (offline) StatusWarning.copy(alpha = 0.12f) else Ink.liveSoft

    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .then(
                Modifier.shadow(
                    elevation = 2.dp,
                    shape = AppShapes.Card,
                    ambientColor = Color(0x14101828),
                    spotColor = Color(0x12101828),
                )
            )
            .clip(AppShapes.Card)
            .background(brush)
            .border(0.5.dp, border, AppShapes.Card)
            .drawBehind {
                drawCircle(
                    Brush.radialGradient(listOf(glowPrimary, Color.Transparent), center = Offset(size.width * 0.92f, 0f), radius = size.width * 0.72f),
                    radius = size.width * 0.72f,
                    center = Offset(size.width * 0.92f, 0f),
                )
                drawCircle(
                    Brush.radialGradient(listOf(glowSecondary, Color.Transparent), center = Offset(size.width * 0.2f, size.height), radius = size.width * 0.65f),
                    radius = size.width * 0.65f,
                    center = Offset(size.width * 0.2f, size.height),
                )
            }
    ) {
        Column {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    StatusPill(
                        text = stringResource(if (offline) R.string.ui_live_offline else R.string.ui_live_badge),
                        color = pillTint,
                        background = pillBg,
                        pulsing = !offline,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(R.string.ui_running_for, formatElapsedTimer(elapsedMs)),
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                        color = Ink.secondary,
                        maxLines = 1,
                    )
                    Spacer(Modifier.weight(1f))
                    RemoteSwitch(checked = true, onCheckedChange = { if (!it) onTurnOff() })
                }

                Text(
                    when {
                        offline -> stringResource(R.string.ui_live_offline)
                        viewers.isEmpty() -> stringResource(R.string.ui_live_waiting)
                        viewers.size == 1 -> stringResource(R.string.ui_live_one, viewers[0].name)
                        else -> stringResource(R.string.ui_live_many, viewers.size)
                    },
                    style = MaterialTheme.typography.titleLarge,
                    color = Ink.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 16.dp),
                )
                if (offline) Text(
                    stringResource(R.string.ui_live_offline_desc),
                    style = MaterialTheme.typography.bodySmall,
                    color = Ink.secondary,
                    modifier = Modifier.padding(top = 4.dp),
                ) else Row(
                    Modifier.padding(top = 6.dp).clip(AppShapes.Small).clickable(onClick = onCopyName).padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        stringResource(R.string.ui_live_android_device, deviceLabel(name, model)),
                        style = MaterialTheme.typography.bodySmall,
                        color = Ink.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(5.dp))
                    Icon(RemoteIcons.Lock, stringResource(R.string.ui_password_on_home), tint = Ink.secondary, modifier = Modifier.size(13.dp))
                }
                viewers.singleOrNull()?.let { viewer ->
                    LiveViewerRow(viewer, showDevice = false)
                }
            }
            if (viewers.size > 1) viewers.forEach { viewer ->
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(0.5.dp).background(line))
                LiveViewerRow(viewer, showDevice = true, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
    }
}

@Composable
private fun LiveViewerRow(viewer: LiveViewer, showDevice: Boolean, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().clickable(onClick = viewer.onOpen).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (showDevice) {
            IconTile(viewer.icon)
            Spacer(Modifier.width(11.dp))
        }
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            if (showDevice) Text(viewer.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                color = Ink.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
            viewer.app?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = Ink.primary) }
            viewer.appPackage?.takeIf { it != viewer.app }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), color = Ink.secondary)
            }
        }
        DisconnectPill(Ink.fill, Ink.primary, viewer.onDisconnect)
    }
}

@Composable
private fun DisconnectPill(fill: Color, fg: Color, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = CircleShape, color = fill, contentColor = fg) {
        Text(
            stringResource(R.string.ui_disconnect),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
        )
    }
}

private enum class Pending { STARTING, WIRELESS_OFF, WIFI_REQUIRED, NEEDS_ACCESS, FAILED, NOTIFICATIONS }

/**
 * Remote is enabled but not live yet: starting up, waiting for runtime access, or needs retry.
 * Keeps the master switch right in the top corner so the owner can turn it off at any moment.
 */
@Composable
private fun StatusCard(
    pending: Pending,
    detail: Int?,
    name: String,
    onTurnOff: () -> Unit,
    onOpenAccess: () -> Unit,
    onRetry: () -> Unit,
    onFixNotifications: () -> Unit,
    onCopyName: () -> Unit,
) {
    val context = LocalContext.current
    Card(Modifier.padding(top = 10.dp), contentPadding = PaddingValues(16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
                    if (pending == Pending.STARTING) CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp, color = Ink.secondary)
                    else Box(Modifier.size(6.dp).background(StatusWarning, CircleShape))
                }
                Text(
                    name,
                    style = MaterialTheme.typography.bodySmall,
                    color = Ink.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 8.dp).weight(1f).clickable(onClick = onCopyName),
                )
                Icon(RemoteIcons.Lock, stringResource(R.string.ui_password_on_home), tint = Ink.secondary,
                    modifier = Modifier.padding(end = 10.dp).size(13.dp))
                RemoteSwitch(checked = true, onCheckedChange = { if (!it) onTurnOff() })
            }
            val (title, desc) = when (pending) {
                Pending.STARTING -> R.string.ui_state_starting to null
                Pending.WIRELESS_OFF -> R.string.ui_state_wireless_off to R.string.ui_state_wireless_off_desc
                Pending.WIFI_REQUIRED -> R.string.wifi_required_title to R.string.wifi_required_desc
                Pending.NEEDS_ACCESS -> R.string.ui_state_needs_access to (detail ?: R.string.ui_state_needs_access_desc)
                Pending.FAILED -> R.string.ui_state_failed to (detail ?: R.string.ui_state_failed_desc)
                Pending.NOTIFICATIONS -> R.string.ui_state_notifications to R.string.ui_state_notifications_desc
            }
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge, color = Ink.primary, modifier = Modifier.padding(top = 16.dp))
            if (desc != null) Text(stringResource(desc), style = MaterialTheme.typography.bodySmall, color = Ink.secondary,
                modifier = Modifier.padding(top = 4.dp))
            val action = when (pending) {
                Pending.STARTING -> null
                Pending.WIRELESS_OFF -> R.string.action_open_wireless_debugging to { openDeveloperOptions(context) }
                Pending.WIFI_REQUIRED -> R.string.ui_group_access to onOpenAccess
                Pending.NEEDS_ACCESS -> R.string.ui_fix to onOpenAccess
                Pending.FAILED -> R.string.ui_retry to onRetry
                Pending.NOTIFICATIONS -> R.string.ui_state_notifications_fix to onFixNotifications
            }
            if (action != null) PrimaryActionButton(
                text = stringResource(action.first),
                modifier = Modifier.padding(top = 16.dp),
                onClick = action.second,
            )
            if (pending == Pending.NEEDS_ACCESS || pending == Pending.WIRELESS_OFF || pending == Pending.WIFI_REQUIRED) {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                    ActionText(stringResource(R.string.ui_retry), onClick = onRetry)
                }
            }
    }
}

/** Whether the phone has a network at all; without one no device can reach it. */
@Composable
private fun rememberOnline(): Boolean {
    val context = LocalContext.current
    val connectivity = remember { context.getSystemService(android.net.ConnectivityManager::class.java) }
    var online by remember { mutableStateOf(connectivity.activeNetwork != null) }
    DisposableEffect(connectivity) {
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: android.net.Network) { online = true }
            override fun onLost(network: android.net.Network) { online = false }
        }
        connectivity.registerDefaultNetworkCallback(callback)
        onDispose { connectivity.unregisterNetworkCallback(callback) }
    }
    return online
}

/** A compact door to an everyday page: icon tile, title, and optional quiet subtitle. */
@Composable
private fun QuickTile(icon: ImageVector, title: String, value: String?, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = AppShapes.Card,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.5.dp, Ink.cardBorder),
        modifier = modifier.then(
            Modifier.shadow(
                elevation = 2.dp,
                shape = AppShapes.Card,
                ambientColor = Color(0x14101828),
                spotColor = Color(0x12101828),
            )
        ),
    ) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(icon)
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = Ink.primary, maxLines = 1)
                if (value != null) Text(value, style = MaterialTheme.typography.labelMedium, color = Ink.secondary, maxLines = 1,
                    modifier = Modifier.padding(top = 1.dp))
            }
        }
    }
}

private enum class PairingView(val title: Int) {
    LAN(R.string.lan_title), TAILCAT(R.string.ui_pair_tailcat_title), TAILSCALE(R.string.ui_pair_account_title)
}

/** Select a connection method before verifying the owner and preparing its pairing invitation. */
@Composable
fun AddDeviceScreen(app: RemoteApp, onBack: () -> Unit) {
    val context = LocalContext.current
    val lan by app.lan.state.collectAsStateWithLifecycle()
    val vpnAddress by app.lan.vpnAddress.collectAsStateWithLifecycle()
    val wifiAddress by app.lan.wifiAddress.collectAsStateWithLifecycle()
    val tailnet by app.tailnet.state.collectAsStateWithLifecycle()
    val snapshot by app.sessions.snapshot.collectAsStateWithLifecycle()
    val remoteEnabled by app.sessions.enabled.collectAsStateWithLifecycle()
    val trustVersion by app.trust.version.collectAsStateWithLifecycle()
    val problem by app.sessions.problem.collectAsStateWithLifecycle()
    val tailcatInvite by app.accountless.invitations.view.collectAsStateWithLifecycle()
    val running = remoteEnabled && snapshot.state == RemoteService.State.RUNNING && snapshot.engineReady
    val checkTitle = stringResource(R.string.ui_owner_check_pair)

    var pairingView by rememberSaveable { mutableStateOf<PairingView?>(null) }
    var renewal by remember { mutableIntStateOf(0) }
    var requestedLan by remember { mutableStateOf(false) }
    var requestedTailnetCode by remember { mutableStateOf(false) }
    var verified by remember { mutableStateOf(false) }
    var needsScreenLock by remember { mutableStateOf(false) }
    var invitation by remember { mutableStateOf<Sessions.Invitation?>(null) }
    var knownDevices by remember { mutableStateOf(emptySet<String>()) }
    var verificationSignal by remember { mutableStateOf<android.os.CancellationSignal?>(null) }
    var cancelTailcat by remember { mutableStateOf(false) }
    var leaveAfterCancel by remember { mutableStateOf(false) }
    fun promptOwner(onConfirmed: () -> Unit) {
        verificationSignal?.cancel()
        verificationSignal = null
        if (context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure != true) {
            app.trust.cancelPairingCode()
            verified = false
            invitation = null
            needsScreenLock = true
        } else {
            verificationSignal = confirmOwner(
                context = context,
                title = checkTitle,
                onCancelled = { verificationSignal = null },
                onConfirmed = {
                    verificationSignal = null
                    onConfirmed()
                },
            )
        }
    }
    suspend fun issueInvitation() {
        knownDevices = app.trust.listDevices().map { it.id }.toSet()
        invitation = app.sessions.invite()
        if (invitation == null) {
            verified = false
            needsScreenLock = true
        }
    }
    val view = pairingView
    val address = when (view) {
        PairingView.LAN -> lan.address
        PairingView.TAILSCALE -> tailnet.address.takeIf { tailnet.status == TailnetState.Status.RUNNING }
        else -> null
    }
    LaunchedEffect(view) {
        if (view == PairingView.TAILSCALE) {
            if (app.tailnet.enabled && tailnet.status == TailnetState.Status.OFF) app.tailnet.start()
        } else if (view != null && !verified) {
            promptOwner { if (pairingView == view) verified = true }
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            verificationSignal?.cancel()
            verificationSignal = null
            app.trust.cancelPairingCode()
            app.accountless.cancelPairingInvitation(keepReceipt = true)
        }
    }
    val canIssue = verified && running && address != null && (view != PairingView.TAILSCALE || requestedTailnetCode)
    LaunchedEffect(canIssue, view, address, renewal) {
        if (canIssue) issueInvitation()
        else if (invitation != null) {
            app.trust.cancelPairingCode()
            invitation = null
        }
    }
    fun backFromInvite() {
        verificationSignal?.cancel()
        verificationSignal = null
        app.trust.cancelPairingCode()
        app.accountless.cancelPairingInvitation(keepReceipt = true)
        invitation = null
        requestedTailnetCode = false
        pairingView = null
    }
    val tailcatActive = when (tailcatInvite.phase) {
        TailcatInvitations.Phase.STARTING, TailcatInvitations.Phase.READY,
        TailcatInvitations.Phase.PENDING, TailcatInvitations.Phase.APPROVED -> true
        else -> false
    }
    fun requestCancelTailcat(leave: Boolean) {
        leaveAfterCancel = leave
        cancelTailcat = true
    }
    fun navigateBack() {
        when {
            view == PairingView.TAILCAT && tailcatActive -> requestCancelTailcat(leave = true)
            view == PairingView.TAILCAT && tailcatInvite.phase == TailcatInvitations.Phase.COMPLETE -> onBack()
            view != null -> backFromInvite()
            else -> onBack()
        }
    }
    if (cancelTailcat && tailcatActive) {
        ConfirmDialog(
            stringResource(R.string.ui_pair_tailcat_cancel_title),
            stringResource(R.string.ui_pair_tailcat_cancel_help),
            stringResource(R.string.ui_pair_tailcat_cancel_confirm),
            onConfirm = {
                cancelTailcat = false
                if (leaveAfterCancel) backFromInvite() else app.accountless.cancelPairingInvitation()
            },
            onDismiss = { cancelTailcat = false },
        )
    }
    LaunchedEffect(tailcatActive) {
        if (!tailcatActive) cancelTailcat = false
    }
    if (needsScreenLock) {
        ConfirmDialog(
            stringResource(R.string.ui_password_screen_lock), stringResource(R.string.ui_pair_screen_lock_desc),
            stringResource(R.string.ui_open_settings),
            onConfirm = {
                needsScreenLock = false
                context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
            },
            onDismiss = { needsScreenLock = false },
        )
    }
    val added = remember(trustVersion, knownDevices, invitation) {
        app.trust.listDevices().firstOrNull { invitation != null && it.id !in knownDevices }
    }
    val current = invitation
    var now by remember(current) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(current) {
        if (current == null) return@LaunchedEffect
        while (now < current.expiresAtMs) {
            delay(1_000)
            now = System.currentTimeMillis()
        }
    }
    val left = if (current == null) 0 else ((current.expiresAtMs - now) / 1000).coerceAtLeast(0)
    val newCode: () -> Unit = {
        promptOwner {
            if (pairingView == view) {
                verified = true
                if (view == PairingView.TAILSCALE) requestedTailnetCode = true
                renewal++
            }
        }
    }
    BackHandler(view != null && added == null) { navigateBack() }
    val title = view?.title ?: R.string.ui_add_device
    SubScreen(stringResource(title), onBack = {
        if (added == null) navigateBack() else onBack()
    }) { padding ->
        val pageModifier = Modifier.padding(padding)
        if (view == PairingView.TAILSCALE) {
            TailnetPairingContent(app, tailnet, pageModifier, added?.name, current, left, running, remoteEnabled,
                problem != null, newCode, onBack)
            return@SubScreen
        }
        if (view == PairingView.TAILCAT && verified && running) {
            TailcatInviteContent(app, tailcatInvite, pageModifier, onDone = onBack,
                onCancel = { requestCancelTailcat(leave = false) })
            return@SubScreen
        }
        var showCode by remember(view) { mutableStateOf(false) }
        val qrAvailable = address != null && current?.fingerprint?.isNotEmpty() == true
        key(view) {
            PairingPage(pageModifier, actions = {
                when {
                    view == null -> Unit
                    !verified -> PrimaryActionButton(stringResource(R.string.ui_pair_verify_action), onClick = {
                        promptOwner { if (pairingView == view) verified = true }
                    })
                    added != null -> PrimaryActionButton(stringResource(R.string.ui_done), onClick = onBack)
                    !remoteEnabled -> PrimaryActionButton(stringResource(R.string.ui_turn_on_now), onClick = { app.sessions.setEnabled(true) })
                    running && view == PairingView.LAN && address == null && !lan.enabled -> PrimaryActionButton(stringResource(R.string.ui_lan_pair_enable), onClick = {
                        requestedLan = true
                        app.lan.setEnabled(true)
                    })
                    running && current != null -> PairingCodeActions(current, left, showCode || !qrAvailable, newCode)
                }
            }) content@{
                if (view == null) {
                    Card {
                        ListRow(stringResource(R.string.lan_title), stringResource(R.string.ui_pair_lan_desc),
                            leading = { IconTile(RemoteIcons.Wifi) }, minHeight = 64.dp,
                            onClick = { pairingView = PairingView.LAN }) { Chevron() }
                    }
                    GroupTitle(stringResource(R.string.ui_network_cross_group), Modifier.padding(top = 22.dp))
                    Card {
                        ListRow(stringResource(PairingView.TAILCAT.title), stringResource(R.string.ui_pair_tailcat_desc),
                            leading = { IconTile(RemoteIcons.Link) }, minHeight = 64.dp,
                            onClick = { pairingView = PairingView.TAILCAT }) { Chevron() }
                        InsetDivider()
                        ListRow(stringResource(PairingView.TAILSCALE.title), stringResource(R.string.ui_pair_account_desc),
                            leading = { IconTile(RemoteIcons.Globe) }, minHeight = 64.dp,
                            onClick = { pairingView = PairingView.TAILSCALE }) { Chevron() }
                    }
                    return@content
                }
                if (!verified) {
                    Card {
                        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.size(44.dp).background(Ink.fill, CircleShape), contentAlignment = Alignment.Center) {
                                Icon(RemoteIcons.Lock, null, tint = Ink.primary, modifier = Modifier.size(20.dp))
                            }
                            Text(
                                stringResource(R.string.ui_pair_verify_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = Ink.primary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 14.dp),
                            )
                            Text(
                                stringResource(R.string.ui_pair_verify_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = Ink.secondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                    }
                    return@content
                }
                if (added != null) {
                    PairingAdded(added.name)
                    return@content
                }
                if (!remoteEnabled) {
                    GroupFooter(stringResource(R.string.ui_add_remote_off))
                    return@content
                }
                if (!running) {
                    if (problem == null) PairingWaitingStatus(R.string.ui_add_needs_on)
                    else GroupFooter(stringResource(R.string.ui_add_not_on), warning = true)
                    return@content
                }
                if (view == PairingView.LAN) {
                    val alternate = if (lan.vpn) wifiAddress else vpnAddress
                    if (alternate != null) {
                        val label = if (lan.vpn) R.string.ui_pair_use_wifi else R.string.ui_pair_use_vpn
                        SecondaryButton(stringResource(label, alternate), modifier = Modifier.fillMaxWidth(), onClick = {
                            if (lan.vpn) app.lan.selectWifi(alternate) else app.lan.selectVpn(alternate)
                        })
                    }
                }
                if (address == null) {
                    GroupFooter(stringResource(if (lan.enabled || requestedLan) R.string.ui_lan_pair_network else R.string.ui_lan_pair_hint))
                    return@content
                }
                current ?: return@content
                if (qrAvailable) PairingFormat(showCode, { showCode = it })
                if (showCode || !qrAvailable) {
                    PairingCodeCard(current, left, address)
                    GroupFooter(stringResource(R.string.ui_pair_code_instruction))
                } else {
                    PairingQrCard(current, address, left)
                }
                if (left > 0) {
                    Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) {
                        PairingWaitingStatus(R.string.ui_add_waiting)
                    }
                }
            }
        }
    }
}

@Composable
private fun PairingPage(
    modifier: Modifier,
    actions: @Composable ColumnScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxSize().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Column(
            Modifier.weight(1f).widthIn(max = 420.dp).fillMaxWidth()
                .verticalScroll(rememberScrollState()).padding(top = 8.dp, bottom = 12.dp),
            content = content,
        )
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = actions,
        )
    }
}

@Composable
private fun TailnetPairingContent(
    app: RemoteApp,
    tailnet: TailnetState,
    modifier: Modifier,
    addedName: String?,
    invitation: Sessions.Invitation?,
    left: Long,
    running: Boolean,
    remoteEnabled: Boolean,
    startupFailed: Boolean,
    onNewCode: () -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val manager = app.tailnet
    val signedIn = tailnet.status == TailnetState.Status.RUNNING
    val needsApproval = tailnet.status == TailnetState.Status.NEEDS_APPROVAL
    val starting = tailnet.status == TailnetState.Status.STARTING
    val loginUrl = tailnet.loginUrl.takeIf { tailnet.status == TailnetState.Status.NEEDS_LOGIN }
    var openBrowser by remember { mutableStateOf(false) }
    var browserFailed by remember { mutableStateOf(false) }
    LaunchedEffect(tailnet.status, loginUrl, openBrowser) {
        if (!openBrowser) return@LaunchedEffect
        if (loginUrl != null) {
            openBrowser = false
            browserFailed = !openUrl(context, loginUrl)
        } else if (signedIn || needsApproval || tailnet.status == TailnetState.Status.ERROR ||
            tailnet.status == TailnetState.Status.UNAVAILABLE) {
            openBrowser = false
        }
    }
    val ready = signedIn && tailnet.online && !tailnet.tagged && tailnet.address != null
    PairingPage(modifier, actions = {
        when {
            addedName != null -> PrimaryActionButton(stringResource(R.string.ui_done), onClick = onDone)
            signedIn && !remoteEnabled -> PrimaryActionButton(stringResource(R.string.ui_turn_on_now), onClick = { app.sessions.setEnabled(true) })
            ready && running && invitation != null -> PairingCodeActions(invitation, left, showCode = true, onNewCode = onNewCode)
            ready && running -> PrimaryActionButton(stringResource(R.string.ui_pair_account_create_code), onClick = onNewCode)
            !signedIn && !needsApproval && manager.available -> PrimaryActionButton(
                stringResource(R.string.ui_pair_account_sign_in_action), enabled = !starting && !openBrowser, onClick = {
                    browserFailed = false
                    openBrowser = true
                    if (loginUrl == null) {
                        if (tailnet.status == TailnetState.Status.ERROR) manager.stop()
                        if (manager.enabled) manager.start() else manager.enabled = true
                    }
                },
            )
        }
    }) {
        val status = if (tailnet.status == TailnetState.Status.NEEDS_LOGIN && loginUrl == null && !openBrowser)
            stringResource(R.string.ui_tailnet_off) else tailnetStatusText(tailnet, manager.enabled)
        Card {
            Row(Modifier.fillMaxWidth().padding(14.dp).semantics { liveRegion = LiveRegionMode.Polite },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                IconTile(RemoteIcons.Globe)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(status, style = MaterialTheme.typography.titleMedium, color = Ink.primary)
                    if (tailnet.accountSummary.isNotEmpty() && (signedIn || needsApproval)) {
                        Text(tailnet.accountSummary, style = MaterialTheme.typography.bodyMedium, color = Ink.secondary)
                    }
                }
                if (starting || openBrowser) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Ink.secondary)
            }
        }
        if (browserFailed) GroupFooter(stringResource(R.string.ui_pair_account_browser_failed), warning = true)
        if (addedName != null) {
            Spacer(Modifier.height(12.dp))
            PairingAdded(addedName)
            return@PairingPage
        }
        when {
            needsApproval -> GroupFooter(stringResource(R.string.ui_tailnet_approval_note), warning = true)
            signedIn && tailnet.tagged -> GroupFooter(stringResource(R.string.ui_tailnet_tagged_note), warning = true)
            signedIn && !tailnet.online -> GroupFooter(stringResource(R.string.ui_tailnet_reconnecting_note), warning = true)
            ready -> GroupFooter(stringResource(R.string.ui_pair_account_controller_hint))
            signedIn -> GroupFooter(stringResource(R.string.tailnet_starting))
            !starting && !openBrowser && manager.available -> GroupFooter(stringResource(R.string.ui_pair_account_sign_in_here))
        }
        if (signedIn) {
            when {
                !remoteEnabled -> GroupFooter(stringResource(R.string.ui_add_remote_off))
                !running && startupFailed -> GroupFooter(stringResource(R.string.ui_add_not_on), warning = true)
                !running -> Box(Modifier.padding(top = 12.dp)) { PairingWaitingStatus(R.string.ui_add_needs_on) }
                ready && invitation != null -> {
                    Spacer(Modifier.height(16.dp))
                    PairingCodeCard(invitation, left)
                    if (left > 0) {
                        GroupFooter(stringResource(R.string.ui_pair_code_instruction))
                        Box(Modifier.padding(top = 12.dp)) { PairingWaitingStatus(R.string.ui_add_waiting) }
                    }
                }
            }
        }
    }
}

@Composable
private fun PairingAdded(name: String) {
    Card {
        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(RemoteIcons.CheckCircle, null, tint = Ink.live, modifier = Modifier.size(36.dp))
            Text(stringResource(R.string.ui_added_title, name), style = MaterialTheme.typography.titleLarge,
                color = Ink.primary, textAlign = TextAlign.Center)
            Text(stringResource(R.string.ui_added_desc), style = MaterialTheme.typography.bodyMedium, color = Ink.secondary,
                textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun PairingFormat(showCode: Boolean, onSelect: (Boolean) -> Unit, codeLabel: Int = R.string.ui_pair_show_code) {
    Segmented(
        options = listOf(stringResource(R.string.ui_pair_show_qr), stringResource(codeLabel)),
        selected = if (showCode) 1 else 0,
        onSelect = { onSelect(it == 1) },
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    )
}

@Composable
private fun TailcatInviteContent(
    app: RemoteApp,
    invite: TailcatInvitations.View,
    modifier: Modifier,
    onDone: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val manager = app.accountless
    val tailcat by manager.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var showCode by remember { mutableStateOf(false) }
    var creating by remember { mutableStateOf(false) }
    fun createInvitation() {
        if (creating) return
        creating = true
        showCode = false
        scope.launch {
            val pin = withContext(Dispatchers.IO) {
                runCatching { com.ybblab.ddremote.TlsIdentity.publicKeySha256(context) }.getOrDefault("")
            }
            manager.startPairingInvitation(pin)
            creating = false
        }
    }
    val phase = if (creating) TailcatInvitations.Phase.STARTING else invite.phase
    val canInvite = tailcat.status == TailnetState.Status.RUNNING || phase == TailcatInvitations.Phase.COMPLETE
    PairingPage(modifier, actions = {
        if (!canInvite) {
            if (manager.available && tailcat.status != TailnetState.Status.STARTING) {
                PrimaryActionButton(stringResource(if (manager.enabled) R.string.ui_retry else R.string.ui_setup_tailcat_enable), onClick = {
                    if (tailcat.status == TailnetState.Status.ERROR) manager.stop()
                    manager.enabled = true
                    manager.start()
                })
            }
        } else {
            when (phase) {
                TailcatInvitations.Phase.IDLE, TailcatInvitations.Phase.UNAVAILABLE, TailcatInvitations.Phase.EXPIRED ->
                    PrimaryActionButton(stringResource(R.string.ui_pair_tailcat_create), onClick = ::createInvitation)
                TailcatInvitations.Phase.STARTING -> Unit
                TailcatInvitations.Phase.READY -> {
                    if (showCode) PrimaryActionButton(stringResource(R.string.ui_pair_tailcat_copy), onClick = {
                        copy(context, invite.invitation, R.string.ui_copied, sensitive = true)
                    })
                    SecondaryButton(stringResource(R.string.ui_pair_tailcat_cancel), modifier = Modifier.fillMaxWidth(), onClick = onCancel)
                }
                TailcatInvitations.Phase.PENDING, TailcatInvitations.Phase.APPROVED -> {
                    if (phase == TailcatInvitations.Phase.PENDING) {
                        PrimaryActionButton(stringResource(R.string.ui_pair_tailcat_approve), onClick = {
                            manager.invitations.approve(invite.requestId)
                        })
                    }
                    SecondaryButton(stringResource(R.string.ui_pair_tailcat_cancel), modifier = Modifier.fillMaxWidth(), onClick = onCancel)
                }
                TailcatInvitations.Phase.COMPLETE -> {
                    PrimaryActionButton(stringResource(R.string.ui_done), onClick = onDone)
                    SecondaryButton(stringResource(R.string.ui_pair_tailcat_create), modifier = Modifier.fillMaxWidth(), onClick = ::createInvitation)
                }
            }
        }
    }) content@{
        if (!canInvite) {
            when {
                tailcat.status == TailnetState.Status.STARTING -> PairingWaitingStatus(R.string.accountless_starting)
                tailcat.status == TailnetState.Status.ERROR || !manager.available ->
                    GroupFooter(stringResource(R.string.accountless_unavailable), warning = true)
                else -> GroupFooter(stringResource(R.string.ui_pair_tailcat_wait))
            }
            return@content
        }
        when (phase) {
            TailcatInvitations.Phase.IDLE, TailcatInvitations.Phase.UNAVAILABLE, TailcatInvitations.Phase.EXPIRED -> {
                val description = when (phase) {
                    TailcatInvitations.Phase.UNAVAILABLE -> if (invite.reason == TailcatInvitations.CancelReason.NETWORK_CHANGED) {
                        R.string.ui_pair_tailcat_network_changed
                    } else R.string.ui_pair_tailcat_failed
                    TailcatInvitations.Phase.EXPIRED -> R.string.ui_pair_tailcat_expired
                    else -> R.string.ui_pair_tailcat_invite_help
                }
                TailcatPairingCard(RemoteIcons.Link, R.string.ui_pair_tailcat_invite_title, description)
            }
            TailcatInvitations.Phase.STARTING -> {
                val message = when (if (creating) TailcatInvitations.PrepareStage.NONE else invite.stage) {
                    TailcatInvitations.PrepareStage.FETCHING_RELAYS -> R.string.ui_pair_tailcat_fetching_relays
                    TailcatInvitations.PrepareStage.SELECTING_RELAY -> R.string.ui_pair_tailcat_selecting_relay
                    TailcatInvitations.PrepareStage.STARTING_RELAY -> R.string.ui_pair_tailcat_starting_relay
                    TailcatInvitations.PrepareStage.NONE -> R.string.ui_pair_tailcat_preparing
                }
                TailcatPairingCard(RemoteIcons.Link, R.string.ui_pair_tailcat_invite_title) {
                    PairingWaitingStatus(message)
                }
            }
            TailcatInvitations.Phase.READY -> {
                PairingFormat(showCode, { showCode = it }, codeLabel = R.string.ui_pair_tailcat_code)
                Card {
                    Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (showCode) {
                            IconTile(RemoteIcons.Link, size = 44.dp)
                            InfoPanel {
                                Text(invite.invitation, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    color = Ink.secondary, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(12.dp))
                            }
                        } else {
                            val qr = remember(invite.invitation) { generateQrBitmap(invite.invitation).asImageBitmap() }
                            Image(qr, contentDescription = stringResource(R.string.ui_pair_show_qr),
                                modifier = Modifier.widthIn(max = 220.dp).fillMaxWidth().aspectRatio(1f).clip(AppShapes.Control))
                        }
                        val help = if (showCode) R.string.ui_pair_tailcat_code_help else R.string.ui_pair_tailcat_qr_help
                        Text(stringResource(help), style = MaterialTheme.typography.bodyMedium, color = Ink.secondary,
                            textAlign = TextAlign.Center)
                        PairingWaitingStatus(R.string.ui_pair_tailcat_wait_request)
                    }
                }
            }
            TailcatInvitations.Phase.PENDING, TailcatInvitations.Phase.APPROVED -> {
                val approved = phase == TailcatInvitations.Phase.APPROVED
                val title = if (approved) R.string.ui_pair_tailcat_approved_title else R.string.ui_pair_tailcat_verify_title
                TailcatPairingCard(RemoteIcons.Shield, title) {
                    Text(invite.controller.ifBlank { stringResource(R.string.ui_pair_tailcat_controller) },
                        style = MaterialTheme.typography.bodySmall, color = Ink.secondary, textAlign = TextAlign.Center)
                    InfoPanel {
                        Column(Modifier.fillMaxWidth().padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.ui_pair_tailcat_verify_code),
                                style = MaterialTheme.typography.labelMedium, color = Ink.secondary)
                            Text(invite.verification,
                                style = MaterialTheme.typography.headlineSmall.copy(fontFamily = FontFamily.Monospace),
                                color = Ink.primary, textAlign = TextAlign.Center)
                        }
                    }
                    if (approved) PairingWaitingStatus(R.string.ui_pair_tailcat_approved)
                    else Text(stringResource(R.string.ui_pair_tailcat_verify), style = MaterialTheme.typography.bodyMedium,
                        color = Ink.secondary, textAlign = TextAlign.Center)
                }
            }
            TailcatInvitations.Phase.COMPLETE -> TailcatPairingCard(RemoteIcons.CheckCircle, R.string.ui_pair_tailcat_complete)
        }
    }
}

@Composable
private fun TailcatPairingCard(
    icon: ImageVector,
    title: Int,
    description: Int? = null,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    Card {
        Column(Modifier.fillMaxWidth().padding(20.dp).semantics { liveRegion = LiveRegionMode.Polite },
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            IconTile(icon, size = 44.dp, symbolSize = 22.dp)
            Text(stringResource(title), style = MaterialTheme.typography.titleLarge, color = Ink.primary, textAlign = TextAlign.Center)
            if (description != null) Text(stringResource(description), style = MaterialTheme.typography.bodyMedium,
                color = Ink.secondary, textAlign = TextAlign.Center)
            content()
        }
    }
}

@Composable
private fun PairingWaitingStatus(message: Int) {
    Row(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = Ink.secondary)
        Text(stringResource(message), style = MaterialTheme.typography.bodySmall, color = Ink.secondary)
    }
}

@Composable
private fun PairingCodeActions(invitation: Sessions.Invitation, left: Long, showCode: Boolean, onNewCode: () -> Unit) {
    val context = LocalContext.current
    if (left > 0 && showCode) {
        PrimaryActionButton(stringResource(R.string.ui_copy_code), onClick = {
            copy(context, invitation.code, R.string.ui_code_copied, sensitive = true)
        })
        SecondaryButton(stringResource(R.string.ui_new_code), modifier = Modifier.fillMaxWidth(), onClick = onNewCode)
    } else {
        PrimaryActionButton(stringResource(R.string.ui_new_code), onClick = onNewCode)
    }
}

@Composable
private fun PairingInviteTime(left: Long) {
    Text(if (left > 0) stringResource(R.string.ui_code_left, left / 60, left % 60) else stringResource(R.string.ui_code_expired),
        style = MaterialTheme.typography.bodySmall, color = if (left > 0) Ink.secondary else StatusWarning, modifier = Modifier.padding(top = 8.dp))
}

@Composable
private fun PairingQrCard(invitation: Sessions.Invitation, address: String, left: Long) {
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(stringResource(R.string.ui_pair_qr_instruction), style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center, color = Ink.secondary)
            if (left > 0) {
                val bitmap = remember(address, invitation) {
                    generateQrBitmap("ddremote://lan?v=1&ip=$address&key=${invitation.fingerprint}&code=${invitation.code}")
                        .asImageBitmap()
                }
                Image(bitmap, contentDescription = stringResource(R.string.ui_pair_show_qr),
                    modifier = Modifier.padding(top = 12.dp).size(216.dp))
            }
            PairingInviteTime(left)
        }
    }
}

@Composable
private fun PairingCodeCard(invitation: Sessions.Invitation, left: Long, address: String? = null) {
    val context = LocalContext.current
    Card {
        Column(Modifier.fillMaxWidth().padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (address != null) {
                Text(stringResource(R.string.ui_pair_ip, address), style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                    color = Ink.primary, modifier = Modifier.padding(bottom = 12.dp).clickable {
                        copy(context, address, R.string.ui_copied, sensitive = false)
                    })
            }
            Text(stringResource(R.string.ui_code_label), style = MaterialTheme.typography.labelMedium, color = Ink.secondary)
            if (left > 0) {
                CodeDigits(invitation.code, modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth().padding(top = 10.dp))
            }
            PairingInviteTime(left)
            if (left > 0 && invitation.keyCode.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                SettingDivider()
                Text(stringResource(R.string.ui_key_verify_code), style = MaterialTheme.typography.labelMedium,
                    color = Ink.secondary, modifier = Modifier.padding(top = 14.dp))
                Text(invitation.keyCode, style = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                    color = Ink.primary, modifier = Modifier.padding(top = 4.dp).clickable {
                        copy(context, invitation.keyCode, R.string.ui_copied, sensitive = true)
                    })
            }
        }
    }
}

/** The code as six crisp digits, evenly spaced, easy to read out and type. */
@Composable
private fun CodeDigits(code: String, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        code.forEach { digit ->
            Box(Modifier.weight(1f).height(50.dp).background(Ink.fill, AppShapes.Control),
                contentAlignment = Alignment.Center) {
                Text(digit.toString(), style = MaterialTheme.typography.headlineLarge.copy(fontSize = 23.sp),
                    color = Ink.primary)
            }
        }
    }
}
