package ru.traindriver.routes

import android.os.Bundle
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.route.EmmReport
import ru.traindriver.routes.route.RouteDraftStore

/** Раздел 14 "Данные для ЭММ": отсюда поездку переписывают в электронный маршрут на компьютере. */
class RouteEmmActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_emm)
        val draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }
        // Пока переписывают на компьютер, экран не должен гаснуть.
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val container = findViewById<LinearLayout>(R.id.rxContainer)
        for (section in EmmReport.sections(draft)) container.addSection(section)
        findViewById<Button>(R.id.rxDoneButton).setOnClickListener { finish() }
    }
}
