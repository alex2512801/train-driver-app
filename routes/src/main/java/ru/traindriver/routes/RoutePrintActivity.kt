package ru.traindriver.routes

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.print.PrintAttributes
import android.print.PrintManager
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.webkit.WebView
import android.webkit.WebViewClient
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

    private var saveDriver: (() -> Unit)? = null

    /** Держим ссылку, пока идёт печать, иначе WebView может собрать сборщик мусора. */
    private var printWebView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_route_print)

        val draft = RouteDraftStore.currentOrRestore(this) ?: run { finish(); return }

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

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refreshPrintout()
        }
        for (input in listOf(nameInput, badgeInput, columnInput)) input.addTextChangedListener(watcher)

        findViewById<Button>(R.id.printCopyButton).setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Маршрутный лист", fullText()))
            Toast.makeText(this, "Скопировано", Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.printPaperButton).setOnClickListener { printToPaper() }
        findViewById<Button>(R.id.printDoneButton).setOnClickListener { finish() }
        saveDriver = {
            DriverSettings.save(this, nameInput.text.toString(), badgeInput.text.toString(), columnInput.text.toString())
        }
    }

    override fun onPause() {
        super.onPause()
        saveDriver?.invoke()
    }

    private fun fullText(): String =
        findViewById<TextView>(R.id.printHeaderText).text.toString() +
            "\n\n" + findViewById<TextView>(R.id.printStopsText).text.toString()

    /** Системное окно печати Android: принтер или «Сохранить как PDF». */
    private fun printToPaper() {
        val web = WebView(this)
        printWebView = web
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                val manager = getSystemService(Context.PRINT_SERVICE) as PrintManager
                val name = "Маршрутный лист"
                manager.print(name, view.createPrintDocumentAdapter(name), PrintAttributes.Builder().build())
            }
        }
        val html = "<pre style=\"white-space:pre-wrap;font-size:12pt\">${TextUtils.htmlEncode(fullText())}</pre>"
        web.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }
}
