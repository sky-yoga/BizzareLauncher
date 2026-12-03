package com.advancelauncher.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * AccessibilityService tanpa root untuk memastikan perpindahan aplikasi
 * tetap diizinkan oleh Android 10-15 saat aplikasi berjalan di background,
 * tanpa menutup paksa (force close) aplikasi sebelumnya.
 */
class SwitcherAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            if (!pkg.isNullOrBlank()) {
                _currentForegroundPackage.value = pkg
            }
        }
    }

    override fun onInterrupt() {
        // Tidak perlu tindakan destruktif saat diinterupsi sistem
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        _isConnected.value = false
        return super.onUnbind(intent)
    }

    /**
     * Membuka atau membawa task aplikasi target ke depan tanpa menutup
     * aplikasi sebelumnya (tetap berada di background stack).
     */
    fun switchToAppKeepingBackground(packageName: String): Boolean {
        val launchIntent = packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
        )
        return runCatching {
            startActivity(launchIntent)
            true
        }.getOrDefault(false)
    }

    /**
     * Menjalankan urutan klik otomatis pada layar Info Aplikasi Android:
     * Penyimpanan/Storage -> Hapus data/Clear storage -> OK/Hapus.
     */
    fun performClearDataSequence() {
        val root = rootInActiveWindow ?: return
        val storageLabels = listOf("Penyimpanan", "Storage", "Penyimpanan & cache", "Storage & cache")
        clickFirstMatchingNode(root, storageLabels)
    }

    private fun clickFirstMatchingNode(
        node: android.view.accessibility.AccessibilityNodeInfo,
        labels: List<String>
    ): Boolean {
        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        if (labels.any { text.contains(it, ignoreCase = true) || desc.contains(it, ignoreCase = true) }) {
            var target: android.view.accessibility.AccessibilityNodeInfo? = node
            while (target != null && !target.isClickable) {
                target = target.parent
            }
            if (target?.isClickable == true) {
                return target.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK)
            }
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            if (clickFirstMatchingNode(child, labels)) return true
        }
        return false
    }

    companion object {
        @Volatile
        var instance: SwitcherAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _currentForegroundPackage = MutableStateFlow<String?>(null)
        val currentForegroundPackage: StateFlow<String?> = _currentForegroundPackage.asStateFlow()

        fun isServiceEnabledInSettings(context: Context): Boolean {
            val expectedComponent = "${context.packageName}/${SwitcherAccessibilityService::class.java.name}"
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false

            val splitter = TextUtils.SimpleStringSplitter(':')
            splitter.setString(enabledServices)
            while (splitter.hasNext()) {
                if (splitter.next().equals(expectedComponent, ignoreCase = true)) {
                    return true
                }
            }
            return false
        }
    }
}
