package com.coins.identity

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.coins.core.Crypto
import com.coins.core.RedemptionRequest
import com.coins.core.TokenBundle
import com.coins.core.TokenVerifier
import com.coins.core.VerificationResult
import java.security.KeyPair
import java.security.KeyStore
import java.security.PrivateKey
import java.security.KeyPairGenerator

class DeviceIdentity(context: Context) {
    private val applicationContext = context.applicationContext
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    private val preferences = applicationContext.getSharedPreferences(
        "CoinsIdentity",
        Context.MODE_PRIVATE,
    )

    val keyPair: KeyPair by lazy {
        ensureKey()
        KeyPair(
            keyStore.getCertificate(KEY_ALIAS).publicKey,
            keyStore.getKey(KEY_ALIAS, null) as PrivateKey,
        )
    }

    val publicKey: String by lazy { Crypto.encodePublicKey(keyPair.public) }
    val holderId: String by lazy { Crypto.fingerprint(publicKey) }

    fun sign(payload: String): String = Crypto.sign(keyPair.private, payload)

    fun trust(holderId: String, publicKey: String): Boolean {
        if (holderId != Crypto.fingerprint(publicKey)) return false
        val key = "trusted_$holderId"
        val existing = preferences.getString(key, null)
        if (existing != null) return existing == publicKey
        return preferences.edit().putString(key, publicKey).commit()
    }

    fun trustRedemptionService(endpoint: String, publicKey: String): Boolean {
        Crypto.decodePublicKey(publicKey)
        val key = "redemption_service_${Crypto.sha256Hex(endpoint)}"
        val existing = preferences.getString(key, null)
        if (existing != null) return existing == publicKey
        return preferences.edit().putString(key, publicKey).commit()
    }

    fun verifyBundle(bundle: TokenBundle): VerificationResult {
        return TokenVerifier.verify(bundle, ::trust)
    }

    fun verifyRedemption(request: RedemptionRequest, now: Long = System.currentTimeMillis()): VerificationResult {
        return TokenVerifier.verifyRedemption(request, now, trust = ::trust)
    }

    private fun ensureKey() {
        if (keyStore.containsAlias(KEY_ALIAS)) return
        val generator = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_EC,
            "AndroidKeyStore",
        )
        val specification = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_SIGN,
        ).setDigests(KeyProperties.DIGEST_SHA256).build()
        generator.initialize(specification)
        generator.generateKeyPair()
    }

    private companion object {
        const val KEY_ALIAS = "coins_holder_identity_v1"
    }
}
