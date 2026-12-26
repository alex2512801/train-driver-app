package ru.traindriver.routes

import android.app.Application
import android.app.UiModeManager
import android.content.Context
import android.os.Build
import androidx.appcompat.app.AppCompatDelegate
import kotlin.concurrent.thread

/** Светлая или тёмная тема; выбирается на стартовом экране и не зависит от темы телефона. */
object AppTheme {
    private const val PREFS = "look"
    private const val LIGHT = "light"

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isLight(context: Context): Boolean = prefs(context).getBoolean(LIGHT, false)

    /** Открытые экраны перерисуются сами. */
    fun set(context: Context, light: Boolean) {
        prefs(context).edit().putBoolean(LIGHT, light).apply()
        apply(context, light)
    }

    fun apply(context: Context, light: Boolean = isLight(context)) {
        // Чтобы и заставка при запуске была в цвет, а не в цвет телефона.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) context.getSystemService(UiModeManager::class.java)
            ?.setApplicationNightMode(if (light) UiModeManager.MODE_NIGHT_NO else UiModeManager.MODE_NIGHT_YES)
        AppCompatDelegate.setDefaultNightMode(if (light) AppCompatDelegate.MODE_NIGHT_NO else AppCompatDelegate.MODE_NIGHT_YES)
    }
}

class RoutesApplication : Application() {
    /** Программу свернули: словарь диктовки занимает много памяти, при следующей диктовке откроется снова. */
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) thread { VoiceModel.close() }
    }

    override fun onCreate() {
        super.onCreate()
        AppTheme.apply(this)
        NormLoader.restore(this)
    }
}
