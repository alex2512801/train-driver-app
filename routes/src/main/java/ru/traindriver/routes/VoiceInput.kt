package ru.traindriver.routes

import android.Manifest
import android.content.pm.PackageManager
import android.view.WindowManager
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import org.json.JSONArray
import org.json.JSONObject
import org.vosk.Model
import org.vosk.Recognizer
import org.vosk.android.RecognitionListener
import org.vosk.android.SpeechService
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.concurrent.thread

/** Диктовка без интернета и без сервисов Google (см. [VoiceModel]). Создавать вместе с экраном. */
class VoiceInput(private val activity: AppCompatActivity) {

    /** [isComplete] — всё нужное уже сказано, можно закончить, не дожидаясь кнопки. */
    private class Request(
        val title: String, val hint: String, val isComplete: (String) -> Boolean, val words: List<String>?, val show: (String) -> String, val onText: (String) -> Unit
    )

    private var request: Request? = null
    private var service: SpeechService? = null

    private val permission = activity.registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) prepare() else message("Без доступа к микрофону диктовать нельзя. Разрешить его можно в настройках телефона: Приложения → Маршруты → Разрешения.")
    }

    /** [words] — слушать только эти слова, null — любые; [show] — как показывать уже услышанное. */
    fun listen(
        title: String, hint: String, isComplete: (String) -> Boolean = { false }, words: List<String>? = null, show: (String) -> String = { it }, onText: (String) -> Unit
    ) {
        request = Request(title, hint, isComplete, words, show, onText)
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) prepare()
        else permission.launch(Manifest.permission.RECORD_AUDIO)
    }

    /** Вызвать, когда экран уходит: микрофон не должен оставаться включённым. */
    fun stop() {
        service?.shutdown()
        service = null
    }

    private fun prepare() {
        val ready = VoiceModel.isReady(activity)
        if (!ready && !VoiceModel.isBuiltIn(activity)) {
            offerDownload()
            return
        }
        val wait = AlertDialog.Builder(activity).setMessage(if (ready) "Включаю диктовку…" else "Готовлю словарь, это один раз…").setCancelable(false).show()
        val context = activity.applicationContext
        inBackground({
            VoiceModel.installBuiltIn(context)
            VoiceModel.open(context)
        }) { result ->
            wait.dismiss()
            // Пока словарь открывался, программу свернули: микрофон не включаем.
            if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@inBackground
            result.onSuccess { start(it) }.onFailure { message("Диктовка не включилась: ${it.message ?: it}") }
        }
    }

    private fun offerDownload() {
        AlertDialog.Builder(activity).setTitle("Диктовка без интернета")
            .setMessage("Один раз нужно скачать русский словарь, ${VoiceModel.SIZE_MB} МБ, лучше через Wi-Fi. Это бесплатно, потом интернет для диктовки не нужен.")
            .setPositiveButton("Скачать") { _, _ -> download() }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun download() {
        var cancelled = false
        val dialog = AlertDialog.Builder(activity).setTitle("Скачиваю словарь").setMessage("0 %").setCancelable(false)
            .setNegativeButton("Отмена") { _, _ -> cancelled = true }.show()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val context = activity.applicationContext
        inBackground({
            VoiceModel.download(context) { percent ->
                activity.runOnUiThread { dialog.setMessage(if (percent < 100) "$percent %" else "Распаковываю…") }
                !cancelled
            }
        }) { result ->
            dialog.dismiss()
            if (cancelled) return@inBackground
            result.onSuccess { prepare() }.onFailure { message("Словарь не скачался: ${if (it is SocketException || it is SocketTimeoutException || it is UnknownHostException) "сайт со словарём не отвечает. Попробуйте другую сеть: мобильный интернет вместо Wi-Fi или наоборот" else it.message ?: "$it"}.") }
        }
    }

    private fun start(model: Model) {
        val request = request ?: return
        val said = mutableListOf<String>()
        var finished = false
        val dialog = AlertDialog.Builder(activity).setTitle(request.title).setMessage(request.hint).setCancelable(false)
            .setPositiveButton("Готово", null).setNegativeButton("Отмена") { _, _ -> stop() }.setNeutralButton("Заново", null).create()
        fun text(partial: String = "") = (said + partial.replace(UNKNOWN, "")).filter { it.isNotBlank() }.joinToString(" ")
        fun add(hypothesis: String) = said.add(JSONObject(hypothesis).optString("text").replace(UNKNOWN, "").trim())
        fun finish() {
            if (finished) return
            finished = true
            stop()
            dialog.dismiss()
            if (text().isNotEmpty()) request.onText(text())
        }
        val listener = object : RecognitionListener {
            override fun onPartialResult(hypothesis: String) {
                text(JSONObject(hypothesis).optString("partial")).takeIf { it.isNotEmpty() }?.let { dialog.setMessage(request.show(it).ifEmpty { request.hint }) }
            }

            override fun onResult(hypothesis: String) {
                add(hypothesis)
                if (request.isComplete(text())) finish()
            }

            override fun onFinalResult(hypothesis: String) {
                add(hypothesis)
                finish()
            }

            override fun onError(exception: Exception) {
                finished = true
                stop()
                dialog.dismiss()
                message("Диктовка прервалась: ${exception.message ?: exception}")
            }

            override fun onTimeout() = finish()
        }
        try {
            val recognizer = if (request.words == null) Recognizer(model, SAMPLE_RATE)
            else Recognizer(model, SAMPLE_RATE, JSONArray(request.words + UNKNOWN).toString())
            service = SpeechService(recognizer, SAMPLE_RATE).also { it.startListening(listener) }
        } catch (e: Exception) {
            message("Микрофон не включился: ${e.message ?: e}")
            return
        }
        dialog.show()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        dialog.findViewById<TextView>(android.R.id.message)?.textSize = TEXT_SP
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            said.clear()
            service?.reset()
            dialog.setMessage(request.hint)
        }
        // Последние слова ещё разбираются: после остановки придёт onFinalResult.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { if (service?.stop() != true) finish() }
    }

    private fun <T> inBackground(work: () -> T, done: (Result<T>) -> Unit) {
        thread {
            val result = runCatching(work)
            activity.runOnUiThread { if (!activity.isFinishing && !activity.isDestroyed) done(result) }
        }
    }

    private fun message(text: String) {
        AlertDialog.Builder(activity).setMessage(text).setPositiveButton("Понятно", null).show()
    }

    private companion object {
        const val SAMPLE_RATE = 16_000f
        const val TEXT_SP = 20f
        /** Так распознаватель обозначает слово не из списка. */
        const val UNKNOWN = "[unk]"
    }
}
