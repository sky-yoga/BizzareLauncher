package com.advancelauncher.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.advancelauncher.app.data.ApkCloneManager
import com.advancelauncher.app.data.BatchClearDataManager
import com.advancelauncher.app.data.DeviceTelemetryInfo
import com.advancelauncher.app.data.DeviceTelemetryMonitor
import com.advancelauncher.app.data.InstalledAppsRepository
import com.advancelauncher.app.data.LauncherPreferences
import com.advancelauncher.app.model.BatchClearState
import com.advancelauncher.app.model.ClonedAppProfile
import com.advancelauncher.app.model.InstalledApp
import com.advancelauncher.app.model.ProcessStatus
import com.advancelauncher.app.model.RotationLimits
import com.advancelauncher.app.model.RotationState
import com.advancelauncher.app.service.RotationForegroundService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LauncherUiState(
    val installedApps: List<InstalledApp> = emptyList(),
    val selectedApps: List<InstalledApp> = emptyList(),
    val clonedProfiles: List<ClonedAppProfile> = emptyList(),
    val clearDataSelection: Set<String> = emptySet(),
    val batchClearState: BatchClearState = BatchClearState(),
    val round1Seconds: Int = 18,
    val round2Seconds: Int = 15,
    val rotationState: RotationState = RotationState(),
    val deviceTelemetry: DeviceTelemetryInfo = DeviceTelemetryInfo(),
    val isLoadingApps: Boolean = true,
    val cloneFeedback: String? = null
) {
    val isLockedForEditing: Boolean
        get() = rotationState.status == ProcessStatus.RUNNING ||
            rotationState.status == ProcessStatus.PAUSED
}

class AdvanceLauncherViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = InstalledAppsRepository(application)
    private val preferences = LauncherPreferences(application)
    private val cloneManager = ApkCloneManager(application)
    private val batchClearManager = BatchClearDataManager(application)
    private val telemetryMonitor = DeviceTelemetryMonitor(application)

    private val installedAppsFlow = MutableStateFlow<List<InstalledApp>>(emptyList())
    private val selectedAppsFlow = MutableStateFlow<List<InstalledApp>>(emptyList())
    private val clonedProfilesFlow = MutableStateFlow<List<ClonedAppProfile>>(emptyList())
    private val clearSelectionFlow = MutableStateFlow<Set<String>>(emptySet())
    private val round1Flow = MutableStateFlow(preferences.loadRound1Duration())
    private val round2Flow = MutableStateFlow(preferences.loadRound2Duration())
    private val isLoadingFlow = MutableStateFlow(true)
    private val cloneFeedbackFlow = MutableStateFlow<String?>(null)

    val uiState: StateFlow<LauncherUiState> = combine(
        installedAppsFlow,
        selectedAppsFlow,
        clonedProfilesFlow,
        clearSelectionFlow,
        batchClearManager.state,
        round1Flow,
        round2Flow,
        RotationForegroundService.state,
        telemetryMonitor.info,
        isLoadingFlow,
        cloneFeedbackFlow
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        LauncherUiState(
            installedApps = values[0] as List<InstalledApp>,
            selectedApps = values[1] as List<InstalledApp>,
            clonedProfiles = values[2] as List<ClonedAppProfile>,
            clearDataSelection = values[3] as Set<String>,
            batchClearState = values[4] as BatchClearState,
            round1Seconds = values[5] as Int,
            round2Seconds = values[6] as Int,
            rotationState = values[7] as RotationState,
            deviceTelemetry = values[8] as DeviceTelemetryInfo,
            isLoadingApps = values[9] as Boolean,
            cloneFeedback = values[10] as String?
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = LauncherUiState()
    )

    init {
        telemetryMonitor.start()
        loadInstalledApps()
    }

    override fun onCleared() {
        telemetryMonitor.stop()
        super.onCleared()
    }

    fun loadInstalledApps() {
        viewModelScope.launch {
            isLoadingFlow.value = true
            val installed = repository.getLaunchableApps()
            val clones = cloneManager.getClonedProfiles()
            clonedProfilesFlow.value = clones

            val cloneAsApps = clones.map {
                InstalledApp(
                    packageName = it.clonePackageName,
                    appName = it.cloneName,
                    isClone = true,
                    sourcePackageName = it.sourcePackageName
                )
            }
            val merged = (cloneAsApps + installed).distinctBy { it.packageName }
            installedAppsFlow.value = merged

            val savedPackages = preferences.loadSelectedPackages()
            val byPackage = merged.associateBy { it.packageName }
            selectedAppsFlow.value = savedPackages.mapNotNull { byPackage[it] }
            isLoadingFlow.value = false
        }
    }

    fun createCloneApk(sourceApp: InstalledApp, cloneName: String, clonePackageName: String) {
        viewModelScope.launch {
            val result = cloneManager.createCloneApkPackage(sourceApp, cloneName, clonePackageName)
            result.onSuccess { profile ->
                cloneFeedbackFlow.value = "Clone APK '${profile.cloneName}' siap (${profile.apkOutputPath})."
                loadInstalledApps()
                cloneManager.buildInstallIntent(profile.apkOutputPath)?.let { intent ->
                    runCatching { getApplication<Application>().startActivity(intent) }
                }
            }.onFailure { err ->
                cloneFeedbackFlow.value = err.message ?: "Gagal membuat Clone APK."
            }
        }
    }

    fun removeCloneApk(clonePackageName: String) {
        cloneManager.removeCloneProfile(clonePackageName)
        selectedAppsFlow.value = selectedAppsFlow.value.filterNot { it.packageName == clonePackageName }
        preferences.saveSelectedPackages(selectedAppsFlow.value.map { it.packageName })
        clearSelectionFlow.value = clearSelectionFlow.value - clonePackageName
        loadInstalledApps()
    }

    fun toggleClearDataPackage(packageName: String) {
        val isClone = clonedProfilesFlow.value.any { it.clonePackageName == packageName }
        if (!isClone) return
        val current = clearSelectionFlow.value
        if (packageName in current) {
            clearSelectionFlow.value = current - packageName
        } else if (current.size < RotationLimits.MAX_BATCH_CLEAR_APPS) {
            clearSelectionFlow.value = current + packageName
        }
    }

    fun executeBatchClearData() {
        val allowedClones = clonedProfilesFlow.value.map { it.clonePackageName }.toSet()
        val selected = clearSelectionFlow.value.filter { it in allowedClones }
        batchClearManager.startBatchClear(selected, allowedClones)
    }

    fun cancelBatchClearData() {
        batchClearManager.cancelBatchClear()
    }

    fun addApp(app: InstalledApp) {
        if (uiState.value.isLockedForEditing) return
        val current = selectedAppsFlow.value
        if (current.size >= RotationLimits.MAX_APPS) return
        if (current.any { it.packageName == app.packageName }) return
        val updated = current + app
        selectedAppsFlow.value = updated
        preferences.saveSelectedPackages(updated.map { it.packageName })
    }

    fun removeAppAt(index: Int) {
        if (uiState.value.isLockedForEditing) return
        val current = selectedAppsFlow.value.toMutableList()
        if (index !in current.indices) return
        current.removeAt(index)
        selectedAppsFlow.value = current
        preferences.saveSelectedPackages(current.map { it.packageName })
    }

    fun replaceAppAt(index: Int, replacement: InstalledApp) {
        if (uiState.value.isLockedForEditing) return
        val current = selectedAppsFlow.value.toMutableList()
        if (index !in current.indices) return
        if (current.any { it.packageName == replacement.packageName }) return
        current[index] = replacement
        selectedAppsFlow.value = current
        preferences.saveSelectedPackages(current.map { it.packageName })
    }

    fun moveApp(fromIndex: Int, toIndex: Int) {
        if (uiState.value.isLockedForEditing) return
        val current = selectedAppsFlow.value.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices) return
        val item = current.removeAt(fromIndex)
        current.add(toIndex, item)
        selectedAppsFlow.value = current
        preferences.saveSelectedPackages(current.map { it.packageName })
    }

    fun updateRound1Duration(seconds: Int) {
        if (uiState.value.isLockedForEditing) return
        val safe = seconds.coerceAtLeast(RotationLimits.MIN_DURATION_SECONDS)
        round1Flow.value = safe
        preferences.saveRound1Duration(safe)
    }

    fun updateRound2Duration(seconds: Int) {
        if (uiState.value.isLockedForEditing) return
        val safe = seconds.coerceAtLeast(RotationLimits.MIN_DURATION_SECONDS)
        round2Flow.value = safe
        preferences.saveRound2Duration(safe)
    }

    fun startRotation() {
        val state = uiState.value
        if (state.selectedApps.size !in RotationLimits.MIN_APPS..RotationLimits.MAX_APPS) return
        RotationForegroundService.start(
            context = getApplication(),
            apps = state.selectedApps,
            round1Seconds = state.round1Seconds,
            round2Seconds = state.round2Seconds
        )
    }

    fun pauseRotation() {
        RotationForegroundService.pause(getApplication())
    }

    fun resumeRotation() {
        RotationForegroundService.resume(getApplication())
    }

    fun stopRotation() {
        RotationForegroundService.stop(getApplication())
    }
}
