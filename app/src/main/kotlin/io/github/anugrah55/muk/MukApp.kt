package io.github.anugrah55.muk

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class MukApp : Application() {
    var foreground = false
    val prefs by lazy { getSharedPreferences("muk", Context.MODE_PRIVATE) }
    val vault by lazy { Vault(getSharedPreferences("sealed", Context.MODE_PRIVATE)) }
    val library by lazy { Library(vault) }
    val providers by lazy { Providers(prefs, vault) }
    val quota by lazy { Quota(object : BudgetStorage {
        override fun get(key: String) = prefs.getString(key, null)
        override fun set(key: String, data: String) = prefs.edit().putString(key, data).apply()
    }) }
    val brain by lazy { Brain(providers, quota) }
}

val Context.muk get() = applicationContext as MukApp

/** Store only IV and authenticated ciphertext in app-private preferences. Call off the UI thread. */
class Vault(private val prefs: SharedPreferences) {
    private val alias = "muk.local.v1"
    private val key by lazy {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
        ).apply {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
        }.generateKey()
    }

    fun contains(id: String) = prefs.contains(id)
    fun remove(id: String) = prefs.edit().remove(id).apply()

    fun put(id: String, value: String) {
        if (value.isEmpty()) return remove(id)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(id.toByteArray())
        val bytes = cipher.iv + cipher.doFinal(value.toByteArray())
        check(prefs.edit().putString(id, Base64.encodeToString(bytes, Base64.NO_WRAP)).commit())
    }

    fun read(id: String): String? {
        val data = prefs.getString(id, null) ?: return null
        val bytes = Base64.decode(data, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
        cipher.updateAAD(id.toByteArray())
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }
}
