package com.ganaai.app.updater

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.ganaai.app.BuildConfig
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Handles manual, user-triggered updates from Cloudflare Pages over HTTPS.
 *
 * Security checks enforced before Android's installer is ever opened:
 * 1. HTTPS only and exact trusted host match ([BuildConfig.UPDATE_ALLOWED_HOST]).
 * 2. SHA-256 checksum match against version.json.
 * 3. Package name == com.ganaai.app and versionCode strictly greater than installed versionCode.
 * 4. Signing certificate SHA-256 matches the currently installed app's signing certificate.
 * 5. Launched via FileProvider content:// URI to Android's standard confirmation installer.
 *
 * Zero background polling: network requests run strictly when the user taps Check / Download.
 */
class AppUpdateManager(private val context: Context) {

    private val updatesDir: File
        get() = File(context.cacheDir, "updates").apply {
            if (!exists()) mkdirs()
        }

    private var lastVerifiedApk: File? = null

    /** Removes leftover temporary update APKs from cache to keep storage light. */
    fun cleanupOldApks() {
        try {
            val dir = File(context.cacheDir, "updates")
            if (dir.exists()) {
                dir.listFiles()?.forEach { file ->
                    if (file.isFile) file.delete()
                }
            }
        } catch (_: Exception) {
            // Safe no-op
        }
        lastVerifiedApk = null
    }

    suspend fun checkForUpdate(): Result<UpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val manifestUrl = BuildConfig.UPDATE_MANIFEST_URL
            validateTrustedHttpsUrl(manifestUrl)

            val connection = (URL(manifestUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 10_000
                useCaches = false
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("Accept", "application/json")
            }

            try {
                val code = connection.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Update server returned HTTP $code.")
                }
                val body = connection.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)

                val versionCode = json.getLong("versionCode")
                val versionName = json.getString("versionName").trim()
                val apkUrl = json.getString("apkUrl").trim()
                val sha256 = json.getString("sha256").trim().lowercase()
                val sizeBytes = json.optLong("sizeBytes", 0L).coerceAtLeast(0L)
                val releaseNotes = json.optString("releaseNotes", "").trim()

                if (sha256.length != 64 || !sha256.all { it in '0'..'9' || it in 'a'..'f' }) {
                    throw SecurityException("Update manifest has an invalid SHA-256 checksum.")
                }
                validateTrustedHttpsUrl(apkUrl)

                val currentCode = BuildConfig.VERSION_CODE.toLong()
                if (versionCode <= currentCode) {
                    return@runCatching null
                }

                UpdateInfo(
                    versionCode = versionCode,
                    versionName = versionName,
                    apkUrl = apkUrl,
                    sha256 = sha256,
                    sizeBytes = sizeBytes,
                    releaseNotes = releaseNotes,
                )
            } finally {
                connection.disconnect()
            }
        }
    }

    suspend fun downloadAndVerify(
        info: UpdateInfo,
        onProgress: (progress: Float, downloadedBytes: Long) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        var targetFile: File? = null
        try {
            validateTrustedHttpsUrl(info.apkUrl)
            cleanupOldApks()

            val file = File(updatesDir, "GanaAI-v${info.versionName.replace(Regex("[^a-zA-Z0-9._-]"), "_")}.apk")
            targetFile = file

            val connection = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                useCaches = false
            }

            try {
                val code = connection.responseCode
                if (code !in 200..299) {
                    throw IllegalStateException("Download failed with HTTP $code.")
                }
                // Re-verify final redirected URL is still HTTPS on trusted host
                validateTrustedHttpsUrl(connection.url.toString())

                val totalBytes = if (connection.contentLengthLong > 0L) {
                    connection.contentLengthLong
                } else {
                    info.sizeBytes
                }

                val digest = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                val buffer = ByteArray(16 * 1024)

                connection.inputStream.use { input ->
                    FileOutputStream(file).use { output ->
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloaded += read
                            val fraction = if (totalBytes > 0L) {
                                (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                            } else {
                                0f
                            }
                            onProgress(fraction, downloaded)
                        }
                    }
                }

                // 1. Verify SHA-256 checksum
                val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
                if (!actualHash.equals(info.sha256, ignoreCase = true)) {
                    file.delete()
                    throw SecurityException("Checksum mismatch — the downloaded update was discarded for safety.")
                }

                // 2. Verify APK package name, higher versionCode, and matching signing certificate
                verifyArchiveMatchesInstalledApp(file)

                lastVerifiedApk = file
                Result.success(file)
            } finally {
                connection.disconnect()
            }
        } catch (ce: CancellationException) {
            targetFile?.delete()
            throw ce
        } catch (e: Exception) {
            targetFile?.delete()
            Result.failure(e)
        }
    }

    fun canRequestPackageInstalls(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun openInstallUnknownAppsSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                // Safe fallback
            }
        }
    }

    /**
     * Hands the verified APK to Android's standard confirmation installer via FileProvider.
     */
    fun launchInstaller(): Result<Unit> = runCatching {
        val file = lastVerifiedApk
            ?: throw IllegalStateException("No verified update file is ready. Please download again.")
        if (!file.exists()) {
            throw IllegalStateException("Downloaded update file was removed. Please download again.")
        }

        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )

        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(installIntent)
    }

    private fun validateTrustedHttpsUrl(urlString: String) {
        val parsed = URL(urlString)
        if (!parsed.protocol.equals("https", ignoreCase = true)) {
            throw SecurityException("Blocked insecure non-HTTPS update URL.")
        }
        val expectedHost = BuildConfig.UPDATE_ALLOWED_HOST
        if (!parsed.host.equals(expectedHost, ignoreCase = true)) {
            throw SecurityException("Blocked untrusted update host: ${parsed.host}")
        }
    }

    private fun verifyArchiveMatchesInstalledApp(apkFile: File) {
        val pm = context.packageManager
        val archiveInfo = readArchivePackageInfo(pm, apkFile.absolutePath)
            ?: throw SecurityException("Downloaded file is not a valid Android APK.")

        if (archiveInfo.packageName != context.packageName) {
            throw SecurityException("Update package ID does not match Gana AI.")
        }

        val archiveVersionCode = getLongVersionCodeCompat(archiveInfo)
        val installedVersionCode = BuildConfig.VERSION_CODE.toLong()
        if (archiveVersionCode <= installedVersionCode) {
            throw SecurityException("Update version ($archiveVersionCode) is not newer than installed ($installedVersionCode).")
        }

        val installedCertHashes = readInstalledSignerHashes(pm, context.packageName)
        val archiveCertHashes = readSignerHashes(archiveInfo)
        if (installedCertHashes.isEmpty() || archiveCertHashes.isEmpty() || installedCertHashes != archiveCertHashes) {
            throw SecurityException("Update signature does not match the installed app key. Update blocked for safety.")
        }
    }

    @Suppress("DEPRECATION")
    private fun readArchivePackageInfo(pm: PackageManager, path: String): PackageInfo? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(path, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageArchiveInfo(path, flags)
        }
    }

    @Suppress("DEPRECATION")
    private fun readInstalledSignerHashes(pm: PackageManager, packageName: String): Set<String> {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageInfo(packageName, flags)
        }
        return readSignerHashes(info)
    }

    @Suppress("DEPRECATION")
    private fun readSignerHashes(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.signingCertificateHistory
            }
        } else {
            info.signatures ?: return emptySet()
        }
        return signatures.map { sig -> sha256Hex(sig.toByteArray()) }.toSet()
    }

    @Suppress("DEPRECATION")
    private fun getLongVersionCodeCompat(info: PackageInfo): Long {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.longVersionCode
        } else {
            info.versionCode.toLong()
        }
    }

    private fun sha256Hex(bytes: ByteArray): String {
        return MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    }
}
