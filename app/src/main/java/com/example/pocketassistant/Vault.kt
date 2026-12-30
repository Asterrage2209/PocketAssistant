package com.example.pocketassistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

// Encrypts saved values with a key that never leaves the Android Keystore
object Vault {
    private const val MARK = "enc:"

    @Synchronized
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("vault", null) as SecretKey?)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder("vault", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    fun seal(text: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return MARK + Base64.encodeToString(cipher.iv + cipher.doFinal(text.toByteArray()), Base64.NO_WRAP)
    }

    // Values saved before encryption was added are returned unchanged
    fun open(value: String): String {
        if (!value.startsWith(MARK)) return value
        val bytes = Base64.decode(value.removePrefix(MARK), Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return String(cipher.doFinal(bytes, 12, bytes.size - 12))
    }

    // Encrypts anything that is still stored as plain text
    fun migrate(c: Context) {
        for (file in listOf("lists", "reminders", "routines", "places", "emergency")) {
            val prefs = c.getSharedPreferences(file, Context.MODE_PRIVATE)
            val edit = prefs.edit()
            prefs.all.forEach { (name, value) ->
                if (value is String && !value.startsWith(MARK)) edit.putString(name, seal(value))
            }
            edit.apply()
        }
    }
}