// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.ui

import android.app.LocaleManager
import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.LocaleList
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ybblab.ddremote.LogDigest
import com.ybblab.ddremote.PairingRegistry
import com.ybblab.ddremote.R
import com.ybblab.ddremote.RemoteService
import com.ybblab.ddremote.RemoteApp
import com.ybblab.ddremote.tailnet.TailnetState
import com.ybblab.ddremote.ui.icons.RemoteIcons
import com.ybblab.ddremote.ui.theme.AppShapes
import com.ybblab.ddremote.ui.theme.Ink
import com.ybblab.ddremote.ui.theme.StatusError
import com.ybblab.ddremote.ui.theme.StatusWarning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Settings, one flat level of real preferences: runtime and connection, allowed apps and access password,
 * language, then about (which also houses help and the collapsible advanced details).
 */
@Composable
fun SettingsScreen(
    app: RemoteApp,
    onBack: () -> Unit,
    onOpenAccess: () -> Unit,
    onOpenNetwork: () -> Unit,
    onOpenApps: () -> Unit,
    onOpenPassword: () -> Unit,
    onOpenLanguage: () -> Unit,
    onOpenAbout: () -> Unit,
    availableVersion: String?,
) {
    val context = LocalContext.current
    val access by app.accessController.state.collectAsStateWithLifecycle()
    val tailnet by app.tailnet.state.collectAsStateWithLifecycle()
    val accountless by app.accountless.state.collectAsStateWithLifecycle()
    val lan by app.lan.state.collectAsStateWithLifecycle()
    // Every method that is on, so a phone reachable on the local network and across networks says both.
    val methodsOn = listOfNotNull(
        if (lan.enabled) stringResource(R.string.ui_settings_lan_label) else null,
        if (app.accountless.enabled) stringResource(R.string.ui_settings_tailcat_label) else null,
        if (app.tailnet.enabled) stringResource(R.string.ui_settings_tailscale_label) else null,
    )
    val connectionSummary = when {
        tailnet.status == TailnetState.Status.NEEDS_LOGIN -> stringResource(R.string.ui_tailnet_needs_login)
        tailnet.status == TailnetState.Status.NEEDS_APPROVAL -> stringResource(R.string.ui_tailnet_needs_approval)
        tailnet.status == TailnetState.Status.RUNNING && tailnet.tagged -> stringResource(R.string.ui_tailnet_tagged)
        tailnet.status == TailnetState.Status.RUNNING && !tailnet.online -> stringResource(R.string.ui_tailnet_reconnecting)
        methodsOn.isEmpty() -> stringResource(R.string.ui_setup_connection_off)
        else -> methodsOn.joinToString(" · ")
    }
    val connectionDot = when {
        tailnet.status == TailnetState.Status.NEEDS_LOGIN || tailnet.status == TailnetState.Status.NEEDS_APPROVAL -> StatusWarning
        tailnet.status == TailnetState.Status.RUNNING && (tailnet.tagged || !tailnet.online) -> StatusWarning
        tailnet.status == TailnetState.Status.RUNNING || accountless.status == TailnetState.Status.RUNNING -> Ink.live
        else -> null
    }

    SubScreen(stringResource(R.string.ui_settings), onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            GroupTitle(stringResource(R.string.ui_settings_group_connection))
            Card {
                SettingRow(
                    RemoteIcons.Shield,
                    stringResource(R.string.ui_group_access),
                    value = accessName(access.method),
                    valueDot = if (access.ready) Ink.live else StatusWarning,
                    onClick = onOpenAccess,
                )
                SettingDivider()
                SettingRow(
                    RemoteIcons.Network,
                    stringResource(R.string.ui_group_connection),
                    value = connectionSummary,
                    valueDot = connectionDot,
                    onClick = onOpenNetwork,
                )
            }
            GroupTitle(stringResource(R.string.ui_settings_group_controls), Modifier.padding(top = 20.dp))
            Card {
                SettingRow(RemoteIcons.Apps, stringResource(R.string.ui_apps_row), value = appsScope(app), onClick = onOpenApps)
                SettingDivider()
                SettingRow(RemoteIcons.Lock, stringResource(R.string.ui_password_title), value = passwordState(app), onClick = onOpenPassword)
            }
            GroupTitle(stringResource(R.string.ui_settings_group_general), Modifier.padding(top = 20.dp))
            Card {
                if (Build.VERSION.SDK_INT >= 33) {
                    SettingRow(RemoteIcons.Languages, stringResource(R.string.ui_language_title), value = languageLabel(currentLanguageTag(context)), onClick = onOpenLanguage)
                    SettingDivider()
                }
                SettingRow(
                    RemoteIcons.Info, stringResource(R.string.ui_about),
                    value = availableVersion?.let { stringResource(R.string.update_available, it) } ?: versionName(app),
                    valueDot = if (availableVersion != null) StatusError else null,
                    onClick = onOpenAbout,
                )
            }
            Spacer(Modifier.padding(bottom = 32.dp))
        }
    }
}

internal data class LanguageChoice(val tag: String, val nativeLabel: String?)

internal val APP_LANGUAGES = listOf(
    LanguageChoice("", null), // Follow system (localized label)
    LanguageChoice("zh-CN", "简体中文"),
    LanguageChoice("en", "English"),
)

internal fun currentLanguageTag(context: Context): String {
    if (Build.VERSION.SDK_INT < 33) return ""
    val locales = context.getSystemService(LocaleManager::class.java)?.applicationLocales
    if (locales == null || locales.isEmpty) return ""
    val tag = locales.toLanguageTags()
    return when {
        tag.startsWith("zh", ignoreCase = true) -> "zh-CN"
        tag.startsWith("en", ignoreCase = true) -> "en"
        else -> ""
    }
}

internal fun setLanguageTag(context: Context, tag: String) {
    if (Build.VERSION.SDK_INT < 33) return
    val lm = context.getSystemService(LocaleManager::class.java) ?: return
    lm.applicationLocales = if (tag.isEmpty()) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(tag)
}

@Composable
private fun languageLabel(tag: String): String =
    APP_LANGUAGES.firstOrNull { it.tag == tag }?.nativeLabel ?: stringResource(R.string.ui_follow_system)

@Composable
fun LanguageScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf(currentLanguageTag(context)) }
    SubScreen(stringResource(R.string.ui_language_title), onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Card {
                APP_LANGUAGES.forEachIndexed { i, choice ->
                    if (i > 0) InsetDivider(14.dp)
                    val label = choice.nativeLabel ?: stringResource(R.string.ui_follow_system)
                    SelectionRow(label, selected == choice.tag) {
                        selected = choice.tag
                        setLanguageTag(context, choice.tag)
                    }
                }
            }
            GroupFooter(stringResource(R.string.ui_language_note))
        }
    }
}

internal fun versionName(app: RemoteApp): String =
    runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull().orEmpty()

/** Local access and the two ways to reach this Android device across networks. */
@Composable
fun NetworkScreen(app: RemoteApp, onBack: () -> Unit) {
    val context = LocalContext.current
    val tailnet by app.tailnet.state.collectAsStateWithLifecycle()
    val lan by app.lan.state.collectAsStateWithLifecycle()
    val remoteEnabled by app.sessions.enabled.collectAsStateWithLifecycle()
    var confirmSignOut by remember { mutableStateOf(false) }
    val tailnetRunning = tailnet.status == TailnetState.Status.RUNNING
    val tailnetApproval = tailnet.status == TailnetState.Status.NEEDS_APPROVAL
    val loginUrl = tailnet.loginUrl.takeIf { tailnet.status == TailnetState.Status.NEEDS_LOGIN }
    val waiting = tailnet.status == TailnetState.Status.STARTING

    if (confirmSignOut) ConfirmDialog(
        title = stringResource(R.string.tailnet_sign_out),
        text = stringResource(R.string.tailnet_sign_out_note),
        confirm = stringResource(R.string.tailnet_sign_out),
        onConfirm = { confirmSignOut = false; app.tailnet.signOut() },
        onDismiss = { confirmSignOut = false },
    )

    SubScreen(stringResource(R.string.ui_group_connection), onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            GroupTitle(stringResource(R.string.ui_network_remote_group))
            Card {
                ListRow(stringResource(R.string.lan_title), stringResource(R.string.lan_scope),
                    leading = { IconTile(RemoteIcons.Wifi) }) {
                    RemoteSwitch(lan.enabled, onCheckedChange = { enabled ->
                        app.lan.setEnabled(enabled)
                        if (enabled && app.lan.state.value.enabled) app.sessions.requestBatteryExemption()
                    })
                }
            }
            GroupTitle(stringResource(R.string.ui_network_cross_group), Modifier.padding(top = 20.dp))
            TailcatConnectionSetting(app)
            GroupFooter(stringResource(R.string.ui_settings_tailcat_note))
            Spacer(Modifier.height(12.dp))
            Card {
                Column(Modifier.animateContentSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconTile(RemoteIcons.Globe)
                        Column(Modifier.weight(1f).padding(start = 11.dp, end = 8.dp)) {
                            Text(stringResource(R.string.ui_setup_tailscale_title), style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold, color = Ink.primary)
                            Text(tailnetStatusText(tailnet, app.tailnet.enabled), style = MaterialTheme.typography.bodySmall,
                                color = Ink.secondary, modifier = Modifier.padding(top = 2.dp))
                        }
                        when {
                            tailnetRunning && tailnet.tagged -> StatusPill(stringResource(R.string.ui_tailnet_tagged), StatusWarning)
                            tailnetRunning && !tailnet.online -> StatusPill(stringResource(R.string.ui_tailnet_reconnecting), StatusWarning)
                            tailnetRunning -> StatusPill(stringResource(R.string.ui_tailnet_signed_in), Ink.live)
                            tailnetApproval -> StatusPill(stringResource(R.string.ui_tailnet_needs_approval), StatusWarning)
                            loginUrl != null -> StatusPill(stringResource(R.string.ui_tailnet_needs_login), StatusWarning)
                            waiting -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Ink.secondary)
                            tailnet.status == TailnetState.Status.ERROR -> StatusPill(stringResource(R.string.ui_network_error_short), StatusError)
                            else -> StatusPill(stringResource(R.string.ui_tailnet_off), Ink.secondary, showDot = false)
                        }
                    }

                    when {
                        tailnetRunning || tailnetApproval -> {
                            InsetDivider(14.dp)
                            ListRow(
                                title = stringResource(R.string.tailnet_sign_out),
                                titleColor = StatusError,
                                onClick = { confirmSignOut = true },
                            )
                        }
                        else -> {
                            InsetDivider(14.dp)
                            TailnetSignInChoices(app.tailnet, tailnet, onEnabled = app.sessions::requestBatteryExemption)
                        }
                    }
                }
            }
            val tailnetWarning = when {
                tailnetApproval -> R.string.ui_tailnet_approval_note
                tailnetRunning && tailnet.tagged -> R.string.ui_tailnet_tagged_note
                tailnetRunning && !tailnet.online -> R.string.ui_tailnet_reconnecting_note
                tailnetRunning && !remoteEnabled -> R.string.ui_tailnet_remote_off_note
                else -> null
            }
            GroupFooter(stringResource(tailnetWarning ?: R.string.ui_network_tailnet_footer), warning = tailnetWarning != null)

            // Read-only network & security posture panel
            GroupTitle(stringResource(R.string.ui_group_addresses), Modifier.padding(top = 24.dp))
            val deviceDisplayName = phoneName(context, tailnet)
            InfoPanel {
                InfoSpecItem(
                    label = stringResource(R.string.ui_phone_name),
                    value = deviceDisplayName,
                    hint = stringResource(R.string.ui_network_name_hint),
                    onCopy = { copy(context, deviceDisplayName, R.string.ui_copied) },
                )
                tailnet.accountSummary.takeIf { it.isNotEmpty() }?.let { account ->
                    InfoPanelDivider()
                    InfoSpecItem(
                        label = stringResource(R.string.ui_network_tailnet_account),
                        value = account,
                        hint = stringResource(R.string.ui_network_tailnet_account_hint),
                        onCopy = { copy(context, account, R.string.ui_copied) },
                    )
                }
                tailnet.address?.let { address ->
                    InfoPanelDivider()
                    InfoSpecItem(
                        label = stringResource(R.string.ui_network_tailnet_ip),
                        value = address,
                        hint = tailnet.dnsName.removeSuffix(".").ifEmpty { stringResource(R.string.ui_network_tailnet_ip_hint) },
                        monospace = true,
                        onCopy = { copy(context, address, R.string.ui_copied) },
                    )
                }
                InfoPanelDivider()
                InfoSpecItem(
                    label = stringResource(R.string.ui_network_exposure_label),
                    value = stringResource(if (lan.address != null) R.string.ui_network_exposure_value_lan else R.string.ui_network_exposure_value),
                    hint = stringResource(if (lan.address != null) R.string.ui_network_exposure_hint_lan else R.string.ui_network_exposure_hint),
                )
            }
            Spacer(Modifier.height(32.dp))
        }
    }
}

@Composable
internal fun TailcatConnectionSetting(app: RemoteApp) {
    val accountless by app.accountless.state.collectAsStateWithLifecycle()
    var enabled by remember { mutableStateOf(app.accountless.enabled) }
    val status = when {
        !enabled -> R.string.ui_settings_tailcat_off
        accountless.status == TailnetState.Status.STARTING -> R.string.accountless_starting
        accountless.status == TailnetState.Status.ERROR || !app.accountless.available -> R.string.accountless_unavailable
        accountless.status == TailnetState.Status.RUNNING -> R.string.accountless_ready
        else -> R.string.accountless_waiting
    }
    Card {
        ListRow(stringResource(R.string.accountless_title), stringResource(status),
            leading = { IconTile(RemoteIcons.Link) }) {
            RemoteSwitch(enabled, onCheckedChange = { checked ->
                enabled = checked
                app.accountless.enabled = checked
                if (checked) {
                    if (RemoteService.state == RemoteService.State.RUNNING) app.accountless.start()
                    app.sessions.requestBatteryExemption()
                }
            })
        }
    }
}

/** Every device that may control this phone. */
@Composable
fun DevicesScreen(app: RemoteApp, onBack: () -> Unit, onOpenDevice: (String) -> Unit, onAddDevice: () -> Unit) {
    val trustVersion by app.trust.version.collectAsStateWithLifecycle()
    val snapshot by app.sessions.snapshot.collectAsStateWithLifecycle()
    val devices = remember(trustVersion, snapshot.viewers.size) { app.trust.listDevices() }
    val devicesReadable = remember(trustVersion, snapshot.viewers.size) { app.trust.storageAvailable() }
    SubScreen(stringResource(R.string.ui_devices_title), onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Card {
                devices.forEach { device ->
                    val active = snapshot.viewers.any { it.deviceId == device.id }
                    val status = if (active) stringResource(R.string.ui_in_use_now) else lastSeen(device.lastSeenAtMs)
                    ListRow(deviceLabel(device.name, device.model), listOf(deviceKind(device.platform, device.client), status).filter { it.isNotEmpty() }.joinToString(" · "),
                        leading = { IconTile(deviceIcon(device.platform)) }, onClick = { onOpenDevice(device.id) }) { Chevron() }
                    InsetDivider()
                }
                if (devicesReadable) ListRow(stringResource(R.string.ui_add_device), leading = { IconTile(RemoteIcons.Add) }, onClick = onAddDevice)
            }
            GroupFooter(stringResource(if (devicesReadable) R.string.ui_devices_note else R.string.ui_devices_unavailable))
        }
    }
}

/**
 * One device: what it is, how and when it paired, when and by which routes it connected, and removing it.
 */
@Composable
fun DeviceDetailScreen(app: RemoteApp, deviceId: String, onBack: () -> Unit, onOpenLog: () -> Unit) {
    val trustVersion by app.trust.version.collectAsStateWithLifecycle()
    val snapshot by app.sessions.snapshot.collectAsStateWithLifecycle()
    val logVersion by app.connectionLog.version.collectAsStateWithLifecycle()
    val device = remember(trustVersion) { app.trust.device(deviceId) }
    val history by produceState<LogDigest.DeviceHistory?>(null, deviceId, logVersion) {
        value = withContext(Dispatchers.IO) { runCatching { app.connectionLog.deviceHistory(deviceId) }.getOrNull() }
    }
    var renaming by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    if (device == null) { LaunchedEffect(Unit) { onBack() }; return }
    if (renaming) RenameDialog(device.name, onDone = { name -> renaming = false; if (name != null) app.trust.rename(device.id, name) })
    if (confirmRemove) ConfirmDialog(
        stringResource(R.string.ui_remove_device), stringResource(R.string.ui_remove_device_note, device.name), stringResource(R.string.ui_remove),
        onConfirm = { confirmRemove = false; app.trust.revokeDevice(device.id); onBack() }, onDismiss = { confirmRemove = false },
    )
    val active = snapshot.viewers.firstOrNull { it.deviceId == device.id }
    SubScreen("", onBack = onBack) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(64.dp).background(MaterialTheme.colorScheme.surface, AppShapes.Card), contentAlignment = Alignment.Center) {
                    Icon(deviceIcon(device.platform), null, tint = Ink.primary, modifier = Modifier.size(32.dp))
                }
                Text(deviceLabel(device.name, device.model), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = Ink.primary,
                    modifier = Modifier.padding(top = 12.dp))
                Row(Modifier.padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (active != null) { StateDot(Ink.live, 6.dp); Spacer(Modifier.width(6.dp)) }
                    Text(if (active != null) stringResource(R.string.ui_in_use_route, routeName(active.route.wire))
                        else if (device.lastSeenAtMs > 0) stringResource(R.string.ui_last_seen, lastSeen(device.lastSeenAtMs))
                        else deviceKind(device.platform, device.client),
                        style = MaterialTheme.typography.bodySmall, color = if (active != null) Ink.live else Ink.secondary)
                }
            }

            GroupTitle(stringResource(R.string.ui_group_this_device), Modifier.padding(top = 28.dp))
            Card {
                ListRow(stringResource(R.string.ui_device_name), onClick = { renaming = true }) { TrailingValue(device.name); Chevron() }
                DetailRow(R.string.ui_device_model, com.ybblab.ddremote.DeviceNames.friendlyModel(device.model))
                DetailRow(R.string.ui_device_os, device.os.ifEmpty { platformName(device.platform) })
                DetailRow(R.string.ui_device_client, clientName(device.client))
            }

            GroupTitle(stringResource(R.string.ui_group_pairing), Modifier.padding(top = 24.dp))
            Card {
                DetailRow(R.string.ui_paired_via, stringResource(when (device.via) {
                    PairingRegistry.Via.CODE -> R.string.ui_via_code
                    PairingRegistry.Via.LINK -> R.string.ui_via_link
                    PairingRegistry.Via.QR -> R.string.ui_via_qr
                }), first = true)
                DetailRow(R.string.ui_paired_at, if (device.pairedAtMs > 0) shortDateTime(device.pairedAtMs) else "")
                val last = history?.last
                DetailRow(R.string.ui_last_connected, if (active != null) stringResource(R.string.ui_now)
                    else if (last != null) shortDateTime(last.timeMs) + " · " + routeName(last.route)
                    else if (device.lastSeenAtMs > 0) shortDateTime(device.lastSeenAtMs) else "")
                val routes = history?.routeCounts.orEmpty().entries.sortedByDescending { it.value }
                if (routes.isNotEmpty()) DetailRow(R.string.ui_routes_used,
                    routes.map { (route, count) -> stringResource(R.string.ui_route_times, routeName(route), count) }.joinToString(" · "))
                InsetDivider(14.dp)
                ListRow(stringResource(R.string.ui_see_log), onClick = onOpenLog) { Chevron() }
            }

            Spacer(Modifier.height(24.dp))
            Card {
                ListRow(stringResource(R.string.ui_remove_device), titleColor = StatusError, onClick = { confirmRemove = true })
            }
            GroupFooter(stringResource(R.string.ui_devices_note))
            Spacer(Modifier.height(32.dp))
        }
    }
}

/** A plain label and value; rows with nothing to say are left out. */
@Composable
private fun DetailRow(label: Int, value: String, first: Boolean = false) {
    if (value.isEmpty()) return
    if (!first) InsetDivider(14.dp)
    ListRow(stringResource(label)) {
        Text(value, style = MaterialTheme.typography.bodySmall, color = Ink.secondary, maxLines = 2,
            modifier = Modifier.padding(start = 12.dp).widthIn(max = 220.dp))
    }
}

@Composable
private fun RenameDialog(current: String, onDone: (String?) -> Unit) {
    var text by remember { mutableStateOf(current) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { onDone(null) },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onDone(text) }, enabled = text.isNotBlank()) {
            Text(stringResource(R.string.ui_done)) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { onDone(null) }) { Text(stringResource(R.string.cancel)) } },
        title = { Text(stringResource(R.string.ui_device_name), style = MaterialTheme.typography.titleLarge) },
        text = { OutlinedTextField(text, { text = it.take(48) }, singleLine = true) },
    )
}

/** Which launcher apps controllers can see and open on the virtual screen: the ones ticked, or all of them. */
@Composable
fun AppsScreen(app: RemoteApp, onBack: () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(app.appPolicy.selectedPackages()) }
    var allowAll by remember { mutableStateOf(app.appPolicy.allowsAll()) }
    var apps by remember { mutableStateOf<List<Triple<String, String, Drawable?>>?>(null) }
    LaunchedEffect(Unit) {
        apps = withContext(Dispatchers.IO) {
            val pm = context.packageManager
            pm.queryIntentActivities(android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER), 0)
                .filter { it.activityInfo.packageName != context.packageName }
                .map { Triple(it.loadLabel(pm).toString(), it.activityInfo.packageName, runCatching { it.loadIcon(pm) }.getOrNull()) }
                .distinctBy { it.second }
                .sortedWith(compareBy(java.text.Collator.getInstance()) { it.first })
        }
    }
    SubScreen(stringResource(R.string.ui_apps_row), onBack = onBack) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            item {
                ListRow(stringResource(R.string.ui_apps_all), leading = { IconTile(RemoteIcons.Apps) }, onClick = {
                    allowAll = !allowAll; app.appPolicy.setAllowAll(allowAll)
                }) {
                    RemoteSwitch(allowAll) { allowAll = it; app.appPolicy.setAllowAll(it) }
                }
                GroupFooter(stringResource(if (allowAll) R.string.ui_apps_all_note else R.string.ui_apps_note), warning = allowAll)
                Spacer(Modifier.padding(top = 16.dp))
            }
            val list = apps
            if (list == null) item { CircularProgressIndicator(Modifier.padding(16.dp).size(20.dp), strokeWidth = 2.dp) }
            else items(list, key = { it.second }) { (label, pkg, icon) ->
                val on = allowAll || pkg in allowed
                ListRow(label, leading = {
                    val bitmap = remember(pkg) { icon?.toBitmap(96, 96)?.asImageBitmap() }
                    if (bitmap != null) Image(bitmap, null, Modifier.size(36.dp)) else IconTile(RemoteIcons.Apps)
                }, onClick = if (allowAll) null else ({
                    allowed = if (on) allowed - pkg else allowed + pkg; app.appPolicy.setAllowedPackages(allowed)
                })) {
                    RemoteSwitch(on, enabled = !allowAll) { allowed = if (it) allowed + pkg else allowed - pkg; app.appPolicy.setAllowedPackages(allowed) }
                }
            }
        }
    }
}
