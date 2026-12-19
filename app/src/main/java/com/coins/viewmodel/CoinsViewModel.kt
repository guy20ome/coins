package com.coins.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.coins.core.Crypto
import com.coins.core.TokenBundle
import com.coins.core.TokenCodec
import com.coins.core.TokenFactory
import com.coins.core.VerificationResult
import com.coins.core.WalletPolicy
import com.coins.data.PreferencesHelper
import com.coins.data.repository.CoinRepository
import com.coins.identity.DeviceIdentity
import com.coins.model.Coin
import com.coins.model.CoinStatus
import com.coins.model.CoinTokenMapper
import com.coins.redemption.RedemptionClient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class CoinsViewModel(
    private val appContext: Context,
    private val repository: CoinRepository,
    private val identity: DeviceIdentity,
    private val redemptionClient: RedemptionClient,
) : ViewModel() {
    val balance: Flow<Int> = repository.balanceForOwner(identity.holderId)
    val coins: Flow<List<Coin>> = repository.allCoins
    val holderId: String get() = identity.holderId
    val holderPublicKey: String get() = identity.publicKey

    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error.asStateFlow()

    init {
        viewModelScope.launch {
            repository.error.collectLatest { errorMessage ->
                if (errorMessage != null) _error.value = errorMessage
            }
        }
    }

    suspend fun generateCoins(
        count: Int,
        fullName: String,
        gpsCoordinate: String,
        userId: String? = null,
    ): Boolean {
        if (count <= 0 || !WalletPolicy.canAccept(0, count)) {
            _error.value = "Count must be between 1 and ${WalletPolicy.MAX_COINS_PER_PHONE}"
            return false
        }
        val coordinates = parseGps(gpsCoordinate) ?: run {
            _error.value = "A valid GPS coordinate is required"
            return false
        }
        val endpoint = PreferencesHelper.getRedemptionEndpoint(appContext)
        if (endpoint.isBlank()) {
            _error.value = "A redemption URL is required"
            return false
        }
        return try {
            val displayName = fullName.ifBlank { userId.orEmpty() }
            val zoneId = Crypto.sha256Hex(
                "coins-zone-v1:${coordinates.first},${coordinates.second}:${WalletPolicy.DEFAULT_RADIUS_METERS}"
            )
            val issuedAt = System.currentTimeMillis()
            val coins = (0 until count).map {
                val token = TokenFactory.issue(
                    amountCents = 100,
                    donorKey = identity.keyPair,
                    donorEndpoint = endpoint,
                    zoneId = zoneId,
                    centerLatitude = coordinates.first,
                    centerLongitude = coordinates.second,
                    issuedAt = issuedAt,
                )
                val bundle = TokenBundle(token, emptyList())
                require(identity.verifyBundle(bundle) is VerificationResult.Valid)
                CoinTokenMapper.toCoin(bundle).copy(fullName = displayName)
            }
            val issued = repository.issueCoins(coins, identity.holderId)
            _error.value = if (issued) null else "Cannot exceed ${WalletPolicy.MAX_COINS_PER_PHONE} coins per phone"
            issued
        } catch (error: Exception) {
            _error.value = "Failed to generate coins: ${error.message}"
            false
        }
    }

    suspend fun prepareTransfer(
        coinId: String,
        receiverId: String,
        receiverPublicKey: String,
        receiverGps: String? = null,
        senderGps: String,
    ): Coin? {
        return try {
            val coin = repository.getCoinById(coinId) ?: return null
            if (coin.isDestroyed || coin.ownerId != identity.holderId) {
                _error.value = "Only the current holder can transfer this token"
                return null
            }
            val bundle = CoinTokenMapper.toBundle(coin)
            val verification = identity.verifyBundle(bundle)
            if (verification !is VerificationResult.Valid) {
                _error.value = "Invalid token bundle"
                return null
            }
            if (verification.holder.id != identity.holderId ||
                verification.holder.publicKey != identity.publicKey
            ) {
                _error.value = "This phone no longer holds the token"
                return null
            }
            val sender = parseGps(senderGps) ?: return null
            if (!WalletPolicy.isWithinZone(bundle.token, sender.first, sender.second)) {
                _error.value = "The sender is outside the token's geographical zone"
                return null
            }
            val transferLocation = receiverGps?.let { value ->
                val receiver = parseGps(value) ?: return null
                if (!WalletPolicy.isWithinZone(bundle.token, receiver.first, receiver.second)) {
                    _error.value = "The receiver is outside the token's geographical zone"
                    return null
                }
                receiver
            } ?: sender
            val transferred = TokenFactory.transfer(
                bundle = bundle,
                fromKey = identity.keyPair,
                toHolderId = receiverId,
                toHolderPublicKey = receiverPublicKey,
                latitude = transferLocation.first,
                longitude = transferLocation.second,
                trust = identity::trust,
            )
            CoinTokenMapper.toCoin(transferred, coin)
        } catch (error: Exception) {
            _error.value = "Failed to prepare transfer: ${error.message}"
            null
        }
    }

    suspend fun completeTransfer(coin: Coin): Boolean {
        return try {
            val current = repository.getCoinById(coin.coinId)
            if (current == null || current.isDestroyed || current.ownerId != identity.holderId) {
                _error.value = "The local token changed before the transfer completed"
                return false
            }
            val bundle = CoinTokenMapper.toBundle(coin)
            val currentBundle = CoinTokenMapper.toBundle(current)
            val extendsCurrent = currentBundle.token == bundle.token &&
                bundle.custody.size == currentBundle.custody.size + 1 &&
                currentBundle.custody.indices.all { index ->
                    currentBundle.custody[index] == bundle.custody[index]
                }
            val verification = identity.verifyBundle(bundle)
            val lastTransfer = bundle.custody.lastOrNull()
            if (!extendsCurrent || verification !is VerificationResult.Valid ||
                lastTransfer == null ||
                lastTransfer.fromHolderId != identity.holderId ||
                lastTransfer.toHolderId != coin.receiverId
            ) {
                _error.value = "Transfer custody verification failed"
                return false
            }
            coin.markAsSent(lastTransfer.toHolderId)
            val updated = repository.updateCoinAndWait(coin)
            _error.value = if (updated) null else "Failed to save sent coin"
            updated
        } catch (error: Exception) {
            _error.value = "Failed to complete transfer: ${error.message}"
            false
        }
    }

    suspend fun receiveCoin(coin: Coin, receiverGps: String): Boolean {
        return try {
            val bundle = CoinTokenMapper.toBundle(coin)
            val verification = identity.verifyBundle(bundle)
            if (verification !is VerificationResult.Valid ||
                verification.holder.id != identity.holderId ||
                verification.holder.publicKey != identity.publicKey
            ) {
                _error.value = "Token is not addressed to this phone or its custody chain is invalid"
                return false
            }
            val receiver = parseGps(receiverGps) ?: return false
            if (!WalletPolicy.isWithinZone(bundle.token, receiver.first, receiver.second)) {
                _error.value = "Coin is outside your geographical zone"
                return false
            }
            val received = CoinTokenMapper.toCoin(bundle)
            val saved = repository.receiveCoin(received, identity.holderId)
            _error.value = if (saved) null else "Coin limit reached or duplicate token"
            saved
        } catch (error: Exception) {
            _error.value = "Failed to receive coin: ${error.message}"
            false
        }
    }

    suspend fun redeemCoin(coinId: String): Boolean {
        return try {
            val coin = repository.getCoinById(coinId) ?: return false
            if (coin.ownerId != identity.holderId || coin.isDestroyed) {
                _error.value = "Only the current holder can redeem this token"
                return false
            }
            val receipt = redemptionClient.redeem(coin)
            val redeemed = coin.copy(
                isDestroyed = true,
                status = CoinStatus.DESTROYED,
                redemptionReceipt = TokenCodec.encodeReceipt(receipt),
            )
            val updated = repository.updateCoinAndWait(redeemed)
            _error.value = if (updated) null else "Failed to save redemption receipt"
            updated
        } catch (error: Exception) {
            _error.value = "Redemption failed: ${error.message}"
            false
        }
    }

    suspend fun destroyCoin(coinId: String): Boolean = redeemCoin(coinId)

    fun getCoinsByOwner(ownerId: String): Flow<List<Coin>> = repository.getCoinsByOwner(ownerId)

    fun getActiveCoinsByGiver(giverId: String): Flow<List<Coin>> =
        repository.getActiveCoinsByGiver(giverId)

    fun clearError() {
        _error.value = null
    }

    private fun parseGps(value: String): Pair<Double, Double>? {
        val parts = value.split(",")
        if (parts.size != 2) return null
        val latitude = parts[0].trim().toDoubleOrNull() ?: return null
        val longitude = parts[1].trim().toDoubleOrNull() ?: return null
        return if (WalletPolicy.validCoordinate(latitude, longitude)) latitude to longitude else null
    }

    companion object {
        @Volatile
        private var repositoryInstance: CoinRepository? = null

        fun create(context: Context): CoinsViewModel {
            val applicationContext = context.applicationContext
            val repo = repositoryInstance ?: CoinRepository.getInstance(applicationContext).also {
                repositoryInstance = it
            }
            val identity = DeviceIdentity(applicationContext)
            return CoinsViewModel(
                appContext = applicationContext,
                repository = repo,
                identity = identity,
                redemptionClient = RedemptionClient(identity),
            )
        }

        fun resetRepository() {
            repositoryInstance = null
        }
    }
}
