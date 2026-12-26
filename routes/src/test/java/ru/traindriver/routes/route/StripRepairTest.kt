package ru.traindriver.routes.route

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StripRepairTest {
    private val sheet = "<dimension ref=\"A1:CR150\"/><cols><col min=\"96\" max=\"96\" hidden=\"1\"/><col min=\"97\" max=\"109\" width=\"9\" style=\"5\"/></cols><sheetData>" +
        "<row r=\"1\" spans=\"1:96\"><c r=\"AG1\" t=\"str\"><f>IF(\$AY\$38=\"\",\"\",HOUR(\$AY\$39))</f><v>1</v></c></row>" +
        "<row r=\"30\" spans=\"1:96\"><c r=\"K30\" s=\"7\"/><c r=\"AY30\"><f>B30</f></c><c r=\"CR30\" t=\"str\"><f t=\"shared\" ref=\"CR30:CR61\" si=\"2\">A30&amp;B30&amp;C30&amp;D30&amp;G30</f><v>x</v></c></row>" +
        "<row r=\"31\" spans=\"1:96\"><c r=\"K31\" s=\"7\"/><c r=\"CR31\" t=\"str\"><f t=\"shared\" si=\"2\"/><v/></c></row></sheetData><dataValidation sqref=\"K30:K67\"/>"

    @Test
    fun columnIsAddedOnce() {
        assertTrue(StripRepair.isNeeded(sheet))
        val fixed = StripRepair.repair(sheet)
        assertTrue(fixed, ">A30&amp;CT30&amp;CU30&amp;CV30&amp;G30</f>" in fixed && "<f t=\"shared\" si=\"2\"/>" in fixed && "<f>B30</f>" in fixed)
        assertTrue(fixed, "IF(\$CU\$28=\"\",\"\",HOUR(\$CT\$28))" in fixed)
        assertTrue(fixed, "<c r=\"CS30\" s=\"7\"/>" in fixed && "sqref=\"K30:K67 CS30:CS67\"" in fixed)
        assertTrue(fixed, "<col min=\"97\" max=\"97\" width=\"9\" style=\"5\"/><col hidden=\"1\" min=\"98\" max=\"100\" width=\"9\" style=\"5\"/><col min=\"101\" max=\"109\" width=\"9\" style=\"5\"/>" in fixed)
        assertFalse(StripRepair.isNeeded(fixed))
        assertEquals(fixed, StripRepair.repair(fixed))
        // Чужие записи в этих столбцах не затираются.
        val occupied = sheet.replace("</row></sheetData>", "<c r=\"CS31\"><v>5</v></c></row></sheetData>")
        assertEquals(occupied, StripRepair.repair(occupied))
    }
}
