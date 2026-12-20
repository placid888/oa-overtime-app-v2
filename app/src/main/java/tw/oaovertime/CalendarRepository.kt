package tw.oaovertime

import android.content.ContentUris
import android.content.Context
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Instances
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

data class CalendarEvent(
    val eventId: Long,
    val title: String,
    val begin: Long,
    val end: Long,
    val allDay: Boolean,
    val calendarName: String,
)

class CalendarRepository(private val context: Context) {

    /** 讀取期間內（含重複活動展開）標題含「加班」的活動。需要 READ_CALENDAR 權限。 */
    fun findOvertimeEvents(from: Instant, to: Instant): List<CalendarEvent> {
        val uri = Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, from.toEpochMilli())
            ContentUris.appendId(it, to.toEpochMilli())
        }.build()
        val projection = arrayOf(
            Instances.EVENT_ID,
            Instances.TITLE,
            Instances.BEGIN,
            Instances.END,
            Instances.ALL_DAY,
            Instances.CALENDAR_DISPLAY_NAME,
        )
        val selection = "${Instances.TITLE} LIKE ? AND " +
            "(${Instances.STATUS} IS NULL OR ${Instances.STATUS} != ${Events.STATUS_CANCELED})"
        val result = mutableListOf<CalendarEvent>()
        context.contentResolver.query(
            uri, projection, selection, arrayOf("%加班%"), "${Instances.BEGIN} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                result += CalendarEvent(
                    eventId = c.getLong(0),
                    title = c.getString(1).orEmpty(),
                    begin = c.getLong(2),
                    end = c.getLong(3),
                    allDay = c.getInt(4) == 1,
                    calendarName = c.getString(5).orEmpty(),
                )
            }
        } ?: error("無法查詢日曆（ContentResolver 回傳 null）")
        return result
    }

    companion object {
        /** 全天活動在日曆裡以 UTC 午夜存放，要用 UTC 轉日期，否則會差一天。 */
        fun toLocal(millis: Long, allDay: Boolean): LocalDateTime =
            if (allDay) LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneOffset.UTC)
            else LocalDateTime.ofInstant(Instant.ofEpochMilli(millis), ZoneId.systemDefault())
    }
}
