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
import ru.traindriver.routes.route.AssistantBadges
import ru.traindriver.routes.route.ChoiceList
import ru.traindriver.routes.route.DriverSettings
import ru.traindriver.routes.route.KeypadEntryActivity
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RouteEntry

/**
 * Вкладка "Распечатка" — см. doc-комментарий в activity_route_print.xml и
 * RouteEntry.printoutHeader()/stopsLog(). Из черновика здесь меняют только помощника;
 * "данные машиниста" хранятся отдельно, см. DriverSettings.
 */
class RoutePrintActivity : KeypadEntryActivity() {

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

        val assistantBadge = findViewById<EditText>(R.id.rpAssistantBadgeInput).apply { setText(draft.assistantBadge) }
        val assistant = ChoiceButton(findViewById(R.id.rpAssistantButton), ChoiceList.ASSISTANTS, draft.assistantDriver, next = assistantBadge) {
            assistantBadge.setText(AssistantBadges.find(this, it))
        }

        fun withAssistant(entry: RouteEntry) = entry.copy(assistantDriver = assistant.value, assistantBadge = assistantBadge.text.toString())
        fun refreshPrintout() {
            findViewById<TextView>(R.id.printHeaderText).text = withAssistant(draft).printoutHeader(
                nameInput.text.toString(), badgeInput.text.toString(), columnInput.text.toString()
            )
            findViewById<TextView>(R.id.printStopsText).text = draft.stopsLog()
        }
        refreshPrintout()
        for (input in listOf(badgeInput, columnInput)) useKeypadFor(input, numbers = true)
        bindKeypad(listOf(InputSpec(assistantBadge, 8)), open = false)

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = refreshPrintout()
        }
        for (input in listOf(nameInput, badgeInput, columnInput, assistantBadge)) input.addTextChangedListener(watcher)

        bindDocument("Штамп в ленту", R.id.printHeaderText, R.id.printStampCopyButton, R.id.printStampPaperButton)
        bindDocument("Следование поезда", R.id.printStopsText, R.id.printStopsCopyButton, R.id.printStopsPaperButton)
        findViewById<Button>(R.id.printDoneButton).setOnClickListener { finish() }
        autosave {
            AssistantBadges.remember(this, assistant.value, assistantBadge.text.toString())
            withAssistant(it)
        }
        saveDriver = {
            DriverSettings.save(this, nameInput.text.toString(), badgeInput.text.toString(), columnInput.text.toString())
        }
    }

    override fun onPause() {
        super.onPause()
        saveDriver?.invoke()
    }

    /** Штамп и следование копируются и печатаются каждый сам по себе. */
    private fun bindDocument(name: String, textId: Int, copyId: Int, paperId: Int) {
        fun withText(action: (String) -> Unit) {
            val text = findViewById<TextView>(textId).text.toString()
            if (text.isBlank()) Toast.makeText(this, "$name: пока ничего не заполнено", Toast.LENGTH_SHORT).show() else action(text)
        }
        findViewById<Button>(copyId).setOnClickListener {
            withText { text ->
                val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText(name, text))
                Toast.makeText(this, "Скопировано: ${name.lowercase()}", Toast.LENGTH_SHORT).show()
            }
        }
        findViewById<Button>(paperId).setOnClickListener { withText { printToPaper(name, it) } }
    }

    /** Системное окно печати Android: принтер или «Сохранить как PDF». */
    private fun printToPaper(name: String, text: String) {
        val web = WebView(this)
        printWebView = web
        web.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView, url: String?) {
                val manager = getSystemService(Context.PRINT_SERVICE) as PrintManager
                manager.print(name, view.createPrintDocumentAdapter(name), PrintAttributes.Builder().build())
            }
        }
        val html = "<pre style=\"white-space:pre-wrap;font-size:12pt\">${TextUtils.htmlEncode(text)}</pre>"
        web.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }
}
