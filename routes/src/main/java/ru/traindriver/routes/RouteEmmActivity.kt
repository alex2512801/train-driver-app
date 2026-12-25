package ru.traindriver.routes

import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams.MATCH_PARENT
import android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
import android.widget.TextView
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
        for (section in EmmReport.sections(draft)) {
            container.addView(text(section.title, SECTION, 14f, bold = true), margins(top = 10, bottom = 4))
            if (section.cards.isEmpty()) container.addView(text(EMPTY, MISSING, 16f))
            for (card in section.cards) container.addView(cardView(card), margins(bottom = 6))
        }
        findViewById<Button>(R.id.rxDoneButton).setOnClickListener { finish() }
    }

    private fun cardView(card: EmmReport.Card) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_header_toggle)
        setPadding(dp(10), dp(6), dp(10), dp(6))
        if (card.title.isNotEmpty()) addView(text(card.title, WHITE, 18f, bold = true))
        for (line in card.lines) addView(LinearLayout(context).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3))
            addView(text(line.label, LABEL, 15f), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            val missing = line.value.isBlank()
            addView(text(if (missing) EMPTY else line.value, if (missing) MISSING else WHITE, if (missing) 14f else 19f, bold = !missing).apply { gravity = Gravity.END },
                LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(8) })
        })
    }

    private fun text(content: String, color: Int, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = content
        setTextColor(color)
        textSize = size
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun margins(top: Int = 0, bottom: Int = 0) = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(0, dp(top), 0, dp(bottom)) }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val EMPTY = "не заполнено"
        const val WHITE = 0xFFFFFFFF.toInt()
        const val LABEL = 0xFFBBBBBB.toInt()
        const val SECTION = 0xFF5AAADC.toInt()
        const val MISSING = 0xFF8A7A50.toInt()
    }
}
