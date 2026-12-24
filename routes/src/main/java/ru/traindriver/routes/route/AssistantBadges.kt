package ru.traindriver.routes.route

import android.content.Context

/** Табельный номер, вписанный для помощника, подставляется при следующем его выборе. */
object AssistantBadges {
    private fun prefs(context: Context) = context.getSharedPreferences("assistant_badges", Context.MODE_PRIVATE)

    fun find(context: Context, name: String): String = prefs(context).getString(name, "") ?: ""

    fun remember(context: Context, name: String, badge: String) {
        if (name.isNotBlank() && badge.isNotBlank()) prefs(context).edit().putString(name, badge).apply()
    }
}
