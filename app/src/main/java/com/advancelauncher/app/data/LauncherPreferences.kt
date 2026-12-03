package com.advancelauncher.app.data

import android.content.Context
import com.advancelauncher.app.model.RotationLimits

class LauncherPreferences(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun saveSelectedPackages(packages: List<String>) {
        val bounded = packages.take(RotationLimits.MAX_APPS)
        prefs.edit().putString(KEY_PACKAGES, bounded.joinToString(SEPARATOR)).apply()
    }

    fun loadSelectedPackages(): List<String> {
        val raw = prefs.getString(KEY_PACKAGES, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return raw.split(SEPARATOR).filter { it.isNotBlank() }.take(RotationLimits.MAX_APPS)
    }

    fun saveRound1Duration(seconds: Int) {
        prefs.edit().putInt(KEY_ROUND_1_SECONDS, seconds.coerceAtLeast(RotationLimits.MIN_DURATION_SECONDS)).apply()
    }

    fun loadRound1Duration(): Int {
        return prefs.getInt(KEY_ROUND_1_SECONDS, DEFAULT_ROUND_1_SECONDS)
            .coerceAtLeast(RotationLimits.MIN_DURATION_SECONDS)
    }

    fun saveRound2Duration(seconds: Int) {
        prefs.edit().putInt(KEY_ROUND_2_SECONDS, seconds.coerceAtLeast(RotationLimits.MIN_DURATION_SECONDS)).apply()
    }

    fun loadRound2Duration(): Int {
        return prefs.getInt(KEY_ROUND_2_SECONDS, DEFAULT_ROUND_2_SECONDS)
            .coerceAtLeast(RotationLimits.MIN_DURATION_SECONDS)
    }

    companion object {
        private const val PREFS_NAME = "advance_launcher_prefs"
        private const val KEY_PACKAGES = "selected_packages"
        private const val KEY_ROUND_1_SECONDS = "round_1_seconds"
        private const val KEY_ROUND_2_SECONDS = "round_2_seconds"
        private const val SEPARATOR = "|"
        private const val DEFAULT_ROUND_1_SECONDS = 18
        private const val DEFAULT_ROUND_2_SECONDS = 15
    }
}
