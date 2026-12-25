package ru.traindriver.routes

import android.app.ActivityManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RouteDraftStore
import ru.traindriver.routes.route.RoutesStore
import kotlin.concurrent.thread

/** "Поделиться" → "Маршруты" из CamScanner или галереи. Если раздел документов открыт, снимки сразу
 *  уходят туда, иначе сначала выбирают маршрут. */
class ShareActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uris = when (intent.action) {
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
            else -> emptyList()
        }
        val progress = AlertDialog.Builder(this).setMessage("Принимаю снимки…").setCancelable(false).show()
        thread {
            val results = uris.take(DocumentFiles.MAX_COUNT).map { runCatching { DocumentFiles.add(this, it) } }
            runOnUiThread {
                if (isDestroyed) return@runOnUiThread
                progress.dismiss()
                val names = results.mapNotNull { it.getOrNull() }
                val problems = results.mapNotNull { it.exceptionOrNull() }.map { "Файл не принят: ${it.message ?: it}." } +
                    if (uris.size > DocumentFiles.MAX_COUNT) listOf("Принято только ${DocumentFiles.MAX_COUNT} файлов: больше в документ не вложить.") else emptyList()
                if (names.isEmpty()) problem(problems.firstOrNull() ?: "Файлов нет.") { finish() }
                else if (problems.isEmpty()) accept(names)
                else problem(problems.distinct().joinToString("\n")) { accept(names) }
            }
        }
    }

    private fun problem(text: String, then: () -> Unit) {
        AlertDialog.Builder(this).setMessage(text).setCancelable(false).setPositiveButton("Понятно") { _, _ -> then() }.show()
    }

    private fun accept(names: List<String>) {
        val documents = getSystemService(ActivityManager::class.java).appTasks
            .firstOrNull { it.taskInfo?.topActivity?.className == RouteDocumentsActivity::class.java.name }
        if (documents != null && RouteDocumentsActivity.isOpen) {
            SharedFiles.add(names)
            documents.moveToFront()
            finish()
        } else chooseRoute(names)
    }

    private fun chooseRoute(names: List<String>) {
        val unfinished = RouteDraftStore.currentOrRestore(this)
        val recent = RoutesStore.loadAll(this).filter { it.id != unfinished?.id }.take(RECENT)
        val format = MoscowTime.format("dd.MM.yyyy")
        val titles = listOfNotNull(unfinished?.let { "Открытый сейчас: ${format.format(it.dateMillis)}, ${it.summary()}" }) +
            recent.map { "${format.format(it.dateMillis)}, ${it.summary()}" } + "Новый маршрут"
        AlertDialog.Builder(this).setTitle("К какому маршруту приложить")
            .setItems(titles.toTypedArray()) { _, which ->
                val index = which - if (unfinished == null) 0 else 1
                val entry = Intent(this, RouteEntryActivity::class.java).putExtra(RouteEntryActivity.EXTRA_OPEN_DOCUMENTS, true)
                if (index < 0) entry.putExtra(RouteEntryActivity.EXTRA_RESUME_DRAFT, true)
                else recent.getOrNull(index)?.let { entry.putExtra(RouteEntryActivity.EXTRA_ROUTE_ID, it.id) }
                SharedFiles.add(names)
                // Незаконченный маршрут уже лежит в черновике на диске, поэтому открытые экраны можно закрыть.
                val home = Intent(this, RoutesLauncherActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                startActivities(arrayOf(home, entry))
                finish()
            }
            .setNegativeButton("Отмена", null)
            .setOnCancelListener { finish() }
            .show()
            .getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener { finish() }
    }

    private companion object {
        const val RECENT = 8
    }
}
