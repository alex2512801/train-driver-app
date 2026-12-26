package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NormRepairTest {

    private val norm = "IFERROR(VLOOKUP(\$CB\$3,'Нормы эл. эн.'!\$A\$6:\$CA\$26,MATCH(IF(\$D\$25&gt;0,\$CC\$3*2-1,\$CC\$3*2),'Нормы эл. эн.'!\$B\$4:\$CA\$4,0)%s,FALSE),\"\")"

    private fun sheet(norm: String) = "<sheetData><row r=\"3\"><c r=\"CC3\"><f>IF(AND(BA4&lt;6446,BA4&gt;6295,BA5&gt;6194,E10=\"нечетное\",E11=\"Восток\"),32,IF(AND(BA4&lt;6196,BA4&gt;6054,BA5&lt;5951,BA5&gt;5933,E10=\"нечетное\"),7,\"\"))</f></c></row><row r=\"8\"><c r=\"BV8\" s=\"5\"><f>$norm</f></c></row>" +
        "<row r=\"30\"><c r=\"BL30\" s=\"1\"><f t=\"shared\" ref=\"BL30:BL67\" si=\"9\">VLOOKUP(A30,\$AU\$1:\$AV\$55,2,0)</f></c><c r=\"BQ30\" s=\"2\"><f>IF(BO30=\"2ЭС5К\",BW30,BX30)</f></c></row>" +
        "<row r=\"31\"><c r=\"BL31\" s=\"1\"><f t=\"shared\" si=\"9\"/></c><c r=\"BQ31\" s=\"2\"><f>BX31</f></c></row></sheetData>"

    @Test
    fun formulasAreRepairedOnce() {
        val broken = sheet(norm.format(""))
        assertTrue(NormRepair.isNeeded(broken))
        val fixed = NormRepair.repair(broken)
        assertTrue(fixed, "<c r=\"BV8\" s=\"5\"><f>${norm.format("+1")}</f></c>" in fixed)
        assertTrue(fixed, "BA5&gt;6194,BA5&lt;6295,E10=\"нечетное\"" in fixed)
        assertTrue(fixed, "BA5&lt;5951,BA5&gt;5932,E10=\"нечетное\"),7" in fixed)
        assertTrue(fixed, "Данные!\$AL\$2:\$AM\$56" in fixed && "shared" !in fixed && "BX3" !in fixed && "\$AU" !in fixed)
        assertTrue(fixed, "<c r=\"BQ31\" s=\"2\"><f>IF(OR(BO31=" in fixed)
        for (formula in Regex("<f>(.*?)</f>").findAll(fixed)) assertEquals(formula.value.count { it == '(' }, formula.value.count { it == ')' })
        assertFalse(NormRepair.isNeeded(fixed))
        assertEquals(fixed, NormRepair.repair(fixed))
        assertEquals("<sheetData/>", NormRepair.repair("<sheetData/>"))
    }
}
