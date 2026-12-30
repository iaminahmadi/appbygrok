package ir.ahmadi.nazrnameh

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class Nazr(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val note: String = "",
    val year: Int,
    val month: Int,
    val day: Int,
    val hour: Int = 9,
    val minute: Int = 0,
    val remind: Boolean = true,
    val done: Boolean = false,
    val calendarEventId: String? = null,
)

data class Book(
    val calendarId: String? = null,
    val accountEmail: String? = null,
    val syncCalendar: Boolean = false,
    val items: List<Nazr> = emptyList(),
)

/** پروندهٔ محلی nazr.json. یادآوری از همین فایل زمان‌بندی می‌شود، نه از سرور. */
object NazrStore {
    private fun file(context: Context) = File(context.filesDir, "nazr.json")

    @Synchronized
    fun load(context: Context): Book {
        val f = file(context)
        if (!f.exists()) return Book()
        return runCatching { parse(f.readText()) }.getOrElse { Book() }
    }

    @Synchronized
    fun save(context: Context, book: Book) {
        file(context).writeText(book.toJson().toString(2))
    }

    fun parse(text: String): Book {
        val root = JSONObject(text)
        val arr = root.optJSONArray("items") ?: JSONArray()
        val items = buildList {
            for (i in 0 until arr.length()) add(arr.getJSONObject(i).toNazr())
        }
        return Book(
            calendarId = root.optString("calendarId").ifBlank { null },
            accountEmail = root.optString("accountEmail").ifBlank { null },
            syncCalendar = root.optBoolean("syncCalendar", false),
            items = items,
        )
    }

    private fun Book.toJson(): JSONObject = JSONObject().apply {
        put("calendarId", calendarId ?: "")
        put("accountEmail", accountEmail ?: "")
        put("syncCalendar", syncCalendar)
        put("items", JSONArray().apply { items.forEach { put(it.toJson()) } })
    }

    private fun Nazr.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("note", note)
        put("year", year)
        put("month", month)
        put("day", day)
        put("hour", hour)
        put("minute", minute)
        put("remind", remind)
        put("done", done)
        put("calendarEventId", calendarEventId ?: "")
    }

    private fun JSONObject.toNazr(): Nazr = Nazr(
        id = optString("id").ifBlank { UUID.randomUUID().toString() },
        title = optString("title"),
        note = optString("note"),
        year = optInt("year"),
        month = optInt("month"),
        day = optInt("day"),
        hour = optInt("hour", 9),
        minute = optInt("minute", 0),
        remind = optBoolean("remind", true),
        done = optBoolean("done", false),
        calendarEventId = optString("calendarEventId").ifBlank { null },
    )
}
