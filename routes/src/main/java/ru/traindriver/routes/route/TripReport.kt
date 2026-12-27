package ru.traindriver.routes.route

/** Тексты вкладки "Расчёт" и итогов месяца. */
object TripReport {

    fun trip(entry: RouteEntry, table: EnergyNormTable): List<String> {
        val energy = EnergyNorm.calculate(entry, table)
        val lines = mutableListOf("ЭЛЕКТРОЭНЕРГИЯ")
        lines.add("Тяга: ${number(energy.traction)}")
        lines.add("Рекуперация: ${number(energy.regen)}" + if (entry.regenMetersOk) "" else " (счётчики неисправны)")
        lines.add("Расход (тяга − рекуперация): ${number(energy.fact)}")
        if (energy.norm == null) {
            lines.add("Норма не посчитана: ${energy.problem}")
        } else {
            lines.add("Норма: ${number(energy.norm)}")
            lines.add(
                EnergyNorm.savingText(energy) ?: when {
                    !entry.tractionMetersOk -> "Экономия не считается: счётчики тяги неисправны"
                    else -> "Экономия не считается: нет верных показаний тяги"
                }
            )
            lines.add("")
            lines.add("ИЗ ЧЕГО СЛОЖИЛАСЬ НОРМА")
            energy.parts.filter { it.second > 0 }.forEach { (name, value) -> lines.add("$name = ${number(value)}") }
        }

        lines.add("")
        lines.add("ХОД ПОЕЗДА")
        lines.add("Отправление ${entry.firstDeparture() ?: "—"}, прибытие ${entry.lastArrival() ?: "—"}")
        lines.add("Стоянки: ${WorkTime.format(entry.idleMinutes())}")
        lines.add("Техническая скорость: " + (TripTime.technicalSpeed(entry)?.let { "${EnergyNorm.number(it, 1)} км/ч" } ?: "—"))

        lines.add("")
        lines.add("ВРЕМЯ")
        lines.add("С поездом: ${time(entry.workMinutes())}")
        entry.passengerMinutes()?.let { lines.add("Пассажиром: ${WorkTime.format(it)}") }
        lines.add("Всего за это направление: ${time(TripTime.totalMinutes(entry))}")
        MonthSplit.label(entry)?.let { lines.add("Переходная, делится в 18:00: $it") }
        lines.add("Ночные: ${WorkTime.format(TripTime.nightMinutes(entry))}")
        if (TripTime.isHeavyOrLong(entry)) lines.add("Тяжеловесный / длинносоставный: ${time(entry.workMinutes())}")
        if (TripTime.isReserve(entry)) lines.add("Резервом: ${time(entry.workMinutes())}")
        TripTime.shoulder(entry)?.let { lines.add("Плечо ${it.label}: ${time(entry.workMinutes())}") }
        return lines
    }

    /** [all] — все маршруты: поездка могла начаться в прошлом месяце. [routes] — те, у которых в этом месяце ("2026-09") есть хотя бы часть времени. */
    fun month(month: String, routes: List<RouteEntry>, table: EnergyNormTable, manual: Map<HourKind, Int> = emptyMap(), all: List<RouteEntry> = routes): List<String> {
        val hours = MonthHours(month, routes, manual)
        val parts = routes.associateWith { MonthSplit.part(it, month) }
        val main = routes.filter { MonthSplit.mainMonth(it) == month }
        val work = parts.values.mapNotNull { it?.work }
        val total = parts.values.sumOf { it?.total ?: 0 }
        val lines = WholeTrip.count(WholeTrip.split(all), month, routes).lines().toMutableList()
        lines.add("С поездом: ${WorkTime.format(work.sum())}")
        val split = routes.count { MonthSplit.isSplit(it) }
        if (split > 0) lines.add("Переходных направлений: $split (время поделено в 18:00)")
        val passenger = parts.values.mapNotNull { it?.passenger }
        if (passenger.isNotEmpty()) lines.add("Пассажиром: ${WorkTime.format(passenger.sum())}, всего: ${WorkTime.format(total)}")
        // Маршрут, где только следование пассажиром, посчитан в строке "Пассажиром".
        val incomplete = routes.count { TripTime.totalMinutes(it) == null || (it.workMinutes() == null && (it.yavka + it.sdachaFinal).isNotBlank()) }
        if (incomplete > 0) lines.add("Без явки или сдачи: $incomplete (не посчитаны)")
        hours.individualNorm?.let { norm ->
            val left = norm - total
            lines.add((if (hours.value(HourKind.DISTRACTION) > 0) "Норма без отвлечений" else "Норма") + " ${WorkTime.format(norm)}, " + if (left >= 0) "осталось ${WorkTime.format(left)}" else "сверх нормы ${WorkTime.format(-left)}")
        }
        lines.add("Ночные: ${WorkTime.format(parts.values.sumOf { it?.night ?: 0 })}")
        for (kind in listOf(HourKind.HEAVY, HourKind.RESERVE, HourKind.OVER_250, HourKind.OVER_350, HourKind.HOLIDAY, HourKind.DAY_OFF, HourKind.DOUBLED, HourKind.DISTRACTION)) {
            hours.value(kind).let { if (it > 0) lines.add("${kind.title}: ${WorkTime.format(it)}") }
        }

        val speeds = main.mapNotNull { TripTime.technicalSpeed(it) }
        if (speeds.isNotEmpty()) lines.add("Средняя техническая скорость: ${EnergyNorm.number(speeds.average(), 1)} км/ч")

        val energy = main.map { EnergyNorm.calculate(it, table) }
        val facts = energy.mapNotNull { it.fact }
        if (facts.isNotEmpty()) {
            lines.add("Тяга ${number(energy.mapNotNull { it.traction }.sum())}, рекуперация ${number(energy.sumOf { it.regen })}, расход ${number(facts.sum())}")
        }
        val savings = energy.mapNotNull { it.saving }
        if (savings.isNotEmpty()) {
            val sum = savings.sum()
            lines.add((if (sum >= 0) "Экономия: " else "Пережог: ") + number(kotlin.math.abs(sum)) +
                if (savings.size < main.size) " (по ${savings.size} из ${main.size} направлений)" else "")
        }
        return lines
    }

    private fun number(value: Double?): String = value?.let { EnergyNorm.number(it) } ?: "—"

    private fun time(minutes: Int?): String = minutes?.let { WorkTime.format(it) } ?: "—"
}
