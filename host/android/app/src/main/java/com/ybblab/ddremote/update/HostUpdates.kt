// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote.update

import android.content.Context
import androidx.core.content.edit
import com.ybblab.ddremote.BoundedInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URL
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import javax.net.ssl.HttpsURLConnection

internal data class HostRelease(val version: String, val size: Long, val sha256: String, val notes: Map<String, String>) {
    val name get() = "DD-Remote-Host-$version-android.apk"
}

internal enum class UpdateStatus { IDLE, CHECKING, AVAILABLE, CURRENT, NO_RELEASE, NO_ASSET, UNSUPPORTED, NETWORK, INVALID }
internal data class HostUpdateState(val status: UpdateStatus, val release: HostRelease? = null)

internal sealed interface ApkDownload {
    data class Ready(val file: File) : ApkDownload
    data object Failed : ApkDownload
    data object Integrity : ApkDownload
    data object InvalidApk : ApkDownload
}

internal fun newerStableRelease(version: String, installed: String): Boolean {
    val incoming = stableReleaseVersion.matchEntire(version)?.groupValues?.drop(1) ?: return false
    val current = localVersion.matchEntire(installed)?.groupValues?.get(1)?.split('.') ?: return false
    for ((next, previous) in incoming.zip(current)) {
        if (next.length != previous.length) return next.length > previous.length
        if (next != previous) return next > previous
    }
    return version != installed
}

private val localVersion = Regex("((?:0|[1-9][0-9]*)\\.(?:0|[1-9][0-9]*)\\.(?:0|[1-9][0-9]*))(?:-(?:dev|(?:beta|rc)\\.(?:0|[1-9][0-9]*)))?")
private val shaPattern = Regex("[0-9a-f]{64}")

internal fun parseHostRelease(body: String, installed: String): HostUpdateState {
    val root = JSONObject(body)
    val version = root.getString("version")
    require(stableReleaseVersion.matches(version) && root.getString("tag") == "v$version")
    val notesObject = root.getJSONObject("notes")
    val notes = listOf("en", "zh").associateWith { notesObject.getString(it).trim() }
    require(notes.values.none(String::isBlank))
    if (!newerStableRelease(version, installed)) return HostUpdateState(UpdateStatus.CURRENT)
    val asset = root.getJSONObject("assets").optJSONObject("DD-Remote-Host-$version-android.apk")
        ?: return HostUpdateState(UpdateStatus.NO_ASSET)
    val size = asset.getLong("size")
    val sha = asset.getString("sha256")
    require(size > 0 && shaPattern.matches(sha))
    return HostUpdateState(UpdateStatus.AVAILABLE, HostRelease(version, size, sha, notes))
}

internal class HostUpdates(context: Context) {
    val installer = ApkInstaller(context)
    private val installed = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    private val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
    private val checkLock = Mutex()
    private val downloadLock = Mutex()
    private val current = MutableStateFlow(HostUpdateState(UpdateStatus.IDLE))
    val state = current.asStateFlow()
    private val auto = MutableStateFlow(prefs.getBoolean("auto", true))
    val autoCheck = auto.asStateFlow()

    fun setAuto(enabled: Boolean) {
        prefs.edit { putBoolean("auto", enabled) }
        auto.value = enabled
    }

    fun wasAnnounced(version: String): Boolean = prefs.getString("announced", "") == version
    fun markAnnounced(version: String) {
        prefs.edit { putString("announced", version) }
    }

    suspend fun check(automatic: Boolean = false): HostUpdateState = checkLock.withLock {
        if (!localVersion.matches(installed)) {
            current.value = HostUpdateState(UpdateStatus.UNSUPPORTED)
            return@withLock current.value
        }
        if (automatic && !auto.value) return@withLock current.value
        if (automatic && System.currentTimeMillis() - prefs.getLong("checked", 0) in 0 until CHECK_INTERVAL) {
            if (current.value.status == UpdateStatus.IDLE) {
                val cached = prefs.getString("manifest", null)
                current.value = if (cached != null) readManifest(cached) else HostUpdateState(
                    UpdateStatus.entries.firstOrNull { it.name == prefs.getString("status", null) } ?: UpdateStatus.IDLE
                )
            }
            return@withLock current.value
        }
        val previous = current.value
        current.value = HostUpdateState(UpdateStatus.CHECKING)
        try {
            withContext(Dispatchers.IO) {
                var body: String? = null
                val result = try {
                    withResponse("latest/download/release.json") { connection ->
                        when (connection.responseCode) {
                            404 -> HostUpdateState(UpdateStatus.NO_RELEASE)
                            200 -> {
                                val bytes = connection.inputStream.use { BoundedInput.readAtMost(it, MAX_MANIFEST + 1) }
                                if (bytes.size > MAX_MANIFEST) HostUpdateState(UpdateStatus.INVALID)
                                else bytes.toString(Charsets.UTF_8).let {
                                    readManifest(it).also { result -> if (result.status != UpdateStatus.INVALID) body = it }
                                }
                            }
                            else -> HostUpdateState(UpdateStatus.NETWORK)
                        }
                    }
                } catch (_: IOException) {
                    HostUpdateState(UpdateStatus.NETWORK)
                }
                ensureActive()
                if (result.status != UpdateStatus.NETWORK) {
                    prefs.edit {
                        putLong("checked", System.currentTimeMillis())
                        putString("manifest", body)
                        putString("status", result.status.name)
                    }
                    current.value = result
                } else {
                    // Do not cache transient network failures or wipe a previously discovered release offer.
                    current.value = if (previous.release != null) previous else result
                }
                result
            }
        } catch (e: CancellationException) {
            current.value = previous
            throw e
        }
    }

    private fun readManifest(body: String): HostUpdateState = runCatching { parseHostRelease(body, installed) }
        .getOrElse { HostUpdateState(UpdateStatus.INVALID) }

    suspend fun download(release: HostRelease, progress: (Long, Int) -> Unit): ApkDownload = downloadLock.withLock {
        withContext(Dispatchers.IO) {
            val dir = installer.directory
            if (!dir.isDirectory && !dir.mkdirs()) return@withContext ApkDownload.Failed
            for (attempt in 1..3) {
                progress(0, attempt)
                try {
                    return@withContext withResponse("download/v${release.version}/${release.name}") { connection ->
                        if (connection.responseCode != 200) throw IOException("HTTP ${connection.responseCode}")
                        val length = connection.contentLengthLong
                        if (length >= 0 && length != release.size) return@withResponse ApkDownload.Integrity
                        val pending = File.createTempFile("download-", ".apk", dir)
                        try {
                            val digest = MessageDigest.getInstance("SHA-256")
                            var received = 0L
                            var lastProgress = 0L
                            connection.inputStream.use { input ->
                                pending.outputStream().use { output ->
                                    val buffer = ByteArray(64 * 1024)
                                    while (true) {
                                        ensureActive()
                                        val count = input.read(buffer)
                                        if (count < 0) break
                                        if (count > release.size - received) return@withResponse ApkDownload.Integrity
                                        digest.update(buffer, 0, count)
                                        output.write(buffer, 0, count)
                                        received += count
                                        val now = android.os.SystemClock.elapsedRealtime()
                                        if (now - lastProgress >= 125) {
                                            progress(received, attempt)
                                            lastProgress = now
                                        }
                                    }
                                }
                            }
                            if (received != release.size || digest.digest().joinToString("") { "%02x".format(it) } != release.sha256) {
                                return@withResponse ApkDownload.Integrity
                            }
                            if (!installer.verifies(pending, release.version)) return@withResponse ApkDownload.InvalidApk
                            ensureActive()
                            val target = File(dir, release.name)
                            Files.move(pending.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                            dir.listFiles()?.filter { it != target && it.name.startsWith("DD-Remote-") }?.forEach { it.delete() }
                            ApkDownload.Ready(target)
                        } finally {
                            pending.delete()
                        }
                    }
                } catch (_: IOException) {
                    if (attempt < 3) delay(attempt * 1_000L)
                }
            }
            ApkDownload.Failed
        }
    }

    private inline fun <T> withResponse(path: String, block: (HttpsURLConnection) -> T): T {
        var url = URL(RELEASES + path)
        repeat(5) {
            val connection = (url.openConnection() as HttpsURLConnection).apply {
                connectTimeout = 12_000
                readTimeout = 20_000
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("User-Agent", "DD-Remote-AppUpdate")
            }
            try {
                if (connection.responseCode !in 300..399) return block(connection)
                val location = connection.getHeaderField("Location") ?: throw IOException("Missing release redirect")
                url = URL(url, location)
                if (url.protocol != "https" || url.host !in RELEASE_HOSTS || url.port !in listOf(-1, 443)) {
                    throw IOException("Unexpected release redirect")
                }
            } finally {
                connection.disconnect()
            }
        }
        throw IOException("Too many release redirects")
    }

    private companion object {
        const val RELEASES = "https://github.com/ybblab/DD-Remote/releases/"
        const val CHECK_INTERVAL = 6L * 60 * 60 * 1_000
        const val MAX_MANIFEST = 512 * 1024
        val RELEASE_HOSTS = setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")
    }
}
