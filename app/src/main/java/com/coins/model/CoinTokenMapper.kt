package com.coins.model

import com.coins.core.TokenBundle
import com.coins.core.TokenCodec

object CoinTokenMapper {
    fun toBundle(coin: Coin): TokenBundle {
        require(coin.tokenBundle.isNotBlank()) { "Legacy coins must be reissued before transfer" }
        return TokenCodec.decodeBundle(coin.tokenBundle)
    }

    fun toCoin(bundle: TokenBundle, existing: Coin? = null): Coin {
        val token = bundle.token
        val lastTransfer = bundle.custody.lastOrNull()
        val currentHolderId = lastTransfer?.toHolderId ?: token.donorId
        return Coin(
            coinId = token.tokenId,
            amountCents = token.amountCents,
            giverId = token.donorId,
            ownerId = currentHolderId,
            latitude = token.centerLatitude,
            longitude = token.centerLongitude,
            isDestroyed = existing?.isDestroyed ?: false,
            fullName = existing?.fullName ?: "",
            gpsCoordinate = "${token.centerLatitude},${token.centerLongitude}",
            timestamp = token.issuedAt,
            receiverId = lastTransfer?.toHolderId,
            status = existing?.status ?: CoinStatus.GENERATED,
            tokenBundle = TokenCodec.encodeBundle(bundle),
            redemptionReceipt = existing?.redemptionReceipt ?: "",
        )
    }
}
