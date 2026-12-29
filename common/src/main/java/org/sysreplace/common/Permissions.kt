package org.sysreplace.common

import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.PermissionInfo
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/** One permission the app declares, with whether it's allowed and how to allow it. */
data class PermRow(
    val name: String,
    val label: String,
    val why: String?,
    val granted: Boolean,
    /** Opens a settings page (special access), or null for a normal runtime prompt / nothing to do. */
    val settings: Intent?,
    val runtime: Boolean,
)

/** Plain-language names for the permissions these apps use. */
private val KNOWN = mapOf(
    "android.permission.MANAGE_EXTERNAL_STORAGE" to ("All files access" to "Read and delete files in shared storage"),
    "android.permission.PACKAGE_USAGE_STATS" to ("Usage access" to "See which apps you use and how much"),
    "android.permission.REQUEST_INSTALL_PACKAGES" to ("Install apps" to "Install updates downloaded from GitHub"),
    "android.permission.SYSTEM_ALERT_WINDOW" to ("Display over other apps" to null),
    "android.permission.POST_NOTIFICATIONS" to ("Notifications" to "Tell you about updates and running tasks"),
    "android.permission.RECORD_AUDIO" to ("Microphone" to "Record audio"),
    "android.permission.ACCESS_FINE_LOCATION" to ("Precise location" to null),
    "android.permission.INTERNET" to ("Internet" to "Check GitHub for updates"),
    "android.permission.QUERY_ALL_PACKAGES" to ("See all apps" to "List the apps on this phone"),
    "android.permission.REQUEST_DELETE_PACKAGES" to ("Ask to uninstall apps" to null),
    "android.permission.FOREGROUND_SERVICE" to ("Run in the foreground" to null),
    "android.permission.FOREGROUND_SERVICE_MICROPHONE" to ("Use the microphone in the background" to null),
    "android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK" to ("Play media in the background" to null),
    "android.permission.WAKE_LOCK" to ("Keep the phone awake" to null),
    "android.permission.VIBRATE" to ("Vibrate" to null),
    "android.permission.ACCESS_NETWORK_STATE" to ("See network status" to null),
    "android.permission.RECEIVE_BOOT_COMPLETED" to ("Run at startup" to "Keep update checks scheduled after a restart"),
    "moe.shizuku.manager.permission.API_V23" to ("Shizuku" to "Run commands with adb rights, without root"),
)

fun permissionRows(ctx: Context): List<PermRow> {
    val pm = ctx.packageManager
    val pkg = ctx.packageName
    val requested = runCatching { pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS).requestedPermissions }.getOrNull().orEmpty()
    val appInfo = Uri.parse("package:$pkg")
    return requested.distinct().filterNot { it.startsWith(pkg) || it.endsWith("DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION") }.map { name ->
        val info = runCatching { pm.getPermissionInfo(name, 0) }.getOrNull()
        val known = KNOWN[name]
        val label = known?.first ?: info?.loadLabel(pm)?.toString()?.replaceFirstChar { it.uppercase() } ?: name.substringAfterLast('.')
        val dangerous = info != null && (info.protection == PermissionInfo.PROTECTION_DANGEROUS)
        when (name) {
            "android.permission.MANAGE_EXTERNAL_STORAGE" -> PermRow(name, label, known?.second,
                Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager(),
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, appInfo), false)
            "android.permission.PACKAGE_USAGE_STATS" -> PermRow(name, label, known?.second, usageAllowed(ctx),
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS), false)
            "android.permission.REQUEST_INSTALL_PACKAGES" -> PermRow(name, label, known?.second, pm.canRequestPackageInstalls(),
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, appInfo), false)
            "android.permission.SYSTEM_ALERT_WINDOW" -> PermRow(name, label, known?.second, Settings.canDrawOverlays(ctx),
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, appInfo), false)
            "moe.shizuku.manager.permission.API_V23" -> PermRow(name, label, known?.second,
                ctx.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED,
                pm.getLaunchIntentForPackage("moe.shizuku.privileged.api"), false)
            else -> PermRow(name, label, known?.second, ctx.checkSelfPermission(name) == PackageManager.PERMISSION_GRANTED,
                null, dangerous)
        }
    }.sortedWith(compareBy({ !(it.runtime || it.settings != null) }, { it.granted }, { it.label }))
}

private fun usageAllowed(ctx: Context): Boolean {
    val ops = ctx.getSystemService(AppOpsManager::class.java)
    val mode = if (Build.VERSION.SDK_INT >= 29) ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
    else @Suppress("DEPRECATION") ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
    return mode == AppOpsManager.MODE_ALLOWED
}

private fun openAppInfo(ctx: Context) = runCatching {
    ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

/** The Permissions page inside Settings. Statuses refresh whenever you come back from a system screen. */
@Composable
fun PermissionsPage() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    @Suppress("DEPRECATION") val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) tick++ }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    val rows = remember(tick) { permissionRows(ctx) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        tick++
        if (!ok) openAppInfo(ctx) // asked before and refused: Android won't ask again, so go to App info
    }
    val (needAction, automatic) = rows.partition { it.runtime || it.settings != null }

    SettingsSection(tr("Can ask for", "Może prosić o")) {
        if (needAction.isEmpty()) Text(tr("Nothing to allow.", "Nic do zezwolenia."), Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        needAction.forEach { r ->
            PermissionRow(r) {
                when {
                    r.settings != null -> runCatching { ctx.startActivity(r.settings.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                        .onFailure { openAppInfo(ctx) }
                    r.granted -> openAppInfo(ctx) // turning a permission off happens in App info
                    else -> launcher.launch(r.name)
                }
            }
        }
    }
    if (automatic.isNotEmpty()) SettingsSection(tr("Allowed automatically", "Dozwolone automatycznie")) {
        automatic.forEach { r -> PermissionRow(r, null) }
    }
    SettingsSection(tr("More", "Więcej")) {
        ActionSetting(tr("App info", "Informacje o aplikacji"), tr("Android's page for this app", "Strona aplikacji w Androidzie")) { openAppInfo(ctx) }
    }
}

@Composable
private fun PermissionRow(r: PermRow, onClick: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
        .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.label, style = MaterialTheme.typography.bodyLarge)
            r.why?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (onClick == null) Text(tr("Allowed", "Dozwolone"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (r.granted) Text(tr("Allowed", "Dozwolone"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        else TextButton(onClick = onClick) { Text(tr("Allow", "Zezwól")) }
    }
}
