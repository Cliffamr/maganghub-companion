package dev.kalane.maganghub

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class TemplateWeekdayTest {
    private val id = "11111111-1111-4111-8111-111111111111"
    private fun template(weekdays: Set<Int>) = ReportTemplate(id, "Synthetic", "a".repeat(100), "b".repeat(100), "c".repeat(100), weekdays)

    @Test fun codesRoundTripAndMalformedOnesAreRejected() {
        assertEquals("1,3,5", AutoSubmitPolicy.weekdayCodes(setOf(5, 1, 3)))
        assertEquals(setOf(1, 3, 5), AutoSubmitPolicy.parseWeekdays("1,3,5"))
        assertEquals(emptySet<Int>(), AutoSubmitPolicy.parseWeekdays(""))
        listOf("0", "8", "1,1", "1,", ",1", "a", "1;2", "1,2,3,4,5,6,7,1", " 1").forEach { assertNull(it, AutoSubmitPolicy.parseWeekdays(it)) }
    }

    @Test fun labelAndMatchingFollowIsoWeekdays() {
        assertEquals("Setiap hari", AutoSubmitPolicy.weekdayLabel(emptySet()))
        assertEquals("Sen, Rab", AutoSubmitPolicy.weekdayLabel(setOf(3, 1)))
        val monday = LocalDate.parse("2026-12-14")
        assertTrue(AutoSubmitPolicy.appliesOn(template(emptySet()), monday))
        assertTrue(AutoSubmitPolicy.appliesOn(template(setOf(1)), monday))
        assertFalse(AutoSubmitPolicy.appliesOn(template(setOf(2, 3)), monday))
    }

    @Test fun backupKeepsWeekdaysAndOldBackupsStayReadable() {
        val withDays = TemplateBackup.decode(TemplateBackup.encode(listOf(template(setOf(2, 4)))))
        assertEquals(setOf(2, 4), withDays.single().weekdays)
        val plain = String(TemplateBackup.encode(listOf(template(emptySet()))), Charsets.UTF_8)
        assertFalse("Optional key is omitted when unused, so 0.7.x can still import it", plain.contains("weekdays"))
        assertEquals(emptySet<Int>(), TemplateBackup.decode(plain.toByteArray()).single().weekdays)
        val invalid = String(TemplateBackup.encode(listOf(template(setOf(2)))), Charsets.UTF_8).replace("\"weekdays\":\"2\"", "\"weekdays\":\"9\"")
        try { TemplateBackup.decode(invalid.toByteArray()); fail("Invalid weekday accepted") } catch (_: IllegalStateException) { } catch (_: IllegalArgumentException) { }
    }

    @Test fun mergeKeepsWeekdaysOfImportedTemplates() {
        val merged = TemplateBackup.merge(listOf(template(setOf(1))), listOf(template(setOf(5))))
        assertEquals(2, merged.size)
        assertEquals(setOf(5), merged.last().weekdays)
        assertNotEquals("Duplicate id is replaced", merged.first().id, merged.last().id)
    }
}
