package ru.traindriver.routes

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import ru.traindriver.routes.route.MonthNorm
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.URL
import javax.net.ssl.SSLException
import kotlin.concurrent.thread

/** Норма часов из интернета: производственный календарь с xmlcalendar.ru. Загруженное хранится в
 *  телефоне, поэтому дальше интернет не нужен. */
object NormLoader {
    private const val PREFS = "month_norm"
    private const val CHECKED = "checked "
    private const val ATTEMPTS = 4
    private const val PAUSE_MS = 1_000L
    private const val CHECK_EVERY_MS = 30L * 24 * 60 * 60 * 1000

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Вернуть загруженное раньше; вызывается при запуске. */
    fun restore(context: Context) {
        MonthNorm.loaded = prefs(context).all.mapNotNull { (key, value) ->
            val year = key.toIntOrNull() ?: return@mapNotNull null
            JSONArray(value as String).let { array -> year to List(array.length()) { array.getInt(it) } }
        }.toMap()
    }

    /** Нормы на год нет или её давно не сверяли. */
    fun isStale(context: Context, year: Int): Boolean =
        MonthNorm.minutes("$year-01") == null || System.currentTimeMillis() - prefs(context).getLong(CHECKED + year, 0) > CHECK_EVERY_MS

    /** [done] вызывается в главном потоке; null — загружено, иначе причина. */
    fun load(context: Context, year: Int, done: (String?) -> Unit) {
        val app = context.applicationContext
        thread {
            val result = runCatching { MonthNorm.parse(downloadPatiently(year), year) ?: throw IOException("календаря на $year год там пока нет") }
            Handler(Looper.getMainLooper()).post {
                result.onSuccess { hours ->
                    prefs(app).edit().putString("$year", JSONArray(hours).toString()).putLong(CHECKED + year, System.currentTimeMillis()).apply()
                    MonthNorm.loaded += year to hours
                }
                done(result.exceptionOrNull()?.let { if (it.javaClass == IOException::class.java) it.message else "нет связи с сайтом, проверьте интернет и повторите" })
            }
        }
    }

    /** Сайт иногда обрывает связь, со второго-третьего раза отвечает. */
    private fun downloadPatiently(year: Int): String {
        repeat(ATTEMPTS - 1) {
            try {
                return download(year)
            } catch (e: SocketException) {
                Thread.sleep(PAUSE_MS)
            } catch (e: SSLException) {
                Thread.sleep(PAUSE_MS)
            }
        }
        return download(year)
    }

    private fun download(year: Int): String {
        val connection = URL("https://xmlcalendar.ru/data/ru/$year/calendar.json").openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        try {
            if (connection.responseCode == HttpURLConnection.HTTP_NOT_FOUND) throw IOException("календаря на $year год там пока нет")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("сайт ответил ${connection.responseCode}")
            return connection.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            connection.disconnect()
        }
    }
}
