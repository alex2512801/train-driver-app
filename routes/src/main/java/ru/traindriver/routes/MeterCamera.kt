package ru.traindriver.routes

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import ru.traindriver.routes.route.MeterScreen
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sin

/** Снять дисплей электровоза или взять готовый снимок и прочитать с него показания. Распознаватель
 *  лежит внутри программы: интернет не нужен, снимок никуда не отправляется. Создавать вместе с экраном. */
class MeterCamera(private val activity: AppCompatActivity, private val onRead: (MeterScreen.Readings, Bitmap) -> Unit) {

    private val camera = activity.registerForActivityResult(ActivityResultContracts.TakePicture()) { if (photo().length() > 0) read() }
    private val picker = activity.registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> if (uri != null) read(uri) }

    private fun photo() = DocumentFiles.file(activity, PHOTO)

    fun start() {
        AlertDialog.Builder(activity).setTitle("Показания при сдаче")
            .setItems(arrayOf("Снять дисплей", "Выбрать готовое фото")) { _, which ->
                photo().parentFile?.mkdirs()
                photo().delete()
                try {
                    if (which == 0) camera.launch(DocumentFiles.uri(activity, PHOTO)) else picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } catch (e: ActivityNotFoundException) {
                    message("На телефоне нет подходящей программы для снимков.")
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun read(uri: Uri? = null) {
        val progress = AlertDialog.Builder(activity).setMessage("Читаю показания…").setCancelable(false).show()
        thread {
            val result = runCatching {
                if (uri != null) requireNotNull(activity.contentResolver.openInputStream(uri)) { "фото не открылось" }.use { input -> photo().outputStream().use { input.copyTo(it) } }
                recognize(activity.applicationContext, requireNotNull(DocumentFiles.upright(photo(), MAX_SIDE)) { "фото не открылось" })
            }
            photo().delete()
            activity.runOnUiThread {
                if (activity.isDestroyed) return@runOnUiThread
                progress.dismiss()
                result.onSuccess { found ->
                    if (found == null) message("Показаний на фото не нашёл. Снимите ближе и ровнее, чтобы были видны все счётчики — и расход, и рекуперация.")
                    else onRead(found.first, found.second)
                }.onFailure { message("Фото не прочиталось: ${it.message ?: it}.") }
            }
        }
    }

    private fun message(text: String) {
        AlertDialog.Builder(activity).setMessage(text).setPositiveButton("Понятно", null).show()
    }

    companion object {
        private const val PHOTO = "meters.jpg"
        private const val MAX_SIDE = 3200
        private const val MAX_TILT = 30f
        private const val MIN_LINE = 5

        /** Показания и та часть снимка, где они стоят. Снимок бывает записан боком, тогда поворачиваем. */
        fun recognize(@Suppress("UNUSED_PARAMETER") context: Context, image: Bitmap): Pair<MeterScreen.Readings, Bitmap>? {
            val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            try {
                var best: Pair<MeterScreen.Readings, Bitmap>? = null
                for (degrees in listOf(0f, 90f, 270f)) {
                    val turned = if (degrees == 0f) image else Bitmap.createBitmap(image, 0, 0, image.width, image.height, Matrix().apply { postRotate(degrees) }, true)
                    val text = Tasks.await(recognizer.process(InputImage.fromBitmap(turned, 0)))
                    val found = text.textBlocks.flatMap { it.lines }
                    val angle = tilt(found)
                    // Текст лежит боком или вверх ногами: строки и столбцы перепутались бы.
                    if (abs(angle) > MAX_TILT) continue
                    val level = Matrix().apply { setRotate(-angle, turned.width / 2f, turned.height / 2f) }
                    val lines = found.map { line ->
                        line.elements.mapNotNull { word ->
                            word.boundingBox?.let { box ->
                                val center = floatArrayOf(box.exactCenterX(), box.exactCenterY()).also { level.mapPoints(it) }
                                MeterScreen.Word(word.text, center[0] - box.width() / 2f, center[1], center[0] + box.width() / 2f)
                            }
                        }
                    }
                    val readings = MeterScreen.read(lines) ?: continue
                    // На наклонном снимке строка у краёв стоит выше и ниже, чем в середине.
                    val slack = (turned.width / 2 * abs(sin(Math.toRadians(angle.toDouble())))).toInt()
                    val top = (readings.top.toInt() - slack).coerceIn(0, turned.height - 1)
                    val bottom = (readings.bottom.toInt() + slack).coerceIn(top + 1, turned.height)
                    best = readings to Bitmap.createBitmap(turned, 0, top, turned.width, bottom - top)
                    break
                }
                return best
            } finally {
                recognizer.close()
            }
        }

        /** Наклон строк в градусах — по большинству, короткие слова не в счёт. */
        private fun tilt(lines: List<Text.Line>): Float {
            val angles = lines.filter { it.text.length >= MIN_LINE }.mapNotNull { line ->
                line.cornerPoints?.let { Math.toDegrees(atan2((it[1].y - it[0].y).toDouble(), (it[1].x - it[0].x).toDouble())).toFloat() }
            }.sorted()
            return angles.getOrNull(angles.size / 2) ?: 0f
        }
    }
}
