package org.sysreplace.common

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Settings shared by every System Replacements app (theme, colors) plus each app's own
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
    /**
     * [base] in English, the apps' only language: dates and day names come out in English too, while the phone's
     * region still decides things like the date order.
     */
    fun localized(base: Context): Context {
        init(base)
        val region = base.resources.configuration.locales[0].country
        val locale = Locale.Builder().setLanguage("en").setRegion(region.takeIf { it.length == 2 } ?: "").build()
        Locale.setDefault(locale)
        val config = Configuration(base.resources.configuration).apply { setLocale(locale) }
        return base.createConfigurationContext(config)
    }
}

/** Base activity for the apps: English, drawn behind the system bars. */
open class SRActivity : ComponentActivity() {
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(SRSettings.localized(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
    }
}
