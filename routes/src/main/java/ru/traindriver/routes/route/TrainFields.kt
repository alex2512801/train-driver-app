package ru.traindriver.routes.route

/** Данные с экрана ГИД в том виде, в каком они стоят в разделе "Электровоз и поезд"; null — не прочиталось. */
data class TrainFields(
    val trainNumber: String?, val nettoT: String?, val bruttoT: String?, val axles: String?, val condLength: String?,
    val series: String?, val locoNumber: String?, val depot: String?, val crew: String?, val driver: String?, val warnings: List<String>
) {
    /** Как показать машинисту: название и значение. */
    fun lines(): List<Pair<String, String?>> = listOf(
        "Поезд №" to trainNumber, "Нетто" to nettoT, "Брутто" to bruttoT, "Осей" to axles, "Усл. длина" to condLength,
        "Электровоз" to series, "№ электровоза" to locoNumber, "Приписка" to depot, "Сдал, депо" to crew, "Сдал" to driver
    )

    companion object {
        /** Депо машинистов в списке "Кто сдал" — забайкальские, дорога там не пишется. */
        private const val OWN_RAILWAY = "94"

        /** [depots] — список приписок, [names] — фамилии из прежних поездок. */
        fun of(train: TrainWindow.Train, depots: List<String>, names: Collection<String>): TrainFields {
            val warnings = train.warnings.toMutableList()
            val depot = train.depotCode?.let { code -> depots.firstOrNull { EmmReport.depotCode(it) == code } }
            if (train.depotCode != null && depot == null) warnings.add("Депо приписки ${train.depotCode} в списке нет — выберите или впишите сами.")
            val crew = train.crewCode?.takeIf { it.startsWith(OWN_RAILWAY) }?.let { "ТЧЭ-${it.drop(2).toInt()}" }
            if (train.crewCode != null && crew == null) warnings.add("Бригада из депо ${train.crewCode} — выберите, кто сдал, сами.")
            val known = train.driver?.let { read -> name(read, names) }
            val driver = known ?: train.driver?.let { PersonName.format(LookAlike.guess(it)) }?.ifBlank { null }
            if (known == null && driver != null) warnings.add("Фамилия прочитана примерно: поправьте её после записи. В следующий раз программа её узнает.")
            return TrainFields(train.trainNumber, train.nettoT, train.bruttoT, train.axles, train.condLength, train.series, train.locoNumber, depot, crew, driver, warnings)
        }

        /** Знакомая фамилия; инициалы — только если с такой фамилией был один человек. */
        private fun name(read: String, names: Collection<String>): String? {
            val bySurname = names.map { PersonName.format(it) }.filter { it.isNotBlank() }.distinct().groupBy { it.substringBefore(' ') }
            val surname = LookAlike.best(read.substringBefore(' '), bySurname.keys) { it } ?: return null
            return bySurname.getValue(surname).singleOrNull() ?: surname
        }
    }
}
