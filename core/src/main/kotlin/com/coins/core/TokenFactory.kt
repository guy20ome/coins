package com.coins.core

import java.security.KeyPair
import java.util.UUID

object TokenFactory {
    fun issue(
        amountCents: Int,
        donorKey: KeyPair,
        donorEndpoint: String,
        zoneId: String,
        centerLatitude: Double,
        centerLongitude: Double,
        radiusMeters: Int = WalletPolicy.DEFAULT_RADIUS_METERS,
        issuedAt: Long = System.currentTimeMillis(),
        tokenId: String = UUID.randomUUID().toString(),
    ): CoinToken {
        require(amountCents > 0)
        require(donorEndpoint.isNotBlank() && zoneId.isNotBlank())
        require(radiusMeters > 0 && issuedAt > 0)
        require(WalletPolicy.validCoordinate(centerLatitude, centerLongitude))
        val publicKey = Crypto.encodePublicKey(donorKey.public)
        val unsigned = CoinToken(
            tokenId = tokenId,
            amountCents = amountCents,
            donorId = Crypto.fingerprint(publicKey),
            donorEndpoint = donorEndpoint,
            zoneId = zoneId,
            centerLatitude = centerLatitude,
            centerLongitude = centerLongitude,
            radiusMeters = radiusMeters,
            issuedAt = issuedAt,
            issuerPublicKey = publicKey,
            issuerSignature = "",
        )
        return unsigned.copy(
            issuerSignature = Crypto.sign(donorKey.private, TokenCodec.tokenPayload(unsigned))
        )
    }

    fun transfer(
        bundle: TokenBundle,
        fromKey: KeyPair,
        toHolderId: String,
        toHolderPublicKey: String,
        latitude: Double,
        longitude: Double,
        transferredAt: Long = System.currentTimeMillis(),
        trust: (holderId: String, publicKey: String) -> Boolean = { _, _ -> true },
    ): TokenBundle {
        val verification = TokenVerifier.verify(bundle, trust)
        require(verification is VerificationResult.Valid) { "Invalid token bundle" }
        val currentHolder = (verification as VerificationResult.Valid).holder
        val fromPublicKey = Crypto.encodePublicKey(fromKey.public)
        val fromHolderId = Crypto.fingerprint(fromPublicKey)
        require(currentHolder.id == fromHolderId && currentHolder.publicKey == fromPublicKey)
        require(toHolderId == Crypto.fingerprint(toHolderPublicKey))
        require(toHolderId != fromHolderId)
        require(transferredAt > 0)
        require(WalletPolicy.isWithinZone(bundle.token, latitude, longitude))
        val previousHash = bundle.custody.lastOrNull()?.let { TokenCodec.custodyHash(it) }
            ?: TokenCodec.tokenHash(bundle.token)
        val unsigned = CustodyRecord(
            tokenId = bundle.token.tokenId,
            sequence = bundle.custody.size + 1,
            fromHolderId = fromHolderId,
            toHolderId = toHolderId,
            fromHolderPublicKey = fromPublicKey,
            toHolderPublicKey = toHolderPublicKey,
            latitude = latitude,
            longitude = longitude,
            transferredAt = transferredAt,
            previousHash = previousHash,
            signature = "",
        )
        val record = unsigned.copy(
            signature = Crypto.sign(fromKey.private, TokenCodec.custodyPayload(unsigned))
        )
        return bundle.copy(custody = bundle.custody + record)
    }

    fun redemptionRequest(
        bundle: TokenBundle,
        holderKey: KeyPair,
        requestedAt: Long = System.currentTimeMillis(),
        nonce: String = Crypto.newNonce(),
        trust: (holderId: String, publicKey: String) -> Boolean = { _, _ -> true },
    ): RedemptionRequest {
        val verification = TokenVerifier.verify(bundle, trust)
        require(verification is VerificationResult.Valid) { "Invalid token bundle" }
        val currentHolder = (verification as VerificationResult.Valid).holder
        val publicKey = Crypto.encodePublicKey(holderKey.public)
        val holderId = Crypto.fingerprint(publicKey)
        require(currentHolder.id == holderId && currentHolder.publicKey == publicKey)
        require(requestedAt > 0 && nonce.isNotBlank())
        val unsigned = RedemptionRequest(
            bundle = bundle,
            redeemerId = holderId,
            redeemerPublicKey = publicKey,
            requestedAt = requestedAt,
            nonce = nonce,
            signature = "",
        )
        return unsigned.copy(
            signature = Crypto.sign(holderKey.private, TokenCodec.redemptionPayload(unsigned))
        )
    }

    fun receipt(
        tokenId: String,
        redeemerId: String,
        serverKey: KeyPair,
        redeemedAt: Long = System.currentTimeMillis(),
        receiptId: String = UUID.randomUUID().toString(),
    ): RedemptionReceipt {
        val publicKey = Crypto.encodePublicKey(serverKey.public)
        val unsigned = RedemptionReceipt(
            tokenId = tokenId,
            redeemerId = redeemerId,
            redeemedAt = redeemedAt,
            receiptId = receiptId,
            serverPublicKey = publicKey,
            signature = "",
        )
        return unsigned.copy(
            signature = Crypto.sign(serverKey.private, TokenCodec.receiptPayload(unsigned))
        )
    }
}
