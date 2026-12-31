package org.sysreplace.viewer

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.sysreplace.common.SRSettings
import java.io.File

// --------------------------------------------------------------------------------------- PDF

/** Android's own PDF renderer; it can draw one page at a time, so pages wait their turn. */
private class Pdf(val fd: ParcelFileDescriptor) {
    val renderer = PdfRenderer(fd)
    val lock = Mutex()
    val pages get() = renderer.pageCount
    /** Width / height of every page, read in the background and one page at a time like rendering. */
    suspend fun ratios(): List<Float> = lock.withLock {
        withContext(Dispatchers.IO) { (0 until pages).map { i -> runCatching { renderer.openPage(i).use { it.width.toFloat() / it.height } }.getOrDefault(0.7f) } }
    }
    suspend fun render(i: Int, width: Int): Bitmap = lock.withLock {
        withContext(Dispatchers.IO) {
            renderer.openPage(i).use { p ->
                val b = Bitmap.createBitmap(width, (width.toLong() * p.height / p.width).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                b.eraseColor(android.graphics.Color.WHITE)
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                b
            }
        }
    }
    fun close() { runCatching { renderer.close() }; runCatching { fd.close() } }
}

@Composable
fun PdfView(uri: Uri) {
    val ctx = LocalContext.current
    val pdf by produceState<Result<Pdf>?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                // The renderer needs a seekable file; when the app that shared it can't give one, work from a copy.
                val fd = runCatching { ctx.contentResolver.openFileDescriptor(uri, "r")!!.also { PdfRenderer(it).close() } }.getOrNull()
                    ?.let { ctx.contentResolver.openFileDescriptor(uri, "r")!! }
                    ?: File(ctx.cacheDir, "open.pdf").also { f -> ctx.contentResolver.openInputStream(uri)!!.use { i -> f.outputStream().use { i.copyTo(it) } } }
                        .let { ParcelFileDescriptor.open(it, ParcelFileDescriptor.MODE_READ_ONLY) }
                Pdf(fd)
            }
        }
    }
    // Close the document this effect was started with (reading `pdf` inside onDispose would get the new one).
    DisposableEffect(pdf) { val opened = pdf?.getOrNull(); onDispose { opened?.close() } }
    val doc = pdf?.getOrNull()
    when {
        pdf == null -> return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        doc == null -> return Message(if (pdf?.exceptionOrNull() is SecurityException) "This PDF is password protected." else "Can't open this PDF.",
            MaterialTheme.colorScheme.onSurface)
    }
    doc!!
    var zoom by remember(uri) { mutableFloatStateOf(1f) }
    val list = rememberLazyListState()
    val ratios = produceState<List<Float>?>(null, doc) { value = doc.ratios() }.value
        ?: return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
        val pageWidth = maxWidth * zoom
        // A page 2200 px wide is about 27 MB; wider ones run out of memory with a few on screen.
        val px = with(LocalDensity.current) { pageWidth.roundToPx() }.coerceAtMost(2200)
        Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
            LazyColumn(Modifier.width(pageWidth), state = list) {
                items(doc.pages) { i ->
                    val bmp by produceState<Bitmap?>(null, i, px) { value = runCatching { doc.render(i, px) }.getOrNull() }
                    Box(Modifier.fillMaxWidth().padding(4.dp).aspectRatio(ratios[i]).background(Color.White)) {
                        bmp?.let { Image(it.asImageBitmap(), "Page ${i + 1}", Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        Surface(Modifier.align(Alignment.BottomEnd).padding(16.dp), shape = RoundedCornerShape(24.dp), tonalElevation = 4.dp, shadowElevation = 4.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${list.firstVisibleItemIndex + 1} / ${doc.pages}", Modifier.padding(start = 16.dp, end = 4.dp))
                IconButton(onClick = { zoom = (zoom / 1.5f).coerceAtLeast(1f) }, enabled = zoom > 1f) { Icon(Icons.Default.ZoomOut, "Zoom out") }
                IconButton(onClick = { zoom = (zoom * 1.5f).coerceAtMost(4f) }, enabled = zoom < 4f) { Icon(Icons.Default.ZoomIn, "Zoom in") }
            }
        }
    }
}

// --------------------------------------------------------------------------------------- text

private const val TEXT_LIMIT = 2_000_000

/** Text or code: read it, or tap the pencil to change it and save. */
@Composable
fun TextView(uri: Uri, fi: FileInfo, editable: Boolean, close: () -> Unit, chrome: ((@Composable () -> Unit)?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val loaded by produceState<Pair<String, Boolean>?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                ctx.contentResolver.openInputStream(uri)!!.use { s ->
                    val bytes = s.readNBytesCompat(TEXT_LIMIT + 1)
                    String(bytes, 0, minOf(bytes.size, TEXT_LIMIT), Charsets.UTF_8) to (bytes.size > TEXT_LIMIT)
                }
            }.getOrNull() ?: ("" to false)
        }
    }
    val (initial, truncated) = loaded ?: return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    var saved by remember(uri, initial) { mutableStateOf(initial) }
    var text by remember(uri, initial) { mutableStateOf(initial) }
    var editing by remember(uri, initial) { mutableStateOf(editable && initial.isEmpty()) }
    var askLeave by remember { mutableStateOf<(() -> Unit)?>(null) }
    val dirty = text != saved

    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(fi.type ?: "text/plain")) { u ->
        if (u != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(u, "wt")!!.use { it.write(text.toByteArray()) } }.isSuccess }
            if (ok) saved = text
            toast(ctx, if (ok) "Saved a copy" else "Couldn't save")
        }
    }
    fun save() = scope.launch {
        val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(text.toByteArray()) } }.isSuccess }
        if (ok) { saved = text; toast(ctx, "Saved") }
        else { toast(ctx, "This file can't be changed here; save a copy instead"); saveCopy.launch(fi.name) }
    }

    LaunchedEffect(editing, dirty, truncated) {
        chrome {
            if (dirty) IconButton(onClick = { save() }) { Icon(Icons.Default.Save, "Save") }
            if (!truncated) IconButton(onClick = { editing = !editing }) {
                Icon(if (editing) Icons.Default.Check else Icons.Default.Edit, if (editing) "Done editing" else "Edit")
            }
        }
    }
    DisposableEffect(Unit) { onDispose { chrome(null) } }
    // Leaving with unsaved changes asks first (the screen's own back handler closes the file).
    BackHandler(dirty) { askLeave = close }
    askLeave?.let { leave ->
        AlertDialog(
            onDismissRequest = { askLeave = null },
            title = { Text("Save changes?") },
            confirmButton = { TextButton(onClick = { askLeave = null; save() }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { askLeave = null; leave() }) { Text("Discard") } },
        )
    }

    val wrap = SRSettings.bool("viewer_wrap", true)
    val style = TextStyle(
        fontSize = when (SRSettings.string("viewer_text_size", "normal")) { "small" -> 13.sp; "large" -> 19.sp; else -> 16.sp },
        fontFamily = if (SRSettings.bool("viewer_mono", false)) FontFamily.Monospace else FontFamily.Default,
        color = MaterialTheme.colorScheme.onSurface,
    )
    val v = rememberScrollState()
    val h = rememberScrollState()
    Column(Modifier.fillMaxSize().imePadding()) {
        if (truncated) Text("Only the first 2 MB are shown; this file is too big to edit here.",
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(12.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
        val scroll = Modifier.fillMaxSize().verticalScroll(v).let { if (wrap) it else it.horizontalScroll(h) }.padding(16.dp)
        if (editing) BasicTextField(text, { text = it }, scroll, textStyle = style, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary))
        else SelectionContainer(scroll) {
            if (text.isEmpty()) Text("Empty file. Tap the pencil to write.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            else Text(text, style = style, softWrap = wrap)
        }
    }
}

/** InputStream.readNBytes is Android 13+; this reads up to [n] bytes on any version. */
private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buf = ByteArray(64 * 1024)
    while (out.size() < n) {
        val r = read(buf, 0, minOf(buf.size, n - out.size()))
        if (r < 0) break
        out.write(buf, 0, r)
    }
    return out.toByteArray()
}

@Suppress("unused") private val keep = Arrangement.Center
