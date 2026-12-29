package dev.kalane.maganghub

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Bundle
import android.view.View

/** Appearance preferences are deliberately separate from account state and authorization. */
object AppTheme {
    private var app: Context? = null
    internal fun initialize(context: Context) { app = context.applicationContext ?: context }
    private fun normalized(value: String?) = value?.takeIf { it in listOf("system", "light", "dark") } ?: "system"

    @JvmStatic fun mode(context: Context): String = normalized(context.getSharedPreferences("appearance", Context.MODE_PRIVATE).all["mode"] as? String)
    @JvmStatic fun setMode(context: Context, value: String): Boolean {
        initialize(context)
        return context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("mode", normalized(value)).commit()
    }

    private fun normalizedStyle(value: String?) = value?.takeIf { it in listOf("classic", "mono") } ?: "classic"
    /** "classic" (brand gradients) or "mono" (monochrome, brand blue only for the main action). */
    @JvmStatic fun style(context: Context): String = normalizedStyle(context.getSharedPreferences("appearance", Context.MODE_PRIVATE).all["style"] as? String)
    @JvmStatic fun setStyle(context: Context, value: String): Boolean {
        initialize(context)
        val saved = context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().putString("style", normalizedStyle(value)).commit()
        if (saved) StatusWidget.refresh(context)
        return saved
    }
    internal val mono: Boolean get() = app?.let { style(it) == "mono" } ?: false

    internal fun night(context: Context): Int = when (mode(context)) {
        "dark" -> Configuration.UI_MODE_NIGHT_YES
        "light" -> Configuration.UI_MODE_NIGHT_NO
        else -> {
            // Read the system, never the Activity's explicitly overridden configuration.
            val system = Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            if (system == Configuration.UI_MODE_NIGHT_YES || system == Configuration.UI_MODE_NIGHT_NO) system
            else if (((app ?: context.applicationContext).resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES) Configuration.UI_MODE_NIGHT_YES
            else Configuration.UI_MODE_NIGHT_NO
        }
    }
    internal val dark: Boolean get() = app?.let { night(it) == Configuration.UI_MODE_NIGHT_YES }
        ?: ((Resources.getSystem().configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES)
}

class MagangApplication : Application() {
    // Held as a field: SharedPreferences keeps listeners weakly.
    private val widgetSync = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> StatusWidget.refresh(this) }
    override fun onCreate() {
        super.onCreate(); AppTheme.initialize(this)
        // Any status, clock or session write in this process refreshes the home-screen widget.
        getSharedPreferences(APP_STATE_PREFERENCES, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(widgetSync)
        getSharedPreferences(AutoSubmitStore.PREFS, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(widgetSync)
    }
}

/** Only the night mask is overridden; locale, font scale, density and other settings survive. */
open class ThemedActivity : Activity() {
    private var renderedNight = Configuration.UI_MODE_NIGHT_UNDEFINED
    private var renderedStyle = "classic"
    protected var themeRecreationPending = false
        private set
    protected open val allowThemeRecreation: Boolean get() = true

    override fun attachBaseContext(base: Context) {
        val configuration = Configuration().apply { fontScale = 0f; uiMode = AppTheme.night(base) }
        super.attachBaseContext(base.createConfigurationContext(configuration))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        renderedNight = AppTheme.night(this)
        renderedStyle = AppTheme.style(this)
        val night = renderedNight == Configuration.UI_MODE_NIGHT_YES
        setTheme(if (renderedStyle == "mono") { if (night) R.style.MonoDarkTheme else R.style.MonoTheme } else if (night) R.style.DarkTheme else R.style.AppTheme)
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = window.decorView.systemUiVisibility.let { flags ->
            val lightFlags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            if (renderedNight == Configuration.UI_MODE_NIGHT_YES) flags and lightFlags.inv() else flags or lightFlags
        }
        @Suppress("DEPRECATION")
        window.statusBarColor = NativeUi.PAGE
        @Suppress("DEPRECATION")
        window.navigationBarColor = NativeUi.PAGE_END
    }

    override fun onResume() { super.onResume(); refreshTheme() }

    /** Returns true while this instance is being replaced; callers must skip reload work. */
    fun refreshTheme(): Boolean {
        if (!themeRecreationPending && allowThemeRecreation && !isFinishing && !isDestroyed && (AppTheme.night(this) != renderedNight || AppTheme.style(this) != renderedStyle)) {
            themeRecreationPending = true
            recreate()
        }
        return themeRecreationPending
    }
}
