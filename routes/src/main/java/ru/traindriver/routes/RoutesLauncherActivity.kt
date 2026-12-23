package ru.traindriver.routes

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity

/**
 * Стартовый экран приложения "Маршруты" — машинист попросил разделить его с "Ведением поезда"
 * (GPS/профиль/сигналы) на два отдельных приложения (свой ярлык на экране у каждого), вместо
 * общего хаба на все разделы программы. Тут только две кнопки — "Новый маршрут" и "Маршруты"
 * (были рядом в общем хабе, см. старые коммиты про "по две кнопки в одной строчке" — здесь та
 * же пара, просто теперь это весь стартовый экран, а не часть большего меню).
 */
class RoutesLauncherActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_routes_launcher)
        hideSystemUi()

        findViewById<Button>(R.id.rlNewRouteButton).setOnClickListener {
            startActivity(Intent(this, RouteEntryActivity::class.java))
        }
        findViewById<Button>(R.id.rlRoutesButton).setOnClickListener {
            startActivity(Intent(this, RoutesActivity::class.java))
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
