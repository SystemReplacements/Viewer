package org.sysreplace.common

import android.app.Activity
import android.content.Context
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

@Composable
fun SettingsSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 4.dp))
        content()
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
    SettingsSection(tr("Appearance", "Wygląd")) {
        ChoiceSetting(tr("Theme", "Motyw"),
            listOf("system" to tr("System default", "Jak w systemie"), "light" to tr("Light", "Jasny"), "dark" to tr("Dark", "Ciemny")),
            SRSettings.theme) { SRSettings.set("theme", it) }
    }
}

@Composable
fun LanguageSettings() {
    val ctx = LocalContext.current
    SettingsSection(tr("Language", "Język")) {
        ChoiceSetting(tr("App language", "Język aplikacji"),
            SRSettings.LANGUAGES.map { (k, v) -> k to if (k == "system") tr("System default", "Jak w systemie") else v },
            SRSettings.language) {
            if (it != SRSettings.language) {
                SRSettings.set("language", it)
                (ctx as? Activity)?.recreate()
            }
        }
    }
}

/** Version, update check, changelog and the GitHub page. */
@Composable
fun AboutSettings(appName: String, changelog: List<Release>) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var showLog by remember { mutableStateOf(false) }
    val version = remember { runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?" }
    SettingsSection(tr("About", "O aplikacji")) {
        ActionSetting(appName, tr("Version $version", "Wersja $version")) { showLog = true }
        if (Updates.enabled(ctx)) {
            ActionSetting(tr("Check for updates", "Sprawdź aktualizacje"),
                if (checking) tr("Checking…", "Sprawdzanie…") else tr("Compares this app with the newest one on GitHub", "Porównuje aplikację z najnowszą na GitHubie"),
                enabled = !checking) {
                checking = true
                scope.launch { Updates.checkSelf(ctx, manual = true); checking = false }
            }
            SwitchSetting(tr("Check automatically", "Sprawdzaj automatycznie"),
                tr("Every 6 hours and when you open the app", "Co 6 godzin i przy otwarciu aplikacji"),
                SRSettings.bool("auto_updates", true)) { SRSettings.set("auto_updates", it); Updates.schedule(ctx) }
        } else {
            ActionSetting(tr("Updates", "Aktualizacje"), tr("This version gets its updates from F-Droid", "Ta wersja dostaje aktualizacje z F-Droid"), enabled = false) {}
        }
        ActionSetting(tr("Changelog", "Lista zmian"), tr("What's new in each version", "Co nowego w każdej wersji")) { showLog = true }
    }
    val repo = Updates.repoUrl(ctx.packageName)
    SettingsSection(tr("Help & info", "Pomoc i informacje")) {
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
                if (changelog.isEmpty()) Text(tr("Nothing yet: the changelog starts with the first release.",
                    "Na razie pusto: lista zmian zacznie się od pierwszego wydania."))
                changelog.forEachIndexed { i, r ->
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

fun openUrl(ctx: Context, url: String) {
    runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

// --------------------------------------------------------------------------------------- whole screen

/** The standard settings screen: the app's own settings first, then appearance, language and about. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(appName: String, changelog: List<Release>, onBack: () -> Unit, appSettings: @Composable ColumnScope.() -> Unit = {}) {
    var permissions by rememberSaveable { mutableStateOf(false) }
    val back = { if (permissions) permissions = false else onBack() }
    BackHandler(onBack = back)
    Scaffold(topBar = {
        TopAppBar(
            title = { Text(if (permissions) tr("Permissions", "Uprawnienia") else tr("Settings", "Ustawienia")) },
            navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, tr("Back", "Wstecz")) } },
        )
    }) { pad ->
        Column(Modifier.padding(pad).fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            if (permissions) PermissionsPage() else {
                appSettings()
                SettingsSection(tr("Permissions", "Uprawnienia")) {
                    val ctx = LocalContext.current
                    val missing = remember { permissionRows(ctx).count { (it.runtime || it.settings != null) && !it.granted } }
                    ActionSetting(tr("Permissions", "Uprawnienia"),
                        if (missing == 0) tr("Everything this app needs is allowed", "Wszystko, czego potrzebuje aplikacja, jest dozwolone")
                        else tr("$missing not allowed yet", "$missing jeszcze niedozwolone")) { permissions = true }
                }
                AppearanceSettings()
                LanguageSettings()
                AboutSettings(appName, changelog)
            }
        }
    }
}
