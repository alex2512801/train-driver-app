package ru.traindriver.app

import android.os.Bundle
import android.view.View
import android.widget.Button
import androidx.appcompat.app.AppCompatActivity
import ru.traindriver.app.route.VoiceSettings
import ru.traindriver.app.route.VoiceSettingsStore

/**
 * "Голосовые оповещения" (кнопка в "Настройках", см. doc-комментарий в
 * activity_voice_announcements.xml) — машинист: "сделай еще где-то в настройках пункт голосовые
 * оповещения... можно было отключить какие-нибудь, ну, любые... осмотр поезда... и пробу
 * тормозов... чтобы прямо конкретно этот отключить". Каждая строка переключается независимо и
 * сохраняется сразу по тапу (не ждёт отдельной кнопки "Сохранить", как в "Настройках" — тут
 * нечего вводить/проверять, просто вкл/выкл).
 */
class VoiceAnnouncementSettingsActivity : AppCompatActivity() {

    private val settingsStore by lazy { VoiceSettingsStore(this) }
    private var current = VoiceSettings.DEFAULT

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_voice_announcements)
        hideSystemUi()

        current = settingsStore.load()

        bindToggle(R.id.voiceCrossingButton, "Переезды", { it.crossingEnabled }) {
            current.copy(crossingEnabled = it)
        }
        bindToggle(R.id.voiceKtsmButton, "КТСМ", { it.ktsmEnabled }) {
            current.copy(ktsmEnabled = it)
        }
        bindToggle(R.id.voiceStationButton, "Станция", { it.stationEnabled }) {
            current.copy(stationEnabled = it)
        }
        bindToggle(R.id.voiceTempLimitButton, "Врем. огр.", { it.tempLimitEnabled }) {
            current.copy(tempLimitEnabled = it)
        }
        bindToggle(R.id.voiceWashoutButton, "Обрыв", { it.washoutEnabled }) {
            current.copy(washoutEnabled = it)
        }
        bindToggle(R.id.voiceBrakeTestButton, "Проба торм.", { it.brakeTestEnabled }) {
            current.copy(brakeTestEnabled = it)
        }
        bindToggle(R.id.voiceNeutralButton, "Нейтр. вст.", { it.neutralEnabled }) {
            current.copy(neutralEnabled = it)
        }
        bindToggle(R.id.voiceAirGapButton, "Возд. пром.", { it.airGapEnabled }) {
            current.copy(airGapEnabled = it)
        }
        bindToggle(R.id.voiceTrainInspectionButton, "Осмотр", { it.trainInspectionEnabled }) {
            current.copy(trainInspectionEnabled = it)
        }
        bindToggle(R.id.voiceYellowSignalButton, "Жёлт. сигн.", { it.yellowSignalEnabled }) {
            current.copy(yellowSignalEnabled = it)
        }

        findViewById<Button>(R.id.voiceAnnouncementsCloseButton).setOnClickListener { finish() }
    }

    /** Один переключатель: [buttonId] — кнопка, [label] — короткая подпись внутри её текста
     *  ("Переезды: Вкл"/"Переезды: Выкл"), [getter] — читает текущее значение из [VoiceSettings]
     *  (нужен свежий, не захваченный на момент bindToggle — после тапа на одну кнопку [current]
     *  меняется целиком, остальные кнопки это не трогает), [withValue] — строит новый [current]
     *  с одним изменённым полем (copy() на вызывающей стороне, т.к. нет общего "set поле по
     *  имени" без рефлексии). Сохраняется в SharedPreferences сразу по тапу. */
    private fun bindToggle(
        buttonId: Int,
        label: String,
        getter: (VoiceSettings) -> Boolean,
        withValue: (Boolean) -> VoiceSettings
    ) {
        val button = findViewById<Button>(buttonId)
        fun refresh() {
            button.text = "$label: ${if (getter(current)) "Вкл" else "Выкл"}"
        }
        refresh()
        button.setOnClickListener {
            current = withValue(!getter(current))
            settingsStore.save(current)
            refresh()
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_FULLSCREEN
            )
    }
}
