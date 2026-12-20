package tw.oaovertime

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 一個框架回傳的擷取結果。 */
data class FramePart(val origin: String, val isMainFrame: Boolean, val json: JSONObject)

/**
 * 把一次擷取的所有框架寫成一個 zip：
 *   index.txt          框架清單與網址
 *   frameNN.html       框架 HTML（密碼欄 value 已移除）
 *   frameNN_fields.json 欄位清單（name/id/label/選項/目前值）
 */
object DumpWriter {
    private val TS = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")

    fun dumpDir(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "dumps").apply { mkdirs() }

    fun write(context: Context, parts: List<FramePart>, framesAsked: Int, mainUrl: String?): File {
        val now = LocalDateTime.now()
        val zip = File(dumpDir(context), "oa_dump_${now.format(TS)}.zip")
        val ordered = parts.sortedWith(compareByDescending<FramePart> { it.isMainFrame })
        ZipOutputStream(FileOutputStream(zip)).use { z ->
            val index = StringBuilder()
            index.append("OA 頁面擷取 ").append(now).append('\n')
            index.append("主頁網址：").append(mainUrl ?: "(未知)").append('\n')
            index.append("回應框架：").append(parts.size).append(" / 已登記 ").append(framesAsked).append('\n')
            if (parts.size < framesAsked) {
                index.append("（有框架未回應，可能已被關閉或仍在載入）\n")
            }
            index.append('\n')
            ordered.forEachIndexed { i, p ->
                val base = "frame%02d".format(i + 1)
                val j = p.json
                index.append(base)
                    .append(if (p.isMainFrame) "  [主框架]" else "")
                    .append("\n  origin: ").append(p.origin)
                    .append("\n  url:    ").append(j.optString("url"))
                    .append("\n  name:   ").append(j.optString("name"))
                    .append("\n  title:  ").append(j.optString("title"))
                    .append("\n  欄位數: ").append(j.optJSONArray("fields")?.length() ?: 0)
                if (j.has("error")) index.append("\n  錯誤:   ").append(j.optString("error"))
                index.append("\n\n")
                put(z, "$base.html", j.optString("html"))
                val meta = JSONObject()
                    .put("origin", p.origin)
                    .put("isMainFrame", p.isMainFrame)
                    .put("url", j.optString("url"))
                    .put("name", j.optString("name"))
                    .put("title", j.optString("title"))
                    .put("childFrames", j.optJSONArray("frames"))
                    .put("fields", j.optJSONArray("fields"))
                put(z, "${base}_fields.json", meta.toString(2))
            }
            put(z, "index.txt", index.toString())
        }
        return zip
    }

    private fun put(z: ZipOutputStream, name: String, content: String) {
        z.putNextEntry(ZipEntry(name))
        z.write(content.toByteArray(Charsets.UTF_8))
        z.closeEntry()
    }
}
