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
        lines.add("Всего за поездку: ${time(TripTime.totalMinutes(entry))}")
        lines.add("Ночные: ${WorkTime.format(TripTime.nightMinutes(entry))}")
        if (TripTime.isHeavyOrLong(entry)) lines.add("Тяжеловесный / длинносоставный: ${time(entry.workMinutes())}")
        if (TripTime.isReserve(entry)) lines.add("Резервом: ${time(entry.workMinutes())}")
        TripTime.shoulder(entry)?.let { lines.add("Плечо ${it.label}: ${time(entry.workMinutes())}") }
        return lines
    }

    fun month(routes: List<RouteEntry>, table: EnergyNormTable): List<String> {
        val work = routes.mapNotNull { it.workMinutes() }
        val total = routes.mapNotNull { TripTime.totalMinutes(it) }.sum()
        val lines = mutableListOf("Поездок: ${routes.size}, с поездом: ${WorkTime.format(work.sum())}")
        val passenger = routes.mapNotNull { it.passengerMinutes() }
        if (passenger.isNotEmpty()) lines.add("Пассажиром: ${WorkTime.format(passenger.sum())}, всего: ${WorkTime.format(total)}")
        // Маршрут, где только следование пассажиром, посчитан в строке "Пассажиром".
        val incomplete = routes.count { TripTime.totalMinutes(it) == null || (it.workMinutes() == null && (it.yavka + it.sdachaFinal).isNotBlank()) }
        if (incomplete > 0) lines.add("Без явки или сдачи: $incomplete (не посчитаны)")
        MonthNorm.minutes(routes.first().dateMillis)?.let { norm ->
            val left = norm - total
            lines.add("Норма ${WorkTime.format(norm)}, " + if (left >= 0) "осталось ${WorkTime.format(left)}" else "сверх нормы ${WorkTime.format(-left)}")
        }
        lines.add("Ночные: ${WorkTime.format(routes.sumOf { TripTime.nightMinutes(it) })}")
        fun hours(label: String, filter: (RouteEntry) -> Boolean) {
            val minutes = routes.filter(filter).mapNotNull { it.workMinutes() }.sum()
            if (minutes > 0) lines.add("$label: ${WorkTime.format(minutes)}")
        }
        hours("Тяжеловесные / длинносоставные") { TripTime.isHeavyOrLong(it) }
        hours("Резервом") { TripTime.isReserve(it) }
        TripTime.Shoulder.values().forEach { shoulder -> hours("Плечо ${shoulder.label}") { TripTime.shoulder(it) == shoulder } }

        val speeds = routes.mapNotNull { TripTime.technicalSpeed(it) }
        if (speeds.isNotEmpty()) lines.add("Средняя техническая скорость: ${EnergyNorm.number(speeds.average(), 1)} км/ч")

        val energy = routes.map { EnergyNorm.calculate(it, table) }
        val facts = energy.mapNotNull { it.fact }
        if (facts.isNotEmpty()) {
            lines.add("Тяга ${number(energy.mapNotNull { it.traction }.sum())}, рекуперация ${number(energy.sumOf { it.regen })}, расход ${number(facts.sum())}")
        }
        val savings = energy.mapNotNull { it.saving }
        if (savings.isNotEmpty()) {
            val sum = savings.sum()
            lines.add((if (sum >= 0) "Экономия: " else "Пережог: ") + number(kotlin.math.abs(sum)) +
                if (savings.size < routes.size) " (по ${savings.size} из ${routes.size} поездок)" else "")
        }
        return lines
    }

    private fun number(value: Double?): String = value?.let { EnergyNorm.number(it) } ?: "—"

    private fun time(minutes: Int?): String = minutes?.let { WorkTime.format(it) } ?: "—"
}
