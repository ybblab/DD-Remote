// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.Normalizer
import java.util.Base64
import java.util.concurrent.CopyOnWriteArraySet
import java.util.logging.Logger
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Paired controllers use the access password or a signing key registered with a fresh password grant. The stored verifier
 * combines a salted PBKDF2 hash with [seal], a key held in Android Keystore. Failed attempts are serialized,
 * persisted per controller and throttled from the first failure. At [MAX_FAILURES] the caller revokes the pairing.
 *
 * Successful authentication gives a grant: a random value the controller page keeps in memory only, so opening the page again
 * asks again. A grant ends when idle for [GRANT_IDLE_MS], when the password changes, when its device is removed,
 * or when the phone owner disconnects that device.
 */
class AccessLock(
    private val read: () -> String,
    private val write: (String) -> Unit,
    private val seal: (ByteArray) -> ByteArray,
    private val wallClock: () -> Long = System::currentTimeMillis,
    private val elapsed: () -> Long,
    private val random: SecureRandom = SecureRandom(),
    private val iterations: Int = ITERATIONS,
) {
    data class Status(val numeric: Boolean, val triesLeft: Int, val retryAfterMs: Long)

    sealed interface Unlock {
        data class Granted(val grant: String, val quickOffer: Boolean = false) : Unlock
        data object Unavailable : Unlock
        data class Wrong(val triesLeft: Int, val retryAfterMs: Long) : Unlock
        data class Wait(val triesLeft: Int, val retryAfterMs: Long) : Unlock
        /** The last allowed try was wrong: the caller removes the device. */
        data object Removed : Unlock
    }

    private class Grant(val deviceId: String, @Volatile var lastUsedMs: Long, var passwordAtMs: Long?)
    private class Challenge(val value: String, val issuedAtMs: Long)
    private val challenges = mutableMapOf<String, Challenge>()
    private class Failures(val count: Int, val untilMs: Long)

    private var state: JSONObject = runCatching { JSONObject(read()) }.getOrDefault(JSONObject())
    private var passwordGeneration = 0L
    // Keep grant lookups lock-free so 600k PBKDF2 in unlock() never stalls hot media/input threads.
    private val grants = java.util.concurrent.ConcurrentHashMap<String, Grant>()
    private val unlockLock = Any()
    private val listeners = CopyOnWriteArraySet<() -> Unit>()
    private val _isSet = MutableStateFlow(state.has(MAC))

    /** Whether a password is set, for pages on the phone. */
    val isSet: StateFlow<Boolean> = _isSet.asStateFlow()

    fun addChangeListener(listener: () -> Unit) { listeners.add(listener) }
    fun removeChangeListener(listener: () -> Unit) { listeners.remove(listener) }

    enum class SaveFailure { KEY, STORAGE, ALREADY_SET }
    class SaveException(val failure: SaveFailure, cause: Exception? = null) : IllegalStateException(failure.name, cause)

    /** Sets or changes the password, clearing existing grants and failed attempts. */
    fun set(password: String, initialOnly: Boolean = false) {
        require(problem(password) == null) { "password is too short or too easy to guess" }
        val next = try {
            verifier(password, JSONObject())
        } catch (error: Exception) {
            throw SaveException(SaveFailure.KEY, error)
        }
        synchronized(this) {
            if (initialOnly && state.has(MAC)) throw SaveException(SaveFailure.ALREADY_SET)
            state.optJSONObject(OFFERED)?.let { next.put(OFFERED, it) }
            try {
                save(next)
            } catch (error: Exception) {
                throw SaveException(SaveFailure.STORAGE, error)
            }
            passwordGeneration++
            grants.clear()
            challenges.clear()
        }
        // Password and revocation are committed. A broken session must not hide the change from other listeners.
        listeners.forEach { listener ->
            try {
                listener()
            } catch (error: Exception) {
                Logger.getLogger("DDRemote").warning("Password change notification failed (${error.javaClass.simpleName})")
            }
        }
    }

    private fun verifier(password: String, next: JSONObject): JSONObject {
        // Preserve the key binding on an iteration upgrade. An actual password change uses a fresh salt.
        val salt = if (next.has(SALT)) decode(next.getString(SALT)) else ByteArray(16).also(random::nextBytes)
        return next.put(SALT, encode(salt))
            .put(ITER, iterations)
            .put(MAC, encode(sealed(password, salt, iterations)))
            .put(NUMERIC, password.all { it in '0'..'9' })
    }

    @Synchronized
    fun status(deviceId: String): Status {
        val failures = failures(deviceId)
        return Status(state.optBoolean(NUMERIC), MAX_FAILURES - failures.count, waitMs(failures))
    }

    /** One try. Runs one at a time, so the slow hash also limits how fast anyone can guess. */
    fun unlock(deviceId: String, password: String): Unlock = synchronized(unlockLock) {
        val (currentState, generation, before) = synchronized(this) {
            Triple(state, passwordGeneration, failures(deviceId))
        }
        if (!currentState.has(MAC)) return Unlock.Unavailable
        if (before.count >= MAX_FAILURES) return Unlock.Removed
        waitMs(before).takeIf { it > 0 }?.let { return Unlock.Wait(MAX_FAILURES - before.count, it) }
        val ok = password.codePointCount(0, password.length) <= MAX_LENGTH && matches(currentState, password)
        synchronized(this) {
            if (!state.has(MAC)) return Unlock.Unavailable
            // Never grant access using a password hash that was superseded while PBKDF2 was running.
            if (passwordGeneration != generation) {
                val currentFailures = failures(deviceId)
                return Unlock.Wrong(MAX_FAILURES - currentFailures.count, waitMs(currentFailures))
            }
            if (ok) {
                val offer = state.optJSONObject(OFFERED)?.has(deviceId) != true
                val upgrade = state.getInt(ITER) < iterations
                if (offer || upgrade || before.count > 0) {
                    val next = JSONObject(state.toString())
                    if (upgrade) verifier(password, next)
                    if (offer) next.put(OFFERED, (next.optJSONObject(OFFERED) ?: JSONObject()).put(deviceId, true))
                    next.optJSONObject(FAILS)?.remove(deviceId)
                    save(next)
                }
                return issueGrant(deviceId, password = true).copy(quickOffer = offer)
            }
            val count = before.count + 1
            if (count >= MAX_FAILURES) {
                setFailures(deviceId, Failures(count, 0))
                grants.values.removeIf { it.deviceId == deviceId }
                return Unlock.Removed
            }
            val after = Failures(count, wallClock() + delayAfter(count))
            setFailures(deviceId, after)
            return Unlock.Wrong(MAX_FAILURES - count, waitMs(after))
        }
    }

    // Caller holds this lock. Password and quick unlock share the same grant limits and lifetime.
    private fun issueGrant(deviceId: String, password: Boolean): Unlock.Granted {
        challenges.remove(deviceId)
        val now = elapsed()
        // Sweep expired grants and cap active grants per device so memory stays bounded.
        grants.entries.removeIf { now - it.value.lastUsedMs > GRANT_IDLE_MS }
        val forDevice = grants.entries.filter { it.value.deviceId == deviceId }.sortedBy { it.value.lastUsedMs }
        if (forDevice.size >= MAX_GRANTS_PER_DEVICE) {
            forDevice.take(forDevice.size - MAX_GRANTS_PER_DEVICE + 1).forEach { grants.remove(it.key) }
        }
        val grant = encode(ByteArray(32).also(random::nextBytes))
        grants[hash(grant)] = Grant(deviceId, now, if (password) now else null)
        return Unlock.Granted(grant)
    }

    @Synchronized
    fun quickEnabled(deviceId: String): Boolean = state.optJSONObject(QUICK)?.has(deviceId) == true

    // Bind each persisted key to this Android Keystore, pairing and password generation.
    private fun keySeal(deviceId: String, algorithm: String, publicKey: String): ByteArray =
        seal("DD-Remote quick key v1:$deviceId:${state.getString(SALT)}:$algorithm:$publicKey".toByteArray())

    @Synchronized
    fun enableQuick(deviceId: String, grant: String?, algorithm: String, publicKey: String): Boolean {
        if (!isActive(deviceId, grant)) return false
        val passwordAt = grants[hash(requireNotNull(grant))]?.passwordAtMs ?: return false
        if (elapsed() - passwordAt !in 0L until ENROLL_MS || QuickUnlockKey.parse(algorithm, publicKey) == null) return false
        val record = JSONObject().put("algorithm", algorithm).put("publicKey", publicKey)
            .put("seal", encode(keySeal(deviceId, algorithm, publicKey)))
        val next = JSONObject(state.toString())
        val keys = next.optJSONObject(QUICK) ?: JSONObject()
        save(next.put(QUICK, keys.put(deviceId, record)))
        invalidateEnrollment(deviceId)
        return true
    }

    private fun invalidateEnrollment(deviceId: String) {
        challenges.remove(deviceId)
        grants.values.forEach { if (it.deviceId == deviceId) it.passwordAtMs = null }
    }

    @Synchronized
    fun disableQuick(deviceId: String, grant: String?): Boolean {
        if (!isActive(deviceId, grant)) return false
        if (quickEnabled(deviceId)) save(JSONObject(state.toString()).apply { getJSONObject(QUICK).remove(deviceId) })
        invalidateEnrollment(deviceId)
        return true
    }

    @Synchronized
    fun quickChallenge(deviceId: String): String? {
        if (!_isSet.value || !quickEnabled(deviceId) || failures(deviceId).count >= MAX_FAILURES) return null
        val value = Base64.getEncoder().encodeToString(ByteArray(32).also(random::nextBytes))
        challenges[deviceId] = Challenge(value, elapsed())
        return value
    }

    // Consume before verifying, including on bad signatures. A stale reply cannot cancel a newer prompt.
    @Synchronized
    fun quickUnlock(deviceId: String, challenge: String, signature: String): Unlock.Granted? {
        val pending = challenges[deviceId] ?: return null
        if (pending.value != challenge) return null
        challenges.remove(deviceId)
        if (elapsed() - pending.issuedAtMs !in 0L until CHALLENGE_MS || failures(deviceId).count >= MAX_FAILURES) return null
        val record = state.optJSONObject(QUICK)?.optJSONObject(deviceId) ?: return null
        val algorithm = record.optString("algorithm")
        val publicKey = record.optString("publicKey")
        val expected = runCatching { decode(record.getString("seal")) }.getOrNull() ?: return null
        if (!MessageDigest.isEqual(expected, keySeal(deviceId, algorithm, publicKey))) return null
        if (QuickUnlockKey.parse(algorithm, publicKey)?.verifies(challenge, signature) != true) return null
        // A signature never resets the rate limit on password guesses.
        return issueGrant(deviceId, password = false)
    }

    /** Checks whether [grant] is active for [deviceId] and refreshes its idle timer. */
    fun allows(deviceId: String, grant: String?): Boolean = check(deviceId, grant, refresh = true)

    /** Checks whether [grant] is still active for [deviceId] WITHOUT refreshing the idle timer (for background polls/pings). */
    fun isActive(deviceId: String, grant: String?): Boolean = check(deviceId, grant, refresh = false)

    /** Keeps an active, non-expired grant fresh on real user activity; never revives an expired grant. */
    fun touch(deviceId: String, grant: String?): Boolean = check(deviceId, grant, refresh = true)

    private fun check(deviceId: String, grant: String?, refresh: Boolean): Boolean {
        if (!_isSet.value) return false
        if (grant.isNullOrEmpty() || grant.length > 64) return false
        val key = hash(grant)
        val entry = grants[key] ?: return false
        val now = elapsed()
        if (entry.deviceId != deviceId || now - entry.lastUsedMs > GRANT_IDLE_MS) {
            if (now - entry.lastUsedMs > GRANT_IDLE_MS) grants.remove(key, entry)
            return false
        }
        if (refresh) entry.lastUsedMs = now
        return true
    }

    /** A device was removed: its grants and its count of wrong tries go with it. [deviceId] null means every device. */
    @Synchronized
    fun forget(deviceId: String?) {
        if (deviceId == null) {
            grants.clear()
            challenges.clear()
            if (state.has(FAILS) || state.has(QUICK) || state.has(OFFERED)) save(JSONObject(state.toString()).apply {
                remove(FAILS)
                remove(QUICK)
                remove(OFFERED)
            })
        } else {
            endGrants(deviceId)
            if (quickEnabled(deviceId) || state.optJSONObject(OFFERED)?.has(deviceId) == true ||
                state.optJSONObject(FAILS)?.has(deviceId) == true) {
                save(JSONObject(state.toString()).apply {
                    optJSONObject(FAILS)?.remove(deviceId)
                    optJSONObject(QUICK)?.remove(deviceId)
                    optJSONObject(OFFERED)?.remove(deviceId)
                })
            }
        }
    }

    /** Ends live authorization while retaining pairing and the count of failed password attempts. */
    @Synchronized
    fun endGrants(deviceId: String) {
        challenges.remove(deviceId)
        grants.values.removeAll { it.deviceId == deviceId }
    }

    private fun matches(currentState: JSONObject, password: String): Boolean {
        val salt = runCatching { decode(currentState.getString(SALT)) }.getOrNull() ?: return false
        val expected = runCatching { decode(currentState.getString(MAC)) }.getOrNull() ?: return false
        val rounds = currentState.optInt(ITER).takeIf { it > 0 } ?: return false
        return MessageDigest.isEqual(expected, sealed(password, salt, rounds))
    }

    private fun sealed(password: String, salt: ByteArray, rounds: Int): ByteArray {
        val chars = Normalizer.normalize(password, Normalizer.Form.NFC).toCharArray()
        val spec = PBEKeySpec(chars, salt, rounds, 256)
        try {
            val stretched = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            try {
                return seal(stretched)
            } finally {
                stretched.fill(0)
            }
        } finally {
            spec.clearPassword()
            chars.fill('\u0000')
        }
    }

    private fun failures(deviceId: String): Failures {
        val entry = state.optJSONObject(FAILS)?.optJSONObject(deviceId) ?: return Failures(0, 0)
        return Failures(entry.optInt("n").coerceIn(0, MAX_FAILURES), entry.optLong("until"))
    }

    private fun setFailures(deviceId: String, failures: Failures) {
        val next = JSONObject(state.toString())
        val all = next.optJSONObject(FAILS) ?: JSONObject()
        all.put(deviceId, JSONObject().put("n", failures.count).put("until", failures.untilMs))
        save(next.put(FAILS, all))
    }

    // A clock moved back cannot stretch a wait past the longest one.
    private fun waitMs(failures: Failures): Long = (failures.untilMs - wallClock()).coerceIn(0, MAX_DELAY_MS)

    private fun save(next: JSONObject) {
        write(next.toString())
        state = next
        _isSet.value = next.has(MAC)
    }

    /** Why a new password can't be used. */
    enum class Problem { LENGTH, SIMPLE }

    companion object {
        const val MIN_LENGTH = 6
        const val MAX_LENGTH = 64
        /** Wrong tries in a row before a device is removed. */
        const val MAX_FAILURES = 5
        const val GRANT_IDLE_MS = 30 * 60_000L
        const val ITERATIONS = 600_000
        private const val MAX_GRANTS_PER_DEVICE = 8
        private const val MAX_DELAY_MS = 10 * 60_000L
        private const val SALT = "salt"
        private const val ITER = "iter"
        private const val MAC = "mac"
        private const val NUMERIC = "numeric"
        private const val FAILS = "fails"
        private const val OFFERED = "offered"
        private const val QUICK = "quick"
        private const val CHALLENGE_MS = 90_000L
        private const val ENROLL_MS = 120_000L

        /** What is wrong with [password] as a new access password, or null when it can be used. */
        fun problem(password: String): Problem? {
            if (password.codePointCount(0, password.length) > MAX_LENGTH) return Problem.LENGTH
            val normalized = Normalizer.normalize(password, Normalizer.Form.NFC)
            val length = normalized.codePointCount(0, normalized.length)
            if (length !in MIN_LENGTH..MAX_LENGTH || normalized.isBlank()) return Problem.LENGTH
            return if (isSimple(normalized.lowercase())) Problem.SIMPLE else null
        }

        /** Repeats, paired digits, runs like 123456 or fedcba, one keyboard row, or a password everyone tries first. */
        private fun isSimple(password: String): Boolean {
            val chars = password.codePoints().toArray()
            for (unit in 1..chars.size / 2) {
                if (chars.size % unit == 0 && chars.indices.all { chars[it] == chars[it % unit] }) return true
            }
            val steps = chars.toList().zipWithNext { a, b -> b - a }.toSet()
            if (steps == setOf(1) || steps == setOf(-1)) return true
            val digitsOnly = chars.all { it in '0'.code..'9'.code }
            if (digitsOnly) {
                // Reject two-digit-only codes like 111222 / 112211 and paired runs like 112233.
                if (chars.toSet().size <= 2) return true
                if (chars.size % 2 == 0 && (0 until chars.size step 2).all { chars[it] == chars[it + 1] }) return true
            }
            if (KEYBOARD_RUNS.any { it.contains(password) || it.reversed().contains(password) }) return true
            return password in COMMON
        }

        private val KEYBOARD_RUNS = listOf("1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm")
        private val COMMON = setOf(
            "password", "password1", "password123", "passw0rd", "iloveyou", "welcome", "welcome1", "admin123",
            "qwerty123", "qwer1234", "1q2w3e4r", "1q2w3e4r5t", "1qaz2wsx", "zaq12wsx", "q1w2e3r4", "a1b2c3d4",
            "abc123", "abc12345", "a123456", "a1234567", "aa123456", "qq123456", "woaini", "woaini1314",
            "520131", "5201314", "52013140", "131452", "131420", "13145200", "147258", "258369", "147852",
            "159753", "147258369", "123321", "123654", "654123", "102030", "123450",
            "123456789a", "12345678a", "1234qwer", "123qwe", "123abc", "abcd1234", "11223344", "12341234",
            "12344321", "87654321", "123454321", "11111111a",
            "monkey", "dragon", "letmein", "sunshine", "princess", "football", "baseball", "superman",
            "trustno1", "shadow", "master", "michael", "jennifer", "starwars", "whatever", "changeme",
        )

        /** The wait after the [count]th wrong try in a row. */
        fun delayAfter(count: Int): Long = when {
            count == 1 -> 10_000L
            count == 2 -> 30_000L
            count == 3 -> 2 * 60_000L
            else -> MAX_DELAY_MS
        }

        private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        private fun decode(text: String) = Base64.getUrlDecoder().decode(text)
        private fun hash(value: String): String =
            MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
