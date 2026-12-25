// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.access

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * How the engine gets the shell identity it runs as. All four end in the same place, the engine running as
 * the Android shell (uid 2000) started from this APK; only the door differs.
 * - [WIRELESS]: Wireless debugging, paired once from this phone. No root, no other app.
 * - [NETWORK]: an existing classic ADB listener on this phone.
 * - [SHIZUKU]: the Shizuku app, running as the shell or as root, starts it on request.
 * - [ROOT]: the phone's root manager (Magisk, KernelSU, APatch) drops to the shell identity.
 *
 * [recoversAfterReboot] says whether the engine can be started again after a restart without a person
 * touching the phone, which is what remote use cares about.
 */
enum class AccessMethod(val needsWifiToStart: Boolean, val recoversAfterReboot: Boolean) {
    WIRELESS(needsWifiToStart = true, recoversAfterReboot = false),
    NETWORK(needsWifiToStart = false, recoversAfterReboot = false),
    SHIZUKU(needsWifiToStart = false, recoversAfterReboot = false),
    ROOT(needsWifiToStart = false, recoversAfterReboot = true),
}

/** The chosen [AccessMethod], kept across restarts, and the privileged launchers. */
class Access(context: Context) {
    private val prefs = context.getSharedPreferences("remote_settings", Context.MODE_PRIVATE)
    private val _method = MutableStateFlow(
        AccessMethod.entries.firstOrNull { it.name == prefs.getString(KEY_METHOD, null) } ?: AccessMethod.WIRELESS,
    )
    val method: StateFlow<AccessMethod> = _method.asStateFlow()
    val root = RootShell(context)
    val shizuku = ShizukuShell(context)

    fun select(method: AccessMethod) {
        prefs.edit().putString(KEY_METHOD, method.name).apply()
        _method.value = method
    }

    private companion object {
        const val KEY_METHOD = "access_method"
    }
}
