package dev.kalane.maganghub

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.IntentCompat
import androidx.core.content.pm.PackageInfoCompat
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

data class UpdateRelease(
    val tag: String, val version: String, val prerelease: Boolean,
    val apkName: String, val apkUrl: String, val apkSize: Long, val sumsUrl: String, val notes: String,
)

class UpdateException(message: String) : Exception(message)

/** Pure rules for this repo's GitHub Releases; nothing outside it is ever downloaded. */
object UpdatePolicy {
    const val ENDPOINT = "https://api.github.com/repos/Cliffamr/maganghub-companion/releases?per_page=15"
    private const val DOWNLOAD_PREFIX = "https://github.com/Cliffamr/maganghub-companion/releases/download/"
    const val MAX_APK_BYTES = 60L * 1024 * 1024
    private val TAG = Regex("""^v(\d{1,4})\.(\d{1,4})\.(\d{1,4})(-test)?$""")
    private val HASH = Regex("^[0-9a-f]{64}$")

    fun version(tag: String): String? = TAG.matchEntire(tag)?.let { "${it.groupValues[1].toInt()}.${it.groupValues[2].toInt()}.${it.groupValues[3].toInt()}" }

    /** Numeric x.y.z order, so 0.19.0 is newer than 0.18.10. Unparseable counts as oldest. */
    fun newer(candidate: String, current: String): Boolean {
        fun parts(value: String) = value.substringBefore('-').split('.').map { it.toIntOrNull() ?: -1 } + listOf(0, 0, 0)
        val a = parts(candidate); val b = parts(current)
        for (i in 0 until 3) if (a[i] != b[i]) return a[i] > b[i]
        return false
    }

    fun allowedUrl(url: String): Boolean = url.startsWith(DOWNLOAD_PREFIX) && ".." !in url && '?' !in url && '#' !in url

    fun parse(json: String): List<UpdateRelease> {
        val releases = JSONArray(json)
        return (0 until releases.length()).mapNotNull { index ->
            val release = releases.optJSONObject(index) ?: return@mapNotNull null
            if (release.optBoolean("draft", true)) return@mapNotNull null
            val tag = release.optString("tag_name")
            val version = version(tag) ?: return@mapNotNull null
            val assets = release.optJSONArray("assets") ?: return@mapNotNull null
            var apk: Triple<String, String, Long>? = null
            var sums: String? = null
            for (i in 0 until assets.length()) {
                val asset = assets.optJSONObject(i) ?: continue
                val name = asset.optString("name"); val url = asset.optString("browser_download_url")
                // Only assets of this very release in this repo; anything else is ignored.
                if (url != "$DOWNLOAD_PREFIX$tag/$name" || !allowedUrl(url) || '/' in name) continue
                if (name.endsWith(".apk") && apk == null) apk = Triple(name, url, asset.optLong("size", -1))
                if (name == "SHA256SUMS") sums = url
            }
            if (apk == null || sums == null) return@mapNotNull null
            val notes = release.optString("body").lines().joinToString("\n") { it.trimStart('#', ' ') }.trim().take(600)
            UpdateRelease(tag, version, release.optBoolean("prerelease", true), apk.first, apk.second, apk.third, sums, notes)
        }
    }

    fun pick(releases: List<UpdateRelease>, includePrerelease: Boolean, current: String): UpdateRelease? = releases
        .filter { (includePrerelease || !it.prerelease) && newer(it.version, current) }
        .reduceOrNull { best, next -> if (newer(next.version, best.version)) next else best }

    fun sha256For(sums: String, assetName: String): String? = sums.lines().firstNotNullOfOrNull { line ->
        val fields = line.trim().split(Regex("\\s+"))
        fields.takeIf { it.size == 2 && it[1].removePrefix("*") == assetName && HASH.matches(it[0]) }?.get(0)
    }
}

class UpdateRepository(context: Context) {
    private val app = context.applicationContext

    @Suppress("DEPRECATION")
    fun currentVersion(): String = app.packageManager.getPackageInfo(app.packageName, 0).versionName ?: "0.0.0"

    fun latest(includePrerelease: Boolean): UpdateRelease? =
        UpdatePolicy.pick(UpdatePolicy.parse(text(UpdatePolicy.ENDPOINT, 2_000_000)), includePrerelease, currentVersion())

    /** Verified against the same release's SHA256SUMS, then as an archive; deleted on any failure. */
    fun download(release: UpdateRelease, progress: (Int) -> Unit): File {
        val expected = UpdatePolicy.sha256For(text(release.sumsUrl, 64_000), release.apkName)
            ?: throw UpdateException("SHA256SUMS rilis ini tidak memuat ${release.apkName}.")
        if (release.apkSize > UpdatePolicy.MAX_APK_BYTES) throw UpdateException("Berkas pembaruan terlalu besar.")
        val dir = File(app.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "update.apk")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            open(release.apkUrl) { input ->
                file.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L; var shown = -1
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > UpdatePolicy.MAX_APK_BYTES) throw UpdateException("Berkas pembaruan terlalu besar.")
                        digest.update(buffer, 0, count); output.write(buffer, 0, count)
                        val percent = if (release.apkSize > 0) (total * 100 / release.apkSize).toInt().coerceIn(0, 100) else 0
                        if (percent != shown) { shown = percent; progress(percent) }
                    }
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (actual != expected) throw UpdateException("Checksum APK tidak cocok; berkas dibuang. Coba lagi nanti.")
            verifyArchive(app, file)
            return file
        } catch (e: Exception) { dir.deleteRecursively(); throw e }
    }

    private fun text(url: String, limit: Int): String = open(url) { input ->
        val bytes = input.readNBytesCompat(limit + 1)
        if (bytes.size > limit) throw UpdateException("Jawaban server pembaruan terlalu besar.")
        String(bytes, Charsets.UTF_8)
    }

    private fun <T> open(url: String, read: (InputStream) -> T): T {
        if (url != UpdatePolicy.ENDPOINT && !UpdatePolicy.allowedUrl(url)) throw UpdateException("Alamat pembaruan tidak diizinkan.")
        // HttpsURLConnection follows only HTTPS-to-HTTPS redirects (GitHub's asset CDN); no token or cookie is sent.
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 15_000; connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "MagangPengingat-Android")
            if (url == UpdatePolicy.ENDPOINT) connection.setRequestProperty("Accept", "application/vnd.github+json")
            when (val status = connection.responseCode) {
                200 -> Unit
                403, 429 -> throw UpdateException("Batas pemeriksaan GitHub tercapai. Coba lagi sekitar satu jam lagi.")
                else -> throw UpdateException("Server pembaruan menjawab HTTP $status. Coba lagi nanti.")
            }
            return connection.inputStream.use(read)
        } finally { connection.disconnect() }
    }

    private fun InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (out.size() < max) {
            val count = read(buffer, 0, minOf(buffer.size, max - out.size()))
            if (count < 0) break
            out.write(buffer, 0, count)
        }
        return out.toByteArray()
    }

    companion object {
        fun describe(error: Throwable): String = when (error) {
            is UpdateException -> error.message.orEmpty()
            is IOException -> "Tidak dapat terhubung ke GitHub. Periksa koneksi lalu coba lagi."
            else -> "Pembaruan gagal (${error.javaClass.simpleName}). Coba lagi nanti."
        }

        /** Same package, higher versionCode and the same signer set as the installed app; Android re-checks the signer. */
        @SuppressLint("PackageManagerGetSignatures") // Every signer is compared, not just the first.
        @Suppress("DEPRECATION")
        fun verifyArchive(context: Context, file: File) {
            val pm = context.packageManager
            val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
            val archive = pm.getPackageArchiveInfo(file.path, flags) ?: throw UpdateException("Berkas unduhan bukan APK yang valid.")
            if (archive.packageName != context.packageName) throw UpdateException("APK ini untuk aplikasi lain; tidak dipasang.")
            val installed = pm.getPackageInfo(context.packageName, flags)
            if (PackageInfoCompat.getLongVersionCode(archive) <= PackageInfoCompat.getLongVersionCode(installed)) {
                throw UpdateException("APK ini bukan versi yang lebih baru; tidak dipasang.")
            }
            val signers = signers(archive)
            if (signers.isEmpty() || signers != signers(installed)) throw UpdateException("Tanda tangan APK berbeda dari aplikasi terpasang; tidak dipasang.")
        }

        @Suppress("DEPRECATION")
        private fun signers(info: PackageInfo): Set<String> {
            val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.let {
                if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory
            } else info.signatures
            val sha = MessageDigest.getInstance("SHA-256")
            return signatures.orEmpty().map { sig -> sha.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) } }.toSet()
        }
    }
}

/** PackageInstaller session; Android always shows its own install confirmation. */
object UpdateInstaller {
    fun install(context: Context, file: File) {
        val app = context.applicationContext
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("update.apk", 0, file.length()).use { output ->
                    file.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                // Mutable so the installer can add its status; explicit and non-exported, so only it can answer.
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val intent = Intent(app, UpdateInstallReceiver::class.java).setPackage(app.packageName)
                session.commit(PendingIntent.getBroadcast(app, REQUEST_INSTALL, intent, flags).intentSender)
            }
        } catch (e: Exception) {
            try { installer.abandonSession(id) } catch (_: Exception) { }
            throw e
        } finally { file.parentFile?.deleteRecursively() }
    }

    private const val REQUEST_INSTALL = 2301
}

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                try { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (_: Exception) { Notifications(context).updateResult("Buka aplikasi lalu ketuk Cek update lagi untuk melanjutkan pemasangan.") }
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Unit
            else -> Notifications(context).updateResult(
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.take(200)?.let { "Android menolak pemasangan: $it" }
                    ?: "Android menolak pemasangan pembaruan.")
        }
    }
}

class UpdateWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val scheduler = UpdateScheduler(applicationContext)
        // Failures wait for the next daily run; nothing is downloaded in the background.
        val release = try { UpdateRepository(applicationContext).latest(scheduler.includePrerelease) } catch (_: Exception) { null }
        if (release != null && scheduler.notifiedVersion != release.version) {
            scheduler.notifiedVersion = release.version
            Notifications(applicationContext).updateAvailable(release.version, release.prerelease)
        }
        return Result.success()
    }
}

class UpdateScheduler(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    var includePrerelease: Boolean
        get() = prefs.getBoolean("include_prerelease", false)
        set(value) { prefs.edit().putBoolean("include_prerelease", value).remove("notified_version").apply() }

    var notifiedVersion: String?
        get() = prefs.getString("notified_version", null)
        set(value) { prefs.edit().putString("notified_version", value).apply() }

    fun schedule() {
        val request = PeriodicWorkRequestBuilder<UpdateWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(12, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(app).enqueueUniquePeriodicWork("app-update-check", ExistingPeriodicWorkPolicy.KEEP, request)
    }

    companion object { const val PREFS = "maganghub_update" }
}
