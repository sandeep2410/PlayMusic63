package com.playmusic63.offline.data

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.FileProvider
import com.playmusic63.offline.BuildConfig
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
    private const val EXPECTED_CERT_SHA256 = "f5c7329ab8532b5a56ee496c9abac7d97a5d8a03da57032d141bbf7ff74ac3b2"
    private const val MAX_APK_BYTES = 150L * 1024L * 1024L

    @Volatile
    private var pendingInstallFile: File? = null

    fun installedVersionName(context: Context): String {
        return runCatching {
            val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(context.packageName, PackageInfoFlagsCompat.of())
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            pi.versionName.orEmpty().ifBlank { "0.0.0" }
        }.getOrDefault("0.0.0")
    }

    private object PackageInfoFlagsCompat {
        fun of(): PackageManager.PackageInfoFlags = PackageManager.PackageInfoFlags.of(0)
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

    private fun isAllowedUpdateUrl(urlStr: String): Boolean {
        val url = runCatching { URL(urlStr) }.getOrNull() ?: return false
        if (!url.protocol.equals("https", ignoreCase = true)) return false
        val host = url.host.lowercase()
        return host == "github.com" ||
            host == "api.github.com" ||
            host.endsWith(".githubusercontent.com")
    }

    suspend fun fetchLatestUpdate(context: Context): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val localVer = installedVersionName(context)
            val conn = (URL(LATEST_RELEASE_API).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 8000
                instanceFollowRedirects = false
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
            if (tag.isBlank() || !isNewerVersion(tag, localVer)) return@runCatching null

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
            val apkUrl = apkAsset.optString("browser_download_url").trim()
            if (!isAllowedUpdateUrl(apkUrl)) {
                throw SecurityException("Refusing untrusted update URL")
            }
            val digestRaw = apkAsset.optString("digest").trim()
            val sha = if (digestRaw.startsWith("sha256:", ignoreCase = true)) {
                digestRaw.substringAfter(":").lowercase().takeIf { it.length == 64 }
            } else null
            val relUrl = root.optString("html_url", "https://github.com/sandeep2410/PlayMusic63/releases/tag/$tag")
            val safeRelUrl = if (isAllowedUpdateUrl(relUrl)) relUrl else "https://github.com/sandeep2410/PlayMusic63/releases/latest"

            UpdateInfo(
                tagName = tag,
                versionName = tag.removePrefix("v").removePrefix("V"),
                releaseUrl = safeRelUrl,
                releaseNotes = root.optString("body").trim(),
                apkName = apkAsset.optString("name").replace(Regex("[^A-Za-z0-9._-]"), "_"),
                apkUrl = apkUrl,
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
        val notes = info.releaseNotes.ifBlank { "Security hardening, bug fixes, and improvements." }.take(600)
        val msg = buildString {
            appendLine("Installed: v$localVer → Latest: ${info.tagName}")
            appendLine("APK Size: $sizeStr")
            if (BuildConfig.ENABLE_SELF_UPDATE) {
                appendLine("Verification: SHA-256 + pinned release cert")
            }
            appendLine()
            append(notes)
        }
        val primaryLabel = if (BuildConfig.ENABLE_SELF_UPDATE) "Update Now" else "Open Release"
        AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Update available: PLAY ${info.tagName}")
            .setMessage(msg)
            .setPositiveButton(primaryLabel) { _, _ ->
                if (BuildConfig.ENABLE_SELF_UPDATE) {
                    onDownloadStart()
                } else {
                    runCatching {
                        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.releaseUrl)))
                    }
                }
            }
            .setNeutralButton("Release Page") { _, _ ->
                runCatching {
                    activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.releaseUrl)))
                }
            }
            .setNegativeButton("Later", null)
            .show()
    }

    suspend fun downloadAndInstall(activity: Activity, info: UpdateInfo) {
        if (!BuildConfig.ENABLE_SELF_UPDATE) return
        if (info.expectedSha256.isNullOrBlank()) {
            Toast.makeText(activity, "Update blocked: missing SHA-256 digest from release metadata", Toast.LENGTH_LONG).show()
            return
        }
        if (activity.isFinishing || activity.isDestroyed) return

        // Lifecycle-safe AlertDialog replacing deprecated ProgressDialog
        val d = activity.resources.displayMetrics.density
        val wrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * d).toInt(), (16 * d).toInt(), (24 * d).toInt(), (12 * d).toInt())
        }
        val tvStatus = TextView(activity).apply {
            text = "Connecting over HTTPS…"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 14f
        }
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = (12 * d).toInt() }
        }
        wrap.addView(tvStatus)
        wrap.addView(bar)
        val dialog = AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Downloading PLAY ${info.tagName}")
            .setView(wrap)
            .setCancelable(false)
            .show()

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
                if (total > MAX_APK_BYTES) {
                    conn.disconnect()
                    throw SecurityException("APK exceeds maximum allowed size")
                }

                var downloaded = 0L
                val digest = MessageDigest.getInstance("SHA-256")
                conn.inputStream.use { input ->
                    FileOutputStream(tmp).use { output ->
                        val buf = ByteArray(16 * 1024)
                        var lastUiMs = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            downloaded += n
                            if (downloaded > MAX_APK_BYTES) {
                                throw SecurityException("Downloaded APK exceeds size limit")
                            }
                            output.write(buf, 0, n)
                            digest.update(buf, 0, n)
                            val now = System.currentTimeMillis()
                            if (now - lastUiMs >= 120L) {
                                lastUiMs = now
                                val pct = if (total > 0) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else 0
                                val dlMb = String.format("%.1f", downloaded / (1024.0 * 1024.0))
                                val totMb = if (total > 0) String.format("%.1f MB", total / (1024.0 * 1024.0)) else "…"
                                withContext(Dispatchers.Main) {
                                    if (!activity.isFinishing && !activity.isDestroyed) {
                                        bar.progress = pct
                                        tvStatus.text = "$dlMb / $totMb ($pct%)"
                                    }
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
                if (!shaHex.equals(info.expectedSha256, ignoreCase = true)) {
                    tmp.delete()
                    throw SecurityException("SHA-256 checksum mismatch — aborted")
                }
                if (!verifyApkSignature(activity, tmp)) {
                    tmp.delete()
                    throw SecurityException("APK signing certificate does not match pinned release key")
                }
                if (dest.exists()) dest.delete()
                if (!tmp.renameTo(dest)) {
                    tmp.copyTo(dest, overwrite = true)
                    tmp.delete()
                }
                dest
            }
        }

        runCatching { if (!activity.isFinishing && !activity.isDestroyed) dialog.dismiss() }

        result.onSuccess { apkFile ->
            promptInstallApk(activity, apkFile)
        }.onFailure { err ->
            if (!activity.isFinishing && !activity.isDestroyed) {
                Toast.makeText(activity, "Update failed: ${err.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun verifyApkSignature(context: Context, apkFile: File): Boolean {
        return runCatching {
            val pm = context.packageManager
            val certBytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val flags = PackageManager.GET_SIGNING_CERTIFICATES
                val pi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.PackageInfoFlags.of(flags.toLong()))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
                }
                pi?.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
            } else {
                @Suppress("DEPRECATION")
                val pi = pm.getPackageArchiveInfo(apkFile.absolutePath, PackageManager.GET_SIGNATURES)
                @Suppress("DEPRECATION")
                pi?.signatures?.firstOrNull()?.toByteArray()
            }
            if (certBytes == null) return@runCatching false
            val sha = MessageDigest.getInstance("SHA-256").digest(certBytes)
                .joinToString("") { "%02x".format(it) }
            sha.equals(EXPECTED_CERT_SHA256, ignoreCase = true)
        }.getOrDefault(false)
    }

    private fun openWithRedirects(initialUrl: String, version: String): HttpURLConnection {
        var currentUrl = initialUrl
        repeat(6) {
            if (!isAllowedUpdateUrl(currentUrl)) {
                throw SecurityException("Blocked redirect to untrusted or non-HTTPS host")
            }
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
        if (!BuildConfig.ENABLE_SELF_UPDATE || !apkFile.exists()) return
        if (activity.isFinishing || activity.isDestroyed) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.packageManager.canRequestPackageInstalls()) {
            pendingInstallFile = apkFile
            AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Allow app updates")
                .setMessage("Enable \"Install unknown apps\" for PLAY so it can install the verified update, then return to the app.")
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
