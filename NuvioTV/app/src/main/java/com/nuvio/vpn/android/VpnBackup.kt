package com.nuvio.vpn.android

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/** Encrypts the logins inside the copy of the last synced setup that this TV keeps for comparing. */
internal object VpnBackup {
    /** VPN profiles in a backup made with Nuvio + IPTV. Sift has no VPN of its own, so it leaves them alone. */
    const val KEY = "vpn_profiles_v1"
    private const val CACHE_KEY_ALIAS = "nuvio.vpn.backup-cache.v1"
    private val usenetLogin = Regex("usenet_sources_v1_p[1-9][0-9]*")

    fun sealCache(json: String, key: SecretKey? = null): String = try {
        val data = JSONObject(json)
        var changed = false
        for (name in data.keys().asSequence().filter(::isSecret).toList()) {
            val plain = data.getJSONObject(name).toString().toByteArray()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key ?: cacheKey())
            cipher.updateAAD(name.toByteArray(Charsets.US_ASCII))
            data.put(
                name,
                JSONObject()
                    .put("localEncrypted", Base64.encodeToString(cipher.doFinal(plain), Base64.NO_WRAP))
                    .put("iv", Base64.encodeToString(cipher.iv, Base64.NO_WRAP)),
            )
            changed = true
        }
        if (changed) data.toString() else json
    } catch (_: Exception) {
        throw IOException("Local backup settings could not be protected.")
    }

    fun openCache(json: String, key: SecretKey? = null): String = try {
        val data = JSONObject(json)
        var changed = false
        for (name in data.keys().asSequence().filter(::isSecret).toList()) {
            val entry = data.getJSONObject(name)
            if (!entry.has("localEncrypted")) {
                if (entry.optString("t") != "str" || entry.opt("v") !is String) throw IOException("Invalid protected backup entry.")
                continue
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key ?: cacheKey(), GCMParameterSpec(128, Base64.decode(entry.getString("iv"), Base64.NO_WRAP)))
            cipher.updateAAD(name.toByteArray(Charsets.US_ASCII))
            data.put(name, JSONObject(String(cipher.doFinal(Base64.decode(entry.getString("localEncrypted"), Base64.NO_WRAP)))))
            changed = true
        }
        if (changed) data.toString() else json
    } catch (_: Exception) {
        throw IOException("Local backup settings could not be opened.")
    }

    private fun isSecret(name: String) = name == KEY || usenetLogin.matches(name)

    @Synchronized
    private fun cacheKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(CACHE_KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(CACHE_KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
    }
}
