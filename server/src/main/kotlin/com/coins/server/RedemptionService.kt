package com.coins.server

import com.coins.core.Crypto
import com.coins.core.RedemptionReceipt
import com.coins.core.RedemptionRequest
import com.coins.core.TokenFactory
import com.coins.core.TokenVerifier
import com.coins.core.VerificationResult
import java.security.KeyPair

class RedemptionService(
    private val donors: DonorDirectory,
    private val registry: FileRedemptionRegistry,
    private val redemptionUrl: String,
    private val serverKey: KeyPair = Crypto.generateKeyPair(),
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun redeem(request: RedemptionRequest): ServiceResult {
        if (request.bundle.token.donorEndpoint != redemptionUrl) {
            return ServiceResult.Rejected("Token redemption endpoint does not match this service")
        }
        val verification = TokenVerifier.verifyRedemption(
            request = request,
            now = clock(),
            trust = { holderId, publicKey ->
                if (holderId == request.bundle.token.donorId) {
                    donors.isTrusted(holderId, publicKey)
                } else {
                    true
                }
            },
        )
        if (verification is VerificationResult.Invalid) {
            return ServiceResult.Rejected(verification.reason)
        }
        return when (val result = registry.redeem(
            tokenId = request.bundle.token.tokenId,
            redeemerId = request.redeemerId,
            receiptFactory = {
                TokenFactory.receipt(
                    tokenId = request.bundle.token.tokenId,
                    redeemerId = request.redeemerId,
                    serverKey = serverKey,
                    redeemedAt = clock(),
                )
            },
        )) {
            is RegistryResult.Success -> ServiceResult.Redeemed(result.receipt)
            is RegistryResult.Duplicate -> ServiceResult.AlreadyRedeemed(result.receipt)
        }
    }

    fun serverPublicKey(): String = Crypto.encodePublicKey(serverKey.public)
}

sealed class ServiceResult {
    data class Redeemed(val receipt: RedemptionReceipt) : ServiceResult()
    data class AlreadyRedeemed(val receipt: RedemptionReceipt) : ServiceResult()
    data class Rejected(val reason: String) : ServiceResult()
}
