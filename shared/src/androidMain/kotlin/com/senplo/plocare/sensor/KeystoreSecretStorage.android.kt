package com.senplo.plocare.sensor

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.Key
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

/** Keeps only the ciphertext in a preferences file; the AES key never leaves the Android Keystore. */
internal class KeystoreSecretStorage(
    context: Context,
    /** Names the preferences file and the key. */
    private val name: String = "plocare.sensorcodes",
) : SecretStorage {
    private val preferences by lazy { context.getSharedPreferences(name, Context.MODE_PRIVATE) }

    override fun read(): String? {
        val stored = preferences.getString(VALUE, null)?.let { Base64.decode(it, Base64.NO_WRAP) } ?: return null
        val key = storedKey() ?: throw GeneralSecurityException("The key is gone")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, stored, 0, IV_BYTES))
        return cipher.doFinal(stored, IV_BYTES, stored.size - IV_BYTES).decodeToString()
    }

    override fun write(value: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, storedKey() ?: createKey())
        val stored = cipher.iv + cipher.doFinal(value.encodeToByteArray())
        preferences.edit().putString(VALUE, Base64.encodeToString(stored, Base64.NO_WRAP)).commit()
    }

    /** Deletes the key too, so that a broken one is replaced by the next [write]. */
    override fun delete() {
        preferences.edit().clear().commit()
        keyStore().deleteEntry(name)
    }

    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun storedKey(): Key? = keyStore().getKey(name, null)

    private fun createKey(): Key = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).run {
        init(
            KeyGenParameterSpec.Builder(name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        generateKey()
    }

    private companion object {
        const val VALUE = "value"
        const val PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
