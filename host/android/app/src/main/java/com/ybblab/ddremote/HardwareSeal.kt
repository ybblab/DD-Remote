// SPDX-FileCopyrightText: 2026 ybblab
// SPDX-License-Identifier: Apache-2.0

package com.ybblab.ddremote

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

/**
 * Signs bytes with an HMAC key made inside the phone's Android Keystore. The key
 * cannot be read out, so what it signs can only be checked on this phone.
 */
class HardwareSeal(
    private val alias: String,
    private val loadExisting: () -> SecretKey? = { loadKeystoreKey(alias) },
    private val generateKey: (strongBox: Boolean) -> SecretKey = { generateKeystoreKey(alias, it) },
    private val deleteKey: () -> Unit = { deleteKeystoreKey(alias) },
    private val canResetBrokenKey: () -> Boolean = { false },
) : (ByteArray) -> ByteArray {
    @Volatile private var cachedKey: SecretKey? = null

    override fun invoke(data: ByteArray): ByteArray {
        val current = key()
        return try {
            sign(current, data)
        } catch (error: Exception) {
            synchronized(this) {
                // A cached handle may stop working after a Keystore service restart. Reopen the same
                // alias before considering a reset, including for passwords that already exist.
                cachedKey?.takeIf { it !== current }?.let { return sign(it, data) }
                cachedKey = null
                val reloaded = loadExisting()
                if (reloaded != null) {
                    try {
                        return sign(reloaded, data).also { cachedKey = reloaded }
                    } catch (retryError: Exception) {
                        if (!canResetBrokenKey()) throw retryError
                    }
                } else if (!canResetBrokenKey()) throw error
                // A previously generated StrongBox key can fail at sign time on first setup.
                runCatching { Log.w(TAG, "HardwareSeal signing failed (${error.javaClass.simpleName}); regenerating TEE key") }
                if (reloaded != null) deleteKey()
                val replacement = generateKey(false)
                sign(replacement, data).also { cachedKey = replacement }
            }
        }
    }

    private fun sign(secretKey: SecretKey, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(secretKey) }.doFinal(data)

    internal fun key(): SecretKey = cachedKey ?: synchronized(this) {
        cachedKey ?: (loadExisting() ?: generateKey(false)).also { cachedKey = it }
    }

    private companion object {
        const val TAG = "DDRemote"
        const val KEYSTORE = "AndroidKeyStore"

        fun loadKeystoreKey(alias: String): SecretKey? {
            val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            return store.getKey(alias, null) as? SecretKey
        }

        fun deleteKeystoreKey(alias: String) {
            val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            if (store.containsAlias(alias)) store.deleteEntry(alias)
        }

        fun generateKeystoreKey(alias: String, strongBox: Boolean): SecretKey =
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, KEYSTORE).apply {
                init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN).setIsStrongBoxBacked(strongBox).build())
            }.generateKey()
    }
}
