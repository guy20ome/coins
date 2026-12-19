package com.coins.core

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.nio.charset.StandardCharsets

object Crypto {
    fun generateKeyPair(): KeyPair {
        return KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"), SecureRandom())
        }.generateKeyPair()
    }

    fun encodePublicKey(publicKey: PublicKey): String = Base64Codec.encode(publicKey.encoded)

    fun decodePublicKey(encoded: String): PublicKey {
        return KeyFactory.getInstance("EC").generatePublic(
            X509EncodedKeySpec(Base64Codec.decode(encoded))
        )
    }

    fun fingerprint(publicKey: String): String = sha256Hex(Base64Codec.decode(publicKey))

    fun sha256Hex(value: String): String = sha256Hex(value.toByteArray(StandardCharsets.UTF_8))

    fun sha256Hex(value: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(value).joinToString("") {
            "%02x".format(it.toInt() and 0xff)
        }
    }

    fun sign(privateKey: PrivateKey, payload: String): String {
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(privateKey, SecureRandom())
        signature.update(payload.toByteArray(StandardCharsets.UTF_8))
        return Base64Codec.encode(signature.sign())
    }

    fun verify(publicKey: String, payload: String, signatureValue: String): Boolean {
        return try {
            val signature = Signature.getInstance("SHA256withECDSA")
            signature.initVerify(decodePublicKey(publicKey))
            signature.update(payload.toByteArray(StandardCharsets.UTF_8))
            signature.verify(Base64Codec.decode(signatureValue))
        } catch (_: Exception) {
            false
        }
    }

    fun newNonce(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return Base64Codec.encode(bytes)
    }
}
