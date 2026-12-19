package com.coins.core

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object WalletPolicy {
    const val MAX_COINS_PER_PHONE = 50
    const val DEFAULT_RADIUS_METERS = 25_000

    fun canAccept(currentCount: Int, incomingCount: Int): Boolean {
        return currentCount >= 0 && incomingCount >= 0 &&
            currentCount.toLong() + incomingCount.toLong() <= MAX_COINS_PER_PHONE
    }

    fun isWithinZone(token: CoinToken, latitude: Double, longitude: Double): Boolean {
        if (!validCoordinate(latitude, longitude) || token.radiusMeters <= 0) return false
        if (!validCoordinate(token.centerLatitude, token.centerLongitude)) return false
        val earthRadiusMeters = 6_371_000.0
        val latitudeDelta = Math.toRadians(latitude - token.centerLatitude)
        val longitudeDelta = Math.toRadians(longitude - token.centerLongitude)
        val sinLatitude = sin(latitudeDelta / 2)
        val sinLongitude = sin(longitudeDelta / 2)
        val a = sinLatitude * sinLatitude +
            cos(Math.toRadians(token.centerLatitude)) * cos(Math.toRadians(latitude)) *
            sinLongitude * sinLongitude
        val normalizedA = a.coerceIn(0.0, 1.0)
        val distance = 2 * earthRadiusMeters * atan2(sqrt(normalizedA), sqrt(1 - normalizedA))
        return distance <= token.radiusMeters
    }

    fun validCoordinate(latitude: Double, longitude: Double): Boolean {
        return latitude.isFinite() && longitude.isFinite() &&
            latitude >= -90.0 && latitude <= 90.0 &&
            longitude >= -180.0 && longitude <= 180.0
    }
}
