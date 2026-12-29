// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote

import android.content.Context
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject

/**
 * Turns the engine's reports of camera, microphone and location use on the virtual screen into what the owner
 * sees: one notification per use, live while it lasts, and a pair of entries (start, end) in the connection log.
 * Uses are reported whether or not a controller is connected at that moment: an app left recording after the
 * controller went away is exactly what the owner must hear about.
 */
class SensitiveUseMonitor(private val context: Context, private val log: ConnectionLog) : EngineBridge.StateListener {
    private class Use(val notificationId: Int, val label: String, val devices: List<String>, val startedAt: Long)

    private val uses = HashMap<String, Use>()
    /** Uses that just ended, kept briefly: an app that turns the camera off and on again is still one use. */
    private val ended = HashMap<String, Pair<Use, Long>>()

    override fun onState(json: String) {
        if (json.contains("\"$ACCESS_TYPE\"")) return onAccess(json)
        if (!json.contains("\"sensitive_use\"")) return
        val message = runCatching { JSONObject(json) }.getOrNull() ?: return
        if (message.optString("type") != TYPE) return
        val kind = message.optString("kind").takeIf { it in KINDS } ?: return
        val packageName = message.optString("package").takeIf { PACKAGE_NAME.matches(it) } ?: return
        val active = message.optBoolean("active")
        synchronized(uses) {
            val key = "$kind|$packageName"
            if (active) {
                if (uses.containsKey(key)) return
                val now = SystemClock.elapsedRealtime()
                val viewers = RemoteService.viewers()
                val label = label(packageName)
                val resumed = ended.remove(key)?.takeIf { now - it.second < RESUME_WINDOW_MS }?.first
                val devices = (resumed?.devices.orEmpty() + viewers.map { it.name }).distinct()
                log.append(ConnectionLog.Type.SENSITIVE_USE, JSONObject()
                    .put("kind", kind).put("package", packageName).put("label", label).put("active", true)
                    .put("sessions", JSONArray(viewers.map { it.session }.distinct()))
                    .put("devices", JSONArray(viewers.map { it.name }.distinct())))
                val id = SecurityAlerts.sensitiveUseStarted(context, kind, label, packageName, devices, resumed?.notificationId)
                uses[key] = Use(id, label, devices, resumed?.startedAt ?: now)
            } else {
                val use = uses.remove(key) ?: return
                val now = SystemClock.elapsedRealtime()
                ended.entries.removeAll { now - it.value.second >= RESUME_WINDOW_MS }
                ended[key] = use to now
                val durationMs = (now - use.startedAt).coerceAtLeast(0L)
                log.append(ConnectionLog.Type.SENSITIVE_USE, JSONObject()
                    .put("kind", kind).put("package", packageName).put("label", use.label).put("active", false)
                    .put("durationMs", durationMs)
                    .put("sessions", JSONArray(RemoteService.viewers().map { it.session }.distinct())))
                SecurityAlerts.sensitiveUseEnded(context, use.notificationId, kind, use.label, use.devices, durationMs)
            }
        }
    }

    /**
     * A minute's worth of one permission used by one app on the virtual screen ([AppAccessWatcher] in the
     * engine folds them): one log entry with how many accesses there were, from when to when, and who was
     * connected. These come too often for a notification each; the log shows them with the use they belong to.
     */
    private fun onAccess(json: String) {
        val message = runCatching { JSONObject(json) }.getOrNull() ?: return
        if (message.optString("type") != ACCESS_TYPE) return
        val kind = message.optString("kind").takeIf { it in ACCESS_KINDS } ?: return
        val packageName = message.optString("package").takeIf { PACKAGE_NAME.matches(it) } ?: return
        val count = message.optInt("count").takeIf { it > 0 } ?: return
        val viewers = RemoteService.viewers()
        log.append(ConnectionLog.Type.APP_ACCESS, JSONObject()
            .put("kind", kind).put("package", packageName).put("label", label(packageName)).put("count", count)
            .put("firstMs", message.optLong("firstMs")).put("lastMs", message.optLong("lastMs"))
            .put("sessions", JSONArray(viewers.map { it.session }.distinct()))
            .put("devices", JSONArray(viewers.map { it.name }.distinct())))
    }

    /** Every use still open ends now: the engine that reported them stopped, so no end will come. */
    fun endAll() {
        val open = synchronized(uses) { uses.keys.toList() }
        open.forEach { key ->
            val (kind, packageName) = key.split('|', limit = 2)
            onState(JSONObject().put("type", TYPE).put("kind", kind).put("package", packageName).put("active", false).toString())
        }
    }

    private fun label(packageName: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationInfo(packageName, 0).loadLabel(pm).toString()
    }.getOrDefault(packageName).ifBlank { packageName }

    companion object {
        const val TYPE = "sensitive_use"
        const val ACCESS_TYPE = "app_access"
        /** What [AppAccessWatcher] reports, as the engine names them. */
        val ACCESS_KINDS = setOf(
            "contacts", "accounts", "sms", "call_log", "phone", "calendar", "media", "clipboard", "location", "screen_capture",
        )
        private val KINDS = setOf("camera", "microphone", "location")
        private val PACKAGE_NAME = Regex("[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+")
        private const val RESUME_WINDOW_MS = 10_000L
    }
}
