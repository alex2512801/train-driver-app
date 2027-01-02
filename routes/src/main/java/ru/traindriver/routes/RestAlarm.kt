package ru.traindriver.routes

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import ru.traindriver.routes.route.MonthSummary
import ru.traindriver.routes.route.MoscowTime
import ru.traindriver.routes.route.RestReport
import ru.traindriver.routes.route.RouteDraftStore

/** Сигнал незадолго до конца отдыха 100 % в пункте оборота. Дома не подаётся. */
object RestAlarm {
    private const val CHANNEL = "rest"
    private const val NOTIFICATION = 1
    private const val DAY_MS = 24 * 3_600_000L
    /** Сколько звонить, если телефон никто не взял. */
    private const val RING_MS = 10 * 60_000L

    private fun prefs(context: Context) = context.getSharedPreferences("rest_alarm", Context.MODE_PRIVATE)

    /** null — ещё не спрашивали. */
    fun isOn(context: Context): Boolean? = prefs(context).let { if (it.contains("on")) it.getBoolean("on", false) else null }

    fun set(context: Context, on: Boolean) {
        prefs(context).edit().putBoolean("on", on).apply()
        update(context)
    }

    fun canNotify(context: Context): Boolean = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled()

    /** Ближайший сигнал: и по сохранённым поездкам, и по той, что сейчас заполняют; null — подавать нечего. */
    fun next(context: Context, now: Long = System.currentTimeMillis()): RestReport.Signal? {
        val recent = MonthScreen.routes(context, RouteDraftStore.draft ?: RouteDraftStore.pending(context)).filter { now - it.dateMillis < 4 * DAY_MS }
        return RestReport.signal(recent)?.takeIf { millis(it.at) > now }
    }

    private fun millis(moscowMinutes: Long) = moscowMinutes * 60_000 - MoscowTime.zone.getOffset(moscowMinutes * 60_000)

    /** Ставит сигнал заново: вызывается, когда поездки могли измениться, и после включения телефона. */
    @SuppressLint("MissingPermission")
    fun update(context: Context) {
        val manager = context.getSystemService(AlarmManager::class.java)
        val signal = next(context).takeIf { isOn(context) == true }
        val intent = Intent(context, RestAlarmReceiver::class.java).setAction(RestAlarmReceiver.RING)
        if (signal != null) intent.putExtra(RestAlarmReceiver.TEXT, "Отдых 100 % закончится ${MonthSummary.dayAndTime(signal.end)} по Москве")
        val ring = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        if (signal == null) return manager.cancel(ring)
        val at = millis(signal.at)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !manager.canScheduleExactAlarms()) manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, ring)
        else manager.setAlarmClock(AlarmManager.AlarmClockInfo(at, openApp(context)), ring)
    }

    private fun openApp(context: Context) = PendingIntent.getActivity(context, 1, Intent(context, RoutesLauncherActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    fun ring(context: Context, text: String) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Конец отдыха в обороте", NotificationManager.IMPORTANCE_HIGH).apply {
            // Звук будильника слышно и тогда, когда у телефона выключен звонок.
            setSound(RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM), AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
            enableVibration(true)
            vibrationPattern = longArrayOf(0, 600, 400, 600)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        })
        val off = PendingIntent.getBroadcast(context, 2, Intent(context, RestAlarmReceiver::class.java).setAction(RestAlarmReceiver.STOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        manager.notify(NOTIFICATION, Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_check).setContentTitle("Скоро 100 % отдыха").setContentText(text)
            .setCategory(Notification.CATEGORY_ALARM).setVisibility(Notification.VISIBILITY_PUBLIC)
            .setAutoCancel(true).setTimeoutAfter(RING_MS).setContentIntent(openApp(context)).setDeleteIntent(off)
            .addAction(Notification.Action.Builder(null, "Выключить", off).build())
            .build().apply { flags = flags or Notification.FLAG_INSISTENT })
    }

    fun stop(context: Context) = context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION)
}

class RestAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = when (intent.action) {
        RING -> RestAlarm.ring(context, intent.getStringExtra(TEXT).orEmpty())
        STOP -> RestAlarm.stop(context)
        // Телефон включили, программу обновили, перевели часы: поставленные сигналы сбиваются.
        else -> RestAlarm.update(context)
    }

    companion object {
        const val RING = "ru.traindriver.routes.REST_RING"
        const val STOP = "ru.traindriver.routes.REST_STOP"
        const val TEXT = "text"
    }
}
