package ru.traindriver.routes.route

/** Разбор длинной фразы о поездке: "явка восемь двадцать, электровоз три эс пять ка, номер тысяча семьсот сорок
 *  три, предупреждение шесть тысяч двести двадцать первый километр шестьдесят…". Слово-команда говорит, куда
 *  записать то, что сказано после него. */
object VoiceTrip {

    /** Одно значение, которое впишется в поездку. [value] пусто — не понято, надо выбрать из [options] или вписать;
     *  [old] — что там записано сейчас. [group] — одна остановка, ограничение или проба; новую открывает строка
     *  с [opens], и без неё остальные строки группы не нужны. */
    class Line(
        val title: String, val value: String, val old: String, val kind: Kind, val options: List<String> = emptyList(), val group: String = "", val opens: Boolean = false,
        private val write: (RouteEntry, String) -> RouteEntry
    ) {
        fun with(value: String) = Line(title, value, old, kind, options, group, opens, write)
        internal fun writeTo(trip: RouteEntry) = write(trip, value)
    }

    /** Как поправить значение вручную. */
    enum class Kind { TIME, NUMBER, TEXT, PLACE }

    /** [unknown] — сказанное, но не понятое. Новые остановки, ограничения и пробы добавляются в конец. */
    class Result(val lines: List<Line>, val unknown: List<String>, private val stops: Int, private val limits: Int, private val tests: Int) {
        /** [lines] — то, что машинист оставил и поправил. */
        fun applyTo(trip: RouteEntry, lines: List<Line> = this.lines): RouteEntry {
            val wide = trip.copy(
                stops = trip.stops + List(stops) { Stop() }, speedRestrictions = trip.speedRestrictions + List(limits) { SpeedRestriction() },
                brakeTests = trip.brakeTests + List(tests) { BrakeTest() }
            )
            val full = lines.filter { it.value.isNotBlank() }.fold(wide) { done, line -> line.writeTo(done) }
            return full.copy(
                stops = full.stops.filter { it != Stop() }, speedRestrictions = full.speedRestrictions.filter { it != SpeedRestriction() }, brakeTests = full.brakeTests.filter { it != BrakeTest() }
            )
        }
    }

    private enum class Command(pattern: String) {
        PRIEM_END("(окончани\\S*|конец|закончил\\S*) прием\\S*"), PRIEM_START("(начал\\S* )?прием\\S*"),
        PREVIOUS("(сдач\\S* )?предыдущ\\S*( бригад\\S*)?( сдал\\S*)?|бригад\\S* сдал\\S*"),
        SDACHA_END("(окончани\\S*|конец|закончил\\S*) сдач\\S*( локомотив\\S*| электровоз\\S*)?"), SDACHA_START("начал\\S* сдач\\S*( локомотив\\S*| электровоз\\S*)?"),
        SDACHA("сдач\\S*( окончательн\\S*)?|окончательн\\S* сдач\\S*"), YAVKA("явк\\S*"),
        // "КП" распознаватель слышит по-всякому, поэтому хватает самого слова "выход" или "заход".
        KP_OUT("($KP )?(выход|вышел|вышли|выезд)"), KP_IN("($KP )?(заход|зашли|заехали|заезд)"),
        ROUTE("(номер )?маршрут\\S*( лист\\S*)?( номер)?"), FROM("откуда"), TO("куда"), TEMPERATURE("температур\\S*"),
        TRAIN("(номер )?поезд\\S*( номер)?"), LOCO("(номер )?(электровоз|локомотив)\\S*( сери\\S*)?|сери\\S*"),
        DEPOT("(депо )?приписк\\S*( депо)?|депо"), NETTO("(вес )?нетто"), BRUTTO("(вес )?брутто|вес\\S?"), AXLES("оси|осей|ось"), LENGTH("(условн\\S* )?длин\\S*|условн\\S*"),
        SIDE("боков\\S*( пут\\S*)?"), LIMIT("(ограничени|предупреждени)\\S*( скорост\\S*)?"), TEST("проб\\S*( тормоз\\S*)?"),
        ARRIVAL("прибыти\\S*|прибыл\\S*|приехали"), DEPARTURE("отправлени\\S*|отправил\\S*|уехали"), STOP("(стоянк\\S*|остановк\\S*|стояли|стоим)( станци\\S*)?|станци\\S*");

        val regex = Regex("(?:$pattern)(?= |$)")
    }

    private const val KP = "(?:кп|ка пэ|ка пе|контрольн\\S* пост\\S*)"
    private val STATION_WORD = Regex("станци\\S*")
    private val KM = Regex("километр\\S*")
    private val TRACK = Regex("пут[ьи]|путем")
    private val ENTRY = Regex("входн\\S*")
    /** Слова-связки: ничего не значат. */
    private val FILLER = Regex("в|во|на|с|со|из|до|к|по|и|у|от|час|часа|часов|минут\\S*|градус\\S*|тонн\\S*|номер|станци\\S*|еще|дальше|потом|затем|следующ\\S*|скорост\\S*|пикет\\S*|километр\\S*|сигнал\\S*|светофор\\S*|ровно|прибыти\\S*")

    /** Как на слух бывают станции и города, которых нет в словаре распознавателя: он слышит вместо них похожие слова. */
    internal val ALIASES: Map<String, List<String>> = mapOf(
        "Чита 1" to listOf("чита один", "чита первая", "чита"), "Чита 2" to listOf("чита два", "чита вторая"),
        "П-Завод" to listOf("петровский завод"), "Раз-д 71" to listOf("разъезд семьдесят один", "семьдесят первый разъезд"),
        "Раз-д 72" to listOf("разъезд семьдесят два"), "Раз-д 75" to listOf("разъезд семьдесят пять", "семьдесят пятый разъезд"), "Раз-д 114" to listOf("разъезд сто четырнадцать", "сто четырнадцатый разъезд"),
        "Адриановка" to listOf("адриана в ка", "адриана в как", "адриана в ко", "адриана в"),
        "Алеур" to listOf("аллюр", "оливер", "ли у", "ливр"),
        "Антипиха" to listOf("антипина", "антипин ха", "антип их а", "он ха", "анти пихать"),
        "Баляга" to listOf("боли ага", "поляка"),
        "Безречная" to listOf("без речная", "без речь на", "без речь на я"),
        "Бырка" to listOf("барка", "борька", "бы рко"),
        "Гыршелун" to listOf("г рше лун", "гроши лун", "горше лун"),
        "Дарасун" to listOf("дыра сун", "до раз он", "да раз он", "дара сун"),
        "Жипхеген" to listOf("же хиддинк", "же хиден", "же ген", "ошибки ген", "же эпохи ген"),
        "Зун-Торей" to listOf("зум тори", "зум тор", "зон тори", "зум тариф", "зонт арей"),
        "Кадала" to listOf("дала", "когда ла", "канала"),
        "Казаново" to listOf("казанова"),
        "Куэнга" to listOf("инга", "конунга", "куэнка"),
        "Маккавеево" to listOf("маккавеев а", "маккавеев о", "маккавеев", "маккавеев его"),
        "Могзон" to listOf("магазин", "мог зан", "максом", "мог за"),
        "Новопавловка" to listOf("новопавловск", "новопавловск а"),
        "Остречная" to listOf("остричь на", "встречная", "остричь на я", "встречное", "встречные"),
        "Приисковая" to listOf("апрельского я", "при исковые", "при низкого я", "при рисковые", "приисков а я"),
        "Седловая" to listOf("седла валя", "седла я", "седла моя", "силовая"),
        "Солнцевая" to listOf("солнцева я", "солнцево я", "солнце валя", "солнцева и"),
        "Сохондо" to listOf("со ханда", "со хонда", "со хэнд а", "со да"),
        "Тарбагатай" to listOf("тар богатой", "тар богатое"),
        "Тарская" to listOf("тарский", "тайская", "тарс края"),
        "Тургутуй" to listOf("торгу той", "турку той", "торгу то", "тур густой", "тур году"),
        "Урульга" to listOf("рулька", "у рулька", "у руль га"),
        "Хадабулак" to listOf("хода была к", "хода была", "хода булак", "хода була к", "это была к"),
        "Харагун" to listOf("хара гун", "арагон", "хора гун", "рагу", "их арагон"),
        "Хохотуй" to listOf("хохотал", "хохотал и", "охотой", "охоту и", "ха-ха той"),
        "Хушенга" to listOf("кушинга", "хуже инга"),
        "Черновская" to listOf("чернобыльская", "черно вская", "черно вскоре"),
        "Шахтерская" to listOf("шахтёрская"),
        "Шерловая" to listOf("шерлока я", "шилова я", "шерлока"),
        "Яблоновая" to listOf("я было новое", "я была новая", "я была новое", "я была я", "я плановая"),
        "Атамановка" to listOf("атаманов ка", "атаманов как", "атаманов ко", "атаманов"),
        "Гонгота" to listOf("ганга то", "ганга так"),
        "Зубарево" to listOf("зубарева", "зубареву"),
        "Карымская" to listOf("крымская", "крымская а"),
        "Могойтуй" to listOf("могу и той", "могу и то", "могу этой", "могу эту"),
        "Размахнино" to listOf("размах нина", "размах ни на", "размах ней на", "размах не на"),
        "Тайдут" to listOf("отойдут", "то идут"),
        "Укурей" to listOf("у курей", "у кури", "у кур", "курить", "у курить"),
        "Холбон" to listOf("албан", "хал бон", "хэлл бон", "холмом", "хл б он"),
        "Чернышевск" to listOf("чернышевский", "чернышевского", "чернышеву к")
    )

    private val STATIONS: List<Pair<List<String>, String>> =
        (LineStations.NAMES.map { it.lowercase().replace('-', ' ') to it } + ALIASES.flatMap { (name, heard) -> heard.map { it to name } })
            .map { (said, name) -> plain(said) to name }.sortedByDescending { it.first.size }

    /** Слова и сочетания, которые слушает распознаватель: с коротким списком он ошибается намного реже. */
    val GRAMMAR: List<String> by lazy {
        val stations = LineStations.NAMES.map { it.lowercase().replace('-', ' ') }.filter { name -> name.none { it.isDigit() } }
        (COMMAND_WORDS + VoiceNumber.WORDS + LETTERS + ORDINALS + stations + ALIASES.values.flatten() + CITIES.values.flatten()).distinct()
    }

    private val COMMAND_WORDS = ("явка|начало|окончание|конец|закончил|закончили|приёмки|приёмка|приёмку|сдача|сдачи|сдачу|сдал|сдала|предыдущей|предыдущая|бригады|бригада|локомотива|окончательная|" +
        "выход|заход|вышли|зашли|контрольный|контрольного|пост|поста|маршрут|маршрута|маршрутный|лист|номер|откуда|куда|температура|градусов|градуса|градус|минус|плюс|мороза|тепла|" +
        "электровоз|электровоза|серия|локомотив|секции|полтора|поезд|поезда|приписка|приписки|депо|вес|нетто|брутто|осей|оси|тонн|условная|условной|длина|длины|" +
        "стоянка|остановка|станция|станции|разъезд|километр|километре|километра|пикет|прибытие|прибыли|отправление|отправились|боковой|пути|путь|" +
        "ограничение|ограничения|предупреждение|предупреждения|скорость|проба|пробы|тормозов|входной|светофор|дробь|черта|час|часа|часов|минут|минуты|минута|в|и|с|на|до|еще|дальше").split('|')
    private val LETTERS = listOf("вэ", "эл", "эр", "эс", "тэ", "ка", "пэ", "эм", "э", "три эс пять ка", "два эс пять ка", "четыре эс пять ка", "э пять ка", "э пэ один эм", "вэ эл восемьдесят", "выход ка пэ", "заход ка пэ",
        "пяти сотый", "пяти сотой", "четырёх сотый", "четырёх сотой", "трёх сотый", "трёх сотой", "шести сотый", "двухсотый")
    private val ORDINALS = "первый|второй|третий|четвёртый|пятый|шестой|седьмой|восьмой|девятый|десятый|двадцатый|тридцатый|сороковой|пятидесятый|шестидесятый|семидесятый|восьмидесятый|девяностый|сотый".split('|')

    private fun plain(text: String) = text.lowercase().replace('ё', 'е').split(Regex("[^а-я0-9]+")).filter { it.isNotEmpty() }

    private class Part(val command: Command, val words: MutableList<String> = mutableListOf())

    /** [depots] и [series] — списки, из которых это выбирают в поездке. */
    fun parse(said: String, trip: RouteEntry, depots: List<String>, series: List<String>): Result = Parser(trip, depots, series).run(plain(repair(plain(said).joinToString(" "))))

    /** Частые ослышки, понятные по соседним словам. */
    private fun repair(said: String) = REPAIRS.fold(said) { text, (wrong, right) -> wrong.replace(text, right) }

    private val NUMBER_AHEAD = "(?= (?:${VoiceNumber.WORDS.joinToString("|")})(?= |$))"
    private val REPAIRS = listOf(
        "(?<=(?:один|два|две|три|четыре)) (?:эс |вес |я |с )?(?=пять (?:ка|ко|как)(?= |$))" to " эс ", "(?<=эс пять )(?:ко|как)(?= |$)" to "ка",
        "(?<=(?:электровоз|локомотив|серия) )(?:вэ )?(?:эл )?(?=восемьдесят (?:эр|эс|тэ|пять)(?= |$))" to "вэ эл ",
        "(?<= |^)(?:без|речь)$NUMBER_AHEAD" to "вес", "(?<=(?:ноль|нуль) )при(?= |$)" to "три",
        "(?<= |^)(?:да|до) (?:пэ|пе|путь)(?= |$)" to "депо", "(?<= |^)(?:пути|пяти) сот(?:ый|ой|ого|ом)(?= |$)" to "пятьсот", "(?<= |^)четырех сот(?:ый|ой|ого|ом)(?= |$)" to "четыреста",
        "(?<= |^)трех сот(?:ый|ой|ого|ом)(?= |$)" to "триста", "(?<= |^)шести сот(?:ый|ой|ого|ом)(?= |$)" to "шестьсот"
    ).map { (wrong, right) -> Regex(wrong) to right }

    private class Parser(private val trip: RouteEntry, private val depots: List<String>, private val series: List<String>) {
        private val unknown = mutableListOf<String>()
        private val fields = linkedMapOf<String, Line>()
        private val stops = trip.stops.toMutableList()
        private val limits = trip.speedRestrictions.toMutableList()
        private val tests = trip.brakeTests.toMutableList()
        /** Остановка, о которой сейчас говорят. */
        private var current: Int? = null

        fun run(words: List<String>): Result {
            val parts = split(words)
            parts.forEachIndexed { i, part ->
                // "Вес шесть тысяч триста, двести восемьдесят осей": число сказано перед словом.
                val before = parts.getOrNull(i - 1)
                if (part.command == Command.AXLES && numbers(part.words).isEmpty() && before != null) numbers(before.words).takeIf { it.size > 1 }?.let { list ->
                    axles = list.last()
                    skipLast = before
                }
            }
            for (part in parts) read(part)
            // Строки одной остановки — вместе, даже если о ней вспомнили позже.
            val lines = fields.values.distinctBy { it.group.ifEmpty { it } }.flatMap { first -> if (first.group.isEmpty()) listOf(first) else fields.values.filter { it.group == first.group }.sortedBy { !it.opens } }
            return Result(lines, unknown, stops.size - trip.stops.size, limits.size - trip.speedRestrictions.size, tests.size - trip.brakeTests.size)
        }

        private var axles: String? = null
        private var skipLast: Part? = null

        private fun split(words: List<String>): List<Part> {
            val parts = mutableListOf<Part>()
            val lost = mutableListOf<String>()
            var i = 0
            while (i < words.size) {
                val rest = words.drop(i).joinToString(" ")
                val found = Command.values().firstNotNullOfOrNull { command -> command.regex.matchAt(rest, 0)?.let { command to it.value.split(' ').size } }
                if (found == null || found.first == Command.STOP && STATION_WORD.matches(words[i]) && !startsStop(parts.lastOrNull(), words, i)) {
                    if (parts.isEmpty()) lost.add(words[i]) else parts.last().words.add(words[i])
                    i++
                } else {
                    parts.add(Part(found.first))
                    i += found.second
                }
            }
            if (lost.any { !FILLER.matches(it) }) unknown.add(lost.joinToString(" "))
            return parts
        }

        /** "Станция" бывает и новой остановкой, и уточнением: "предупреждение станция Новая сорок". */
        private fun startsStop(last: Part?, words: List<String>, at: Int): Boolean {
            if (last == null) return true
            val takesPlace = last.command in setOf(Command.LIMIT, Command.TEST, Command.ARRIVAL, Command.DEPARTURE, Command.FROM, Command.TO)
            if (takesPlace && last.words.all { FILLER.matches(it) }) return false
            if (last.command != Command.LIMIT) return true
            val tail = words.drop(at + 1).joinToString(" ")
            val next = Command.values().mapNotNull { command -> Regex("(?<= )" + command.regex.pattern).find(tail)?.let { command to it.range.first } }.minByOrNull { it.second }
            return next?.first in setOf(Command.ARRIVAL, Command.DEPARTURE)
        }

        private fun read(part: Part) {
            when (part.command) {
                Command.YAVKA -> time(part, "Явка", trip.yavka) { e, v -> e.copy(yavka = v) }
                Command.PRIEM_START -> time(part, "Начало приёмки", trip.priemkaStart) { e, v -> e.copy(priemkaStart = v) }
                Command.PRIEM_END -> time(part, "Окончание приёмки", trip.priemkaEnd) { e, v -> e.copy(priemkaEnd = v) }
                Command.PREVIOUS -> time(part, "Сдача предыдущей бригады", trip.sdachaPrevCrew) { e, v -> e.copy(sdachaPrevCrew = v) }
                Command.KP_OUT -> time(part, "Выход КП", trip.kpVyhod) { e, v -> e.copy(kpVyhod = v) }
                Command.KP_IN -> time(part, "Заход КП", trip.kpZahod) { e, v -> e.copy(kpZahod = v) }
                Command.SDACHA_START -> time(part, "Начало сдачи локомотива", trip.sdachaStart) { e, v -> e.copy(sdachaStart = v) }
                Command.SDACHA_END -> time(part, "Окончание сдачи локомотива", trip.sdachaEnd) { e, v -> e.copy(sdachaEnd = v) }
                Command.SDACHA -> time(part, "Сдача", trip.sdachaFinal) { e, v -> e.copy(sdachaFinal = v) }
                Command.ROUTE -> number(part, "Маршрут №", trip.routeNumber, 10) { e, v -> e.copy(routeNumber = v) }
                Command.TRAIN -> number(part, "Поезд №", trip.trainNumber, 5) { e, v -> e.copy(trainNumber = v) }
                Command.BRUTTO -> number(part, "Брутто", trip.bruttoT, 5) { e, v -> e.copy(bruttoT = v) }
                Command.NETTO -> number(part, "Нетто", trip.nettoT, 5) { e, v -> e.copy(nettoT = v) }
                Command.AXLES -> number(part, "Осей", trip.axles, 3) { e, v -> e.copy(axles = v) }
                Command.LENGTH -> number(part, "Усл. длина", trip.condLength, 3) { e, v -> e.copy(condLength = v) }
                Command.TEMPERATURE -> temperature(part)
                Command.FROM -> place(part, "Откуда", trip.fromStation) { e, v -> e.copy(fromStation = v) }
                Command.TO -> place(part, "Куда", trip.toStation) { e, v -> e.copy(toStation = v) }
                Command.LOCO -> loco(part)
                Command.DEPOT -> depot(part)
                Command.LIMIT -> limits(part)
                Command.TEST -> test(part)
                Command.STOP -> stop(part)
                Command.ARRIVAL, Command.DEPARTURE -> stopTime(part)
                Command.SIDE -> side(part)
            }
        }

        private fun put(key: String, title: String, value: String, old: String, kind: Kind, options: List<String> = emptyList(), write: (RouteEntry, String) -> RouteEntry) {
            // Сказали ещё раз — верно последнее.
            fields.remove(key)
            fields[key] = Line(title, value, old, kind, options, write = write)
        }

        /** Строка об остановке, ограничении или пробе [group]; у новой место стоит строкой выше, у прежней — в самой строке. */
        private fun detail(group: String, place: String, title: String, value: String, old: String, kind: Kind, write: (RouteEntry, String) -> RouteEntry) {
            val isNew = fields[group] != null
            val key = "$group $title"
            fields.remove(key)
            fields[key] = Line(if (isNew) "    $title" else "$place, $title", value, old, kind, group = group, write = write)
        }

        private fun open(group: String, title: String, place: Place, write: (RouteEntry, String) -> RouteEntry) {
            fields[group] = Line(title, place.name, "", Kind.PLACE, place.options, group, true, write)
        }

        private fun lost(title: String, words: List<String>) {
            unknown.add(title + if (words.isEmpty()) "" else ": ${words.joinToString(" ")}")
        }

        private fun time(part: Part, title: String, old: String, write: (RouteEntry, String) -> RouteEntry) {
            val time = clock(part.words) ?: return lost(title, part.words)
            put(title, title, time, old, Kind.TIME, write = write)
        }

        private fun number(part: Part, title: String, old: String, digits: Int, write: (RouteEntry, String) -> RouteEntry) {
            val list = numbers(part.words).let { if (part === skipLast) it.dropLast(1) else it }
            val value = list.joinToString("").ifEmpty { if (part.command == Command.AXLES) axles.orEmpty() else "" }
            if (value.isEmpty() || value.length > digits) return lost(title, part.words)
            put(title, title, value, old, Kind.NUMBER, write = write)
        }

        private fun temperature(part: Part) {
            val value = numbers(part.words).joinToString("")
            if (value.isEmpty() || value.length > 2) return lost("Температура", part.words)
            val cold = part.words.any { it == "минус" || it.startsWith("мороз") } && value.toInt() > 0
            put("t", "Температура", if (cold) "-$value" else value, trip.temperatureC, Kind.TEXT) { e, v -> e.copy(temperatureC = v) }
        }

        private fun place(part: Part, title: String, old: String, write: (RouteEntry, String) -> RouteEntry) {
            val place = tokens(part.words).let { firstPlace(it).first } ?: return lost(title, part.words)
            put(title, title, place.name, old, Kind.PLACE, place.options, write)
        }

        private fun loco(part: Part) {
            val text = part.words.filterNot { it == "номер" || it.startsWith("сери") }.joinToString(" ")
            val found = SERIES.firstNotNullOfOrNull { (regex, names) -> regex.find(text)?.takeIf { it.range.first == 0 }?.let { it to names } }
            val rest = if (found == null) text else text.drop(found.first.value.length).trim()
            var number = rest
            if (found != null) {
                val sections = SECTIONS.entries.firstOrNull { it.key.containsMatchIn(rest) }
                if (sections != null && found.second.size > 1) number = sections.key.replaceFirst(rest, "").trim()
                val names = found.second.filter { it in series }.let { all -> if (sections == null) all else all.filter { it.endsWith(sections.value) }.ifEmpty { all } }
                put("series", "Электровоз", names.singleOrNull().orEmpty(), trip.locoSeries, Kind.TEXT, names.ifEmpty { series }) { e, v -> e.copy(locoSeries = v) }
            }
            if (number.isEmpty()) return if (found == null) lost("Электровоз", part.words) else Unit
            val halves = number.split(SLASH).map { numbers(it.split(' ')) }.filter { it.isNotEmpty() }
            val list = halves.flatten()
            val value = when {
                halves.size == 2 -> halves.joinToString("/") { it.joinToString("") }
                list.size == 2 && list.all { it.length in 3..4 } -> list.joinToString("/")
                else -> list.joinToString("")
            }
            if (value.isEmpty() || value.split('/').any { it.length > 4 }) return lost("Электровоз", number.split(' '))
            put("loco", "№ электровоза", value, trip.locoNumber, Kind.TEXT) { e, v -> e.copy(locoNumber = v) }
        }

        private fun depot(part: Part) {
            val number = numbers(part.words).joinToString("")
            val said = part.words.filterNot { it == "номер" || VoiceNumber.isNumber(it) }.joinToString(" ")
            val byNumber = depots.filter { number.isEmpty() || Regex("-$number(?!\\d)").containsMatchIn(it) }.ifEmpty { depots }
            val city = CITIES.entries.firstOrNull { (_, heard) -> heard.any { said == it || said.startsWith("$it ") } }?.key
            val names = when {
                city != null -> byNumber.filter { city in it }.ifEmpty { depots.filter { city in it } }
                said.isEmpty() && number.isNotEmpty() -> byNumber
                else -> emptyList()
            }
            put("depot", "Приписка", names.singleOrNull().orEmpty(), trip.depotAssignment, Kind.TEXT, names.ifEmpty { depots }) { e, v -> e.copy(depotAssignment = v) }
        }

        private fun limits(part: Part) {
            var rest = tokens(part.words)
            if (rest.isEmpty()) return lost("Предупреждение", part.words)
            while (rest.isNotEmpty()) {
                val (place, after) = firstPlace(rest)
                if (place == null) return lost("Предупреждение", rest.map { it.source })
                val speed = after.firstOrNull()?.number?.takeIf { it.length in 2..3 && it.toInt() in 5..160 && it.last() in "05" }
                val known = limits.indexOfLast { it.place.isNotBlank() && LineStations.label(it.place) == LineStations.label(place.name) }
                val at = if (known >= 0) known else limits.size.also { limits.add(SpeedRestriction(place.name)) }
                if (known < 0) open("limit $at", "Предупреждение", place) { e, v -> e.copy(speedRestrictions = e.speedRestrictions.change(at) { it.copy(place = v) }) }
                detail("limit $at", "Предупреждение ${LineStations.label(place.name)}", "скорость", speed.orEmpty(), trip.speedRestrictions.getOrNull(at)?.speed.orEmpty(), Kind.NUMBER) { e, v -> e.copy(speedRestrictions = e.speedRestrictions.change(at) { it.copy(speed = v) }) }
                rest = if (speed == null) after else after.drop(1)
            }
        }

        private fun test(part: Part) {
            val (place, after) = firstPlace(tokens(part.words))
            val km = place?.name?.takeIf { LineStations.isKm(it) } ?: return lost("Проба тормозов", part.words)
            val list = after.mapNotNull { it.number }
            val known = tests.indexOfLast { it.km == km }
            val at = if (known >= 0) known else tests.size.also { tests.add(BrakeTest(km)) }
            val old = trip.brakeTests.getOrNull(at)
            if (known < 0) open("test $at", "Проба тормозов", Place(km)) { e, v -> e.copy(brakeTests = e.brakeTests.change(at) { it.copy(km = v) }) }
            list.getOrNull(0)?.let { pk -> detail("test $at", "Проба $km км", "пикет", pk, old?.pk.orEmpty(), Kind.NUMBER) { e, v -> e.copy(brakeTests = e.brakeTests.change(at) { it.copy(pk = v) }) } }
            list.drop(1).take(2).joinToString("/").takeIf { it.isNotEmpty() }?.let { speed ->
                detail("test $at", "Проба $km км", "скорость", speed, old?.speed.orEmpty(), Kind.TEXT) { e, v -> e.copy(brakeTests = e.brakeTests.change(at) { it.copy(speed = v) }) }
            }
        }

        private fun stop(part: Part) {
            val words = track(part.words) { track, words -> words.also { pending = track } }
            val (place, after) = firstPlace(tokens(words))
            if (place == null) return lost("Стоянка", part.words)
            val at = stopAt(place) { it.departure.isBlank() }
            pending?.let { setNote(at, it) }
            pending = null
            // "Стоянка Новая десять пятнадцать, десять сорок" — прибытие и отправление подряд.
            val rest = after.mapNotNull { it.number }
            if (rest.size == 4 || rest.size == 2) rest.chunked(2).forEachIndexed { i, (hour, minute) -> clock(hour, minute)?.let { setTime(at, it, arrival = i == 0) } }
        }

        private var pending: String? = null

        /** "Третий путь" или "путь три" — вынуть из слов номер пути. */
        private fun <T> track(words: List<String>, use: (String?, List<String>) -> T): T {
            val at = words.indexOfFirst { TRACK.matches(it) }
            if (at < 0) return use(null, words)
            var from = at
            while (from > 0 && (VoiceNumber.isNumber(words[from - 1]) || from == at) && cardinals(words.subList(from - 1, from)).isNotEmpty()) from--
            if (from < at) return use(numbers(words.subList(from, at)).last(), words.take(from) + words.drop(at + 1))
            val to = (at + 1 until words.size).firstOrNull { cardinals(listOf(words[it])).isEmpty() } ?: words.size
            return use(numbers(words.subList(at + 1, to)).firstOrNull(), words.take(at) + words.drop(to))
        }

        private fun side(part: Part) {
            val at = current ?: stops.lastIndex.takeIf { it >= 0 } ?: return lost("Боковой путь", part.words)
            val track = numbers(part.words.filterNot { TRACK.matches(it) }).firstOrNull()
            detail("stop $at", stopName(at), "боковой путь", "да", if (trip.stops.getOrNull(at)?.sideTrack == true) "да" else "", Kind.TEXT) { e, _ -> e.copy(stops = e.stops.change(at) { it.copy(sideTrack = true) }) }
            track?.let { setNote(at, it) }
        }

        private fun setNote(at: Int, track: String) = detail("stop $at", stopName(at), "примечание", "$track путь", trip.stops.getOrNull(at)?.note.orEmpty(), Kind.TEXT) { e, v -> e.copy(stops = e.stops.change(at) { it.copy(note = v) }) }

        private fun stopTime(part: Part) {
            val arrival = part.command == Command.ARRIVAL
            val title = if (arrival) "Прибытие" else "Отправление"
            fun free(stop: Stop) = if (arrival) stop.arrival.isBlank() else stop.departure.isBlank()
            val km = part.words.any { KM.matches(it) }
            val list = tokens(part.words)
            val named = list.firstOrNull { it.place != null }
            val (heard, numbers) = if (named != null) named.place to list.filter { it !== named } else if (km) firstPlace(list) else null to list
            val time = clock(numbers.flatMap { it.words }) ?: return lost(title, part.words)
            val last = stops.lastIndex
            // Непонятное слово перед временем остановки, о которой и говорят, — скорее ослышка, чем новая станция.
            val place = heard?.takeUnless { it.name.isEmpty() && current?.let { now -> free(stops[now]) } == true }
            val at = when {
                place != null -> stopAt(place, ::free)
                current != null -> current!!
                last >= 0 && free(stops[last]) -> last
                // Поездка только началась: отправились оттуда, откуда едем.
                else -> newStop(if (stops.isEmpty() && !arrival) Place(trip.fromStation) else Place(""))
            }
            current = at
            setTime(at, time, arrival)
        }

        private fun setTime(at: Int, time: String, arrival: Boolean) {
            stops[at] = if (arrival) stops[at].copy(arrival = time) else stops[at].copy(departure = time)
            val old = trip.stops.getOrNull(at)
            detail("stop $at", stopName(at), if (arrival) "прибытие" else "отправление", time, (if (arrival) old?.arrival else old?.departure).orEmpty(), Kind.TIME) { e, v ->
                e.copy(stops = e.stops.change(at) { if (arrival) it.copy(arrival = v) else it.copy(departure = v) })
            }
        }

        private fun stopName(at: Int) = stops[at].place.ifBlank { null }?.let { LineStations.label(it) } ?: "Остановка"

        /** Та же остановка, если о ней ещё не всё записано, иначе новая. */
        private fun stopAt(place: Place, free: (Stop) -> Boolean): Int {
            val known = stops.indexOfLast { it.place.isNotBlank() && (LineStations.isSame(it.place, place.name) || LineStations.label(it.place) == LineStations.label(place.name)) }
            val at = if (known >= 0 && (known == current || free(stops[known]))) known else newStop(place)
            current = at
            return at
        }

        private fun newStop(place: Place): Int {
            val at = stops.size
            stops.add(Stop(place.name))
            open("stop $at", "Остановка", place) { e, v -> e.copy(stops = e.stops.change(at) { it.copy(place = v) }) }
            return at
        }
    }

    private fun <T> List<T>.change(at: Int, how: (T) -> T): List<T> = mapIndexed { i, item -> if (i == at) how(item) else item }

    /** [name] пусто — станция услышана неточно, похожие — в [options]. */
    private class Place(val name: String, val options: List<String> = emptyList())

    /** Место или одно число; [words] — слова числа. */
    private class Token(val place: Place?, val number: String?, val words: List<String>, val source: String, val hundredth: Boolean = false)

    /** Порядковые — как обычные: "двадцать первый" — "двадцать один". */
    private fun cardinals(words: List<String>): List<String> = words.map { VoiceText.cardinal(it) ?: it }.filter { VoiceNumber.isNumber(it) }

    /** Числа по отдельности; любое другое слово заканчивает число. */
    private fun numbers(words: List<String>): List<String> = tokens(words, stations = false).mapNotNull { it.number }

    private fun tokens(words: List<String>, stations: Boolean = true): List<Token> {
        val result = mutableListOf<Token>()
        val run = mutableListOf<String>()
        val strange = mutableListOf<String>()
        var hundredth = false
        fun flush() {
            if (run.isNotEmpty()) {
                val list = VoiceNumber.separate(run)
                list.forEachIndexed { i, number -> result.add(Token(null, number, if (i == 0) run.toList() else emptyList(), number, hundredth && i == list.lastIndex)) }
                run.clear()
                hundredth = false
            }
            if (strange.isNotEmpty() && stations) {
                val heard = strange.joinToString(" ")
                val station = VoicePhrase.station(heard)
                result.add(Token(if (station.sure) Place(station.nearest.first()) else Place("", station.nearest), null, emptyList(), heard))
            }
            strange.clear()
        }
        var entry = false
        var i = 0
        while (i < words.size) {
            val station = if (!stations) null else STATIONS.firstOrNull { (said, _) -> i + said.size <= words.size && words.subList(i, i + said.size) == said }
            val number = cardinals(listOf(words[i]))
            when {
                station != null -> {
                    flush()
                    result.add(Token(Place(if (entry) "вх. ${station.second}" else station.second), null, emptyList(), station.second))
                    entry = false
                    i += station.first.size - 1
                }
                number.isNotEmpty() -> {
                    if (strange.isNotEmpty()) flush()
                    hundredth = HUNDREDTH.matches(words[i]) && run.lastOrNull()?.startsWith("тысяч") == true
                    run.addAll(number)
                    if (hundredth) flush()
                }
                ENTRY.matches(words[i]) -> {
                    flush()
                    entry = true
                }
                FILLER.matches(words[i]) -> flush()
                else -> {
                    if (run.isNotEmpty()) flush()
                    strange.add(words[i])
                }
            }
            i++
        }
        flush()
        return result
    }

    /** Место в начале и то, что после него; километр говорят и целиком, и "шестьдесят два двадцать один", и по цифре. */
    private fun firstPlace(list: List<Token>): Pair<Place?, List<Token>> {
        val first = list.firstOrNull() ?: return null to list
        if (first.place != null) return first.place to list.drop(1)
        // "Пятисотый" в словаре распознавателя нет, он слышит "сотый": какая сотня, спросит машинист.
        if (first.hundredth) return Place("", HUNDREDTHS) to list.drop(1)
        for (count in listOf(1, 2, 4, 3)) {
            val km = list.take(count).map { it.number ?: return null to list }.joinToString("")
            if (km.length == 4 && km.toInt() in KM_RANGE) return Place(km) to list.drop(count)
        }
        return null to list
    }

    private fun clock(words: List<String>): String? {
        val time = VoiceNumber.time(cardinals(words).joinToString(" ")) ?: return null
        return "${time.first}:${time.second ?: "00"}"
    }

    private fun clock(hour: String, minute: String): String? =
        if (hour.toInt() > 23 || minute.toInt() > 59) null else "${hour.padStart(2, '0')}:${minute.padStart(2, '0')}"

    private val KM_RANGE = 5700..6700
    private val HUNDREDTH = Regex("сот(ый|ой|ого|ом|ая)")
    private val HUNDREDTHS = listOf("6500", "6400", "6300", "6100", "6600")
    private val SLASH = Regex("дробь|слэш|черта")
    private val SERIES: List<Pair<Regex, List<String>>> = listOf(
        "два (?:на|по|х|ха|икс)? ?два эс пять ка" to listOf("2х2ЭС5К"), "(?:два|две) эс пять ка" to listOf("2ЭС5К"), "три эс пять ка" to listOf("3ЭС5К"), "четыре эс пять ка" to listOf("4ЭС5К"),
        "э пять ка" to listOf("Э5К"), "э пэ один эм" to listOf("ЭП1М"), "э пэ один пэ" to listOf("ЭП1П"), "э пэ один" to listOf("ЭП1"),
        "вэ эл восемьдесят пять" to listOf("ВЛ85"), "вэ эл восемьдесят эр" to listOf("ВЛ80р (1)", "ВЛ80р (1,5)"),
        "вэ эл восемьдесят эс" to listOf("ВЛ80с (1)", "ВЛ80с (1,5)", "ВЛ80с (2)"), "вэ эл восемьдесят тэ" to listOf("ВЛ80т")
    ).map { (said, names) -> Regex("$said(?= |$)") to names }
    /** Сколько секций — столько и электровозов в названии серии. */
    private val SECTIONS = mapOf(Regex("^(полтора|три секции)") to "(1,5)", Regex("^(две секции|один)(?= |$)") to "(1)", Regex("^(четыре секции|два)(?= |$)") to "(2)")
    internal val CITIES: Map<String, List<String>> = mapOf(
        "Чита" to listOf("чита"), "Н-Удинск" to listOf("нижнеудинск", "нижнеудинске"), "Улан-Удэ" to listOf("улан удэ"), "Боготол" to listOf("боготол"), "Иланская" to listOf("ирландская", "арилан скале"),
        "Могоча" to listOf("могучее", "могучая", "могучие", "могуч о"), "Магдагачи" to listOf("макдака чи", "макдака ч", "макдака"), "Хабаровск" to listOf("хабаровск"), "Белогорск" to listOf("белогорск"), "Иркутск" to listOf("иркутск"), "Вихоревка" to listOf("вихревого", "вихре в ка", "вихри в как"),
        "Карталы" to listOf("карталы"), "Смоляниново" to listOf("смольянинова"), "Абакан" to listOf("абакан"), "Северобайкальск" to listOf("северобайкальск")
    )
}
