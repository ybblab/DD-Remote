// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ybblab.ddremote.NotificationGate
import com.ybblab.ddremote.R
import com.ybblab.ddremote.RemoteApp
import com.ybblab.ddremote.RemoteService
import com.ybblab.ddremote.tailnet.TailnetManager
import com.ybblab.ddremote.tailnet.TailnetState
import com.ybblab.ddremote.ui.icons.RemoteIcons
import com.ybblab.ddremote.ui.theme.AppShapes
import com.ybblab.ddremote.ui.theme.Ink
import com.ybblab.ddremote.ui.theme.StatusWarning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val SETUP_STEPS = 5

internal val SETUP_PADDING = 24.dp
internal val SETUP_TOP_PADDING = 22.dp
internal val SETUP_BUTTON_HEIGHT = 44.dp
internal val SETUP_LABEL_SIZE = 14.sp
internal val SETUP_BODY_SIZE = 13.sp

/** Keep navigation, progress and the content grid aligned throughout onboarding. */
@Composable
internal fun SetupScaffold(
    onBack: (() -> Unit)? = null,
    step: Int? = null,
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    // Keep the approved white canvas local to the guide, including its action dock.
    MaterialTheme(colorScheme = MaterialTheme.colorScheme.copy(background = MaterialTheme.colorScheme.surface)) {
        Scaffold(
            topBar = {
                Column(Modifier.statusBarsPadding().padding(horizontal = SETUP_PADDING)) {
                    if (onBack != null) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            TextButton(
                                onClick = onBack,
                                modifier = Modifier.heightIn(min = 48.dp),
                                contentPadding = PaddingValues(end = 12.dp),
                            ) {
                                Icon(RemoteIcons.ArrowBack, null, Modifier.size(16.dp), tint = Ink.primary)
                                Spacer(Modifier.width(5.dp))
                                Text(stringResource(R.string.action_back), fontSize = SETUP_BODY_SIZE, color = Ink.primary)
                            }
                            if (step != null) Text(
                                stringResource(R.string.ui_step_count, step, SETUP_STEPS),
                                fontSize = SETUP_BODY_SIZE, color = Ink.secondary,
                                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"),
                            )
                        }
                    }
                    if (step != null) Row(
                        Modifier.fillMaxWidth().padding(bottom = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        repeat(SETUP_STEPS) { index ->
                            Box(Modifier.weight(1f).height(2.dp).clip(CircleShape)
                                .background(if (index < step) Ink.primary else MaterialTheme.colorScheme.outlineVariant))
                        }
                    }
                }
            },
            bottomBar = bottomBar,
            content = content,
        )
    }
}

@Composable
internal fun StepHeader(title: String, description: String? = null) {
    Column(Modifier.fillMaxWidth().padding(bottom = 22.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, modifier = Modifier.semantics { heading() },
            fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.SemiBold, color = Ink.primary)
        if (description != null) Text(
            emphasizeAppName(description), fontSize = SETUP_BODY_SIZE, lineHeight = 20.sp, color = Ink.secondary,
        )
    }
}

@Composable
internal fun SetupOption(
    title: String,
    description: String,
    icon: ImageVector,
    onClick: (() -> Unit)? = null,
    status: String? = null,
) {
    ListRow(
        title, description, leading = { SetupIcon(icon) }, onClick = onClick,
        titleStyle = MaterialTheme.typography.bodyMedium.copy(fontSize = SETUP_LABEL_SIZE, lineHeight = 20.sp),
        subtitleStyle = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 17.sp),
        minHeight = 50.dp,
    ) {
        if (status != null) Text(
            status,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            color = Ink.secondary,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 6.dp).widthIn(max = 78.dp),
        )
        if (onClick != null) Chevron()
    }
}

@Composable
internal fun SetupIcon(icon: ImageVector) {
    IconTile(icon, size = 28.dp, symbolSize = 15.dp)
}

/** Flush-aligned group heading for guided setup pages, aligned to the setup content. */
@Composable
internal fun SetupGroupTitle(
    title: String,
    modifier: Modifier = Modifier,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.bodySmall.copy(
                fontSize = 12.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.SemiBold,
            ),
            color = Ink.primary,
            modifier = Modifier.weight(1f),
        )
        trailing()
    }
}

/** Flush-aligned explanatory note beneath a card in guided setup pages. */
@Composable
internal fun SetupFooter(text: String, modifier: Modifier = Modifier, warning: Boolean = false) {
    Text(
        if (warning) androidx.compose.ui.text.AnnotatedString(text) else emphasizeAppName(text),
        style = MaterialTheme.typography.bodySmall.copy(
            fontSize = 12.sp,
            lineHeight = 18.sp,
        ),
        color = if (warning) StatusWarning else Ink.secondary,
        modifier = modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 8.dp),
    )
}

/** Unified bottom action dock for guided setup pages with consistent margins and optional quiet skip action. */
@Composable
internal fun SetupBottomBar(
    primaryText: String,
    filled: Boolean = true,
    enabled: Boolean = true,
    busy: Boolean = false,
    onPrimary: () -> Unit,
    secondaryText: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .navigationBarsPadding()
            .padding(bottom = if (secondaryText != null) 4.dp else 6.dp),
    ) {
        BottomAction(
            text = primaryText,
            filled = filled,
            enabled = enabled,
            busy = busy,
            horizontalPadding = SETUP_PADDING,
            height = SETUP_BUTTON_HEIGHT,
            includeNavPadding = false,
            labelSize = SETUP_LABEL_SIZE,
            onClick = onPrimary,
        )
        if (secondaryText != null && onSecondary != null) {
            Box(Modifier.fillMaxWidth().padding(bottom = 6.dp), contentAlignment = Alignment.Center) {
                ActionText(secondaryText, color = Ink.secondary, onClick = onSecondary)
            }
        }
    }
}

/** Welcome uses the installed app icon and a short introduction. */
@Composable
fun WelcomeScreen(onStart: () -> Unit) {
    SetupScaffold(bottomBar = {
        SetupBottomBar(primaryText = stringResource(R.string.ui_welcome_start), onPrimary = onStart)
    }) { padding ->
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState())
            .padding(horizontal = SETUP_PADDING, vertical = 32.dp)) {
            val icon = rememberAppIcon()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                icon?.let { Image(it, null, Modifier.size(38.dp)) }
                Text(stringResource(R.string.ui_onboarding_brand), fontSize = SETUP_LABEL_SIZE,
                    fontWeight = FontWeight.SemiBold, color = Ink.primary)
            }
            Spacer(Modifier.height(30.dp))
            StepHeader(stringResource(R.string.ui_welcome_title), stringResource(R.string.ui_welcome_body))
            Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
                WelcomeDetail(RemoteIcons.Smartphone, R.string.ui_feature_private_title,
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) R.string.ui_feature_private_desc_android12
                    else R.string.ui_feature_private_desc,
                )
                WelcomeDetail(RemoteIcons.Shield, R.string.ui_feature_yours_title, R.string.ui_feature_yours_desc)
            }
        }
    }
}

@Composable
private fun WelcomeDetail(icon: ImageVector, title: Int, description: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        SetupIcon(icon)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(stringResource(title), fontSize = SETUP_LABEL_SIZE, fontWeight = FontWeight.Medium, color = Ink.primary)
            Text(stringResource(description), fontSize = 12.sp, lineHeight = 18.sp, color = Ink.secondary)
        }
    }
}

@Composable
internal fun NumberedLine(number: Int, text: String) {
    Row(verticalAlignment = Alignment.Top) {
        Box(Modifier.size(18.dp).background(Ink.fill, CircleShape), contentAlignment = Alignment.Center) {
            Text(number.toString(), fontSize = 11.sp, color = Ink.secondary)
        }
        Spacer(Modifier.width(10.dp))
        Text(emphasizeAppName(text), fontSize = SETUP_BODY_SIZE, lineHeight = 19.sp, color = Ink.secondary, modifier = Modifier.padding(top = 1.dp))
    }
}

private enum class SetupConnection { LAN, TAILSCALE, TAILCAT }

@Composable
fun ConnectionSetupScreen(app: RemoteApp, onBack: () -> Unit, onNext: () -> Unit) {
    var selected by rememberSaveable { mutableStateOf<SetupConnection?>(null) }
    val lan by app.lan.state.collectAsStateWithLifecycle()
    val tailnet by app.tailnet.state.collectAsStateWithLifecycle()
    val accountless by app.accountless.state.collectAsStateWithLifecycle()
    var betaEnabled by rememberSaveable { mutableStateOf(app.accountless.enabled) }
    var lanUnavailable by rememberSaveable { mutableStateOf(false) }
    val goBack = { if (selected != null) selected = null else onBack() }
    BackHandler(enabled = selected != null) { selected = null }
    val running = tailnet.status == TailnetState.Status.RUNNING
    val enabled = lan.enabled || running || betaEnabled

    SetupScaffold(onBack = goBack, step = 2, bottomBar = {
        SetupBottomBar(
            primaryText = stringResource(when {
                selected != null -> R.string.ui_done
                enabled -> R.string.ui_next
                else -> R.string.ui_tailnet_skip
            }),
            filled = selected != null || enabled,
            onPrimary = { if (selected != null) selected = null else onNext() },
        )
    }) { padding ->
        key(selected) {
            Column(Modifier.padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = SETUP_PADDING, vertical = SETUP_TOP_PADDING)) {
                when (selected) {
                    null -> {
                        StepHeader(stringResource(R.string.ui_remote_step_title), stringResource(R.string.ui_setup_connection_desc))
                        Card {
                            SetupOption(stringResource(R.string.lan_title), stringResource(R.string.ui_setup_lan_desc),
                                RemoteIcons.Wifi, { selected = SetupConnection.LAN },
                                stringResource(if (lan.enabled) R.string.ui_setup_connection_on else R.string.ui_setup_connection_off))
                            SettingDivider()
                            SetupOption(stringResource(R.string.accountless_title), stringResource(R.string.ui_setup_tailcat_short),
                                RemoteIcons.Link, { selected = SetupConnection.TAILCAT },
                                stringResource(if (betaEnabled) R.string.ui_setup_connection_on else R.string.ui_setup_connection_off))
                            SettingDivider()
                            SetupOption(stringResource(R.string.ui_setup_tailscale_title), stringResource(R.string.ui_setup_tailscale_desc),
                                RemoteIcons.Globe, { selected = SetupConnection.TAILSCALE }, tailnetStatusText(tailnet, app.tailnet.enabled))
                        }
                        SetupFooter(stringResource(R.string.ui_setup_connection_skip_note))
                    }
                    SetupConnection.LAN -> {
                        StepHeader(stringResource(R.string.lan_title), stringResource(R.string.lan_scope))
                        Card {
                            SettingRow(RemoteIcons.Wifi, stringResource(R.string.lan_title)) {
                                RemoteSwitch(lan.enabled, onCheckedChange = { enabled ->
                                    app.lan.setEnabled(enabled)
                                    lanUnavailable = enabled && !app.lan.state.value.enabled
                                })
                            }
                        }
                        if (lanUnavailable && !lan.enabled) SetupFooter(stringResource(R.string.ui_setup_lan_unavailable), warning = true)
                    }
                    SetupConnection.TAILSCALE -> {
                        StepHeader(stringResource(R.string.ui_setup_tailscale_title), stringResource(R.string.ui_setup_tailscale_desc))
                        Card {
                            when {
                                running -> SetupOption(
                                    tailnetStatusText(tailnet, app.tailnet.enabled),
                                    tailnet.accountSummary.ifEmpty { stringResource(R.string.ui_tailnet_running_note) },
                                    RemoteIcons.Globe,
                                )
                                tailnet.status == TailnetState.Status.NEEDS_APPROVAL -> SetupOption(
                                    stringResource(R.string.ui_tailnet_needs_approval),
                                    stringResource(R.string.ui_tailnet_approval_note),
                                    RemoteIcons.Globe,
                                )
                                else -> TailnetSignInChoices(app.tailnet, tailnet)
                            }
                        }
                        if (running && tailnet.tagged) SetupFooter(stringResource(R.string.ui_tailnet_tagged_note), warning = true)
                        else if (running && !tailnet.online) SetupFooter(stringResource(R.string.ui_tailnet_reconnecting_note), warning = true)
                    }
                    SetupConnection.TAILCAT -> {
                        val status = when {
                            accountless.status == TailnetState.Status.STARTING -> R.string.accountless_starting
                            accountless.status == TailnetState.Status.ERROR || !app.accountless.available -> R.string.accountless_unavailable
                            accountless.status == TailnetState.Status.RUNNING -> R.string.accountless_ready
                            else -> R.string.accountless_waiting
                        }
                        StepHeader(stringResource(R.string.accountless_title), stringResource(R.string.accountless_note))
                        Card {
                            SettingRow(RemoteIcons.Link, stringResource(R.string.ui_setup_tailcat_enable)) {
                                RemoteSwitch(betaEnabled, enabled = app.accountless.available, onCheckedChange = { enabled ->
                                    betaEnabled = enabled
                                    app.accountless.enabled = enabled
                                    if (enabled && RemoteService.state == RemoteService.State.RUNNING) app.accountless.start()
                                })
                            }
                        }
                        if (betaEnabled || !app.accountless.available) SetupFooter(stringResource(status))
                        SetupGroupTitle(stringResource(R.string.ui_setup_tailcat_how), Modifier.padding(top = 20.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            // The header above already says what Tailcat is; the steps say how it connects.
                            NumberedLine(1, stringResource(R.string.ui_setup_tailcat_direct))
                            NumberedLine(2, stringResource(R.string.ui_setup_tailcat_relay))
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private enum class TailnetLogin(val icon: ImageVector, val title: Int, val description: Int) {
    BROWSER(RemoteIcons.Globe, R.string.ui_tailnet_open_browser, R.string.ui_tailnet_browser_desc),
    QR(RemoteIcons.QrCode, R.string.ui_tailnet_qr, R.string.ui_tailnet_qr_desc),
    COMPUTER(RemoteIcons.Laptop, R.string.ui_tailnet_copy, R.string.ui_tailnet_copy_desc),
}

@Composable
internal fun TailnetSignInChoices(manager: TailnetManager, state: TailnetState, onEnabled: () -> Unit = {}) {
    val context = LocalContext.current
    var method by rememberSaveable { mutableStateOf<TailnetLogin?>(null) }
    var openBrowser by rememberSaveable { mutableStateOf(false) }
    val loginUrl = state.loginUrl.takeIf { state.status == TailnetState.Status.NEEDS_LOGIN }
    val waiting = state.status == TailnetState.Status.STARTING ||
        (state.status == TailnetState.Status.NEEDS_LOGIN && loginUrl == null)

    LaunchedEffect(loginUrl, openBrowser) {
        if (openBrowser && loginUrl != null) {
            openBrowser = false
            if (!openUrl(context, loginUrl)) {
                Toast.makeText(context, R.string.ui_tailnet_browser_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }

    TailnetLogin.entries.forEachIndexed { index, option ->
        if (index > 0) InsetDivider(55.dp)
        val selected = method == option
        val expanded = selected && option != TailnetLogin.BROWSER && loginUrl != null
        ListRow(
            title = stringResource(option.title), subtitle = stringResource(option.description),
            leading = { IconTile(option.icon) },
            onClick = if (manager.available) ({
                method = if (expanded) null else option
                openBrowser = option == TailnetLogin.BROWSER
                if (loginUrl == null && !waiting) {
                    if (state.status == TailnetState.Status.ERROR) manager.stop()
                    if (manager.enabled) manager.start() else manager.enabled = true
                    onEnabled()
                }
            }) else null,
        ) {
            when {
                selected && waiting -> CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Ink.primary)
                expanded -> Icon(RemoteIcons.ChevronUp, null, Modifier.size(16.dp), tint = Ink.secondary)
                manager.available -> Chevron()
            }
        }
        if (expanded) {
            if (option == TailnetLogin.QR) TailnetQrLink(loginUrl)
            else Box(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                SecondaryButton(stringResource(R.string.ui_tailnet_copy_short), icon = RemoteIcons.Link) {
                    copy(context, loginUrl, R.string.tailnet_link_copied, sensitive = true)
                }
            }
        }
    }
    if (state.status == TailnetState.Status.ERROR || state.status == TailnetState.Status.UNAVAILABLE) {
        Box(Modifier.padding(bottom = 10.dp)) {
            GroupFooter(tailnetStatusText(state, manager.enabled), warning = true)
        }
    }
}

@Composable
private fun TailnetQrLink(loginUrl: String) {
    key(loginUrl) {
        val bitmap by produceState<android.graphics.Bitmap?>(null) {
            value = withContext(Dispatchers.Default) { generateQrBitmap(loginUrl) }
        }
        Column(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val image = bitmap
            if (image == null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            else Surface(shape = AppShapes.Control, color = Color.White, border = BorderStroke(0.5.dp, Ink.cardBorder)) {
                Image(image.asImageBitmap(), stringResource(R.string.ui_tailnet_qr), Modifier.padding(10.dp).size(176.dp))
            }
            Text(stringResource(R.string.ui_tailnet_qr_help), style = MaterialTheme.typography.bodySmall,
                color = Ink.secondary, textAlign = TextAlign.Center)
        }
    }
}

@Composable
fun NotificationSetupScreen(onBack: () -> Unit, onNext: () -> Unit) {
    val context = LocalContext.current
    var ready by remember { mutableStateOf(NotificationGate.ready(context)) }
    var asked by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { ready = NotificationGate.ready(context) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        asked = true
        ready = NotificationGate.ready(context)
    }
    SetupScaffold(
        onBack = onBack,
        step = 4,
        bottomBar = {
            SetupBottomBar(
                primaryText = stringResource(
                    when {
                        ready -> R.string.ui_next
                        !asked && NotificationGate.needsPermission(context) -> R.string.ui_state_notifications_fix
                        else -> R.string.ui_open_settings
                    }
                ),
                onPrimary = {
                    when {
                        ready -> onNext()
                        !asked && NotificationGate.needsPermission(context) -> launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        else -> runCatching { context.startActivity(NotificationGate.settingsIntent(context)) }
                    }
                },
                secondaryText = if (!ready) stringResource(R.string.ui_setup_notifications_later) else null,
                onSecondary = if (!ready) onNext else null,
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SETUP_PADDING, vertical = SETUP_TOP_PADDING),
        ) {
            StepHeader(stringResource(R.string.ui_setup_notifications_title), stringResource(R.string.ui_setup_notifications_desc))
            Card(contentPadding = PaddingValues(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                    SetupIcon(RemoteIcons.Notifications)
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(stringResource(R.string.ui_setup_notification_preview), fontSize = SETUP_LABEL_SIZE,
                            fontWeight = FontWeight.Medium, color = Ink.primary)
                        Text(stringResource(R.string.ui_setup_notifications_r1_desc), fontSize = 12.sp, color = Ink.secondary)
                        Text(stringResource(R.string.ui_stop_remote), fontSize = 12.sp,
                            fontWeight = FontWeight.Medium, color = Ink.primary, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }
            if (!ready) SetupFooter(stringResource(R.string.ui_setup_notifications_requirement))
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
internal fun tailnetStatusText(state: TailnetState, enabled: Boolean): String = when (state.status) {
    TailnetState.Status.UNAVAILABLE -> stringResource(R.string.tailnet_unavailable)
    TailnetState.Status.OFF -> stringResource(if (enabled) R.string.tailnet_starting else R.string.ui_tailnet_off)
    TailnetState.Status.STARTING -> stringResource(R.string.tailnet_starting)
    TailnetState.Status.NEEDS_LOGIN -> stringResource(R.string.ui_tailnet_needs_login)
    TailnetState.Status.NEEDS_APPROVAL -> stringResource(R.string.ui_tailnet_needs_approval)
    TailnetState.Status.RUNNING -> when {
        state.tagged -> stringResource(R.string.ui_tailnet_tagged)
        !state.online -> stringResource(R.string.ui_tailnet_reconnecting)
        else -> stringResource(R.string.ui_tailnet_signed_in)
    }
    TailnetState.Status.ERROR -> stringResource(R.string.tailnet_error, state.message)
}

/**
 * The last step: which apps may be opened and what to do on the controlling device. Remote then comes on by
 * itself, as it does from here on whenever it can.
 */
@Composable
fun ReadyScreen(onBack: () -> Unit, onOpenApps: () -> Unit, onDone: () -> Unit) {
    SetupScaffold(
        onBack = onBack,
        step = 5,
        bottomBar = {
            SetupBottomBar(primaryText = stringResource(R.string.ui_start_using), onPrimary = onDone)
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SETUP_PADDING, vertical = SETUP_TOP_PADDING),
        ) {
            StepHeader(stringResource(R.string.ui_ready_title), stringResource(R.string.ui_ready_desc))
            SetupGroupTitle(stringResource(R.string.ui_setup_optional))
            Card {
                // A new phone allows no app yet, so the controller would open on an empty desktop: say so here.
                val app = LocalContext.current.applicationContext as RemoteApp
                SetupOption(stringResource(R.string.ui_apps_row), stringResource(R.string.ui_setup_apps_desc),
                    RemoteIcons.Apps, onClick = onOpenApps, status = appsScope(app))
            }
            SetupGroupTitle(stringResource(R.string.ui_ready_on_other), Modifier.padding(top = 24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                NumberedLine(1, stringResource(R.string.ui_ready_how1))
                NumberedLine(2, stringResource(R.string.ui_ready_how2))
                NumberedLine(3, stringResource(R.string.ui_ready_how3))
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
internal fun appsScope(app: RemoteApp): String =
    if (app.appPolicy.allowsAll()) stringResource(R.string.ui_apps_all_count)
    else app.appPolicy.allowedPackages().size.let {
        if (it == 0) stringResource(R.string.ui_apps_none) else pluralStringResource(R.plurals.ui_apps_count, it, it)
    }

/** A round coloured dot telling a state: green for working, amber for attention, grey for off. */
@Composable
internal fun StateDot(color: androidx.compose.ui.graphics.Color, size: androidx.compose.ui.unit.Dp = 8.dp) {
    Box(Modifier.size(size).background(color, CircleShape))
}

internal fun openUrl(context: Context, url: String): Boolean =
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess

internal fun copy(context: Context, text: String, toast: Int, sensitive: Boolean = false) {
    val clip = ClipData.newPlainText("dd-remote", text)
    if (sensitive) {
        clip.description.extras = android.os.PersistableBundle().apply {
            putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true)
        }
    }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
    Toast.makeText(context, toast, Toast.LENGTH_SHORT).show()
}

@Composable
internal fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { androidx.compose.material3.TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(text, style = MaterialTheme.typography.bodyMedium) },
    )
}
