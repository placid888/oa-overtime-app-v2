package tw.oaovertime

import android.content.Context
import java.time.LocalDate

/** 已送出日期，以及每筆活動在 app 內修改過的班別、類別、事由。 */
class EntryStore(context: Context) {
    private val prefs = context.getSharedPreferences("entries", Context.MODE_PRIVATE)

    fun isSubmitted(date: LocalDate): Boolean =
        prefs.getStringSet(KEY_SUBMITTED, emptySet())!!.contains(date.toString())

    fun setSubmitted(date: LocalDate, submitted: Boolean) {
        val set = HashSet(prefs.getStringSet(KEY_SUBMITTED, emptySet())!!)
        if (submitted) set.add(date.toString()) else set.remove(date.toString())
        prefs.edit().putStringSet(KEY_SUBMITTED, set).apply()
    }

    fun shift(key: String): Shift? =
        prefs.getString("shift_$key", null)?.let { runCatching { Shift.valueOf(it) }.getOrNull() }

    fun holiday(key: String): Boolean? =
        if (prefs.contains("holiday_$key")) prefs.getBoolean("holiday_$key", false) else null

    fun reason(key: String): String? = prefs.getString("reason_$key", null)

    fun saveShift(key: String, shift: Shift) = prefs.edit().putString("shift_$key", shift.name).apply()
    fun saveHoliday(key: String, holiday: Boolean) = prefs.edit().putBoolean("holiday_$key", holiday).apply()
    fun saveReason(key: String, reason: String) = prefs.edit().putString("reason_$key", reason).apply()

    /** 把日曆活動轉成清單項目，套用之前存過的修改。 */
    fun toEntry(e: CalendarEvent): OvertimeEntry {
        val start = CalendarRepository.toLocal(e.begin, e.allDay)
        val end = CalendarRepository.toLocal(e.end, e.allDay)
        val key = "${e.eventId}_${e.begin}"
        return OvertimeEntry(
            key = key,
            eventTitle = e.title,
            calendarName = e.calendarName,
            start = start,
            end = end,
            allDay = e.allDay,
            shift = shift(key) ?: OvertimeLogic.defaultShift(e.title, start),
            holiday = holiday(key) ?: OvertimeLogic.defaultHoliday(start.toLocalDate()),
            reason = reason(key) ?: OvertimeLogic.DEFAULT_REASON,
            submitted = isSubmitted(start.toLocalDate()),
        )
    }

    private companion object {
        const val KEY_SUBMITTED = "submitted_dates"
    }
}
