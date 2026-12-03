package com.advancelauncher.app.model

import android.graphics.drawable.Drawable

enum class RotationRound(val label: String) {
    ROUND_1("Putaran 1"),
    ROUND_2("Putaran 2")
}

enum class ProcessStatus(val label: String) {
    IDLE("Siap"),
    RUNNING("Berjalan"),
    PAUSED("Dijeda"),
    STOPPED("Dihentikan"),
    COMPLETED("Selesai")
}

data class InstalledApp(
    val packageName: String,
    val appName: String,
    val icon: Drawable? = null,
    val isClone: Boolean = false,
    val sourcePackageName: String? = null
)

data class ClonedAppProfile(
    val clonePackageName: String,
    val cloneName: String,
    val sourcePackageName: String,
    val sourceAppName: String,
    val apkOutputPath: String,
    val createdAtMillis: Long
)

enum class BatchClearStatus(val label: String) {
    IDLE("Siap"),
    RUNNING("Menghapus Data"),
    COMPLETED("Selesai"),
    CANCELLED("Dibatalkan")
}

data class BatchClearState(
    val status: BatchClearStatus = BatchClearStatus.IDLE,
    val targetPackages: List<String> = emptyList(),
    val currentIndex: Int = 0,
    val clearedPackages: List<String> = emptyList(),
    val failedPackages: List<String> = emptyList(),
    val message: String = ""
)

data class RotationState(
    val status: ProcessStatus = ProcessStatus.IDLE,
    val currentRound: RotationRound = RotationRound.ROUND_1,
    val currentIndex: Int = 0,
    val remainingSeconds: Int = 0,
    val totalRoundDurationSeconds: Int = 0,
    val selectedApps: List<InstalledApp> = emptyList(),
    val round1DurationSeconds: Int = 18,
    val round2DurationSeconds: Int = 15,
    val completedCycles: Int = 0
) {
    val activeApp: InstalledApp?
        get() = selectedApps.getOrNull(currentIndex)

    val nextApp: InstalledApp?
        get() {
            if (selectedApps.isEmpty()) return null
            val nextIndex = currentIndex + 1
            if (nextIndex < selectedApps.size) {
                return selectedApps.getOrNull(nextIndex)
            }
            return if (currentRound == RotationRound.ROUND_1) {
                selectedApps.firstOrNull()
            } else {
                null
            }
        }

    val nextAppRound: RotationRound?
        get() {
            if (selectedApps.isEmpty()) return null
            if (currentIndex + 1 < selectedApps.size) return currentRound
            return if (currentRound == RotationRound.ROUND_1) RotationRound.ROUND_2 else null
        }
}

object RotationLimits {
    const val MIN_APPS = 1
    const val MAX_APPS = 25
    const val MIN_DURATION_SECONDS = 1
    const val MIN_BATCH_CLEAR_APPS = 1
    const val MAX_BATCH_CLEAR_APPS = 25
}
