package ru.traindriver.routes

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.route.RouteDraftStore
import kotlin.concurrent.thread

/**
 * Стартовый экран приложения "Маршруты" — машинист попросил разделить его с "Ведением поезда"
 * (GPS/профиль/сигналы) на два отдельных приложения (свой ярлык на экране у каждого), вместо
 * общего хаба на все разделы программы. Главные кнопки — "Новый маршрут" и "Маршруты"
 * (были рядом в общем хабе, см. старые коммиты про "по две кнопки в одной строчке" — здесь та
 * же пара); под ними "База данных" с нормами электроэнергии.
 */
class RoutesLauncherActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_routes_launcher)
        hideSystemUi()

        val context = applicationContext
        thread {
            runCatching { DocumentFiles.deleteUnused(context) }
            runCatching { VoiceModel.installBuiltIn(context) }
        }

        findViewById<Button>(R.id.rlNewRouteButton).setOnClickListener { openNewRoute() }
        findViewById<Button>(R.id.rlRoutesButton).setOnClickListener {
            startActivity(Intent(this, RoutesActivity::class.java))
        }
        findViewById<Button>(R.id.rlDatabaseButton).setOnClickListener { startActivity(Intent(this, DatabaseActivity::class.java)) }
        findViewById<Button>(R.id.rlSearchButton).setOnClickListener { startActivity(Intent(this, RouteSearchActivity::class.java)) }
        val light = AppTheme.isLight(this)
        findViewById<Button>(R.id.rlThemeButton).apply {
            text = if (light) "☾  Тёмная тема" else "☀  Светлая тема"
            setOnClickListener { AppTheme.set(applicationContext, !light) }
        }
    }

    override fun onResume() {
        super.onResume()
        RestAlarm.update(this)
    }

    private fun openNewRoute() {
        val intent = Intent(this, RouteEntryActivity::class.java)
        val pending = RouteDraftStore.pending(this)
        if (pending == null) {
            startActivity(intent)
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Есть незаконченный маршрут")
            .setMessage(pending.summary() + "\n\nЕсли начать новый, этот сохранится в списке «Маршруты».")
            .setPositiveButton("Продолжить") { _, _ ->
                startActivity(intent.putExtra(RouteEntryActivity.EXTRA_RESUME_DRAFT, true))
            }
            .setNegativeButton("Начать новый") { _, _ -> startActivity(intent) }
            .show()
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
