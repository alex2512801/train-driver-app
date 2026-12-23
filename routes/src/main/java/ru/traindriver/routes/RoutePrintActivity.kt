package ru.traindriver.routes

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.routes.route.DriverSettings
import ru.traindriver.routes.route.RouteDraftStore

/**
 * Вкладка "Распечатка" — см. doc-комментарий в activity_route_print.xml и
 * RouteEntry.printoutHeader()/stopsLog(). Только читает черновик (кроме трёх полей "данные
 * машиниста", которые хранятся отдельно, см. DriverSettings) — свободный текст, системная
 * клавиатура (как и все свободнотекстовые поля в приложении), клавиатуры-цифровой панели
 * здесь нет вообще.
 */
class RoutePrintActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_print)

        val draft = RouteDraftStore.draft ?: run { finish(); return }

        val nameInput = findViewById<EditText>(R.id.printDriverNameInput)
        val badgeInput = findViewById<EditText>(R.id.printDriverBadgeInput)
        val columnInput = findViewById<EditText>(R.id.printDriverColumnInput)
        val (savedName, savedBadge, savedColumn) = DriverSettings.load(this)
        nameInput.setText(savedName)
        badgeInput.setText(savedBadge)
        columnInput.setText(savedColumn)

        fun refreshPrintout() {
            findViewById<TextView>(R.id.printHeaderText).text = draft.printoutHeader(
                nameInput.text.toString(), badgeInput.text.toString(), columnInput.text.toString()
            )
            findViewById<TextView>(R.id.printStopsText).text = draft.stopsLog()
        }
        refreshPrintout()

        findViewById<Button>(R.id.printCopyButton).setOnClickListener {
            val fullText = findViewById<TextView>(R.id.printHeaderText).text.toString() +
                "\n\n" + findViewById<TextView>(R.id.printStopsText).text.toString()
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Маршрутный лист", fullText))
            Toast.makeText(this, "Скопировано", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.printDoneButton).setOnClickListener {
            DriverSettings.save(this, nameInput.text.toString(), badgeInput.text.toString(), columnInput.text.toString())
            refreshPrintout()
            finish()
        }
    }
}
