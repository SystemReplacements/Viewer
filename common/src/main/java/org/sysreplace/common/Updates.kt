package org.sysreplace.common

import android.app.Notification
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
import android.widget.Toast
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * Updates straight from GitHub. Every app has its own repository; `release.sh` puts the APK plus an
 * index.json on that repository's `updates` branch. An app has an update when its installed APK's
 * SHA-256 differs from the published one, so any published change shows up, version bump or not.
 */
object Updates {
    const val OWNER = "systemreplacements"

    /** Package → GitHub repository. */
    val REPOS = linkedMapOf(
        "org.sysreplace.calculator" to "Calculator",
        "org.sysreplace.compass" to "Compass",
        "org.sysreplace.notes" to "Notes",
        "org.sysreplace.recorder" to "Recorder",
        "org.sysreplace.appmanager" to "AppManager",
        "org.sysreplace.cleaner" to "Cleaner",
        "org.sysreplace.viewer" to "Viewer",
        "org.sysreplace.files" to "Files",
        "org.sysreplace.camera" to "Camera",
        "org.sysreplace.keyboard" to "Keyboard",
        "org.sysreplace.manager" to "SystemReplacements",
    )

    /**
     * False in builds that must not update themselves (the F-Droid builds: F-Droid delivers their updates).
     * Each app's build sets the `sr_updater` bool resource; without one the updater is on.
     */
    @android.annotation.SuppressLint("DiscouragedApi")
    fun enabled(ctx: Context): Boolean {
        val id = ctx.resources.getIdentifier("sr_updater", "bool", ctx.packageName)
        return id == 0 || ctx.resources.getBoolean(id)
    }

    fun repoUrl(pkg: String) = "https://github.com/$OWNER/${REPOS[pkg] ?: "SystemReplacements"}"
    private fun base(repo: String) = "https://raw.githubusercontent.com/$OWNER/$repo/updates/"

    data class RemoteApp(val pkg: String, val name: String, val url: String, val sha256: String, val size: Long, val version: String)

    enum class Status { NotInstalled, UpToDate, Update }

    /** This app's own pending update, shown as a dialog by [UpdatePrompt]. */
    var selfUpdate by mutableStateOf<RemoteApp?>(null)
    /** Download/install progress text for the dialog, null when idle. */
    var busy by mutableStateOf<String?>(null)

    private var lastCheck = 0L
    private val shaCache = HashMap<String, Pair<Long, String>>()

    /** What [pkg]'s repository has published, or null when nothing is published yet. Throws when GitHub can't be reached. */
    suspend fun fetchApp(pkg: String): RemoteApp? = withContext(Dispatchers.IO) {
        val repo = REPOS[pkg] ?: return@withContext null
        val c = URL(base(repo) + "index.json?t=" + System.currentTimeMillis() / 60_000).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 15_000
        c.setRequestProperty("Cache-Control", "no-cache")
        try {
            if (c.responseCode == 404) return@withContext null
            if (c.responseCode != 200) error("GitHub answered ${c.responseCode}")
            val arr = JSONObject(c.inputStream.bufferedReader().readText()).getJSONArray("apps")
            (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull { it.getString("pkg") == pkg }?.let { o ->
                RemoteApp(pkg, o.getString("name"), base(repo) + o.getString("file"), o.getString("sha256"),
                    o.optLong("size"), o.optString("version"))
            }
        } finally { c.disconnect() }
    }

    /** Every app's published version, fetched together. Throws only when no repository could be reached. */
    suspend fun fetchAll(): List<RemoteApp> = coroutineScope {
        val results = REPOS.keys.map { pkg -> async { runCatching { fetchApp(pkg) } } }.awaitAll()
        if (results.all { it.isFailure }) throw results.first().exceptionOrNull()!!
        results.mapNotNull { it.getOrNull() }
    }

    /** SHA-256 of an installed app's APK, or null when it isn't installed. Cached until the APK changes. */
    fun installedSha(ctx: Context, pkg: String): String? {
        val path = runCatching { ctx.packageManager.getApplicationInfo(pkg, 0).sourceDir }.getOrNull() ?: return null
        val f = File(path)
        shaCache[path]?.let { (mod, sha) -> if (mod == f.lastModified()) return sha }
        return runCatching { sha256(f) }.getOrNull()?.also { shaCache[path] = f.lastModified() to it }
    }

    fun status(ctx: Context, app: RemoteApp): Status = when (installedSha(ctx, app.pkg)) {
        null -> Status.NotInstalled
        app.sha256 -> Status.UpToDate
        else -> Status.Update
    }

    /**
     * Checks this app against GitHub and sets [selfUpdate]. Automatic checks run at most every 10 minutes;
     * [manual] ones always run and report the result in a toast.
     */
    suspend fun checkSelf(ctx: Context, manual: Boolean = false) {
        if (!enabled(ctx)) return
        val now = System.currentTimeMillis()
        if (!manual && now - lastCheck < 10 * 60_000) return
        lastCheck = now
        val result = runCatching {
            val me = fetchApp(ctx.packageName)
            withContext(Dispatchers.IO) { me?.takeIf { status(ctx, it) == Status.Update } }
        }
        result.onSuccess { selfUpdate = it }
        if (manual) withContext(Dispatchers.Main) {
            val msg = result.fold({ if (it == null) "You have the latest version." else null }, { "Couldn't reach GitHub: ${it.message}" })
            if (msg != null) Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
        }
    }

    /** Downloads, verifies and installs [app] (Android shows its own confirmation). Returns an error message or null. */
    suspend fun install(ctx: Context, app: RemoteApp, progress: (String) -> Unit = {}): String? {
        if (!enabled(ctx)) return "This build gets its updates from F-Droid."
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Allow \"Install unknown apps\" for this app, then try again."
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
                val apk = File(dir, app.pkg + ".apk")
                val c = URL(app.url + "?s=" + app.sha256.take(12)).openConnection() as HttpURLConnection
                c.connectTimeout = 15_000; c.readTimeout = 30_000
                try {
                    if (c.responseCode != 200) error("download failed (${c.responseCode})")
                    val total = c.contentLengthLong.takeIf { it > 0 } ?: app.size
                    c.inputStream.use { input ->
                        apk.outputStream().use { out ->
                            val buf = ByteArray(64 * 1024); var done = 0L; var n: Int; var lastPct = -1
                            while (input.read(buf).also { n = it } > 0) {
                                out.write(buf, 0, n); done += n
                                val pct = if (total > 0) (done * 100 / total).toInt() else -1
                                if (pct != lastPct) { lastPct = pct; progress(if (pct >= 0) "Downloading… $pct%" else "Downloading…") }
                            }
                        }
                    }
                } finally { c.disconnect() }
                if (sha256(apk) != app.sha256) { apk.delete(); error("the download was damaged, try again") }
                progress("Installing…")
                val pi = ctx.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                    setAppPackageName(app.pkg)
                    if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                }
                val id = pi.createSession(params)
                pi.openSession(id).use { s ->
                    s.openWrite("base.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; s.fsync(out) }
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val cb = PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallReceiver::class.java).setPackage(ctx.packageName), flags)
                    s.commit(cb.intentSender)
                }
                null
            }.getOrElse { it.message ?: it.toString() }
        }
    }

    /** Runs the background check every 6 hours while "Check automatically" is on. */
    fun schedule(ctx: Context) {
        SRSettings.init(ctx)
        val wm = runCatching { WorkManager.getInstance(ctx) }.getOrNull() ?: return
        if (!enabled(ctx) || !SRSettings.bool("auto_updates", true)) { wm.cancelUniqueWork("sr_update_check"); return }
        val req = PeriodicWorkRequestBuilder<UpdateWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        wm.enqueueUniquePeriodicWork("sr_update_check", ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input -> val buf = ByteArray(256 * 1024); var n: Int; while (input.read(buf).also { n = it } > 0) md.update(buf, 0, n) }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}

/** Receives the installer's result: shows Android's confirmation when needed, or the error. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION") val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                ctx.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS -> { Updates.busy = null; Updates.selfUpdate = null }
            else -> {
                Updates.busy = null
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, 0) != PackageInstaller.STATUS_FAILURE_ABORTED)
                    Toast.makeText(ctx, "Install failed: ${msg ?: "unknown error"}", Toast.LENGTH_LONG).show()
            }
        }
    }
}

/** Background check: a notification when this app has an update. Tapping it opens the app, which offers to update. */
class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!Updates.enabled(ctx)) return Result.success()
        val me = runCatching { Updates.fetchApp(ctx.packageName) }.getOrElse { return Result.retry() }
            ?: return Result.success()
        if (Updates.status(ctx, me) != Updates.Status.Update) return Result.success()
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("updates", "Updates", NotificationManager.IMPORTANCE_DEFAULT))
        val label = ctx.applicationInfo.loadLabel(ctx.packageManager)
        val open = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
        val n = Notification.Builder(ctx, "updates")
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setColor(appSeedArgb(ctx))
            .setContentTitle("$label: update available")
            .setContentText("Tap to update")
            .setAutoCancel(true)
            .apply { if (open != null) setContentIntent(PendingIntent.getActivity(ctx, 0, open, PendingIntent.FLAG_IMMUTABLE)) }
            .build()
        runCatching { nm.notify(7001, n) }
        return Result.success()
    }
}

/** The "update available" dialog every app shows (drawn by [SRAppTheme]). */
@Composable
fun UpdatePrompt() {
    val app = Updates.selfUpdate ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var error by remember(app) { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (Updates.busy == null) Updates.selfUpdate = null },
        title = { Text(tr("Update available", "Dostępna aktualizacja")) },
        text = {
            Column {
                Text(tr("A new version of ${app.name} is on GitHub.", "Nowa wersja ${app.name} jest na GitHubie."))
                Updates.busy?.let { Text(it, Modifier.padding(top = 12.dp)); LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp)) }
                error?.let { Text(it, Modifier.padding(top = 12.dp)) }
            }
        },
        confirmButton = {
            TextButton(enabled = Updates.busy == null, onClick = {
                scope.launch {
                    Updates.busy = "Downloading…"
                    error = Updates.install(ctx, app) { Updates.busy = it }
                    if (error != null) Updates.busy = null
                }
            }) { Text(tr("Update", "Aktualizuj")) }
        },
        dismissButton = {
            TextButton(enabled = Updates.busy == null, onClick = { Updates.selfUpdate = null }) { Text(tr("Later", "Później")) }
        },
    )
}
