// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Which launcher apps controllers can see and open: the packages the owner selected, or every launcher app (also
 * ones installed later) when the owner allows all of them.
 */
class AppPolicyStore(context: Context, preferencesName: String = "remote_app_policy") {
    fun interface PolicyListener {
        fun onPolicyChanged()
    }

    private val appContext = context.applicationContext
    private val preferences = context.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    @Volatile private var allowed = preferences.getStringSet(KEY_PACKAGES, emptySet()).orEmpty().toSet()
    @Volatile private var allowAll = preferences.getBoolean(KEY_ALL, false)
    @Volatile private var launcherApps: Set<String>? = null
    private val listeners = CopyOnWriteArraySet<PolicyListener>()

    init {
        // With every app allowed, an app installed or removed later changes the list.
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(appContext, object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                launcherApps = null
                if (allowAll) listeners.forEach { it.onPolicyChanged() }
            }
        }, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun addListener(listener: PolicyListener) {
        listeners.add(listener)
    }

    fun removeListener(listener: PolicyListener) {
        listeners.remove(listener)
    }

    /** The packages controllers can open now. */
    fun allowedPackages(): Set<String> = if (allowAll) {
        launcherApps ?: queryLauncherApps().also { if (it.isNotEmpty()) launcherApps = it }
    } else allowed

    /** The packages the owner ticked one by one, kept while every app is allowed. */
    fun selectedPackages(): Set<String> = allowed

    fun allowsAll(): Boolean = allowAll

    fun setAllowedPackages(packages: Set<String>) {
        synchronized(this) {
            if (allowed == packages) return
            allowed = packages.toSet()
            preferences.edit().putStringSet(KEY_PACKAGES, allowed).apply()
        }
        if (!allowAll) listeners.forEach { it.onPolicyChanged() }
    }

    fun setAllowAll(on: Boolean) {
        synchronized(this) {
            if (allowAll == on) return
            allowAll = on
            launcherApps = null
            preferences.edit().putBoolean(KEY_ALL, on).apply()
        }
        listeners.forEach { it.onPolicyChanged() }
    }

    fun isPackageAllowed(packageName: String): Boolean =
        allowedPackages().contains(packageName)

    private fun queryLauncherApps(): Set<String> = runCatching {
        appContext.packageManager
            .queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName }
            .filter { it != appContext.packageName }
            .toSet()
    }.getOrDefault(emptySet())

    companion object {
        private const val KEY_PACKAGES = "allowed_packages"
        private const val KEY_ALL = "allow_all"
    }
}

internal fun Context.selfTestComponent(): ComponentName? {
    if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) == 0) return null
    val component = ComponentName(packageName, "$packageName.TestActivity")
    return try {
        packageManager.getActivityInfo(component, 0)
        component
    } catch (_: PackageManager.NameNotFoundException) {
        null
    }
}
