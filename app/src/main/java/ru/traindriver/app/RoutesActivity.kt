package ru.traindriver.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import java.text.SimpleDateFormat
import java.util.Locale
import ru.traindriver.app.route.RoutesStore

/**
 * "Маршруты" — пункт главного меню (MenuActivity). Машинист: "новый маршрут, ниже уже
 * которые есть маршруты, чтобы там прописывались" — кнопка создания новой записи сверху,
 * список уже заполненных маршрутов ниже, нажатие на запись открывает её же на редактирование
 * (RouteEntryActivity). См. doc-комментарий в RouteEntry.kt про сами поля записи.
 */
class RoutesActivity : AppCompatActivity() {

    private val dateFormat = SimpleDateFormat("dd.MM.yyyy", Locale("ru"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_routes)
        hideSystemUi()

        findViewById<Button>(R.id.routesNewButton).setOnClickListener {
            startActivity(Intent(this, RouteEntryActivity::class.java))
        }
        findViewById<Button>(R.id.routesCloseButton).setOnClickListener { finish() }
    }

    override fun onResume() {
        super.onResume()
        refreshList()
    }

    private fun refreshList() {
        val container = findViewById<LinearLayout>(R.id.routesListContainer)
        container.removeAllViews()
        val routes = RoutesStore.loadAll(this)
        findViewById<TextView>(R.id.routesEmptyText).visibility =
            if (routes.isEmpty()) View.VISIBLE else View.GONE

        for (route in routes) {
            val row = TextView(this).apply {
                text = "${dateFormat.format(route.dateMillis)} — ${route.summary()}"
                setTextColor(0xFFFFFFFF.toInt())
                typeface = android.graphics.Typeface.MONOSPACE
                textSize = 15f
                setPadding(12, 14, 12, 14)
                setBackgroundResource(R.drawable.bg_header_toggle)
                setOnClickListener {
                    val intent = Intent(this@RoutesActivity, RouteEntryActivity::class.java)
                    intent.putExtra(RouteEntryActivity.EXTRA_ROUTE_ID, route.id)
                    startActivity(intent)
                }
            }
            val params = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            params.bottomMargin = 10
            container.addView(row, params)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
    }
}
