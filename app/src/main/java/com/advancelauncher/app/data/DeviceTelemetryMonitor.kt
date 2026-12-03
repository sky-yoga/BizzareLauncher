package com.advancelauncher.app.data

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class DeviceTelemetryInfo(
    val deviceModel: String = "${Build.MANUFACTURER} ${Build.MODEL}",
    val androidVersion: String = "Android ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
    val availableRamMb: Long = 0L,
    val totalRamMb: Long = 0L,
    val networkType: String = "Offline",
    val isOnline: Boolean = false,
    val downloadSpeedKbps: Long = 0L,
    val uploadSpeedKbps: Long = 0L,
    val linkDownstreamMbps: Int = 0,
    val batteryPercent: Int = 0,
    val isCharging: Boolean = false,
    val chargingSource: String = "Baterai",
    val batteryTempCelsius: Float = 0f
)

class DeviceTelemetryMonitor(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _info = MutableStateFlow(DeviceTelemetryInfo())
    val info: StateFlow<DeviceTelemetryInfo> = _info.asStateFlow()

    private var lastRxBytes = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
    private var lastTxBytes = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
    private var lastSampleMillis = System.currentTimeMillis()
    private var isStarted = false

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent != null) {
                updateBatteryFromIntent(intent)
            }
        }
    }

    fun start() {
        if (isStarted) return
        isStarted = true

        val sticky = context.registerReceiver(
            batteryReceiver,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        )
        if (sticky != null) {
            updateBatteryFromIntent(sticky)
        }

        scope.launch {
            while (isActive) {
                sampleNetworkAndMemory()
                delay(1000L)
            }
        }
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        runCatching { context.unregisterReceiver(batteryReceiver) }
    }

    private fun updateBatteryFromIntent(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else 0

        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL

        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val source = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "Adaptor AC"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Nirkabel"
            else -> "Baterai"
        }

        val tempTenths = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0)
        _info.value = _info.value.copy(
            batteryPercent = pct,
            isCharging = isCharging,
            chargingSource = source,
            batteryTempCelsius = tempTenths / 10f
        )
    }

    private fun sampleNetworkAndMemory() {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val activeNetwork = cm.activeNetwork
        val caps = activeNetwork?.let { cm.getNetworkCapabilities(it) }

        val isOnline = caps != null &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        val networkType = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Seluler"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            else -> "Terhubung"
        }
        val linkDownMbps = ((caps?.linkDownstreamBandwidthKbps ?: 0) / 1000).coerceAtLeast(0)

        val now = System.currentTimeMillis()
        val elapsedSec = ((now - lastSampleMillis).coerceAtLeast(250L)) / 1000.0
        val rxNow = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
        val txNow = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)

        val rxKbps = (((rxNow - lastRxBytes).coerceAtLeast(0L) * 8.0) / 1000.0 / elapsedSec).toLong()
        val txKbps = (((txNow - lastTxBytes).coerceAtLeast(0L) * 8.0) / 1000.0 / elapsedSec).toLong()

        lastRxBytes = rxNow
        lastTxBytes = txNow
        lastSampleMillis = now

        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        am.getMemoryInfo(memInfo)

        _info.value = _info.value.copy(
            availableRamMb = memInfo.availMem / (1024L * 1024L),
            totalRamMb = memInfo.totalMem / (1024L * 1024L),
            networkType = networkType,
            isOnline = isOnline,
            downloadSpeedKbps = rxKbps,
            uploadSpeedKbps = txKbps,
            linkDownstreamMbps = linkDownMbps
        )
    }
}
