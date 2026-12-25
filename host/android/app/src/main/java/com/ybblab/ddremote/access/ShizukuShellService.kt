// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.access

import android.content.Context
import android.os.Binder
import android.os.Process
import androidx.annotation.Keep
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * Started by Shizuku in a process of its own, as the shell or, when Shizuku was started with root, as
 * root. It only runs the command that starts the engine (which then lives on by itself); this process is
 * let go right after.
 */
@Keep
class ShizukuShellService : IShizukuShellService.Stub() {
    private val ownerUid: Int by lazy { resolveOwnerUid() }

    private fun checkCaller() {
        val caller = Binder.getCallingUid()
        if (caller == Process.myUid()) return
        if (ownerUid < 10_000 || caller != ownerUid) {
            throw SecurityException("caller is not the owning app")
        }
    }

    private fun resolveOwnerUid(): Int = runCatching {
        val atClass = Class.forName("android.app.ActivityThread")
        val thread = runCatching { atClass.getDeclaredMethod("currentActivityThread").invoke(null) }.getOrNull()
            ?: atClass.getDeclaredMethod("systemMain").invoke(null)
        val system = atClass.getDeclaredMethod("getSystemContext").invoke(thread) as Context
        system.packageManager.getPackageUid(OWNER_PACKAGE, 0)
    }.getOrDefault(-1)

    override fun getUid(): Int {
        checkCaller()
        return Process.myUid()
    }

    override fun execute(command: String, timeoutMs: Long): String {
        checkCaller()
        if (Process.myUid() != SHELL_UID && Process.myUid() != ROOT_UID) return "[SHIZUKU_IDENTITY] uid=${Process.myUid()}"
        return try {
            val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
            runCatching { process.outputStream.close() }
            val reader = process.inputStream.bufferedReader()
            val text = StringBuilder()
            val pump = Thread {
                runCatching { reader.use { r -> r.forEachLine { if (text.length < MAX_OUTPUT_CHARS) text.appendLine(it) } } }
            }.apply { isDaemon = true }
            pump.start()
            if (!process.waitFor(timeoutMs.coerceIn(1, MAX_TIMEOUT_MS), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly()
                runCatching { reader.close() }
                pump.join(500)
                "[SHIZUKU_TIMEOUT]"
            } else {
                pump.join(2_000)
                val out = text.toString().trimEnd()
                val exit = process.exitValue()
                when {
                    exit == 0 -> out
                    Process.myUid() == ROOT_UID && (exit == 126 || exit == 127 || out.lineSequence().any { launcherFailure(it) != null }) ->
                        "[SHIZUKU_SHELL]"
                    else -> "[SHIZUKU_EXIT] code=$exit"
                }
            }
        } catch (error: Exception) {
            "[SHIZUKU_ERROR] ${error.javaClass.simpleName}"
        }
    }

    override fun destroy() {
        checkCaller()
        exitProcess(0)
    }

    private companion object {
        const val OWNER_PACKAGE = "com.ybblab.ddremote"
        const val SHELL_UID = 2000
        const val ROOT_UID = 0
        const val MAX_OUTPUT_CHARS = 128_000
        const val MAX_TIMEOUT_MS = 120_000L
    }
}
