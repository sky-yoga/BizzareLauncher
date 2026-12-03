package com.advancelauncher.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import com.advancelauncher.app.model.ClonedAppProfile
import com.advancelauncher.app.model.InstalledApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Mengelola ekstraksi base APK dari aplikasi terinstal untuk pembuatan paket Clone APK
 * serta menyimpan metadata profil clone agar dapat dipilih dalam rotasi dan batch clear data.
 */
class ApkCloneManager(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_CLONES, Context.MODE_PRIVATE)

    suspend fun createCloneApkPackage(
        sourceApp: InstalledApp,
        cloneName: String,
        clonePackageName: String
    ): Result<ClonedAppProfile> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanName = cloneName.trim().ifEmpty { "${sourceApp.appName} Clone" }
            val cleanPkg = clonePackageName.trim()
            require(cleanPkg.contains('.')) { "Format package name clone tidak valid" }

            val appInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getApplicationInfo(
                    sourceApp.packageName,
                    PackageManager.ApplicationInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getApplicationInfo(sourceApp.packageName, 0)
            }

            val sourceApk = File(appInfo.publicSourceDir)
            require(sourceApk.exists()) { "File APK sumber tidak ditemukan" }

            val cloneDir = File(context.filesDir, "cloned_apks").apply { mkdirs() }
            val outApk = File(cloneDir, "${cleanPkg}.apk")
            sourceApk.copyTo(outApk, overwrite = true)

            val profile = ClonedAppProfile(
                clonePackageName = cleanPkg,
                cloneName = cleanName,
                sourcePackageName = sourceApp.packageName,
                sourceAppName = sourceApp.appName,
                apkOutputPath = outApk.absolutePath,
                createdAtMillis = System.currentTimeMillis()
            )
            saveCloneProfile(profile)
            profile
        }
    }

    fun getClonedProfiles(): List<ClonedAppProfile> {
        val raw = prefs.getStringSet(KEY_CLONE_LIST, emptySet()).orEmpty()
        return raw.mapNotNull { entry ->
            val parts = entry.split(FIELD_SEP)
            if (parts.size < 6) return@mapNotNull null
            ClonedAppProfile(
                clonePackageName = parts[0],
                cloneName = parts[1],
                sourcePackageName = parts[2],
                sourceAppName = parts[3],
                apkOutputPath = parts[4],
                createdAtMillis = parts[5].toLongOrNull() ?: 0L
            )
        }.sortedByDescending { it.createdAtMillis }
    }

    fun removeCloneProfile(clonePackageName: String) {
        val updated = getClonedProfiles()
            .filterNot { it.clonePackageName == clonePackageName }
            .map(::serialize)
            .toSet()
        prefs.edit().putStringSet(KEY_CLONE_LIST, updated).apply()

        val apkFile = File(File(context.filesDir, "cloned_apks"), "$clonePackageName.apk")
        if (apkFile.exists()) apkFile.delete()
    }

    fun buildInstallIntent(apkPath: String): Intent? {
        val file = File(apkPath)
        if (!file.exists()) return null
        val uri: Uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        }.getOrElse { Uri.fromFile(file) }

        return Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun saveCloneProfile(profile: ClonedAppProfile) {
        val current = getClonedProfiles()
            .filterNot { it.clonePackageName == profile.clonePackageName } + profile
        prefs.edit().putStringSet(KEY_CLONE_LIST, current.map(::serialize).toSet()).apply()
    }

    private fun serialize(p: ClonedAppProfile): String {
        return listOf(
            p.clonePackageName,
            p.cloneName.replace(FIELD_SEP, " "),
            p.sourcePackageName,
            p.sourceAppName.replace(FIELD_SEP, " "),
            p.apkOutputPath,
            p.createdAtMillis.toString()
        ).joinToString(FIELD_SEP)
    }

    companion object {
        private const val PREFS_CLONES = "advance_launcher_clones"
        private const val KEY_CLONE_LIST = "clone_profiles"
        private const val FIELD_SEP = "::"
    }
}
