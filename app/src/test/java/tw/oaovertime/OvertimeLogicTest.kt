package tw.oaovertime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class OvertimeLogicTest {
    private fun t(s: String) = LocalDateTime.parse(s)

    @Test fun subjectUsesRocYear() {
        assertEquals("115/12/18加班", OvertimeLogic.subject(LocalDate.of(2026, 12, 18)))
        assertEquals("116/01/05加班", OvertimeLogic.subject(LocalDate.of(2027, 1, 5)))
    }

    @Test fun hours() {
        assertEquals("4", OvertimeLogic.hoursText(t("2026-12-18T08:00"), t("2026-12-18T12:00")))
        assertEquals("3.5", OvertimeLogic.hoursText(t("2026-12-18T17:30"), t("2026-12-18T21:00")))
        assertEquals("8", OvertimeLogic.hoursText(t("2026-12-18T20:00"), t("2026-12-19T04:00")))
    }

    @Test fun timeRangeMarksNextDay() {
        assertEquals("20:00–（隔天）04:00", OvertimeLogic.timeRange(t("2026-12-18T20:00"), t("2026-12-19T04:00")))
    }

    @Test fun holidayDefaultsToSundayOnly() {
        assertTrue(OvertimeLogic.defaultHoliday(LocalDate.of(2026, 12, 20)))  // 日
        assertFalse(OvertimeLogic.defaultHoliday(LocalDate.of(2026, 12, 19))) // 六
        assertEquals("假日加班", OvertimeLogic.category(true))
        assertEquals("平日加班", OvertimeLogic.category(false))
    }

    @Test fun shiftPrefersTitle() {
        assertEquals(Shift.NIGHT, OvertimeLogic.defaultShift("加班 夜班", t("2026-12-18T08:00")))
        assertEquals(Shift.EARLY, OvertimeLogic.defaultShift("加班", t("2026-12-18T08:00")))
        assertEquals(Shift.NIGHT, OvertimeLogic.defaultShift("加班", t("2026-12-18T20:00")))
    }
}
