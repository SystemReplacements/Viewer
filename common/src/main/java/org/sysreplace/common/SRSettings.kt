package org.sysreplace.common

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Settings shared by every System Replacements app (theme, colors, language) plus each app's own
 * ones. Values live in SharedPreferences and in Compose state, so screens update as soon as one changes.
 */
object SRSettings {
    private var sp: SharedPreferences? = null
    private val values = mutableStateMapOf<String, Any?>()

    fun init(context: Context) {
        if (sp != null) return
        sp = context.applicationContext.getSharedPreferences("sr_settings", Context.MODE_PRIVATE).also { values.putAll(it.all) }
    }

    fun bool(key: String, default: Boolean) = values[key] as? Boolean ?: default
    fun string(key: String, default: String) = values[key] as? String ?: default

    fun set(key: String, value: Any) {
        values[key] = value
        sp?.edit()?.apply {
            when (value) {
                is Boolean -> putBoolean(key, value)
                is Int -> putInt(key, value)
                is Long -> putLong(key, value)
                else -> putString(key, value.toString())
            }
        }?.apply()
    }

    /** "system", "light" or "dark". */
    val theme get() = string("theme", "system")
    /** "system" or a language tag such as "en" or "pl". */
    val language get() = string("language", "system")

    val LANGUAGES = listOf("system" to "System default", "en" to "English", "pl" to "Polski")

    /** [base] with the chosen language applied (or unchanged when following the system). */
    fun localized(base: Context): Context {
        init(base)
        val tag = language
        if (tag == "system") return base
        val locale = Locale.forLanguageTag(tag)
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration).apply { setLocale(locale) }
        return base.createConfigurationContext(config)
    }
}

/** Base activity for the apps: applies the chosen language and draws behind the system bars. */
open class SRActivity : ComponentActivity() {
    /** Whether this app pops up the "Update available" dialog by itself. The installer app shows updates in its list instead. */
    protected open val selfUpdatePrompt = true

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(SRSettings.localized(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Updates.schedule(this)
        if (selfUpdatePrompt && SRSettings.bool("auto_updates", true)) lifecycleScope.launch { Updates.checkSelf(applicationContext) }
    }
}

/** Picks the text for the current language. Only the shared settings screen is translated so far. */
@Composable
fun tr(en: String, pl: String): String =
    if (LocalConfiguration.current.locales[0].language == "pl") pl else en
