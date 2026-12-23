package ru.traindriver.routes.route

import android.content.Context

/** ФИО/табельный/колонна машиниста — одни и те же для всех поездок (в настоящем файле это
 *  вписано один раз в саму формулу распечатки), поэтому хранятся отдельно от RouteEntry и не
 *  вводятся заново на каждой поездке — см. RouteEntry.printoutHeader(). */
object DriverSettings {
    private const val PREFS = "driver_settings"
    private const val KEY_NAME = "name"
    private const val KEY_BADGE = "badge"
    private const val KEY_COLUMN = "column"

    fun load(context: Context): Triple<String, String, String> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return Triple(
            prefs.getString(KEY_NAME, "") ?: "",
            prefs.getString(KEY_BADGE, "") ?: "",
            prefs.getString(KEY_COLUMN, "") ?: ""
        )
    }

    fun save(context: Context, name: String, badge: String, column: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(KEY_NAME, name)
            .putString(KEY_BADGE, badge)
            .putString(KEY_COLUMN, column)
            .apply()
    }
}
