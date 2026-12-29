package org.sysreplace.viewer

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.text.format.Formatter
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.sysreplace.common.PrefChoice
import org.sysreplace.common.PrefSwitch
import org.sysreplace.common.Release
import org.sysreplace.common.SRActivity
import org.sysreplace.common.SRAppTheme
import org.sysreplace.common.SRSettings
import org.sysreplace.common.SettingsScreen
import org.sysreplace.common.SettingsSection

class MainActivity : SRActivity() {
    // The "update available" dialog only on the start screen, not over a file opened from another app.
    override val selfUpdatePrompt get() = intent?.action == null || intent?.action == Intent.ACTION_MAIN
    private var opened by mutableStateOf<Uri?>(null)
    private var openedType by mutableStateOf<String?>(null)
    private var editable by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        take(intent)
        setContent {
            SRAppTheme {
                ViewerApp(opened, openedType, editable, open = { uri, type, canEdit -> opened = uri; openedType = type; editable = canEdit },
                    close = { if (intent?.action == Intent.ACTION_MAIN) opened = null else finish() })
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        take(intent)
    }

    private fun take(i: Intent?) {
        if (i?.action == Intent.ACTION_VIEW || i?.action == Intent.ACTION_EDIT) {
            opened = i.data
            openedType = i.type
            editable = i.action == Intent.ACTION_EDIT || (i.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION) != 0
        }
    }
}

/** Empty until the first public release; entries start from then on. */
private val CHANGELOG = emptyList<Release>()

/** What kind of viewer a file gets. */
enum class Kind { Image, Video, Audio, Pdf, Text, Other }

private val TEXT_EXT = setOf("txt", "md", "markdown", "json", "xml", "csv", "tsv", "log", "ini", "cfg", "conf", "yml", "yaml", "toml",
    "properties", "html", "htm", "css", "js", "ts", "kt", "kts", "java", "c", "h", "cpp", "py", "sh", "rs", "go", "sql", "gradle", "srt", "vtt")

fun kindOf(type: String?, name: String): Kind {
    val ext = name.substringAfterLast('.', "").lowercase()
    val t = type?.lowercase()?.takeIf { it != "application/octet-stream" && it != "*/*" }
        ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: ""
    return when {
        t.startsWith("image/") -> Kind.Image
        t.startsWith("video/") -> Kind.Video
        t.startsWith("audio/") || ext == "ogg" -> Kind.Audio
        t == "application/pdf" -> Kind.Pdf
        t.startsWith("text/") || ext in TEXT_EXT || t in setOf("application/json", "application/xml", "application/javascript", "application/x-sh") -> Kind.Text
        else -> Kind.Other
    }
}

/** Name, size and type of the file behind [uri], as the app that shared it reports them. */
data class FileInfo(val name: String, val size: Long?, val type: String?)

fun fileInfo(ctx: Context, uri: Uri, given: String?): FileInfo {
    var name: String? = null
    var size: Long? = null
    runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                name = c.getString(0)
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
    }
    val n = name ?: uri.lastPathSegment?.substringAfterLast('/') ?: "File"
    val type = given ?: runCatching { ctx.contentResolver.getType(uri) }.getOrNull()
    return FileInfo(n, size, type)
}

fun toast(ctx: Context, msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewerApp(uri: Uri?, type: String?, editable: Boolean, open: (Uri, String?, Boolean) -> Unit, close: () -> Unit) {
    val ctx = LocalContext.current
    var settings by rememberSaveable { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(object : ActivityResultContracts.OpenDocument() {
        override fun createIntent(context: Context, input: Array<String>) = super.createIntent(context, input).apply {
            if (SRSettings.bool("viewer_storage", true)) putExtra("android.content.extra.SHOW_ADVANCED", true)
        }
    }) { u -> if (u != null) open(u, null, canWrite(ctx, u)) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { u ->
        if (u != null) open(u, "text/plain", true)
    }

    if (settings) {
        SettingsScreen("Viewer", CHANGELOG, onBack = { settings = false }) {
            SettingsSection("Open file") {
                PrefSwitch("viewer_storage", true, "Show phone storage", "Lets the file picker browse all folders, not just recent files")
            }
            SettingsSection("Text") {
                PrefSwitch("viewer_wrap", true, "Wrap long lines")
                PrefSwitch("viewer_mono", false, "Monospace font", "Lines up code and tables")
                PrefChoice("viewer_text_size", "normal", "Text size", listOf("small" to "Small", "normal" to "Normal", "large" to "Large"))
            }
            SettingsSection("Videos and music") {
                PrefSwitch("viewer_loop", false, "Repeat videos")
                PrefSwitch("viewer_autoplay", true, "Start playing right away")
            }
        }
        return
    }

    if (uri == null) {
        StartScreen(onOpen = { pick.launch(arrayOf("*/*")) }, onNew = { create.launch("Note.txt") }, onSettings = { settings = true })
        return
    }

    BackHandler(onBack = close)
    val info by produceState<FileInfo?>(null, uri) { value = withContext(Dispatchers.IO) { fileInfo(ctx, uri, type) } }
    val fi = info ?: return
    val kind = kindOf(fi.type, fi.name)
    var showInfo by remember { mutableStateOf(false) }
    var textChrome by remember { mutableStateOf<(@Composable () -> Unit)?>(null) }

    if (showInfo) AlertDialog(
        onDismissRequest = { showInfo = false },
        title = { Text("File info") },
        text = {
            Column {
                InfoRow("Name", fi.name)
                InfoRow("Type", fi.type ?: "Unknown")
                fi.size?.let { InfoRow("Size", Formatter.formatFileSize(ctx, it)) }
                InfoRow("From", uri.authority ?: uri.scheme ?: "?")
            }
        },
        confirmButton = { TextButton(onClick = { showInfo = false }) { Text("Close") } },
    )

    val dark = kind == Kind.Image || kind == Kind.Video
    Scaffold(
        containerColor = if (dark) androidx.compose.ui.graphics.Color.Black else MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(fi.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                // Goes through the back handlers, so unsaved text asks first.
                navigationIcon = { IconButton(onClick = { (ctx as? androidx.activity.ComponentActivity)?.onBackPressedDispatcher?.onBackPressed() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    textChrome?.invoke()
                    IconButton(onClick = { share(ctx, uri, fi.type) }) { Icon(Icons.Default.Share, "Share") }
                    IconButton(onClick = { openWith(ctx, uri, fi.type) }) { Icon(Icons.AutoMirrored.Filled.OpenInNew, "Open with another app") }
                    IconButton(onClick = { showInfo = true }) { Icon(Icons.Default.Info, "File info") }
                },
                colors = if (dark) androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                    containerColor = androidx.compose.ui.graphics.Color.Black, titleContentColor = androidx.compose.ui.graphics.Color.White,
                    navigationIconContentColor = androidx.compose.ui.graphics.Color.White, actionIconContentColor = androidx.compose.ui.graphics.Color.White,
                ) else androidx.compose.material3.TopAppBarDefaults.topAppBarColors(),
            )
        },
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (kind) {
                Kind.Image -> ImageView(uri)
                Kind.Video -> VideoPlayer(uri)
                Kind.Audio -> AudioPlayer(uri, fi.name)
                Kind.Pdf -> PdfView(uri)
                Kind.Text -> TextView(uri, fi, editable, close) { textChrome = it }
                Kind.Other -> OtherFile(fi) { openWith(ctx, uri, fi.type) }
            }
        }
    }
}

private fun canWrite(ctx: Context, uri: Uri): Boolean = runCatching {
    if (!DocumentsContract.isDocumentUri(ctx, uri)) return@runCatching false
    ctx.contentResolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use { c ->
        c.moveToFirst() && (c.getInt(0) and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0
    } ?: false
}.getOrDefault(false)

private fun share(ctx: Context, uri: Uri, type: String?) {
    val i = Intent(Intent.ACTION_SEND).setType(type ?: "*/*").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    ctx.startActivity(Intent.createChooser(i, null))
}

private fun openWith(ctx: Context, uri: Uri, type: String?) {
    val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type ?: "*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    runCatching { ctx.startActivity(Intent.createChooser(i, null)) }.onFailure { toast(ctx, "No other app can open this") }
}

@Composable
private fun InfoRow(name: String, value: String) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(name, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartScreen(onOpen: () -> Unit, onNew: () -> Unit, onSettings: () -> Unit) {
    Scaffold(topBar = {
        TopAppBar(title = { Text("Viewer") }, actions = { IconButton(onClick = onSettings) { Icon(Icons.Outlined.Settings, "Settings") } })
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Photos, videos, music, PDFs and text", style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(24.dp))
            Button(onClick = onOpen, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Icon(Icons.Default.FolderOpen, null); Spacer(Modifier.width(10.dp)); Text("Open file")
            }
            Spacer(Modifier.height(12.dp))
            FilledTonalButton(onClick = onNew, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Icon(Icons.Default.Add, null); Spacer(Modifier.width(10.dp)); Text("New text file")
            }
        }
    }
}

@Composable
private fun OtherFile(fi: FileInfo, openWith: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(Icons.Default.Info, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.height(16.dp))
        Text(fi.name, fontWeight = FontWeight.Bold)
        Text(listOfNotNull(fi.type, fi.size?.let { Formatter.formatShortFileSize(ctx, it) }).joinToString(" · "),
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))
        Text("Viewer can't show this kind of file.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(16.dp))
        Button(onClick = openWith) { Text("Open with another app") }
    }
}
