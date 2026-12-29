package org.sysreplace.common

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color.TRANSPARENT
import android.graphics.Color.argb
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs

/** True when the app should be dark right now (follows the Theme setting). */
@Composable
fun isAppDark(): Boolean = when (SRSettings.theme) {
    "light" -> false
    "dark" -> true
    else -> isSystemInDarkTheme()
}

/**
 * The app's own color: the `sr_seed` color resource each app defines in res/values/sr_color.xml.
 * The launcher icon uses the same resource, so the app and its icon always match.
 */
@SuppressLint("DiscouragedApi")
fun appSeed(ctx: Context): Color {
    val id = ctx.resources.getIdentifier("sr_seed", "color", ctx.packageName)
    return if (id != 0) Color(ctx.getColor(id)) else Color(0xFF3F51B5)
}

/** The standard Android (Material 3) look, colored with the app's own color. Light/dark follows the Theme setting. */
@Composable
fun SRAppTheme(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    SRSettings.init(ctx)
    val dark = isAppDark()
    val seed = remember { appSeed(ctx) }
    val scheme = remember(dark, seed) { schemeFrom(seed, dark) }
    // Status and navigation bar icons follow the app's theme, not just the system's.
    LaunchedEffect(dark) {
        (ctx as? ComponentActivity)?.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(TRANSPARENT, TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(argb(0xe6, 0xFF, 0xFF, 0xFF), argb(0x80, 0x1b, 0x1b, 0x1b)) { dark },
        )
    }
    MaterialTheme(colorScheme = scheme) {
        content()
        UpdatePrompt()
    }
}

// ------------------------------------------------------------------ palette from one color

/** HSL with the seed's hue: [s] scales the seed's saturation, [l] is the lightness (0–1). */
private class Tones(seed: Color) {
    val h: Float
    val s: Float
    init {
        val r = seed.red; val g = seed.green; val b = seed.blue
        val max = maxOf(r, g, b); val min = minOf(r, g, b); val d = max - min
        val l = (max + min) / 2
        s = if (d == 0f) 0f else d / (1 - abs(2 * l - 1))
        h = when {
            d == 0f -> 0f
            max == r -> 60 * (((g - b) / d) % 6)
            max == g -> 60 * ((b - r) / d + 2)
            else -> 60 * ((r - g) / d + 4)
        }.let { if (it < 0) it + 360 else it }
    }

    fun tone(l: Float, sat: Float = 1f, hueShift: Float = 0f): Color =
        Color.hsl((h + hueShift + 360) % 360, (s * sat).coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

private fun schemeFrom(seed: Color, dark: Boolean): ColorScheme {
    val t = Tones(seed)
    return if (!dark) lightColorScheme(
        primary = t.tone(0.40f), onPrimary = Color.White,
        primaryContainer = t.tone(0.90f), onPrimaryContainer = t.tone(0.12f),
        inversePrimary = t.tone(0.80f),
        secondary = t.tone(0.40f, 0.30f), onSecondary = Color.White,
        secondaryContainer = t.tone(0.90f, 0.35f), onSecondaryContainer = t.tone(0.12f, 0.35f),
        tertiary = t.tone(0.40f, 0.6f, 60f), onTertiary = Color.White,
        tertiaryContainer = t.tone(0.90f, 0.6f, 60f), onTertiaryContainer = t.tone(0.12f, 0.6f, 60f),
        background = t.tone(0.985f, 0.25f), onBackground = t.tone(0.11f, 0.1f),
        surface = t.tone(0.985f, 0.25f), onSurface = t.tone(0.11f, 0.1f),
        surfaceVariant = t.tone(0.90f, 0.15f), onSurfaceVariant = t.tone(0.30f, 0.12f),
        surfaceTint = t.tone(0.40f),
        surfaceBright = t.tone(0.985f, 0.25f), surfaceDim = t.tone(0.87f, 0.15f),
        surfaceContainerLowest = Color.White, surfaceContainerLow = t.tone(0.965f, 0.25f),
        surfaceContainer = t.tone(0.945f, 0.22f), surfaceContainerHigh = t.tone(0.925f, 0.2f),
        surfaceContainerHighest = t.tone(0.905f, 0.18f),
        inverseSurface = t.tone(0.19f, 0.1f), inverseOnSurface = t.tone(0.95f, 0.15f),
        outline = t.tone(0.50f, 0.08f), outlineVariant = t.tone(0.80f, 0.1f),
    ) else darkColorScheme(
        primary = t.tone(0.78f), onPrimary = t.tone(0.18f),
        primaryContainer = t.tone(0.30f), onPrimaryContainer = t.tone(0.90f),
        inversePrimary = t.tone(0.40f),
        secondary = t.tone(0.78f, 0.30f), onSecondary = t.tone(0.18f, 0.3f),
        secondaryContainer = t.tone(0.28f, 0.3f), onSecondaryContainer = t.tone(0.90f, 0.35f),
        tertiary = t.tone(0.78f, 0.6f, 60f), onTertiary = t.tone(0.18f, 0.6f, 60f),
        tertiaryContainer = t.tone(0.30f, 0.6f, 60f), onTertiaryContainer = t.tone(0.90f, 0.6f, 60f),
        background = t.tone(0.07f, 0.15f), onBackground = t.tone(0.90f, 0.1f),
        surface = t.tone(0.07f, 0.15f), onSurface = t.tone(0.90f, 0.1f),
        surfaceVariant = t.tone(0.28f, 0.12f), onSurfaceVariant = t.tone(0.80f, 0.12f),
        surfaceTint = t.tone(0.78f),
        surfaceBright = t.tone(0.22f, 0.12f), surfaceDim = t.tone(0.07f, 0.15f),
        surfaceContainerLowest = t.tone(0.045f, 0.15f), surfaceContainerLow = t.tone(0.10f, 0.12f),
        surfaceContainer = t.tone(0.12f, 0.12f), surfaceContainerHigh = t.tone(0.155f, 0.12f),
        surfaceContainerHighest = t.tone(0.19f, 0.12f),
        inverseSurface = t.tone(0.90f, 0.1f), inverseOnSurface = t.tone(0.19f, 0.1f),
        outline = t.tone(0.58f, 0.08f), outlineVariant = t.tone(0.30f, 0.1f),
    )
}

/** For places that need the plain ARGB int (notifications). */
fun appSeedArgb(ctx: Context): Int = appSeed(ctx).toArgb()

/** The app's color scheme outside an activity (the keyboard draws itself in its own window). */
fun appScheme(ctx: Context, dark: Boolean): ColorScheme = schemeFrom(appSeed(ctx), dark)
