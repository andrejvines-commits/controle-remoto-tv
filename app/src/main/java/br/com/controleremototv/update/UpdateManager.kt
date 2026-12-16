package br.com.controleremototv.update

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(
    val versionName: String,
    val apkUrl: String,
)

class UpdateManager(private val context: Context) {
    fun canInstallPackages(): Boolean =
        context.packageManager.canRequestPackageInstalls()

    fun requestInstallPermission(update: UpdateInfo) {
        context.getSharedPreferences("updates", Context.MODE_PRIVATE).edit()
            .putString("pending_update_name", update.versionName)
            .putString("pending_update_url", update.apkUrl)
            .apply()
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun pendingUpdate(): UpdateInfo? {
        val prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE)
        val name = prefs.getString("pending_update_name", null)
        val url = prefs.getString("pending_update_url", null)
        return if (!name.isNullOrBlank() && !url.isNullOrBlank()) UpdateInfo(name, url) else null
    }

    fun clearPendingUpdate() {
        context.getSharedPreferences("updates", Context.MODE_PRIVATE).edit()
            .remove("pending_update_name")
            .remove("pending_update_url")
            .apply()
    }

    suspend fun check(repository: String, currentVersion: String): UpdateInfo? = withContext(Dispatchers.IO) {
        val connection = URL("https://api.github.com/repos/$repository/releases/latest")
            .openConnection() as HttpURLConnection
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        val code = connection.responseCode
        if (code != 200) return@withContext null
        val release = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        val tag = release.optString("tag_name").removePrefix("v")
        if (!isNewer(tag, currentVersion)) return@withContext null
        val assets = release.optJSONArray("assets") ?: JSONArray()
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            val name = asset.optString("name")
            if (name.endsWith(".apk", ignoreCase = true)) {
                val url = asset.optString("browser_download_url")
                if (url.isNotBlank()) return@withContext UpdateInfo(tag, url)
            }
        }
        null
    }

    fun downloadAndInstall(update: UpdateInfo): Long {
        val filename = "controle-remoto-tv-${update.versionName}.apk"
        val downloads = context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS)
            ?: File(context.cacheDir, "updates").apply { if (!exists()) mkdirs() }
        if (!downloads.exists()) downloads.mkdirs()
        val apk = File(downloads, filename)
        if (apk.exists()) apk.delete()
        val request = DownloadManager.Request(Uri.parse(update.apkUrl))
            .setTitle("Atualização do Controle Remoto TV")
            .setDescription("Baixando versão ${update.versionName}")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, android.os.Environment.DIRECTORY_DOWNLOADS, filename)
        val downloadId = (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
        context.applicationContext.getSharedPreferences("updates", Context.MODE_PRIVATE)
            .edit().putLong("pending_download", downloadId).putString("pending_apk", apk.absolutePath).apply()
        return downloadId
    }

    fun installDownloaded(apkPath: String) {
        val apk = File(apkPath)
        if (!apk.exists()) return
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
    }

    private fun isNewer(candidate: String, current: String): Boolean {
        fun parts(value: String) = value.split('.').mapNotNull { it.toIntOrNull() }
        val left = parts(candidate)
        val right = parts(current)
        val length = maxOf(left.size, right.size)
        for (index in 0 until length) {
            val difference = (left.getOrNull(index) ?: 0) - (right.getOrNull(index) ?: 0)
            if (difference != 0) return difference > 0
        }
        return false
    }
}
