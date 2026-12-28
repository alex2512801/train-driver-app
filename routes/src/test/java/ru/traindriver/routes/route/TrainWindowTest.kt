package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Экран ГИД: слова и места — как их отдал распознаватель на настоящем снимке; фамилия и табельный вымышлены. */
class TrainWindowTest {
    private val screen = """
        21@37,816 | 21@89,816
        2209D489@246,242
        3anpocbl..@566,219 | MakeTbl..@765,229 | 200-KM@915,236 | OTMeHa@1031,243
        HOMep@572,265 | IlpusHaKM@713,275 | VHIeKC@980,288 | OnepaIMA@1195,305 | BpeMA@1392,312
        2707@583,319
        CyMMa@637,426 | xona/cro@790,435 | AHOK@973,442 | akT:@1077,446 | 05:44@1190,452 | HOPM:@1320,458 | 03:07@1452,464
        12@1465,426 | :45@1501,427
        McTOVHVK:@538,468 | CIIB@778,474 | YepH3ön2@893,483 | ->@1099,489 | YepHEII3@1179,494
        Macca@535,510 | IMHa@665,514 | (IJIMHa@831,521 | c@985,525 | JIOK=75)@1028,530
        Bar@820,558 | (6es@899,561 | HIJIM)@1005,566
        1714@564,546
        71@703,570
        IIB/@700,635
        Mop@530,667 | 71@631,669 | 71@725,671
        21@477,827 | 39C5K@519,830
        39C5K@526,870
        71@846,596
        Oceă:284@529,712 | (71x4)@753,718 | T/OCb:@930,724
        Cepua,@527,757 | HOMep@720,767
        39C5K@529,792 | 11521@744,798
        11522@742,837
        9832@900,337 | 136@1014,343 | 9309@1104,349 | I@1224,354 | 28@1302,359 | gex@1366,363 | 15:23@1455,369 | 10@1615,377
        11523@741,874
        6,04@1114,728 | Passo3:@1223,734
        ToIOBa:63023774@1251,543 | XBOCT:@1604,552 | 62871710@1736,558
        1@907,801 | 9602@975,803 | 193/6010@1087,807 | 12345@1308,812 | 9405@1437,815 | 08:15@1544,818
        7:08@1690,823 | KOTOB@1791,827
        Tap.yu:98320@522,917 | CTpeIKOB@830,922 | -@1037,924 | 93090@1082,925 | uepexoBO@1212,929
        MOTOA-3AI@524,958 | (95082)@776,962 | -@944,963 | HEPHEIIEBCK-3AB@987,967 | (94910)@1308,971
        F5nporHO3@535,1065 | Ctrl/F2@692,1066 | F2HasH@805,1067
        201@2436,344
    """.trimIndent()

    private fun lines(text: String) = text.lines().filter { it.isNotBlank() }.map { line ->
        line.split(" | ").map { word ->
            val (name, place) = word.trim().split("@")
            val (x, y) = place.split(",").map { it.toFloat() }
            MeterScreen.Word(name, x, y, x + 20 * name.length)
        }
    }

    private fun read(vararg changes: Pair<String, String>) = TrainWindow.read(lines(changes.fold(screen) { text, (from, to) ->
        assertTrue(from, from in text)
        text.replace(from, to)
    }))

    private val depots = listOf("ТЧЭ-3 Чита Заб ж.д.", "ТЧЭ-2 Н-Удинск В-С ж.д.", "ТЧЭ-2 Хабаровск Д-В ж.д.")

    @Test
    fun wholeWindow() {
        val train = read()!!
        assertEquals(emptyList<String>(), train.warnings)
        val fields = TrainFields.of(train, depots, listOf("Сидоров", "КОТОВ А.Б.", "Петров"))
        assertEquals(
            TrainFields("2707", "0", "1714", "284", "71", "3ЭС5К", "1152", "ТЧЭ-2 Хабаровск Д-В ж.д.", "ТЧЭ-5", "Котов А. Б.", emptyList()), fields
        )
    }

    @Test
    fun loadedTrainHasNetto() {
        val loaded = "1714@564,546" to "7065@564,546\n        4989@564,586"
        val train = read(loaded, "Mop@530,667 | 71@631,669 | 71@725,671" to "Tp@530,667 | 71@631,669", "6,04@1114" to "24,88@1114")!!
        assertEquals(listOf("4989", "7065"), listOf(train.nettoT, train.bruttoT))
        assertEquals(emptyList<String>(), train.warnings)
        // Нетто не прочиталось, а поезд не порожний: нуля не выдумываем.
        assertNull(read("Mop@530,667 | 71@631,669 | 71@725,671" to "Mop@530,667 | 12@631,669")!!.nettoT)
    }

    @Test
    fun whatDoesNotAgreeIsShown() {
        val heavy = read("1714@" to "7714@")!!
        assertNull(heavy.bruttoT)
        assertTrue(heavy.warnings.single().startsWith("Вес прочитался как 7714"))
        assertNull(read("Oceă:284" to "Oceă:234")!!.axles)
        val short = read("71@703" to "11@703")!!
        assertNull(short.condLength)
        assertTrue(short.warnings.single().startsWith("Условная длина"))
        assertEquals("1152", read("11522@" to "115229@")!!.locoNumber)
        // Прочитанная цифра серии не сходится с числом секций.
        assertNull(read("39C5K@529,792" to "29C5K@529,792")!!.series)
        val fields = TrainFields.of(read("9602@" to "9608@", "9405@" to "9205@")!!, depots, emptyList())
        assertEquals(listOf(null, null), listOf(fields.depot, fields.crew))
        assertTrue(fields.warnings[0].contains("9608") && fields.warnings[1].contains("9205"))
    }

    @Test
    fun pairOfVl80() {
        val train = read("39C5K@529,792 | 11521@" to "BJ80P@529,792 | 16141@", "11522@" to "16142@", "11523@" to "17431@")!!
        assertEquals(listOf("ВЛ80р (1,5)", "1614/1743"), listOf(train.series, train.locoNumber))
        // Отдельная секция бывает и первой: порядок — как на экране.
        assertEquals("1592/1676", read("39C5K@529,792 | 11521@" to "BJ80P@529,792 | 15922@", "11522@" to "16761@", "11523@" to "16762@")!!.locoNumber)
        // У 3ЭС5К секции одного электровоза: другой номер — ошибка чтения, а не второй электровоз.
        val misread = read("11522@" to "11622@")!!
        assertNull(misread.locoNumber)
        assertTrue(misread.warnings.single().contains("1152, 1162"))
    }

    @Test
    fun otherPicturesAreRefused() {
        assertNull(TrainWindow.read(emptyList()))
        assertNull(TrainWindow.read(lines("N1:@170,975 | 10040484.8@330,975\nN2:@170,1060 | 9898182.4@330,1060")))
        assertNull(MeterScreen.read(lines(screen)))
    }

    @Test
    fun surnames() {
        val names = listOf("Иванов", "Петров", "Ковалёв", "Шишкин", "Жуков")
        fun found(read: String) = LookAlike.best(read, names) { it }
        assertEquals(listOf("Иванов", "Петров", "Ковалёв", "Шишкин", "Жуков"), listOf("HBAHOB", "IIETPOB", "KOBAJIEB", "IIIHIIIKHH", "XYKOB").map { found(it) })
        assertNull(found("CMHPHOB"))
        // Г и Т прочитаны одинаково, а похожи обе фамилии: не выбираем.
        assertNull(LookAlike.best("ETOPOB", listOf("Егоров", "Еторов")) { it })
        assertEquals(listOf("ПЕТРОВ", "ИВАНОВ", "КОТОВ"), listOf("IIETPOB", "HBAHOB", "KOTOB").map { LookAlike.guess(it) })
        assertNotNull(TrainFields.of(read()!!, depots, emptyList()).warnings.singleOrNull())
    }
}
