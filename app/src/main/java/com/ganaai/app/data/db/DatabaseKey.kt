package com.ganaai.app.data.db

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Keeps the SQLCipher passphrase out of the APK and out of every readable file.
 *
 * A random 32-byte passphrase is generated on the device and stored only in a wrapped form:
 * AES-GCM under a non-exportable key that lives in the Android Keystore and never leaves it.
 * Losing the Keystore key would make the encrypted database unreadable, so every failure here
 * returns null and the caller keeps the database unencrypted instead of writing history it
 * could never open again.
 */
internal object DatabaseKey {
    private const val TAG = "GanaDbKey"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "gana_ai_db_passphrase_wrapping_key"
    private const val PREFS_NAME = "gana_ai_db_security"
    private const val PREF_WRAPPED_PASSPHRASE = "wrapped_passphrase_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val TAG_LENGTH_BITS = 128
    private const val IV_BYTES = 12
    private const val PASSPHRASE_BYTES = 32

    /** The 32-byte database passphrase, created on first use, or null when it cannot be held safely. */
    fun passphrase(context: Context): ByteArray? {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val stored = prefs.getString(PREF_WRAPPED_PASSPHRASE, null)
            if (stored != null) {
                unwrap(stored)
            } else {
                val fresh = ByteArray(PASSPHRASE_BYTES).also { SecureRandom().nextBytes(it) }
                val wrapped = wrap(fresh)
                // commit() is deliberate: the passphrase must be on disk before the database is
                // encrypted with it, otherwise a crash here would leave an unopenable database.
                if (!prefs.edit().putString(PREF_WRAPPED_PASSPHRASE, wrapped).commit()) {
                    Log.w(TAG, "Could not store the wrapped database passphrase")
                    null
                } else {
                    fresh
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Android Keystore passphrase unavailable", e)
            null
        }
    }

    private fun wrappingKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun wrap(passphrase: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, wrappingKey())
        val iv = cipher.iv
        val cipherText = cipher.doFinal(passphrase)
        val combined = ByteArray(iv.size + cipherText.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(cipherText, 0, combined, iv.size, cipherText.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun unwrap(stored: String): ByteArray {
        val combined = Base64.decode(stored, Base64.NO_WRAP)
        require(combined.size > IV_BYTES) { "wrapped passphrase is too short" }
        val iv = combined.copyOfRange(0, IV_BYTES)
        val cipherText = combined.copyOfRange(IV_BYTES, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, wrappingKey(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
        return cipher.doFinal(cipherText)
    }
}
