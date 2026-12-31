package org.sysreplace.common

import android.app.Activity
import android.content.Context
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.launch
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp


/**
 * Donation page, shown in every app's Settings. Placeholder: set it (e.g. a Liberapay page) once you
 * have one, and add the same link to each repo's FUNDING.yml, which F-Droid uses to verify it.
 */
val DONATE_URL: String? = null

/** One version in an app's changelog, newest first. */
data class Release(val version: String, val date: String, val changes: List<String>)

// --------------------------------------------------------------------------------------- building blocks

/** Which section's page is open (null: the list of sections), and how to open one. */
private class SectionNav(val open: String?, val onOpen: (String) -> Unit)
private val LocalSectionNav = compositionLocalOf<SectionNav?> { null }

/**
 * A group of settings. On the main Settings page it shows as one row (its name and an arrow); tapping it
 * opens a page with just this group's settings.
 */
@Composable
fun SettingsSection(title: String, summary: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val nav = LocalSectionNav.current
    when {
        nav == null -> Column(Modifier.fillMaxWidth()) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp))
            content()
        }
        nav.open == null -> SectionRow(title, summary) { nav.onOpen(title) }
        nav.open == title -> Column(Modifier.fillMaxWidth().padding(top = 8.dp), content = content)
    }
}

@Composable
private fun SectionRow(title: String, summary: String?, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 16.dp, end = 12.dp, top = 16.dp, bottom = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ActionSetting(title: String, summary: String? = null, enabled: Boolean = true, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
        if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun SwitchSetting(title: String, summary: String? = null, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(enabled = enabled) { onChange(!checked) }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (summary != null) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, enabled = enabled, onCheckedChange = onChange)
    }
}

/** A setting with a fixed list of values; [options] are (value, label) pairs. */
@Composable
fun ChoiceSetting(title: String, options: List<Pair<String, String>>, value: String, onChange: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ActionSetting(title, options.firstOrNull { it.first == value }?.second ?: value) { open = true }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (v, label) ->
                    Row(Modifier.fillMaxWidth().clickable { open = false; onChange(v) }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = v == value, onClick = null)
                        Text(label, Modifier.padding(start = 16.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text(tr("Cancel", "Anuluj")) } },
    )
}

/** A boolean stored in [SRSettings] under [key]. */
@Composable
fun PrefSwitch(key: String, default: Boolean, title: String, summary: String? = null) =
    SwitchSetting(title, summary, SRSettings.bool(key, default)) { SRSettings.set(key, it) }

/** A string choice stored in [SRSettings] under [key]. */
@Composable
fun PrefChoice(key: String, default: String, title: String, options: List<Pair<String, String>>) =
    ChoiceSetting(title, options, SRSettings.string(key, default)) { SRSettings.set(key, it) }

// --------------------------------------------------------------------------------------- shared sections

@Composable
fun AppearanceSettings() {
    SettingsSection(tr("Appearance", "Wygląd"), tr("Theme", "Motyw")) {
        ChoiceSetting(tr("Theme", "Motyw"),
            listOf("system" to tr("System default", "Jak w systemie"), "light" to tr("Light", "Jasny"), "dark" to tr("Dark", "Ciemny")),
            SRSettings.theme) { SRSettings.set("theme", it) }
    }
}

@Composable
fun LanguageSettings() {
    val ctx = LocalContext.current
    val nav = LocalSectionNav.current
    SettingsSection(tr("Language", "Język"), tr("App language", "Język aplikacji")) {
        ChoiceSetting(tr("App language", "Język aplikacji"),
            SRSettings.LANGUAGES.map { (k, v) -> k to if (k == "system") tr("System default", "Jak w systemie") else v },
            SRSettings.language) {
            if (it != SRSettings.language) {
                SRSettings.set("language", it)
                // The open page is remembered by its title: switch it to the new language's title, or the
                // recreated screen finds no page by the old name and shows a blank one.
                val lang = if (it == "system") android.content.res.Resources.getSystem().configuration.locales[0].language else it
                nav?.onOpen(if (lang == "pl") "Język" else "Language")
                (ctx as? Activity)?.recreate()
            }
        }
    }
}


/** Version, changelog and the GitHub page. */
@Composable
fun AboutSettings(appName: String, changelog: List<Release>) {
    val ctx = LocalContext.current
    var showLog by remember { mutableStateOf(false) }
    val releases = remember(changelog) { changelog.ifEmpty { releasesFromAssets(ctx) } }
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?" }
    SettingsSection(tr("About", "O aplikacji"), tr("Version and changelog", "Wersja i lista zmian")) {
        ActionSetting(appName, tr("Version $version", "Wersja $version")) { showLog = true }
        ActionSetting(tr("Changelog", "Lista zmian"), tr("What's new in each version", "Co nowego w każdej wersji")) { showLog = true }
    }
    val repo = Updates.repoUrl(ctx.packageName)
    SettingsSection(tr("Help & info", "Pomoc i informacje"), tr("Feedback, privacy, source code", "Opinie, prywatność, kod źródłowy")) {
        ActionSetting(tr("Send feedback", "Wyślij opinię"), tr("Report a problem or suggest something on GitHub", "Zgłoś problem lub pomysł na GitHubie")) {
            openUrl(ctx, "$repo/issues/new")
        }
        ActionSetting(tr("Privacy policy", "Polityka prywatności"), tr("This app collects no personal data", "Aplikacja nie zbiera danych osobowych")) {
            openUrl(ctx, "$repo/blob/main/PRIVACY.md")
        }
        ActionSetting(tr("Terms of use", "Warunki użytkowania"), "GPL-3.0") { openUrl(ctx, "$repo/blob/main/TERMS.md") }
        val donate = DONATE_URL
        ActionSetting(tr("Donate", "Wesprzyj"), donate ?: tr("Not set up yet", "Jeszcze nie skonfigurowane"), enabled = donate != null) {
            if (donate != null) openUrl(ctx, donate)
        }
        ActionSetting(tr("Source code", "Kod źródłowy"), repo.removePrefix("https://")) { openUrl(ctx, repo) }
    }
    if (showLog) AlertDialog(
        onDismissRequest = { showLog = false },
        title = { Text(tr("Changelog", "Lista zmian")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (releases.isEmpty()) Text(tr("Nothing yet: the changelog starts with the first release.",
                    "Na razie pusto: lista zmian zacznie się od pierwszego wydania."))
                releases.forEachIndexed { i, r ->
                    if (i > 0) HorizontalDivider(Modifier.padding(vertical = 12.dp))
                    Text("${r.version} · ${r.date}", fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    r.changes.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                }
            }
        },
        confirmButton = { TextButton(onClick = { showLog = false }) { Text(tr("Close", "Zamknij")) } },
    )
}

/**
 * The changelog that release.sh writes (store/<Repo>/fastlane/metadata/android/en-US/changelogs/<versionCode>.txt),
 * packed into the app's assets by its build file. First line "1.0.1 · 31 Dec 2026", then one line per change.
 */
fun releasesFromAssets(ctx: Context): List<Release> = runCatching {
    val names = ctx.assets.list("")?.filter { it.matches(Regex("\\d+\\.txt")) } ?: emptyList()
    names.sortedByDescending { it.substringBefore('.').toInt() }.mapNotNull { name ->
        val lines = ctx.assets.open(name).bufferedReader().use { it.readLines() }.map { it.trim() }.filter { it.isNotEmpty() }
        val head = lines.firstOrNull() ?: return@mapNotNull null
        Release(head.substringBefore(" · ").trim(), head.substringAfter(" · ", "").trim(),
            lines.drop(1).map { it.removePrefix("•").removePrefix("-").removePrefix("*").trim() })
    }
}.getOrDefault(emptyList())

fun openUrl(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

// --------------------------------------------------------------------------------------- whole screen

/**
 * The standard settings screen: a list of sections (the app's own first, then permissions, appearance,
 * language and about), each opening its own page, and "Remove data" at the end. [dataSummary] says what
 * removing the data deletes, for apps that keep the user's own things (like notes).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(appName: String, changelog: List<Release>, onBack: () -> Unit, dataSummary: String? = null,
                   appSettings: @Composable ColumnScope.() -> Unit = {}) {
    val ctx = LocalContext.current
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var removeData by remember { mutableStateOf(false) }
    val permissionsTitle = tr("Permissions", "Uprawnienia")
    val back = { if (open != null) open = null else onBack() }
    BackHandler(onBack = back)
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(open ?: tr("Settings", "Ustawienia")) },
            navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back", "Wstecz")) } },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            if (open == permissionsTitle) PermissionsPage()
            else CompositionLocalProvider(LocalSectionNav provides SectionNav(open) { open = it }) {
                appSettings()
                // Only apps with permissions that need the user's OK (asked for, or special access) have this
                // section; install-time permissions like vibrate need nothing from the user. Read again
                // each time the list shows, since they may have been changed in Android's settings.
                val rows = remember(open) { if (open == null) permissionRows(ctx) else emptyList() }
                if (open == null && rows.any { it.runtime || it.settings != null }) {
                    val missing = rows.count { (it.runtime || it.settings != null) && !it.granted }
                    SectionRow(permissionsTitle,
                        if (missing == 0) tr("Everything this app needs is allowed", "Wszystko, czego potrzebuje aplikacja, jest dozwolone")
                        else tr("$missing not allowed yet", "$missing jeszcze niedozwolone")) { open = permissionsTitle }
                }
                AppearanceSettings()
                LanguageSettings()
                AboutSettings(appName, changelog)
                if (open == null) {
                    HorizontalDivider(Modifier.padding(vertical = 8.dp))
                    Column(Modifier.fillMaxWidth().clickable { removeData = true }.padding(horizontal = 16.dp, vertical = 16.dp)) {
                        Text(tr("Remove data", "Usuń dane"), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.error)
                        Text(dataSummary ?: tr("Deletes this app's settings and everything it keeps", "Usuwa ustawienia aplikacji i wszystko, co przechowuje"),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (removeData) AlertDialog(
        onDismissRequest = { removeData = false },
        title = { Text(tr("Remove all data?", "Usunąć wszystkie dane?")) },
        text = { Text((dataSummary?.trimEnd('.')?.plus(".") ?: tr("This app's settings and everything it keeps will be deleted.", "Ustawienia aplikacji i wszystko, co przechowuje, zostaną usunięte.")) +
            tr(" This can't be undone, and the app closes.", " Tego nie można cofnąć, a aplikacja się zamknie.")) },
        confirmButton = {
            TextButton(onClick = { removeData = false; ctx.getSystemService(ActivityManager::class.java).clearApplicationUserData() }) {
                Text(tr("Remove", "Usuń"), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = { removeData = false }) { Text(tr("Cancel", "Anuluj")) } },
    )
}
