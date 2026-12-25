package ru.traindriver.routes

import android.os.Bundle
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity

/** Раздел 14 "Данные для ЭММ" — для электронного маршрута машиниста. Состав ещё не задан. */
class RouteEmmActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_emm)
        findViewById<Button>(R.id.rxDoneButton).setOnClickListener { finish() }
    }
}
