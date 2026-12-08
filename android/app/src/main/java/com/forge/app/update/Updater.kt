package com.forge.app.update

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.forge.app.BuildConfig
import com.forge.app.R
import com.forge.app.SplashActivity
import com.forge.app.ui.kit.Kit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Forge updates itself: it reads latest.json (from the repo's updates branch), downloads the APK,
 * checks its SHA-256 and hands it to Android's installer, which updates Forge in place and keeps
 * every bit of data. Android only accepts it if it's signed with Forge's own key, so a bad file
 * can't replace the app. The APK is deleted once the new version runs.
 */
object Updater {

    /** Where new versions are published: the repo's updates branch, or a GitHub release. The newest wins. */
    private val SOURCES = listOf(
        "https://raw.githubusercontent.com/taranidhran1206-a11y/Forge-/updates/latest.json",
        "https://github.com/taranidhran1206-a11y/Forge-/releases/latest/download/latest.json"
    )
    private const val PREFS = "forge_update"
    private const val CHECK_EVERY_MS = 6 * 60 * 60 * 1000L
    const val ACTION_STATUS = "com.forge.app.update.STATUS"
    private const val CHANNEL = "forge_updates"
    private const val NOTIF = 7500

    data class Release(
        val versionCode: Int,
        val versionName: String,
        val apk: String,
        val sha256: String,
        val size: Long,
        val notes: String
    ) {
        fun toJson(): String = JSONObject().put("versionCode", versionCode).put("versionName", versionName)
            .put("apk", apk).put("sha256", sha256).put("size", size).put("notes", notes).toString()

        val sizeText: String get() = if (size > 0) "%.0f MB".format(size / 1_048_576.0) else ""

        companion object {
            fun from(json: String): Release? = try {
                val o = JSONObject(json)
                Release(o.getInt("versionCode"), o.getString("versionName"), o.getString("apk"),
                    o.optString("sha256"), o.optLong("size"), o.optString("notes"))
            } catch (_: Exception) {
                null
            }
        }
    }

    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** A newer version found by the last check, if any. */
    fun pending(c: Context): Release? =
        prefs(c).getString("latest", null)?.let { Release.from(it) }?.takeIf { it.versionCode > BuildConfig.VERSION_CODE }

    fun lastChecked(c: Context): Long = prefs(c).getLong("checked_at", 0L)

    /** Asks GitHub for the newest release; null when Forge is up to date or offline. */
    suspend fun check(c: Context, force: Boolean = false): Release? = withContext(Dispatchers.IO) {
        if (!force && System.currentTimeMillis() - lastChecked(c) < CHECK_EVERY_MS) return@withContext pending(c)
        val found = SOURCES.mapNotNull { url ->
            try { Release.from(get(url)) } catch (_: Exception) { null }
        }
        val r = found.maxByOrNull { it.versionCode } ?: return@withContext pending(c)
        prefs(c).edit().putString("latest", r.toJson()).putLong("checked_at", System.currentTimeMillis()).apply()
        r.takeIf { it.versionCode > BuildConfig.VERSION_CODE }
    }

    private fun open(url: String): HttpURLConnection {
        var target = url
        repeat(6) {
            val conn = (URL(target).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "Forge/${BuildConfig.VERSION_NAME}")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                target = URL(URL(target), conn.getHeaderField("Location")).toString()
                conn.disconnect()
            } else {
                if (code != 200) { conn.disconnect(); throw IllegalStateException("HTTP $code") }
                return conn
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun get(url: String): String = open(url).let { conn -> conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }.also { conn.disconnect() } }

    private fun dir(c: Context) = File(c.cacheDir, "updates").apply { mkdirs() }

    /** Clears downloaded APKs for this version or older (run at start, after an update). */
    fun cleanUp(c: Context) {
        dir(c).listFiles()?.forEach { f ->
            val v = f.name.substringAfter("forge-").substringBefore(".apk").toIntOrNull()
            if (v == null || v <= BuildConfig.VERSION_CODE) f.delete()
        }
    }

    /** Downloads and checks the APK; [progress] gets 0–100. */
    suspend fun download(c: Context, r: Release, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val file = File(dir(c), "forge-${r.versionCode}.apk")
        if (file.exists() && r.sha256.isNotBlank() && sha256(file) == r.sha256.lowercase()) return@withContext file
        val part = File(dir(c), "forge-${r.versionCode}.part")
        val conn = open(r.apk)
        val total = conn.contentLengthLong.takeIf { it > 0 } ?: r.size
        conn.inputStream.use { input ->
            part.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var read = 0L
                var last = -1
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    read += n
                    if (total > 0) {
                        val p = (read * 100 / total).toInt()
                        if (p != last) { last = p; withContext(Dispatchers.Main) { progress(p) } }
                    }
                }
            }
        }
        conn.disconnect()
        if (r.sha256.isNotBlank() && sha256(part) != r.sha256.lowercase()) {
            part.delete()
            throw IllegalStateException("The download was damaged. Try again.")
        }
        file.delete()
        part.renameTo(file)
        file
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) { val n = input.read(buf); if (n < 0) break; md.update(buf, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Can Forge hand APKs to the installer? On Android 8+ the user allows it once. */
    fun canInstall(c: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || c.packageManager.canRequestPackageInstalls()

    fun allowInstalls(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            activity.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")))
        }
    }

    /** Hands the APK to Android's installer, which shows its "Update" prompt. */
    fun install(c: Context, apk: File) {
        val installer = c.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(c.packageName)
            setSize(apk.length())
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("forge.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val status = PendingIntent.getBroadcast(c, 7501, Intent(c, StatusReceiver::class.java).setAction(ACTION_STATUS), flags)
            session.commit(status.intentSender)
        }
    }

    /**
     * The update flow from a button or the prompt: allow installs if needed, download with a
     * progress dialog, then install.
     */
    fun start(activity: Activity, scope: CoroutineScope, r: Release) {
        if (!canInstall(activity)) {
            AlertDialog.Builder(activity, R.style.ForgeDialogTheme)
                .setTitle("Let Forge update itself")
                .setMessage("Android asks once: turn on \"Allow from this source\" for Forge, then come back and tap Update again.")
                .setPositiveButton("Open settings") { _, _ -> allowInstalls(activity) }
                .setNegativeButton("Not now", null)
                .show()
            return
        }
        val box = android.widget.LinearLayout(activity).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setPadding(Kit.dp(activity, 24), Kit.dp(activity, 12), Kit.dp(activity, 24), 0)
        }
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; isIndeterminate = true }
        val text = TextView(activity).apply { setTextColor(Kit.FG2); text = "Downloading Forge ${r.versionName}…" }
        box.addView(bar)
        box.addView(text)
        val dialog = AlertDialog.Builder(activity, R.style.ForgeDialogTheme)
            .setTitle("Updating Forge")
            .setView(box)
            .setCancelable(false)
            .show()
        scope.launch {
            try {
                val apk = download(activity, r) { p ->
                    bar.isIndeterminate = false
                    bar.progress = p
                    text.text = "Downloading Forge ${r.versionName}… $p%"
                }
                text.text = "Opening the installer…"
                withContext(Dispatchers.IO) { install(activity, apk) }
                dialog.dismiss()
            } catch (e: Exception) {
                dialog.dismiss()
                Toast.makeText(activity, "Update failed: ${e.message ?: "no connection"}", Toast.LENGTH_LONG).show()
            }
        }
    }

    /** "Forge 2.4.3 is ready" with what's new, once per version (or every time when [always]). */
    fun prompt(activity: Activity, scope: CoroutineScope, r: Release, always: Boolean = false) {
        val p = prefs(activity)
        if (!always && p.getInt("prompted", 0) >= r.versionCode) return
        p.edit().putInt("prompted", r.versionCode).apply()
        AlertDialog.Builder(activity, R.style.ForgeDialogTheme)
            .setTitle("Forge ${r.versionName} is ready")
            .setMessage((r.notes.ifBlank { "New features and fixes." }) +
                "\n\nUpdates in place: your labors, workouts, meals and rank stay." +
                if (r.sizeText.isNotBlank()) " Download: ${r.sizeText}." else "")
            .setPositiveButton("Update now") { _, _ -> start(activity, scope, r) }
            .setNegativeButton("Later", null)
            .show()
    }

    // ── background check ──

    fun schedule(c: Context) {
        val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        WorkManager.getInstance(c.applicationContext).enqueueUniquePeriodicWork(
            "forge_update_check", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<CheckWorker>(12, TimeUnit.HOURS).setConstraints(online).build()
        )
    }

    class CheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result {
            val r = check(applicationContext, force = true) ?: return Result.success()
            notifyReady(applicationContext, r)
            return Result.success()
        }
    }

    private fun notifyReady(c: Context, r: Release) {
        val p = prefs(c)
        if (p.getInt("notified", 0) >= r.versionCode) return
        p.edit().putInt("notified", r.versionCode).apply()
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When a new version of Forge is ready to install"
            })
        }
        val open = PendingIntent.getActivity(c, 7502,
            Intent(c, SplashActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("forge_update", true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            nm.notify(NOTIF, NotificationCompat.Builder(c, CHANNEL)
                .setSmallIcon(R.drawable.ic_timer)
                .setContentTitle("Forge ${r.versionName} is ready")
                .setContentText(r.notes.lineSequence().firstOrNull()?.ifBlank { null } ?: "Tap to update. Your data stays.")
                .setContentIntent(open)
                .setAutoCancel(true)
                .build())
        } catch (_: SecurityException) {}
    }

    /** Hears back from the installer: shows its confirm screen, or says what went wrong. */
    class StatusReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                PackageInstaller.STATUS_SUCCESS -> Unit // Android restarts Forge on the new version
                PackageInstaller.STATUS_FAILURE_ABORTED -> Unit // tapped Cancel
                else -> {
                    val why = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown error"
                    Toast.makeText(context, "Forge couldn't update: $why", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
