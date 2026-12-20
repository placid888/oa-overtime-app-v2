package tw.oaovertime

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

enum class Shift(val label: String) { EARLY("早班"), NIGHT("夜班") }

/** 從日曆讀到的一筆加班活動，加上使用者可改的班別、類別、事由。 */
data class OvertimeEntry(
    val key: String,
    val eventTitle: String,
    val calendarName: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val allDay: Boolean,
    var shift: Shift,
    var holiday: Boolean,
    var reason: String,
    var selected: Boolean = false,
    var submitted: Boolean = false,
) {
    val date: LocalDate get() = start.toLocalDate()
    val subject: String get() = OvertimeLogic.subject(date)
    val hoursText: String get() = OvertimeLogic.hoursText(start, end)
    val category: String get() = OvertimeLogic.category(holiday)

    /** 不能自動填的原因；null 表示可以填。 */
    val problem: String?
        get() = when {
            allDay -> "全天活動沒有起訖時間，請在日曆改成有時間的活動"
            !end.isAfter(start) -> "結束時間不晚於開始時間"
            else -> null
        }
}

object OvertimeLogic {
    const val DEFAULT_REASON = "同事請假代班"
    const val COMPENSATION = "加班費"
    private val TIME = DateTimeFormatter.ofPattern("HH:mm")
    private val WEEKDAY = arrayOf("一", "二", "三", "四", "五", "六", "日")

    /** 民國年/月/日，月日補零，例如 115/12/18。 */
    fun rocDate(d: LocalDate): String =
        "%d/%02d/%02d".format(d.year - 1911, d.monthValue, d.dayOfMonth)

    fun subject(d: LocalDate): String = rocDate(d) + "加班"

    fun weekday(d: LocalDate): String = WEEKDAY[d.dayOfWeek.value - 1]

    fun minutes(start: LocalDateTime, end: LocalDateTime): Long =
        Duration.between(start, end).toMinutes()

    /** 合計時數，去掉多餘的 0：4、3.5、1.25。 */
    fun hoursText(start: LocalDateTime, end: LocalDateTime): String =
        BigDecimal(minutes(start, end))
            .divide(BigDecimal(60), 2, RoundingMode.HALF_UP)
            .stripTrailingZeros()
            .toPlainString()

    fun timeRange(start: LocalDateTime, end: LocalDateTime): String {
        val nextDay = if (end.toLocalDate().isAfter(start.toLocalDate())) "（隔天）" else ""
        return "${start.format(TIME)}–$nextDay${end.format(TIME)}"
    }

    /** 星期日預設為假日；國定假日請使用者在清單上手動切換。 */
    fun defaultHoliday(d: LocalDate): Boolean = d.dayOfWeek == DayOfWeek.SUNDAY

    fun category(holiday: Boolean): String = if (holiday) "假日加班" else "平日加班"

    /** 標題寫明早班/夜班就照標題；否則 05:00–16:59 開始算早班，其餘夜班。 */
    fun defaultShift(title: String, start: LocalDateTime): Shift = when {
        title.contains("夜班") -> Shift.NIGHT
        title.contains("早班") -> Shift.EARLY
        start.hour in 5..16 -> Shift.EARLY
        else -> Shift.NIGHT
    }
}
