package com.playmusic63.offline.data

import android.app.Activity
import android.app.AlertDialog
import android.app.ProgressDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val tagName: String,
    val versionName: String,
    val releaseUrl: String,
    val releaseNotes: String,
    val apkName: String,
    val apkUrl: String,
    val apkSizeBytes: Long,
    val expectedSha256: String?
)

object AppUpdater {

    private const val LATEST_RELEASE_API = "https://api.github.com/repos/sandeep2410/PlayMusic63/releases/latest"
    private const val AUTO_CHECK_INTERVAL_MS = 60L * 60L * 1000L // 1 hour
    @Volatile
    private var pendingInstallFile: File? = null

    fun installedVersionName(context: Context): String {
        return runCatching {
            val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            pi.versionName.orEmpty().ifBlank { "0.0.0" }
        }.getOrDefault("0.0.0")
    }

    fun isNewerVersion(remote: String, local: String): Boolean {
        val r = remote.trim().removePrefix("v").removePrefix("V").split(".").map {
            it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() ?: 0
        }
        val l = local.trim().removePrefix("v").removePrefix("V").split(".").map {
            it.takeWhile { ch -> ch.isDigit() }.toIntOrNull() ?: 0
        }
        val maxLen = maxOf(r.size, l.size)
        for (i in 0 until maxLen) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv != lv) return rv > lv
        }
        return false
    }

    fun shouldRunAutoCheck(db: LibraryDatabase): Boolean {
        if (!db.autoCheckUpdates) return false
        return System.currentTimeMillis() - db.lastUpdateCheckMs >= AUTO_CHECK_INTERVAL_MS
    }

    suspend fun fetchLatestUpdate(context: Context): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val localVer = installedVersionName(context)
            val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = true
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "PLAY-Android/$localVer")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                conn.disconnect()
                throw RuntimeException("Update server returned HTTP $code")
            }
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            conn.disconnect()

            val root = JSONObject(body)
            val tag = root.optString("tag_name").trim()
            if (tag.isBlank()) return@runCatching null
            if (!isNewerVersion(tag, localVer)) return@runCatching null

            val assets = root.optJSONArray("assets") ?: return@runCatching null
            var chosen: JSONObject? = null
            for (i in 0 until assets.length()) {
                val a = assets.optJSONObject(i) ?: continue
                if (a.optString("name").endsWith(".apk", ignoreCase = true)) {
                    chosen = a
                    break
                }
            }
            val apkAsset = chosen ?: return@runCatching null
            val digestRaw = apkAsset.optString("digest").trim()
            val sha = if (digestRaw.startsWith("sha256:", ignoreCase = true)) {
                digestRaw.substringAfter(":").lowercase().takeIf { it.length == 64 }
            } else null

            UpdateInfo(
                tagName = tag,
                versionName = tag.removePrefix("v").removePrefix("V"),
                releaseUrl = root.optString("html_url", "https://github.com/sandeep2410/PlayMusic63/releases/tag/$tag"),
                releaseNotes = root.optString("body").trim(),
                apkName = apkAsset.optString("name"),
                apkUrl = apkAsset.optString("browser_download_url"),
                apkSizeBytes = apkAsset.optLong("size", 0L),
                expectedSha256 = sha
            )
        }
    }

    fun showUpdateDialog(activity: Activity, info: UpdateInfo, onDownloadStart: () -> Unit) {
        if (activity.isFinishing || activity.isDestroyed) return
        val localVer = installedVersionName(activity)
        val sizeStr = if (info.apkSizeBytes > 0) {
            String.format("%.2f MB", info.apkSizeBytes / (1024.0 * 1024.0))
        } else "Unknown size"
        val notes = info.releaseNotes.ifBlank { "Bug fixes and improvements." }.take(600)
        val msg = buildString {
            appendLine("Installed: v$localVer → Latest: ${info.tagName}")
            appendLine("APK Size: $sizeStr")
            appendLine()
            append(notes)
        }
        AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Update available: PLAY ${info.tagName}")
            .setMessage(msg)
            .setPositiveButton("Update Now") { _, _ -> onDownloadStart() }
            .setNeutralButton("Release Page") { _, _ ->
                runCatching {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.releaseUrl)))
                }
            }
            .setNegativeButton("Later", null)
            .show()
    }

    suspend fun downloadAndInstall(activity: Activity, info: UpdateInfo) {
        @Suppress("DEPRECATION")
        val progress = ProgressDialog(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert).apply {
            setTitle("Downloading PLAY ${info.tagName}")
            setMessage("Connecting to GitHub Releases…")
            isIndeterminate = false
            max = 100
            setProgressStyle(ProgressDialog.STYLE_HORIZONTAL)
            setCancelable(false)
            show()
        }

        val result = withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(activity.cacheDir, "updates").apply {
                    mkdirs()
                    listFiles()?.forEach { old -> if (old.name != info.apkName) old.delete() }
                }
                val dest = File(dir, info.apkName.ifBlank { "PLAY-${info.tagName}.apk" })
                val tmp = File(dir, "${dest.name}.part")

                val conn = openWithRedirects(info.apkUrl, installedVersionName(activity))
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    throw RuntimeException("Download failed (HTTP $code)")
                }
                val total = conn.contentLengthLong.takeIf { it > 0 } ?: info.apkSizeBytes
                var downloaded = 0L
                val digest = MessageDigest.getInstance("SHA-256")
                conn.inputStream.use { input ->
                    FileOutputStream(tmp).use { output ->
                        val buf = ByteArray(16 * 1024)
                        var lastUiMs = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastUiMs >= 120L) {
                                lastUiMs = now
                                val pct = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                                val dlMb = String.format("%.1f", downloaded / (1024.0 * 1024.0))
                                val totMb = if (total > 0) String.format("%.1f MB", total / (1024.0 * 1024.0)) else "…"
                                withContext(Dispatchers.Main) {
                                    progress.progress = pct
                                    progress.setMessage("$dlMb / $totMb")
                                }
                            }
                        }
                    }
                }
                conn.disconnect()

                if (downloaded < 100_000L) {
                    tmp.delete()
                    throw RuntimeException("Downloaded APK appears incomplete")
                }
                val shaHex = digest.digest().joinToString("") { "%02x".format(it) }
                if (!info.expectedSha256.isNullOrBlank() && !shaHex.equals(info.expectedSha256, ignoreCase = true)) {
                    tmp.delete()
                    throw RuntimeException("Checksum mismatch — download aborted for safety")
                }
                if (dest.exists()) dest.delete()
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
                dest
            }
        }

        runCatching { progress.dismiss() }

        result.onSuccess { apkFile ->
            promptInstallApk(activity, apkFile)
        }.onFailure { err ->
            Toast.makeText(activity, "Update failed: ${err.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun openWithRedirects(initialUrl: String, version: String): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15000
                readTimeout = 30000
                setRequestProperty("User-Agent", "PLAY-Android/$version")
            }
            val code = conn.responseCode
            if (code in listOf(301, 302, 303, 307, 308)) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) throw RuntimeException("Redirect missing Location header")
                currentUrl = loc
            } else {
                return conn
            }
        }
        throw RuntimeException("Too many redirects while downloading APK")
    }

    fun promptInstallApk(activity: Activity, apkFile: File) {
        if (!apkFile.exists()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
            pendingInstallFile = apkFile
            AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Allow app updates")
                .setMessage("Enable \"Install unknown apps\" for PLAY so it can install the downloaded update, then return to the app.")
                .setPositiveButton("Open Settings") { _, _ ->
                    runCatching {
                        val intent = Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${activity.packageName}")
                        )
                        activity.startActivity(intent)
                    }.onFailure {
                        Toast.makeText(activity, "Enable Install unknown apps in App Info", Toast.LENGTH_LONG).show()
                    }
                }
                .setNegativeButton("Cancel") { _, _ -> pendingInstallFile = null }
                .show()
            return
        }
        pendingInstallFile = null
        runCatching {
            val apkUri = FileProvider.getUriForFile(
                activity,
                "${activity.packageName}.fileprovider",
                apkFile
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        }.onFailure { err ->
            Toast.makeText(activity, "Could not launch installer: ${err.message}", Toast.LENGTH_LONG).show()
        }
    }

    fun resumePendingInstallIfPermitted(activity: Activity) {
        val pending = pendingInstallFile ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || activity.packageManager.canRequestPackageInstalls()) {
            promptInstallApk(activity, pending)
        }
    }
}
