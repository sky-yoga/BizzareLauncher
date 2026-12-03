package com.advancelauncher.app.data

import android.app.ActivityManager
import android.app.admin.DevicePolicyManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import com.advancelauncher.app.model.BatchClearState
import com.advancelauncher.app.model.BatchClearStatus
import com.advancelauncher.app.model.RotationLimits
import com.advancelauncher.app.service.SwitcherAccessibilityService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Mengelola penghapusan data APK Clone secara bersamaan dalam satu batch
 * dengan batas minimal 1 APK Clone dan maksimal 25 APK Clone.
 */
class BatchClearDataManager(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var batchJob: Job? = null

    private val _state = MutableStateFlow(BatchClearState())
    val state: StateFlow<BatchClearState> = _state.asStateFlow()

    fun startBatchClear(
        packageNames: List<String>,
        allowedClonePackages: Set<String>
    ): Result<Unit> {
        val unique = packageNames.distinct().filter { it in allowedClonePackages }
        if (unique.size < RotationLimits.MIN_BATCH_CLEAR_APPS) {
            return Result.failure(
                IllegalArgumentException("Minimal ${RotationLimits.MIN_BATCH_CLEAR_APPS} APK Clone untuk hapus data bersamaan.")
            )
        }
        if (unique.size > RotationLimits.MAX_BATCH_CLEAR_APPS) {
            return Result.failure(
                IllegalArgumentException("Maksimal ${RotationLimits.MAX_BATCH_CLEAR_APPS} APK Clone per proses hapus data bersamaan.")
            )
        }

        batchJob?.cancel()
        val cleared = mutableListOf<String>()
        val failed = mutableListOf<String>()

        batchJob = scope.launch {
            _state.value = BatchClearState(
                status = BatchClearStatus.RUNNING,
                targetPackages = unique,
                currentIndex = 0,
                message = "Memulai hapus data untuk ${unique.size} APK Clone..."
            )

            unique.forEachIndexed { index, pkg ->
                _state.value = _state.value.copy(
                    currentIndex = index,
                    message = "Menghapus data (${index + 1}/${unique.size}): $pkg"
                )

                val ok = clearSinglePackageData(pkg)
                if (ok) cleared += pkg else failed += pkg

                _state.value = _state.value.copy(
                    clearedPackages = cleared.toList(),
                    failedPackages = failed.toList()
                )
                delay(1200L)
            }

            _state.value = _state.value.copy(
                status = BatchClearStatus.COMPLETED,
                message = "Selesai menghapus data ${cleared.size} dari ${unique.size} aplikasi."
            )
        }

        return Result.success(Unit)
    }

    fun cancelBatchClear() {
        batchJob?.cancel()
        _state.value = _state.value.copy(
            status = BatchClearStatus.CANCELLED,
            message = "Proses hapus data bersamaan dibatalkan."
        )
    }

    private suspend fun clearSinglePackageData(packageName: String): Boolean {
        // 1. Jika APK merupakan target internal / managed profile (Device Owner)
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
        if (dpm != null && dpm.isDeviceOwnerApp(context.packageName)) {
            val invoked = runCatching {
                val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                am.clearApplicationUserData()
                true
            }.getOrDefault(false)
            if (invoked) return true
        }

        // 2. Jalur non-root via Settings App Info + SwitcherAccessibilityService
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.parse("package:$packageName")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val opened = runCatching {
            context.startActivity(intent)
            true
        }.getOrDefault(false)

        if (!opened) return false

        val accessibility = SwitcherAccessibilityService.instance
        if (accessibility != null) {
            delay(650L)
            accessibility.performClearDataSequence()
        }
        return true
    }
}
