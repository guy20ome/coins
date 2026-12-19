package com.coins.server

import com.coins.core.Crypto

class DonorDirectory {
    private val donors = mutableMapOf<String, String>()

    @Synchronized
    fun register(publicKey: String): String {
        Crypto.decodePublicKey(publicKey)
        val donorId = Crypto.fingerprint(publicKey)
        val existing = donors[donorId]
        require(existing == null || existing == publicKey) { "Donor key is already registered" }
        donors[donorId] = publicKey
        return donorId
    }

    @Synchronized
    fun isTrusted(donorId: String, publicKey: String): Boolean = donors[donorId] == publicKey
}
