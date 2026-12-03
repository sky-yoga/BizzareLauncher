package com.advancelauncher.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.advancelauncher.app.R
import com.advancelauncher.app.model.BatchClearStatus
import com.advancelauncher.app.model.InstalledApp
import com.advancelauncher.app.model.ProcessStatus
import com.advancelauncher.app.model.RotationLimits
import com.advancelauncher.app.service.SwitcherAccessibilityService

class MainActivity : ComponentActivity() {

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        setContent {
            MaterialTheme(colorScheme = lightColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AdvanceLauncherScreen()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdvanceLauncherScreen(vm: AdvanceLauncherViewModel = viewModel()) {
    val ui by vm.uiState.collectAsState()
    val context = LocalContext.current
    val accessibilityConnected by SwitcherAccessibilityService.isConnected.collectAsState()
    var showAppPicker by remember { mutableStateOf(false) }
    var replaceTargetIndex by remember { mutableStateOf<Int?>(null) }

    val pm = context.getSystemService(PowerManager::class.java)
    val isBatteryIgnored = pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    val isAccessibilityEnabled = accessibilityConnected ||
        SwitcherAccessibilityService.isServiceEnabledInSettings(context)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Bizzare Launcher", fontWeight = FontWeight.Bold) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                PermissionCard(
                    isAccessibilityEnabled = isAccessibilityEnabled,
                    isBatteryIgnored = isBatteryIgnored,
                    onOpenAccessibility = {
                        context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                    },
                    onRequestBatteryIgnore = {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                            data = Uri.parse("package:${context.packageName}")
                        }
                        context.startActivity(intent)
                    }
                )
            }

            item {
                DeviceInfoCard(info = ui.deviceTelemetry)
            }

            item {
                DashboardCard(ui = ui)
            }

            item {
                ControlButtonsRow(
                    status = ui.rotationState.status,
                    canStart = ui.selectedApps.size in RotationLimits.MIN_APPS..RotationLimits.MAX_APPS,
                    onStart = vm::startRotation,
                    onPause = vm::pauseRotation,
                    onResume = vm::resumeRotation,
                    onStop = vm::stopRotation
                )
            }

            item {
                RoundDurationCard(
                    round1Seconds = ui.round1Seconds,
                    round2Seconds = ui.round2Seconds,
                    locked = ui.isLockedForEditing,
                    onRound1Change = vm::updateRound1Duration,
                    onRound2Change = vm::updateRound2Duration
                )
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Aplikasi Dipilih (${ui.selectedApps.size}/${RotationLimits.MAX_APPS})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    FilledTonalButton(
                        onClick = {
                            replaceTargetIndex = null
                            showAppPicker = true
                        },
                        enabled = !ui.isLockedForEditing && ui.selectedApps.size < RotationLimits.MAX_APPS
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Tambah Aplikasi")
                    }
                }
            }

            itemsIndexed(ui.selectedApps, key = { _, item -> item.packageName }) { index, app ->
                SelectedAppRow(
                    index = index,
                    total = ui.selectedApps.size,
                    app = app,
                    isActive = (ui.rotationState.status == ProcessStatus.RUNNING ||
                        ui.rotationState.status == ProcessStatus.PAUSED) &&
                        ui.rotationState.currentIndex == index,
                    locked = ui.isLockedForEditing,
                    onMoveUp = { vm.moveApp(index, index - 1) },
                    onMoveDown = { vm.moveApp(index, index + 1) },
                    onReplace = {
                        replaceTargetIndex = index
                        showAppPicker = true
                    },
                    onRemove = { vm.removeAppAt(index) }
                )
            }

            item {
                CloneApkCard(
                    installedApps = ui.installedApps.filterNot { it.isClone },
                    clonedProfiles = ui.clonedProfiles,
                    feedback = ui.cloneFeedback,
                    onCreateClone = vm::createCloneApk,
                    onRemoveClone = vm::removeCloneApk
                )
            }

            item {
                BatchClearDataCard(
                    clonedApps = ui.installedApps.filter { it.isClone },
                    selectedPackages = ui.clearDataSelection,
                    batchState = ui.batchClearState,
                    onTogglePackage = vm::toggleClearDataPackage,
                    onExecuteClear = vm::executeBatchClearData,
                    onCancelClear = vm::cancelBatchClearData
                )
            }

            item { Spacer(Modifier.height(24.dp)) }
        }
    }

    if (showAppPicker) {
        val selectedPkgs = ui.selectedApps.map { it.packageName }.toSet()
        val available = ui.installedApps.filter { it.packageName !in selectedPkgs }
        AppPickerDialog(
            title = if (replaceTargetIndex != null) "Ganti Aplikasi" else "Pilih Aplikasi Terinstal",
            apps = available,
            onDismiss = { showAppPicker = false },
            onSelect = { chosen ->
                val target = replaceTargetIndex
                if (target != null) {
                    vm.replaceAppAt(target, chosen)
                } else {
                    vm.addApp(chosen)
                }
                showAppPicker = false
            }
        )
    }
}

@Composable
private fun PermissionCard(
    isAccessibilityEnabled: Boolean,
    isBatteryIgnored: Boolean,
    onOpenAccessibility: () -> Unit,
    onRequestBatteryIgnore: () -> Unit
) {
    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Izin Sistem Android (Tanpa Root)", fontWeight = FontWeight.SemiBold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isAccessibilityEnabled) "Accessibility Service: Aktif" else "Accessibility Service: Belum Aktif",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (!isAccessibilityEnabled) {
                    TextButton(onClick = onOpenAccessibility) { Text("Aktifkan") }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (isBatteryIgnored) "Optimasi Baterai: Diabaikan" else "Optimasi Baterai: Terbatas",
                    style = MaterialTheme.typography.bodyMedium
                )
                if (!isBatteryIgnored) {
                    TextButton(onClick = onRequestBatteryIgnore) { Text("Izinkan") }
                }
            }
        }
    }
}

@Composable
private fun DeviceInfoCard(info: com.advancelauncher.app.data.DeviceTelemetryInfo) {
    val speedLabel = if (!info.isOnline) {
        "Offline"
    } else if (info.downloadSpeedKbps >= 1000L) {
        String.format("%.2f Mbps ↓ · %d Mbps link", info.downloadSpeedKbps / 1000.0, info.linkDownstreamMbps)
    } else {
        "${info.downloadSpeedKbps} Kbps ↓ · ${info.uploadSpeedKbps} Kbps ↑"
    }
    val batteryLabel = if (info.isCharging) {
        "${info.batteryPercent}% (${info.chargingSource} · ${info.batteryTempCelsius}°C)"
    } else {
        "${info.batteryPercent}% (Tidak mengisi · ${info.batteryTempCelsius}°C)"
    }

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Device Info, Jaringan & Baterai", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            HorizontalDivider()
            MetricRow("Perangkat", "${info.deviceModel} · ${info.androidVersion}")
            MetricRow("Memori RAM Tersedia", "${info.availableRamMb} / ${info.totalRamMb} MB")
            MetricRow("Jaringan", info.networkType)
            MetricRow("Kecepatan Jaringan", speedLabel)
            MetricRow("Baterai", batteryLabel)
        }
    }
}

@Composable
private fun DashboardCard(ui: LauncherUiState) {
    val rot = ui.rotationState
    val isActiveProcess = rot.status == ProcessStatus.RUNNING || rot.status == ProcessStatus.PAUSED
    val nextDisplay = when {
        !isActiveProcess -> "-"
        rot.nextApp != null -> rot.nextApp?.appName ?: "-"
        else -> "Selesai (Akhir Putaran 2)"
    }
    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Image(
                painter = painterResource(id = R.drawable.bg_switch_progress),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.CenterEnd,
                modifier = Modifier.matchParentSize()
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.horizontalGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.94f),
                                Color.White.copy(alpha = 0.82f),
                                Color.White.copy(alpha = 0.35f)
                            )
                        )
                    )
            )
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Dashboard Full Cycle Rotation", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                HorizontalDivider()
                MetricRow("Status Proses", if (rot.status == ProcessStatus.COMPLETED) "Progres Selesai" else rot.status.label)
                if (rot.status == ProcessStatus.COMPLETED) {
                    Text(
                        text = "Launcher By Nemoskye",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                MetricRow("Putaran Berjalan", if (isActiveProcess) rot.currentRound.label else "-")
                MetricRow("Aplikasi Aktif", if (isActiveProcess) rot.activeApp?.appName ?: "-" else "-")
                MetricRow("Aplikasi Berikutnya", nextDisplay)
                MetricRow("Hitung Mundur", if (rot.remainingSeconds > 0) "${rot.remainingSeconds} detik" else "-")
                MetricRow("Jumlah Aplikasi Dipilih", "${ui.selectedApps.size} / ${RotationLimits.MAX_APPS}")
            }
        }
    }
}

@Composable
private fun MetricRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun ControlButtonsRow(
    status: ProcessStatus,
    canStart: Boolean,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = onStart,
            enabled = canStart && (status == ProcessStatus.IDLE || status == ProcessStatus.STOPPED || status == ProcessStatus.COMPLETED),
            modifier = Modifier.weight(1f)
        ) { Text("START") }

        OutlinedButton(
            onClick = if (status == ProcessStatus.PAUSED) onResume else onPause,
            enabled = status == ProcessStatus.RUNNING || status == ProcessStatus.PAUSED,
            modifier = Modifier.weight(1f)
        ) { Text(if (status == ProcessStatus.PAUSED) "RESUME" else "PAUSE") }

        Button(
            onClick = onStop,
            enabled = status == ProcessStatus.RUNNING || status == ProcessStatus.PAUSED,
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
            modifier = Modifier.weight(1f)
        ) { Text("STOP") }
    }
}

@Composable
private fun RoundDurationCard(
    round1Seconds: Int,
    round2Seconds: Int,
    locked: Boolean,
    onRound1Change: (Int) -> Unit,
    onRound2Change: (Int) -> Unit
) {
    var r1Text by remember(round1Seconds) { mutableStateOf(round1Seconds.toString()) }
    var r2Text by remember(round2Seconds) { mutableStateOf(round2Seconds.toString()) }

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Pengaturan Durasi Putaran (Detik)", fontWeight = FontWeight.SemiBold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = r1Text,
                    onValueChange = { raw ->
                        r1Text = raw.filter { it.isDigit() }
                        r1Text.toIntOrNull()?.let(onRound1Change)
                    },
                    label = { Text("Putaran 1 (dtk)") },
                    enabled = !locked,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = r2Text,
                    onValueChange = { raw ->
                        r2Text = raw.filter { it.isDigit() }
                        r2Text.toIntOrNull()?.let(onRound2Change)
                    },
                    label = { Text("Putaran 2 (dtk)") },
                    enabled = !locked,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f)
                )
            }
            Text(
                text = "Siklus berjalan dari Putaran 1 ke Putaran 2, lalu berakhir setelah aplikasi terakhir di Putaran 2 (atau berhenti lebih awal saat STOP ditekan).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SelectedAppRow(
    index: Int,
    total: Int,
    app: InstalledApp,
    isActive: Boolean,
    locked: Boolean,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onReplace: () -> Unit,
    onRemove: () -> Unit
) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        colors = if (isActive) {
            CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        } else {
            CardDefaults.outlinedCardColors()
        }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("${index + 1}.", fontWeight = FontWeight.Bold, modifier = Modifier.width(28.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(app.appName, fontWeight = FontWeight.Medium)
                Text(app.packageName, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = onMoveUp, enabled = !locked && index > 0) {
                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Naik")
            }
            IconButton(onClick = onMoveDown, enabled = !locked && index < total - 1) {
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Turun")
            }
            IconButton(onClick = onReplace, enabled = !locked) {
                Icon(Icons.Default.SwapHoriz, contentDescription = "Ganti")
            }
            IconButton(onClick = onRemove, enabled = !locked) {
                Icon(Icons.Default.DeleteOutline, contentDescription = "Hapus")
            }
        }
    }
}

@Composable
private fun AppPickerDialog(
    title: String,
    apps: List<InstalledApp>,
    onDismiss: () -> Unit,
    onSelect: (InstalledApp) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(apps, query) {
        if (query.isBlank()) apps else apps.filter {
            it.appName.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(modifier = Modifier.heightIn(max = 420.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Cari aplikasi terinstal...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                LazyColumn {
                    itemsIndexed(filtered) { _, app ->
                        TextButton(
                            onClick = { onSelect(app) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Text(app.appName, fontWeight = FontWeight.Medium)
                                Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Tutup") }
        }
    )
}

@Composable
private fun CloneApkCard(
    installedApps: List<InstalledApp>,
    clonedProfiles: List<com.advancelauncher.app.model.ClonedAppProfile>,
    feedback: String?,
    onCreateClone: (InstalledApp, String, String) -> Unit,
    onRemoveClone: (String) -> Unit
) {
    var selectedSource by remember(installedApps) { mutableStateOf(installedApps.firstOrNull()) }
    var cloneName by remember { mutableStateOf("") }
    var clonePkg by remember { mutableStateOf("") }

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Fitur Clone APK", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                text = "Ekstrak APK terinstal untuk membuat salinan Clone APK dan memasukkannya ke daftar rotasi.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            selectedSource?.let { src ->
                Text("Aplikasi sumber: ${src.appName} (${src.packageName})", style = MaterialTheme.typography.bodyMedium)
            }
            OutlinedTextField(
                value = cloneName,
                onValueChange = { cloneName = it },
                label = { Text("Nama Clone (mis. WhatsApp Clone 1)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = clonePkg,
                onValueChange = { clonePkg = it },
                label = { Text("Package ID Clone (mis. com.whatsapp.clone1)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    val src = selectedSource ?: return@Button
                    val name = cloneName.ifBlank { "${src.appName} Clone" }
                    val pkg = clonePkg.ifBlank { "${src.packageName}.clone1" }
                    onCreateClone(src, name, pkg)
                },
                enabled = selectedSource != null,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Buat Clone APK")
            }
            if (!feedback.isNullOrBlank()) {
                Text(feedback, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
            clonedProfiles.forEach { clone ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(clone.cloneName, fontWeight = FontWeight.Medium)
                        Text(clone.clonePackageName, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { onRemoveClone(clone.clonePackageName) }) {
                        Text("Hapus")
                    }
                }
            }
        }
    }
}

@Composable
private fun BatchClearDataCard(
    clonedApps: List<InstalledApp>,
    selectedPackages: Set<String>,
    batchState: com.advancelauncher.app.model.BatchClearState,
    onTogglePackage: (String) -> Unit,
    onExecuteClear: () -> Unit,
    onCancelClear: () -> Unit
) {
    val count = selectedPackages.size
    val canClear = count in RotationLimits.MIN_BATCH_CLEAR_APPS..RotationLimits.MAX_BATCH_CLEAR_APPS &&
        batchState.status != BatchClearStatus.RUNNING

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Hapus Data APK Clone Bersamaan ($count/${RotationLimits.MAX_BATCH_CLEAR_APPS})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Khusus APK hasil Clone. Minimal ${RotationLimits.MIN_BATCH_CLEAR_APPS} APK Clone dan maksimal ${RotationLimits.MAX_BATCH_CLEAR_APPS} APK Clone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (clonedApps.isEmpty()) {
                Text(
                    text = "Belum ada APK Clone. Buat minimal 1 Clone APK di atas terlebih dahulu.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                clonedApps.take(25).forEach { app ->
                    val checked = app.packageName in selectedPackages
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { onTogglePackage(app.packageName) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.appName, fontWeight = FontWeight.Medium)
                            Text(app.packageName, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            if (batchState.message.isNotBlank()) {
                Text(batchState.message, style = MaterialTheme.typography.bodySmall)
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onExecuteClear,
                    enabled = canClear,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Hapus Data Clone ($count APK)")
                }
                if (batchState.status == BatchClearStatus.RUNNING) {
                    OutlinedButton(onClick = onCancelClear) {
                        Text("Batal")
                    }
                }
            }
        }
    }
}
