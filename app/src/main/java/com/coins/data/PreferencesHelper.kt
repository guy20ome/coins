package com.coins.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

object PreferencesHelper {
    private const val PREF_NAME = "CoinsPrefs"
    private const val KEY_IS_REGISTERED = "isRegistered"
    private const val KEY_FULL_NAME = "fullName"
    private const val KEY_EMAIL = "email"
    private const val KEY_REDEMPTION_ENDPOINT = "redemptionEndpoint"

    private fun getPreferences(context: Context): SharedPreferences {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
    }

    fun setRegistered(context: Context, isRegistered: Boolean) {
        getPreferences(context).edit { putBoolean(KEY_IS_REGISTERED, isRegistered) }
    }

    fun isRegistered(context: Context): Boolean {
        return getPreferences(context).getBoolean(KEY_IS_REGISTERED, false)
    }

    fun setFullName(context: Context, fullName: String) {
        getPreferences(context).edit { putString(KEY_FULL_NAME, fullName) }
    }

    fun getFullName(context: Context): String {
        return getPreferences(context).getString(KEY_FULL_NAME, "") ?: ""
    }

    fun setEmail(context: Context, email: String) {
        getPreferences(context).edit { putString(KEY_EMAIL, email) }
    }

    fun getEmail(context: Context): String {
        return getPreferences(context).getString(KEY_EMAIL, "") ?: ""
    }

    fun setRedemptionEndpoint(context: Context, endpoint: String) {
        getPreferences(context).edit { putString(KEY_REDEMPTION_ENDPOINT, endpoint) }
    }

    fun getRedemptionEndpoint(context: Context): String {
        return getPreferences(context).getString(KEY_REDEMPTION_ENDPOINT, "") ?: ""
    }
}
