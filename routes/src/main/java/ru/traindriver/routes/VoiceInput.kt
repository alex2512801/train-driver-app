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
    private var dictation: Dictation? = null
    /** Окно, где видно услышанное. */
    private var window: AlertDialog? = null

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

    /** Вызвать, когда экран уходит: микрофон не должен оставаться включённым. После
     *  этого от прерванной диктовки уже ничего не придёт. */
    fun stop() {
        dictation?.cancel()
        dictation = null
        window?.dismiss()
        window = null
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
        val dialog = AlertDialog.Builder(activity).setTitle(request.title).setMessage(request.hint).setCancelable(false)
            .setPositiveButton("Готово", null).setNegativeButton("Отмена") { _, _ -> stop() }.setNeutralButton("Заново", null).create()
        fun text(partial: String = "") = (said + partial.replace(UNKNOWN, "")).filter { it.isNotBlank() }.joinToString(" ")
        fun add(hypothesis: String) = said.add(JSONObject(hypothesis).optString("text").replace(UNKNOWN, "").trim())
        fun finish() {
            stop()
            if (text().isNotEmpty()) request.onText(text())
        }
        val listener = object : Dictation.Listener {
            override fun onPartial(hypothesis: String) {
                text(JSONObject(hypothesis).optString("partial")).takeIf { it.isNotEmpty() }?.let { dialog.setMessage(request.show(it).ifEmpty { request.hint }) }
            }

            override fun onResult(hypothesis: String) {
                add(hypothesis)
                if (request.isComplete(text())) finish()
            }

            override fun onFinal(hypothesis: String) {
                add(hypothesis)
                finish()
            }

            override fun onError(exception: Exception) {
                stop()
                message("Диктовка прервалась: ${exception.message ?: exception}")
            }
        }
        stop()
        val speech = try {
            VoskSpeech(if (request.words == null) Recognizer(model, Dictation.RATE.toFloat())
            else Recognizer(model, Dictation.RATE.toFloat(), JSONArray(request.words + UNKNOWN).toString()))
        } catch (e: Exception) {
            message("Диктовка не включилась: ${e.message ?: e}")
            return
        }
        window = dialog
        dialog.show()
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        dialog.findViewById<TextView>(android.R.id.message)?.textSize = TEXT_SP
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            said.clear()
            dictation?.reset()
            dialog.setMessage(request.hint)
        }
        // Последние слова ещё разбираются: после остановки придёт onFinal.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { dictation?.finish() }
        dictation = Dictation(speech, listener).also { it.start() }
    }

    private class VoskSpeech(private val recognizer: Recognizer) : Dictation.Speech {
        override fun accept(sound: ShortArray, count: Int) = recognizer.acceptWaveForm(sound, count)
        override fun result(): String = recognizer.result
        override fun partial(): String = recognizer.partialResult
        override fun final(): String = recognizer.finalResult
        override fun reset() = recognizer.reset()
        override fun close() = recognizer.close()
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
        const val TEXT_SP = 20f
        /** Так распознаватель обозначает слово не из списка. */
        const val UNKNOWN = "[unk]"
    }
}
