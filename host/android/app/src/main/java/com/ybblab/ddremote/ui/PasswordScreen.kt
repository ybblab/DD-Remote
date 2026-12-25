// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ybblab.ddremote.AccessLock
import com.ybblab.ddremote.ConnectionLog
import com.ybblab.ddremote.R
import com.ybblab.ddremote.RemoteApp
import com.ybblab.ddremote.ui.icons.RemoteIcons
import com.ybblab.ddremote.ui.theme.AppShapes
import com.ybblab.ddremote.ui.theme.Ink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicBoolean

private enum class PasswordSavePhase { IDLE, VERIFYING, SAVING }
private enum class PasswordEntryMode { INITIAL, CHANGE }

/** What saving the access password needs from the phone's owner first. */
internal enum class PasswordOwnerCheck { VERIFY, SAVE_DIRECTLY, NEEDS_SCREEN_LOCK }

/**
 * A phone with a screen lock always confirms its owner. Without one there is nothing the system can verify, so the
 * first password is saved directly; changing an existing password still needs a screen lock to verify against.
 */
internal fun passwordOwnerCheck(deviceSecure: Boolean?, changing: Boolean): PasswordOwnerCheck = when {
    deviceSecure == true -> PasswordOwnerCheck.VERIFY
    changing || deviceSecure == null -> PasswordOwnerCheck.NEEDS_SCREEN_LOCK
    else -> PasswordOwnerCheck.SAVE_DIRECTLY
}

private fun Context.isDeviceSecure(): Boolean? =
    getSystemService(KeyguardManager::class.java)?.isDeviceSecure

internal fun passwordFailureMessage(failure: AccessLock.SaveFailure?): Int = when (failure) {
    AccessLock.SaveFailure.KEY -> R.string.ui_password_key_failed
    AccessLock.SaveFailure.STORAGE -> R.string.ui_password_storage_failed
    AccessLock.SaveFailure.ALREADY_SET -> R.string.ui_password_already_set
    null -> R.string.ui_password_save_failed
}

private fun logPasswordFailure(step: String, error: Throwable) {
    // Exception messages can include data provided by the caller or the platform.
    Log.e("DDRemote", "Access password $step failed (${error.javaClass.simpleName})")
}

/** Sets the mandatory password and checks the owner when the device has a secure screen lock. */
@Composable
fun PasswordScreen(app: RemoteApp, onBack: () -> Unit, setup: Boolean = false, onNext: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val set by app.lock.isSet.collectAsStateWithLifecycle()
    var entry by remember { mutableStateOf<PasswordEntryMode?>(null) }
    var phase by remember { mutableStateOf(PasswordSavePhase.IDLE) }
    var issue by remember { mutableStateOf<Int?>(null) }
    var needsScreenLock by remember { mutableStateOf(false) }
    var verificationSignal by remember { mutableStateOf<CancellationSignal?>(null) }
    var pendingPassword by remember { mutableStateOf<String?>(null) }
    var showCredentialFallback by remember { mutableStateOf(false) }
    // Each owner check gets a number; a late callback from a cancelled or replaced check must not touch the new one.
    var verificationRequest by remember { mutableIntStateOf(0) }
    var credentialResultHandler by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    val credentialLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val handler = credentialResultHandler
        credentialResultHandler = null
        handler?.invoke(result.resultCode == Activity.RESULT_OK)
    }
    val checkTitle = stringResource(R.string.ui_owner_check)
    val cancelVerification = {
        verificationRequest++
        verificationSignal?.cancel()
        verificationSignal = null
        credentialResultHandler = null
        pendingPassword = null
        if (phase == PasswordSavePhase.VERIFYING) phase = PasswordSavePhase.IDLE
    }
    val launchSystemLockCheck: (title: String, onCancelled: () -> Unit, onConfirmed: () -> Unit) -> Boolean = { title, onCancelled, onConfirmed ->
        val keyguard = context.getSystemService(KeyguardManager::class.java)
        @Suppress("DEPRECATION")
        val intent = runCatching { keyguard?.createConfirmDeviceCredentialIntent(title, null) }.getOrNull()
        if (intent == null) {
            false
        } else {
            credentialResultHandler = { ok -> if (ok) onConfirmed() else onCancelled() }
            runCatching { credentialLauncher.launch(intent); true }.getOrElse {
                credentialResultHandler = null
                false
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { cancelVerification() }
    }
    LaunchedEffect(phase) {
        showCredentialFallback = false
        if (phase == PasswordSavePhase.VERIFYING) {
            delay(VERIFY_FALLBACK_DELAY_MS)
            if (phase == PasswordSavePhase.VERIFYING) showCredentialFallback = true
        }
    }
    val editPassword: () -> Unit = {
        issue = null
        if (!app.lock.isSet.value) {
            entry = PasswordEntryMode.INITIAL
        } else if (context.isDeviceSecure() == true) {
            val request = ++verificationRequest
            verificationSignal?.cancel()
            verificationSignal = confirmOwner(
                context = context,
                title = checkTitle,
                launchDeviceCredential = launchSystemLockCheck,
                onCancelled = {
                    if (request == verificationRequest) {
                        verificationSignal = null
                        issue = R.string.ui_password_verification_incomplete
                    }
                },
                onConfirmed = {
                    if (request == verificationRequest) {
                        verificationSignal = null
                        entry = PasswordEntryMode.CHANGE
                    }
                },
            )
        } else needsScreenLock = true
    }

    if (needsScreenLock) {
        ConfirmDialog(
            stringResource(R.string.ui_password_screen_lock), stringResource(R.string.ui_password_screen_lock_desc),
            stringResource(R.string.ui_open_settings),
            onConfirm = {
                needsScreenLock = false
                context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS))
            },
            onDismiss = { needsScreenLock = false },
        )
    }

    if (entry != null || (setup && !set)) {
        val changing = entry == PasswordEntryMode.CHANGE
        val leaveEntry = {
            cancelVerification()
            entry = null
            issue = null
        }
        val goBack = {
            cancelVerification()
            if (setup) onBack() else leaveEntry()
        }
        val saving = phase == PasswordSavePhase.SAVING
        val verifying = phase == PasswordSavePhase.VERIFYING
        BackHandler { if (!saving) goBack() }
        val commitPassword: (String) -> Unit = { password ->
            phase = PasswordSavePhase.SAVING
            issue = null
            pendingPassword = null
            verificationSignal = null
            scope.launch {
                try {
                    withContext(Dispatchers.Default) {
                        app.lock.set(password, initialOnly = !changing)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    val failure = (error as? AccessLock.SaveException)?.failure
                    logPasswordFailure(failure?.name ?: "save", error.cause ?: error)
                    if (failure == AccessLock.SaveFailure.ALREADY_SET) leaveEntry()
                    issue = passwordFailureMessage(failure)
                    return@launch
                } finally {
                    phase = PasswordSavePhase.IDLE
                }

                leaveEntry()
                app.scope.launch(Dispatchers.IO) {
                    runCatching {
                        app.connectionLog.append(
                            ConnectionLog.Type.PASSWORD,
                            JSONObject().put("action", if (changing) "changed" else "set"),
                        )
                    }.onFailure { logPasswordFailure("audit", it) }
                }
                val notice = try {
                    app.sessions.retry()
                    if (changing) R.string.ui_password_changed_toast else R.string.ui_password_on_toast
                } catch (error: Exception) {
                    logPasswordFailure("session restart", error)
                    R.string.ui_password_saved_retry_service
                }
                runCatching { Toast.makeText(context, notice, Toast.LENGTH_SHORT).show() }
                    .onFailure { logPasswordFailure("notice", it) }
                if (setup) {
                    try {
                        onNext()
                    } catch (error: Exception) {
                        logPasswordFailure("setup navigation", error)
                        issue = R.string.ui_password_saved_continue
                    }
                }
            }
        }
        val requestVerification: (String, Boolean) -> Unit = { password, credentialOnly ->
            val request = ++verificationRequest
            verificationSignal?.cancel()
            pendingPassword = password
            issue = null
            phase = PasswordSavePhase.VERIFYING
            val signal = confirmOwner(
                context = context,
                title = checkTitle,
                credentialOnly = credentialOnly,
                launchDeviceCredential = launchSystemLockCheck,
                onCancelled = {
                    if (request == verificationRequest) {
                        verificationSignal = null
                        pendingPassword = null
                        issue = R.string.ui_password_verification_incomplete
                        if (phase == PasswordSavePhase.VERIFYING) phase = PasswordSavePhase.IDLE
                    }
                },
                onConfirmed = {
                    if (request == verificationRequest && phase == PasswordSavePhase.VERIFYING) commitPassword(password)
                },
            )
            // confirmOwner may already have finished synchronously (for example when the prompt could not start).
            if (request == verificationRequest && phase == PasswordSavePhase.VERIFYING) verificationSignal = signal
        }
        PasswordEntry(
            changing = changing,
            setup = setup,
            ownerCheck = context.isDeviceSecure() == true,
            busy = saving || verifying,
            verifyingFallback = verifying && showCredentialFallback,
            issue = issue,
            onBack = { if (!saving) goBack() },
            onUseScreenLock = {
                pendingPassword?.let { requestVerification(it, true) }
            },
            onCancelVerify = cancelVerification,
        ) { password ->
            if (phase != PasswordSavePhase.IDLE) return@PasswordEntry
            if (changing) {
                commitPassword(password)
                return@PasswordEntry
            }
            when (passwordOwnerCheck(context.isDeviceSecure(), changing = app.lock.isSet.value)) {
                PasswordOwnerCheck.VERIFY -> requestVerification(password, false)
                PasswordOwnerCheck.SAVE_DIRECTLY -> commitPassword(password)
                PasswordOwnerCheck.NEEDS_SCREEN_LOCK -> needsScreenLock = true
            }
        }
        return
    }

    SubScreen(
        title = if (setup) "" else stringResource(R.string.ui_password_title),
        onBack = onBack,
        setupStep = if (setup) 3 else null,
        bottomBar = {
            if (setup) {
                SetupBottomBar(
                    primaryText = stringResource(if (set) R.string.ui_next else R.string.ui_password_new_title),
                    onPrimary = if (set) onNext else editPassword,
                )
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = if (setup) SETUP_PADDING else 16.dp, vertical = if (setup) SETUP_TOP_PADDING else 12.dp),
        ) {
            if (setup) {
                StepHeader(
                    title = stringResource(R.string.ui_password_new_title),
                    description = stringResource(R.string.ui_setup_password_desc),
                )
            } else {
                Card {
                    SettingRow(RemoteIcons.Lock, stringResource(if (set) R.string.ui_password_change else R.string.ui_password_new_title),
                        onClick = editPassword) { Chevron() }
                }
                GroupFooter(stringResource(R.string.ui_password_note))
            }
            issue?.let { message ->
                if (setup) SetupFooter(stringResource(message), warning = true)
                else GroupFooter(stringResource(message), warning = true)
            }
            if (setup) SetupGroupTitle(stringResource(R.string.ui_password_rules_title))
            else GroupTitle(stringResource(R.string.ui_password_rules_title), Modifier.padding(top = 24.dp))
            InfoPanel {
                InfoRuleItem(stringResource(R.string.ui_password_rule_wait), stringResource(R.string.ui_password_rule_wait_desc))
                InfoPanelDivider()
                InfoRuleItem(stringResource(R.string.ui_password_rule_remove), stringResource(R.string.ui_password_rule_remove_desc))
                InfoPanelDivider()
                InfoRuleItem(stringResource(R.string.ui_password_rule_alert), stringResource(R.string.ui_password_rule_alert_desc))
            }
            if (setup) SetupFooter(stringResource(R.string.ui_password_forgot))
            else GroupFooter(stringResource(R.string.ui_password_forgot))
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PasswordEntry(
    changing: Boolean,
    setup: Boolean,
    ownerCheck: Boolean,
    busy: Boolean,
    verifyingFallback: Boolean,
    issue: Int?,
    onBack: () -> Unit,
    onUseScreenLock: () -> Unit,
    onCancelVerify: () -> Unit,
    onDone: (String) -> Unit,
) {
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var visible by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val focus = remember { FocusRequester() }
    if (!setup) LaunchedEffect(Unit) { focus.requestFocus() }
    val submit = {
        if (!busy) {
            error = when (AccessLock.problem(first)) {
                AccessLock.Problem.LENGTH -> R.string.ui_password_length
                AccessLock.Problem.SIMPLE -> R.string.ui_password_simple
                null -> if (first != second) R.string.ui_password_mismatch else null
            }
            if (error == null) onDone(first)
        }
    }
    val horizontal = if (setup) SETUP_PADDING else 16.dp
    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Ink.primary,
        unfocusedBorderColor = Ink.cardBorder,
        focusedContainerColor = Color.Transparent,
        unfocusedContainerColor = Ink.fill,
        cursorColor = Ink.primary,
        focusedLabelColor = Ink.primary,
        unfocusedLabelColor = Ink.secondary,
    )
    val transformation = if (visible) VisualTransformation.None else PasswordVisualTransformation()
    val pageTitle = stringResource(if (changing) R.string.ui_password_change_title else R.string.ui_password_new_title)
    SubScreen(
        title = if (setup) "" else pageTitle,
        onBack = onBack,
        setupStep = if (setup) 3 else null,
        bottomBar = {
            Column(Modifier.imePadding()) {
                if (verifyingFallback) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = horizontal, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            stringResource(R.string.ui_password_verifying_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = Ink.secondary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            PillButton(stringResource(R.string.ui_password_use_screen_lock), onClick = onUseScreenLock)
                            PillButton(stringResource(R.string.action_cancel), onClick = onCancelVerify)
                        }
                    }
                }
                BottomAction(
                    text = stringResource(if (setup) R.string.ui_setup_password_save else R.string.ui_password_save),
                    enabled = !busy,
                    busy = busy,
                    horizontalPadding = horizontal,
                    height = if (setup) SETUP_BUTTON_HEIGHT else 44.dp,
                    labelSize = if (setup) SETUP_LABEL_SIZE else 14.5.sp,
                ) { submit() }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontal, vertical = if (setup) SETUP_TOP_PADDING else 8.dp),
        ) {
            if (setup) {
                StepHeader(pageTitle, stringResource(R.string.ui_setup_password_desc))
            }
            val fields: @Composable () -> Unit = {
                Column(
                    modifier = if (setup) Modifier else Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = first,
                        onValueChange = { first = it.filterNot(Char::isISOControl); error = null },
                        singleLine = true,
                        enabled = !busy,
                        shape = AppShapes.Control,
                        colors = fieldColors,
                        textStyle = if (setup) MaterialTheme.typography.bodyMedium.copy(fontSize = SETUP_LABEL_SIZE)
                            else MaterialTheme.typography.bodyLarge,
                        label = { Text(stringResource(R.string.ui_password_field), fontSize = if (setup) SETUP_BODY_SIZE else androidx.compose.ui.unit.TextUnit.Unspecified) },
                        visualTransformation = transformation,
                        trailingIcon = {
                            IconButton(onClick = { visible = !visible }) {
                                Icon(
                                    if (visible) RemoteIcons.EyeOff else RemoteIcons.Eye,
                                    contentDescription = stringResource(if (visible) R.string.ui_password_hide else R.string.ui_password_show),
                                    tint = Ink.secondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
                        modifier = Modifier.fillMaxWidth().focusRequester(focus),
                    )
                    OutlinedTextField(
                        value = second,
                        onValueChange = { second = it.filterNot(Char::isISOControl); error = null },
                        singleLine = true,
                        enabled = !busy,
                        shape = AppShapes.Control,
                        colors = fieldColors,
                        textStyle = if (setup) MaterialTheme.typography.bodyMedium.copy(fontSize = SETUP_LABEL_SIZE)
                            else MaterialTheme.typography.bodyLarge,
                        label = { Text(stringResource(R.string.ui_password_again), fontSize = if (setup) SETUP_BODY_SIZE else androidx.compose.ui.unit.TextUnit.Unspecified) },
                        visualTransformation = transformation,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (setup) fields() else Card { fields() }
            val message = error ?: issue
            if (setup) SetupFooter(stringResource(message ?: R.string.ui_setup_password_min), warning = message != null)
            else GroupFooter(stringResource(message ?: R.string.ui_password_hint), warning = message != null)
            if (setup) {
                if (ownerCheck) SetupFooter(stringResource(R.string.ui_setup_password_owner))
                Spacer(Modifier.height(12.dp))
                SetupOption(stringResource(R.string.ui_setup_password_guard),
                    stringResource(R.string.ui_setup_password_protection), RemoteIcons.Shield)
            }
        }
    }
}

private const val VERIFY_FALLBACK_DELAY_MS = 3_500L

/**
 * Picks the safest authenticator mask for [BiometricPrompt]: combine strong biometrics with device credential only
 * when strong biometrics are actually ready; otherwise go straight to device credential to avoid OEM combined-dialog hangs.
 */
internal fun preferredOwnerAuthenticators(strongBiometricStatus: Int, credentialOnly: Boolean): Int =
    if (!credentialOnly && strongBiometricStatus == BiometricManager.BIOMETRIC_SUCCESS) {
        Authenticators.BIOMETRIC_STRONG or Authenticators.DEVICE_CREDENTIAL
    } else {
        Authenticators.DEVICE_CREDENTIAL
    }

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** Verifies the owner with a secure screen lock or biometrics before [onConfirmed]. */
internal fun confirmOwner(
    context: Context,
    title: String,
    credentialOnly: Boolean = false,
    launchDeviceCredential: ((title: String, onCancelled: () -> Unit, onConfirmed: () -> Unit) -> Boolean)? = null,
    onCancelled: () -> Unit = {},
    onConfirmed: () -> Unit,
): CancellationSignal? {
    val keyguard = context.getSystemService(KeyguardManager::class.java)
    if (keyguard?.isDeviceSecure != true) {
        onCancelled()
        return null
    }
    val strongStatus = runCatching {
        context.getSystemService(BiometricManager::class.java)?.canAuthenticate(Authenticators.BIOMETRIC_STRONG)
    }.getOrNull() ?: BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE
    val authenticators = preferredOwnerAuthenticators(strongStatus, credentialOnly)
    // On OEM ROMs where BiometricPrompt(DEVICE_CREDENTIAL) hangs silently without callback,
    // use KeyguardManager's direct screen-lock Activity intent whenever credential-only is chosen.
    if (authenticators == Authenticators.DEVICE_CREDENTIAL &&
        launchDeviceCredential?.invoke(title, onCancelled, onConfirmed) == true
    ) {
        return null
    }
    val signal = CancellationSignal()
    val finished = AtomicBoolean(false)
    val complete: (() -> Unit) -> Unit = { action ->
        if (finished.compareAndSet(false, true)) action()
    }
    val promptContext = context.findActivity() ?: context
    val started = runCatching {
        BiometricPrompt.Builder(promptContext)
            .setTitle(title)
            .setAllowedAuthenticators(authenticators)
            .build()
            .authenticate(signal, promptContext.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = complete(onConfirmed)
                override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) = complete(onCancelled)
            })
    }
    if (started.isFailure) {
        Log.w("DDRemote", "Owner verification could not start (${started.exceptionOrNull()?.javaClass?.simpleName})")
        if (launchDeviceCredential?.invoke(title, { complete(onCancelled) }, { complete(onConfirmed) }) == true) {
            return null
        }
        complete(onCancelled)
        return null
    }
    return signal
}

/** The access password's state in a word, for the settings row. */
@Composable
internal fun passwordState(app: RemoteApp): String {
    val set by app.lock.isSet.collectAsStateWithLifecycle()
    return stringResource(if (set) R.string.ui_password_on else R.string.ui_password_pending)
}
