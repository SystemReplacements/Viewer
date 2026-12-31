package org.sysreplace.viewer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.drawable.Animatable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.ExifInterface
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.sysreplace.common.SRSettings
import kotlin.math.max

private const val MAX_SIDE = 4096

/** Decodes an image no bigger than [MAX_SIDE] pixels a side, turned the right way up. Animated GIF/WebP stay animated (Android 9+). */
private fun decode(ctx: Context, uri: Uri): Drawable? = runCatching {
    if (Build.VERSION.SDK_INT >= 28) {
        ImageDecoder.decodeDrawable(ImageDecoder.createSource(ctx.contentResolver, uri)) { d, info, _ ->
            val side = max(info.size.width, info.size.height)
            if (side > MAX_SIDE) d.setTargetSampleSize((side + MAX_SIDE - 1) / MAX_SIDE)
        }
    } else {
        val cr = ctx.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
        val bmp = cr.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: return@runCatching null
        val rotation = cr.openInputStream(uri)?.use {
            when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f; ExifInterface.ORIENTATION_ROTATE_180 -> 180f; ExifInterface.ORIENTATION_ROTATE_270 -> 270f; else -> 0f
            }
        } ?: 0f
        val turned = if (rotation == 0f) bmp else android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rotation) }, true)
        BitmapDrawable(ctx.resources, turned)
    }
}.getOrNull()

/** A photo: pinch or double-tap to zoom, drag to move around. */
@Composable
fun ImageView(uri: Uri) {
    val ctx = LocalContext.current
    val image by produceState<Result<Drawable?>?>(null, uri) { value = Result.success(withContext(Dispatchers.IO) { decode(ctx, uri) }) }
    var scale by remember(uri) { mutableFloatStateOf(1f) }
    var offset by remember(uri) { mutableStateOf(Offset.Zero) }
    val d = image?.getOrNull()
    when {
        image == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        d == null -> Message("Can't show this image.", Color.White)
        else -> Box(
            Modifier.fillMaxSize().clipToBounds()
                .pointerInput(uri) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 8f)
                        offset = if (scale == 1f) Offset.Zero else offset + pan
                    }
                }
                .pointerInput(uri) {
                    detectTapGestures(onDoubleTap = { if (scale > 1f) { scale = 1f; offset = Offset.Zero } else scale = 2.5f })
                },
        ) {
            AndroidView(
                factory = { android.widget.ImageView(it).apply { scaleType = android.widget.ImageView.ScaleType.FIT_CENTER } },
                update = { v -> v.setImageDrawable(d); (d as? Animatable)?.start() },
                modifier = Modifier.fillMaxSize().graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y),
            )
        }
    }
}

/**
 * Plays nicely with other sound: asks Android for the audio before playing (other players pause), and calls
 * [pause] when another app or a call takes it, or when headphones are pulled out. [release] when done.
 */
private class SoundFocus(ctx: Context, private val pause: () -> Unit) {
    private val app = ctx.applicationContext
    private val am = app.getSystemService(AudioManager::class.java)
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
        .setOnAudioFocusChangeListener({ change ->
            if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pause()
        }, Handler(Looper.getMainLooper()))
        .build()
    private val noisy = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { if (i.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause() }
    }

    init {
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(noisy, filter, Context.RECEIVER_NOT_EXPORTED) else app.registerReceiver(noisy, filter)
    }

    /** True when playing may start. */
    fun request() = am.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED

    fun release() {
        am.abandonAudioFocusRequest(request)
        runCatching { app.unregisterReceiver(noisy) }
    }
}

/** A video, with Android's own play/pause/seek controls (tap the video to show them). */
@Composable
fun VideoPlayer(uri: Uri) {
    val ctx = LocalContext.current
    var view by remember(uri) { mutableStateOf<VideoView?>(null) }
    val focus = remember(uri) { SoundFocus(ctx) { view?.pause() } }
    DisposableEffect(uri) { onDispose { focus.release(); view?.stopPlayback() } }
    // Keyed by the file, so opening another video builds a new player instead of keeping the old one.
    key(uri) {
        AndroidView(
            factory = { c ->
                FrameLayout(c).apply {
                    // Starts (from the controls or autoplay) only after asking for the audio; the view itself doesn't ask.
                    val v = object : VideoView(c) {
                        override fun start() { if (focus.request()) super.start() }
                    }
                    v.setAudioFocusRequest(AudioManager.AUDIOFOCUS_NONE)
                    addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
                    val controls = MediaController(c)
                    controls.setAnchorView(v)
                    v.setMediaController(controls)
                    v.keepScreenOn = true
                    v.setOnPreparedListener { mp ->
                        mp.isLooping = SRSettings.bool("viewer_loop", false)
                        if (SRSettings.bool("viewer_autoplay", true)) v.start()
                        controls.show(2500)
                    }
                    v.setOnErrorListener { _, _, _ -> toast(ctx, "Can't play this video"); true }
                    v.setVideoURI(uri)
                    view = v
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** Music or any other sound: cover, title, play/pause, seek, 10 s back and forward. */
@Composable
fun AudioPlayer(uri: Uri, fileName: String) {
    val ctx = LocalContext.current
    val player = remember(uri) { MediaPlayer() }
    var ready by remember(uri) { mutableStateOf(false) }
    var failed by remember(uri) { mutableStateOf(false) }
    var playing by remember(uri) { mutableStateOf(false) }
    var pos by remember(uri) { mutableIntStateOf(0) }
    var dur by remember(uri) { mutableIntStateOf(0) }
    val focus = remember(uri) { SoundFocus(ctx) { if (playing) runCatching { player.pause() }; playing = false } }
    DisposableEffect(uri) { onDispose { focus.release(); player.release() } }
    LaunchedEffect(uri) {
        val ok = withContext(Dispatchers.IO) { runCatching { player.setDataSource(ctx, uri); player.prepare() }.isSuccess }
        if (!ok) { failed = true; return@LaunchedEffect }
        dur = player.duration
        player.setOnCompletionListener { playing = false; pos = dur }
        ready = true
        if (SRSettings.bool("viewer_autoplay", true) && focus.request()) { player.start(); playing = true }
    }
    LaunchedEffect(playing) { while (playing) { pos = player.currentPosition; delay(250) } }
    val meta by produceState<Triple<String?, String?, ImageBitmap?>?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(ctx, uri)
                    val art = r.embeddedPicture?.let { art(it, (ART_DP * 2 * ctx.resources.displayMetrics.density).toInt()) }
                    Triple(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE),
                        listOfNotNull(r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST), r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM))
                            .joinToString(" · ").ifBlank { null }, art)
                } finally { r.release() }
            }.getOrNull()
        }
    }
    if (failed) return Message("Can't play this file.", MaterialTheme.colorScheme.onSurface)

    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        val art = meta?.third
        Box(Modifier.size(ART_DP.dp).clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center) {
            if (art != null) Image(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Icon(Icons.Default.MusicNote, null, Modifier.size(96.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.height(24.dp))
        Text(meta?.first ?: fileName.substringBeforeLast('.'), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center)
        meta?.second?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center) }
        Spacer(Modifier.height(16.dp))
        Slider(value = if (dur > 0) pos.toFloat() / dur else 0f, enabled = ready,
            onValueChange = { pos = (it * dur).toInt(); player.seekTo(pos) }, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth()) {
            Text(clock(pos), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
            Text(clock(dur), style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            IconButton(onClick = { pos = (pos - 10_000).coerceAtLeast(0); player.seekTo(pos) }, enabled = ready) { Icon(Icons.Default.Replay10, "Back 10 seconds") }
            FilledIconButton(onClick = {
                if (playing) { player.pause(); playing = false } else if (focus.request()) { if (pos >= dur) player.seekTo(0); player.start(); playing = true }
            }, enabled = ready, modifier = Modifier.size(72.dp)) {
                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, if (playing) "Pause" else "Play", Modifier.size(40.dp))
            }
            IconButton(onClick = { pos = (pos + 10_000).coerceAtMost(dur); player.seekTo(pos) }, enabled = ready) { Icon(Icons.Default.Forward10, "Forward 10 seconds") }
        }
    }
}

private const val ART_DP = 240

/** Cover art decoded no bigger than needed (about [side] pixels a side), not at the full size it was stored at. */
private fun art(bytes: ByteArray, side: Int): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= side) sample *= 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}

fun clock(ms: Int): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun Message(text: String, color: Color) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) { Text(text, color = color, textAlign = TextAlign.Center) }
}
