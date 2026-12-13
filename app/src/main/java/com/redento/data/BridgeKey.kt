package com.redento.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal val bridgeKeyFormat = Regex("[A-Za-z0-9_-]{32,128}")

internal object BridgeKey {
    private const val alias = "redento-search-bridge"
    @Synchronized private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
            generateKey()
        }
    }
    fun seal(origin: String, token: String): String {
        require(bridgeKeyFormat.matches(token))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key())
        cipher.updateAAD(origin.toByteArray())
        return Base64.encodeToString(cipher.iv + cipher.doFinal(token.toByteArray()),Base64.NO_WRAP)
    }
    fun open(origin: String, value: String): String {
        val data = Base64.decode(value,Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,data,0,12))
        cipher.updateAAD(origin.toByteArray())
        return cipher.doFinal(data,12,data.size-12).decodeToString()
    }
}
