package org.sysreplace.viewer

import android.content.Context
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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.sysreplace.common.SRSettings
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction

// --------------------------------------------------------------------------------------- PDF

/** Android's own PDF renderer; it can draw one page at a time, so pages wait their turn. */
private class Pdf(val fd: ParcelFileDescriptor) {
    val renderer = PdfRenderer(fd)
    val lock = Mutex()
    private var closed = false
    val pages = renderer.pageCount
    /** Width / height of one page. */
    suspend fun ratio(i: Int): Float = lock.withLock {
        withContext(Dispatchers.IO) {
            check(!closed)
            renderer.openPage(i).use { if (it.width > 0 && it.height > 0) it.width.toFloat() / it.height else 0.7f }
        }
    }
    suspend fun render(i: Int, width: Int): Bitmap = lock.withLock {
        withContext(Dispatchers.IO) {
            check(!closed)
            renderer.openPage(i).use { p ->
                var w = width
                var h = (width.toLong() * p.height / p.width.coerceAtLeast(1)).coerceAtLeast(1)
                // A very tall page (a long receipt, a poster) would need a huge bitmap: draw it smaller instead.
                if (w.toLong() * h > MAX_PIXELS) {
                    val s = Math.sqrt(MAX_PIXELS.toDouble() / (w.toLong() * h))
                    w = (w * s).toInt().coerceAtLeast(1); h = (h * s).toLong().coerceAtLeast(1)
                }
                val b = Bitmap.createBitmap(w, h.toInt(), Bitmap.Config.ARGB_8888)
                b.eraseColor(android.graphics.Color.WHITE)
                p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                b
            }
        }
    }
    /**
     * Closed under the same lock as drawing, so a page being drawn on another thread never has the document
     * pulled away from under it. Runs on its own, as the screen that opened it is already gone.
     */
    fun close() {
        CoroutineScope(Dispatchers.IO).launch {
            withContext(NonCancellable) {
                lock.withLock { closed = true; runCatching { renderer.close() }; runCatching { fd.close() } }
            }
        }
    }
}

/** Biggest page bitmap: 16 million pixels (64 MB). */
private const val MAX_PIXELS = 16_000_000L
/** Biggest PDF copied when the app that shared it can't hand over the file itself. */
private const val PDF_COPY_LIMIT = 200L * 1024 * 1024

private class TooBigException : java.io.IOException("too big")

private fun openPdf(ctx: Context, uri: Uri): Pdf {
    val direct = runCatching { ctx.contentResolver.openFileDescriptor(uri, "r") }.getOrNull()
    if (direct != null) {
        try {
            return Pdf(direct)
        } catch (e: SecurityException) {
            runCatching { direct.close() }; throw e // password protected: a copy won't help
        } catch (e: Exception) {
            runCatching { direct.close() }
        }
    }
    // The renderer needs a seekable file; when the app that shared it can't give one, work from a private copy.
    // Its own name each time, and deleted as soon as it's open: the open file stays readable, nothing is left behind.
    val tmp = File.createTempFile("open", ".pdf", ctx.cacheDir)
    val fd = try {
        ctx.contentResolver.openInputStream(uri)!!.use { i ->
            tmp.outputStream().use { o ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val n = i.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > PDF_COPY_LIMIT) throw TooBigException()
                    o.write(buf, 0, n)
                }
            }
        }
        ParcelFileDescriptor.open(tmp, ParcelFileDescriptor.MODE_READ_ONLY)
    } finally {
        tmp.delete()
    }
    try {
        return Pdf(fd)
    } catch (e: Exception) {
        runCatching { fd.close() }; throw e
    }
}

@Composable
fun PdfView(uri: Uri) {
    val ctx = LocalContext.current
    val pdf by produceState<Result<Pdf>?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { openPdf(ctx, uri) } }
    }
    // Close the document this effect was started with (reading `pdf` inside onDispose would get the new one).
    DisposableEffect(pdf) { val opened = pdf?.getOrNull(); onDispose { opened?.close() } }
    val doc = pdf?.getOrNull()
    when {
        pdf == null -> return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        doc == null -> return Message(when (pdf?.exceptionOrNull()) {
            is SecurityException -> "This PDF is password protected."
            is TooBigException -> "This PDF is too big to open here."
            else -> "Can't open this PDF."
        }, MaterialTheme.colorScheme.onSurface)
    }
    doc!!
    var zoom by remember(uri) { mutableFloatStateOf(1f) }
    val list = rememberLazyListState()
    // Only the first page is measured up front; every other page takes its real shape once it's drawn.
    val first = produceState<Float?>(null, doc) { value = runCatching { doc.ratio(0) }.getOrDefault(0.7f) }.value
        ?: return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    val ratios = remember(doc) { mutableStateMapOf<Int, Float>() }
    BoxWithConstraints(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceVariant)) {
        val pageWidth = maxWidth * zoom
        // A page 2200 px wide is about 27 MB; wider ones run out of memory with a few on screen.
        val px = with(LocalDensity.current) { pageWidth.roundToPx() }.coerceAtMost(2200)
        Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
            LazyColumn(Modifier.width(pageWidth), state = list) {
                items(doc.pages) { i ->
                    val bmp by produceState<Bitmap?>(null, i, px) {
                        value = runCatching { doc.render(i, px) }.getOrNull()?.also { b -> ratios[i] = b.width.toFloat() / b.height }
                    }
                    Box(Modifier.fillMaxWidth().padding(4.dp).aspectRatio(ratios[i] ?: first).background(Color.White)) {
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
/** Bigger files are shown but not edited: a text field that size types slowly and can run out of memory. */
private const val EDIT_LIMIT = 200_000

/** A text file as read: [utf8] false means it was shown as Latin-1 because it isn't valid UTF-8. */
private class Loaded(val text: String, val truncated: Boolean, val bytes: Int, val utf8: Boolean) {
    /** The text in pieces for the reading view, made once in the background. */
    val chunks = splitText(text)
}

private fun readText(ctx: Context, uri: Uri): Loaded = ctx.contentResolver.openInputStream(uri)!!.use { s ->
    val bytes = s.readNBytesCompat(TEXT_LIMIT + 1)
    val truncated = bytes.size > TEXT_LIMIT
    var end = minOf(bytes.size, TEXT_LIMIT)
    // Don't cut a character in half where the shown part ends (UTF-8 continuation bytes are 10xxxxxx).
    if (truncated) while (end > 0 && (bytes[end].toInt() and 0xC0) == 0x80) end--
    val utf8 = runCatching {
        Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, 0, end)).toString()
    }.getOrNull()
    Loaded(utf8 ?: String(bytes, 0, end, Charsets.ISO_8859_1), truncated, end, utf8 != null)
}

/**
 * Splits text into pieces of [lines] lines (very long lines are cut too), so the reading view lays out
 * only the pieces on screen instead of the whole file at once.
 */
private fun splitText(text: String, lines: Int = 200, maxChars: Int = 16_384): List<String> {
    val out = ArrayList<String>()
    var start = 0
    var count = 0
    for (i in text.indices) {
        if (text[i] == '\n' && ++count == lines) { out += text.substring(start, i); start = i + 1; count = 0 }
        else if (i + 1 - start >= maxChars && !text[i].isHighSurrogate()) { out += text.substring(start, i + 1); start = i + 1; count = 0 }
    }
    if (start < text.length || out.isEmpty()) out += text.substring(start)
    return out
}

/** Text or code: read it, or tap the pencil to change it and save. */
@Composable
fun TextView(uri: Uri, fi: FileInfo, editable: Boolean, close: () -> Unit, chrome: ((@Composable () -> Unit)?) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val result by produceState<Result<Loaded>?>(null, uri) {
        value = withContext(Dispatchers.IO) { runCatching { readText(ctx, uri) } }
    }
    DisposableEffect(Unit) { onDispose { chrome(null) } }
    val loaded = result?.getOrNull()
    if (loaded == null) {
        // No Save or Edit while loading or after a failure (this also clears the buttons of a file shown before).
        LaunchedEffect(Unit) { chrome(null) }
        if (result == null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        // A file that couldn't be read is never opened as empty text: saving that would wipe the real file.
        else Message("Couldn't read this file.", MaterialTheme.colorScheme.onSurface)
        return
    }
    val initial = loaded.text
    val canEdit = !loaded.truncated && loaded.utf8 && loaded.bytes <= EDIT_LIMIT
    var text by remember(loaded) { mutableStateOf(initial) }
    // Counted per change instead of comparing the whole text on every keystroke.
    var edits by remember(loaded) { mutableIntStateOf(0) }
    var savedAt by remember(loaded) { mutableIntStateOf(0) }
    var editing by remember(loaded) { mutableStateOf(canEdit && editable && initial.isEmpty()) }
    var askLeave by remember { mutableStateOf<(() -> Unit)?>(null) }
    val dirty = edits != savedAt

    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(fi.type ?: "text/plain")) { u ->
        val at = edits
        val t = text
        if (u != null) scope.launch {
            val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(u, "wt")!!.use { it.write(t.toByteArray()) } }.isSuccess }
            if (ok) savedAt = at
            toast(ctx, if (ok) "Saved a copy" else "Couldn't save")
        }
    }
    fun save() = scope.launch {
        val at = edits
        val t = text
        val ok = withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(t.toByteArray()) } }.isSuccess }
        if (ok) { savedAt = at; toast(ctx, "Saved") }
        else { toast(ctx, "This file can't be changed here; save a copy instead"); saveCopy.launch(fi.name) }
    }

    LaunchedEffect(loaded, editing, dirty, canEdit) {
        chrome {
            if (dirty) IconButton(onClick = { save() }) { Icon(Icons.Default.Save, "Save") }
            if (canEdit) IconButton(onClick = { editing = !editing }) {
                Icon(if (editing) Icons.Default.Check else Icons.Default.Edit, if (editing) "Done editing" else "Edit")
            }
        }
    }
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
        val note = when {
            loaded.truncated -> "Only the first 2 MB are shown; this file is too big to edit here."
            !loaded.utf8 -> "This file isn't UTF-8 text, so some letters may look wrong. It can't be edited here."
            loaded.bytes > EDIT_LIMIT -> "This file is too big to edit here."
            else -> null
        }
        if (note != null) Text(note,
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer).padding(12.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
        if (editing) {
            val scroll = Modifier.fillMaxSize().verticalScroll(v).let { if (wrap) it else it.horizontalScroll(h) }.padding(16.dp)
            BasicTextField(text, { text = it; edits++ }, scroll, textStyle = style, cursorBrush = SolidColor(MaterialTheme.colorScheme.primary))
        } else if (text.isEmpty()) {
            Text(if (canEdit) "Empty file. Tap the pencil to write." else "Empty file.", Modifier.padding(16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            // Read in pieces: only the ones on screen are laid out, so a 2 MB file opens and scrolls smoothly.
            val pieces = remember(text) { if (text === initial) loaded.chunks else splitText(text) }
            SelectionContainer(Modifier.fillMaxSize().let { if (wrap) it else it.horizontalScroll(h) }) {
                LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
                    items(pieces.size) { i -> Text(pieces[i], style = style, softWrap = wrap) }
                }
            }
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
