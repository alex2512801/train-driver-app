package ru.traindriver.app.route

/**
 * Запрос на ручную установку координаты (ManualPositionActivity, кнопка "Ввод координаты" в
 * "Меню") — машинист: "если нет GPS, вводишь координату пикет, и он подтягивается на эту
 * координату". Тот же простой общий объект между активностями, что и RestrictionsStore (см.
 * Restriction.kt) — не Intent-данные, т.к. MainActivity и так уже читает подобные вещи в своём
 * onResume() (см. doc-комментарий там же про settingsStore/trainParamsStore).
 *
 * [pending] — одноразовый: MainActivity.onResume() забирает его и сразу обнуляет (см.
 * doc-комментарий у MainActivity.applyManualPosition) — если его не обнулить, та же самая
 * координата применялась бы снова при каждом следующем onResume (например, после выхода из
 * "Параметров"), а не один раз.
 */
object ManualPositionStore {
    data class Request(val km: Int, val pk: Int)

    var pending: Request? = null
}
