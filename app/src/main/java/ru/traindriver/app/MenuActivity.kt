package ru.traindriver.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * Главное меню программы (ТЗ раздел 12) — первый экран при запуске приложения (см.
 * doc-комментарий в activity_menu.xml и AndroidManifest.xml — именно этот Activity теперь
 * LAUNCHER, а не MainActivity). Раздел "Ведение поезда" открывает то, что раньше было всем
 * приложением (MainActivity и всё, что с ним связано) — остальные пункты пока заглушки на
 * будущие разделы программы, см. doc-комментарий в activity_menu.xml.
 * "База данных" отсюда убрана — она теперь только в "Меню" из главного экрана раздела
 * "Ведение поезда" (AppMenuActivity, машинист: "я же специально перенёс туда").
 */
class MenuActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_menu)
        hideSystemUi()

        findViewById<Button>(R.id.menuTrainDrivingButton).setOnClickListener {
            startActivity(Intent(this, MainActivity::class.java))
        }
        findViewById<Button>(R.id.menuNewRouteButton).setOnClickListener {
            startActivity(Intent(this, RouteEntryActivity::class.java))
        }
        findViewById<Button>(R.id.menuRoutesButton).setOnClickListener {
            startActivity(Intent(this, RoutesActivity::class.java))
        }
        findViewById<Button>(R.id.menuShoesButton).setOnClickListener { showComingSoon() }
        findViewById<Button>(R.id.menuFuelButton).setOnClickListener { showComingSoon() }
        findViewById<Button>(R.id.menuTroubleshootingButton).setOnClickListener { showComingSoon() }
    }

    private fun showComingSoon() {
        Toast.makeText(this, "Этот раздел пока в разработке", Toast.LENGTH_SHORT).show()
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
