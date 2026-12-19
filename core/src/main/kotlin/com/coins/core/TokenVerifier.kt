package com.coins.core

import java.math.BigInteger
import java.net.URI
import java.util.UUID

object TokenVerifier {
    fun verify(
        bundle: TokenBundle,
        trust: (holderId: String, publicKey: String) -> Boolean = { _, _ -> true },
    ): VerificationResult {
        return try {
            val token = bundle.token
            require(canonicalUuid(token.tokenId))
            require(token.amountCents > 0)
            require(token.donorId.isNotBlank() && token.zoneId.isNotBlank())
            require(validEndpoint(token.donorEndpoint))
            require(token.radiusMeters > 0 && token.issuedAt > 0)
            require(WalletPolicy.validCoordinate(token.centerLatitude, token.centerLongitude))
            require(token.donorId == Crypto.fingerprint(token.issuerPublicKey))
            require(Crypto.verify(token.issuerPublicKey, TokenCodec.tokenPayload(token), token.issuerSignature))
            require(trust(token.donorId, token.issuerPublicKey)) { "Untrusted issuer" }

            var currentHolder = Holder(token.donorId, token.issuerPublicKey)
            var previousHash = TokenCodec.tokenHash(token)
            bundle.custody.forEachIndexed { index, record ->
                require(record.tokenId == token.tokenId)
                require(record.sequence == index + 1)
                require(record.previousHash == previousHash)
                require(record.fromHolderId == currentHolder.id)
                require(record.fromHolderPublicKey == currentHolder.publicKey)
                require(record.fromHolderId == Crypto.fingerprint(record.fromHolderPublicKey))
                require(record.toHolderId == Crypto.fingerprint(record.toHolderPublicKey))
                require(record.transferredAt > 0)
                require(WalletPolicy.isWithinZone(token, record.latitude, record.longitude))
                require(Crypto.verify(record.fromHolderPublicKey, TokenCodec.custodyPayload(record), record.signature))
                require(trust(record.fromHolderId, record.fromHolderPublicKey)) { "Untrusted sender" }
                require(trust(record.toHolderId, record.toHolderPublicKey)) { "Untrusted recipient" }
                currentHolder = Holder(record.toHolderId, record.toHolderPublicKey)
                previousHash = TokenCodec.custodyHash(record)
            }
            VerificationResult.Valid(currentHolder)
        } catch (error: Exception) {
            VerificationResult.Invalid(error.message ?: "Invalid token bundle")
        }
    }

    fun verifyRedemption(
        request: RedemptionRequest,
        now: Long,
        allowedClockSkewMs: Long = 300_000,
        trust: (holderId: String, publicKey: String) -> Boolean = { _, _ -> true },
    ): VerificationResult {
        val bundleResult = verify(request.bundle, trust)
        if (bundleResult is VerificationResult.Invalid) return bundleResult
        val holder = (bundleResult as VerificationResult.Valid).holder
        return try {
            require(request.redeemerId == holder.id)
            require(request.redeemerPublicKey == holder.publicKey)
            require(request.redeemerId == Crypto.fingerprint(request.redeemerPublicKey))
            require(request.nonce.isNotBlank())
            require(request.requestedAt > 0 && allowedClockSkewMs >= 0)
            val clockDifference = BigInteger.valueOf(now)
                .subtract(BigInteger.valueOf(request.requestedAt))
                .abs()
            require(clockDifference <= BigInteger.valueOf(allowedClockSkewMs))
            require(Crypto.verify(request.redeemerPublicKey, TokenCodec.redemptionPayload(request), request.signature))
            VerificationResult.Valid(holder)
        } catch (error: Exception) {
            VerificationResult.Invalid(error.message ?: "Invalid redemption request")
        }
    }

    fun verifyReceipt(receipt: RedemptionReceipt): Boolean {
        return try {
            require(canonicalUuid(receipt.tokenId))
            require(canonicalUuid(receipt.receiptId))
            require(receipt.redeemerId.isNotBlank() && receipt.serverPublicKey.isNotBlank())
            require(receipt.redeemedAt > 0)
            Crypto.verify(receipt.serverPublicKey, TokenCodec.receiptPayload(receipt), receipt.signature)
        } catch (_: Exception) {
            false
        }
    }

    private fun canonicalUuid(value: String): Boolean {
        return try {
            UUID.fromString(value).toString() == value
        } catch (_: IllegalArgumentException) {
            false
        }
    }

    private fun validEndpoint(value: String): Boolean {
        return try {
            val uri = URI.create(value)
            val host = uri.host
            val secure = uri.scheme == "https"
            val loopback = uri.scheme == "http" &&
                (host == "127.0.0.1" || host == "localhost" || host == "::1")
            (secure || loopback) && !host.isNullOrBlank()
        } catch (_: Exception) {
            false
        }
    }
}
