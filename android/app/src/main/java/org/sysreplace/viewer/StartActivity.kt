package org.sysreplace.viewer

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.omnitext.MainActivity
import org.sysreplace.common.PrefChoice
import org.sysreplace.common.PrefSwitch
import org.sysreplace.common.Release
import org.sysreplace.common.SRActivity
import org.sysreplace.common.SRAppTheme
import org.sysreplace.common.SRSettings
import org.sysreplace.common.SettingsScreen
import org.sysreplace.common.SettingsSection

/**
 * The Viewer's start screen, built like the other System Replacements apps. Files open in
 * Omnitext's viewer/editor (MainActivity); backing out of it comes back here.
 */
class StartActivity : SRActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SRAppTheme { ViewerApp() } }
    }
}

private val CHANGELOG = listOf(
    Release("1.1", "Dec 2026", listOf("Start screen title is \"Viewer\"")),
    Release("1.0", "Dec 2026", listOf("First version: Omnitext 3.1 with a two-button start screen and no recent files")),
)

private val TYPES = mapOf(
    "all" to arrayOf("*/*"),
    "media" to arrayOf("image/*", "video/*", "audio/*"),
    "docs" to arrayOf("application/*", "text/*"),
)

@Composable
private fun ViewerApp() {
    var settings by rememberSaveable { mutableStateOf(false) }
    if (settings) SettingsScreen("Viewer", CHANGELOG, onBack = { settings = false }) {
        SettingsSection("Open file") {
            PrefChoice("viewer_types", "all", "Show in the file picker",
                listOf("all" to "All files", "media" to "Photos, videos and music", "docs" to "Documents"))
            PrefSwitch("viewer_storage", true, "Show phone storage", "Lets the file picker browse all folders, not just recent files")
        }
    } else Home { settings = true }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Home(openSettings: () -> Unit) {
    val ctx = LocalContext.current
    val pick = rememberLauncherForActivityResult(object : ActivityResultContracts.OpenDocument() {
        override fun createIntent(context: android.content.Context, input: Array<String>): Intent =
            super.createIntent(context, input).putExtra("android.provider.extra.SHOW_ADVANCED", SRSettings.bool("viewer_storage", true))
    }) { uri: Uri? ->
        if (uri != null) {
            // Keep write access, so Save can write back to the same file.
            runCatching {
                ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            ctx.startActivity(Intent(ctx, MainActivity::class.java).setAction(Intent.ACTION_VIEW).setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION))
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text("Viewer") }, actions = {
            IconButton(onClick = openSettings) { Icon(Icons.Outlined.Settings, "Settings") }
        })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            Button(onClick = { ctx.startActivity(Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_NEW, true)) },
                modifier = Modifier.fillMaxWidth().height(64.dp)) {
                Icon(Icons.Default.Add, null, Modifier.size(24.dp)); Spacer(Modifier.width(12.dp))
                Text("Create new", style = MaterialTheme.typography.titleMedium)
            }
            Spacer(Modifier.height(16.dp))
            FilledTonalButton(onClick = { pick.launch(TYPES[SRSettings.string("viewer_types", "all")] ?: arrayOf("*/*")) },
                modifier = Modifier.fillMaxWidth().height(64.dp)) {
                Icon(Icons.Outlined.FolderOpen, null, Modifier.size(24.dp)); Spacer(Modifier.width(12.dp))
                Text("Open file", style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}
