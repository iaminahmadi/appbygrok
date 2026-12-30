package ir.ahmadi.nazrnameh

import android.app.Activity
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import android.app.PendingIntent
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.format.DateTimeFormatter

private const val driveFile = "https://www.googleapis.com/auth/drive.file"
private const val calendarApp = "https://www.googleapis.com/auth/calendar.app.created"

object GoogleSync {
    suspend fun signIn(activity: Activity): String {
        val clientId = BuildConfig.WEB_CLIENT_ID
        if (clientId.isBlank()) {
            error("شناسهٔ کلاینت وب خالی است. NAZR_WEB_CLIENT_ID را در local.properties بگذارید و دوباره بسازید.")
        }
        val option = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(false)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(option)
            .build()
        val result = CredentialManager.create(activity).getCredential(activity, request)
        val cred = GoogleIdTokenCredential.createFrom(result.credential.data)
        return cred.id
    }

    class NeedsConsent(val pending: PendingIntent) : Exception("اجازهٔ درایو و تقویم لازم است.")

    /** اجازهٔ تعاملی را صفحه با Activity Result باز می‌کند. */
    fun authorizationRequest(): AuthorizationRequest = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(driveFile), Scope(calendarApp)))
        .build()

    suspend fun accessToken(activity: Activity): String {
        val client = Identity.getAuthorizationClient(activity)
        val result = client.authorize(authorizationRequest()).await()
        result.accessToken?.takeIf { it.isNotBlank() }?.let { return it }
        val pending = result.pendingIntent
        if (result.hasResolution() && pending != null) throw NeedsConsent(pending)
        error("توکن دسترسی از گوگل نیامد.")
    }

    fun tokenFromIntent(activity: Activity, data: android.content.Intent?): String {
        val result = Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data)
        return result.accessToken ?: error("توکن بعد از اجازه خالی بود.")
    }

    fun push(token: String, book: Book): Book {
        val folder = ensureFolder(token)
        uploadJson(token, folder, book)
        if (!book.syncCalendar) return book
        return syncCalendar(token, book)
    }

    fun pull(token: String): Book {
        val folder = findFolder(token) ?: error("پوشهٔ نذرنامه روی درایو پیدا نشد.")
        val fileId = findChild(token, folder, "nazr.json") ?: error("nazr.json روی درایو نیست.")
        val text = http("GET", "https://www.googleapis.com/drive/v3/files/$fileId?alt=media", token)
        return NazrStore.parse(text)
    }

    private fun ensureFolder(token: String): String = findFolder(token) ?: run {
        val body = JSONObject()
            .put("name", "نذرنامه")
            .put("mimeType", "application/vnd.google-apps.folder")
            .toString()
        val created = JSONObject(http("POST", "https://www.googleapis.com/drive/v3/files", token, body))
        created.getString("id")
    }

    private fun findFolder(token: String): String? {
        val q = "name = 'نذرنامه' and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
        return firstFileId(token, q)
    }

    private fun findChild(token: String, parent: String, name: String): String? {
        val q = "name = '$name' and '$parent' in parents and trashed = false"
        return firstFileId(token, q)
    }

    private fun firstFileId(token: String, query: String): String? {
        val url = "https://www.googleapis.com/drive/v3/files?spaces=drive&fields=files(id)&q=" +
            URLEncoder.encode(query, "UTF-8")
        val files = JSONObject(http("GET", url, token)).optJSONArray("files") ?: JSONArray()
        if (files.length() == 0) return null
        return files.getJSONObject(0).getString("id")
    }

    private fun uploadJson(token: String, folder: String, book: Book) {
        val json = JSONObject().apply {
            put("calendarId", book.calendarId ?: "")
            put("accountEmail", book.accountEmail ?: "")
            put("syncCalendar", book.syncCalendar)
            put("items", JSONArray().apply {
                book.items.forEach { n ->
                    put(JSONObject().apply {
                        put("id", n.id)
                        put("title", n.title)
                        put("note", n.note)
                        put("year", n.year)
                        put("month", n.month)
                        put("day", n.day)
                        put("hour", n.hour)
                        put("minute", n.minute)
                        put("remind", n.remind)
                        put("done", n.done)
                        put("calendarEventId", n.calendarEventId ?: "")
                    })
                }
            })
        }.toString()
        val existing = findChild(token, folder, "nazr.json")
        if (existing == null) {
            val boundary = "nazrnameh"
            val meta = JSONObject()
                .put("name", "nazr.json")
                .put("mimeType", "application/json")
                .put("parents", JSONArray().put(folder))
                .toString()
            val body = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n" +
                "--$boundary\r\nContent-Type: application/json\r\n\r\n$json\r\n--$boundary--"
            http(
                "POST",
                "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart",
                token,
                body,
                "multipart/related; boundary=$boundary",
            )
        } else {
            http(
                "PATCH",
                "https://www.googleapis.com/upload/drive/v3/files/$existing?uploadType=media",
                token,
                json,
            )
        }
    }

    private fun syncCalendar(token: String, book: Book): Book {
        val cal = book.calendarId?.takeIf { it.isNotBlank() } ?: createCalendar(token)
        val items = book.items.map { nazr ->
            if (nazr.done) return@map nazr
            val start = nazrInstant(nazr) ?: return@map nazr
            val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")
            val body = JSONObject()
                .put("summary", nazr.title)
                .put("description", nazr.note)
                .put("start", JSONObject().put("dateTime", start.format(fmt)).put("timeZone", "Asia/Tehran"))
                .put("end", JSONObject().put("dateTime", start.plusHours(1).format(fmt)).put("timeZone", "Asia/Tehran"))
                .toString()
            val eventId = nazr.calendarEventId
            val id = if (eventId.isNullOrBlank()) {
                val created = JSONObject(
                    http("POST", "https://www.googleapis.com/calendar/v3/calendars/$cal/events", token, body),
                )
                created.getString("id")
            } else {
                http(
                    "PATCH",
                    "https://www.googleapis.com/calendar/v3/calendars/$cal/events/$eventId",
                    token,
                    body,
                )
                eventId
            }
            nazr.copy(calendarEventId = id)
        }
        return book.copy(calendarId = cal, items = items)
    }

    private fun createCalendar(token: String): String {
        val body = JSONObject().put("summary", "نذرنامه").put("timeZone", "Asia/Tehran").toString()
        val created = JSONObject(http("POST", "https://www.googleapis.com/calendar/v3/calendars", token, body))
        return created.getString("id")
    }

    fun deleteEvent(token: String, calendarId: String?, eventId: String?) {
        if (calendarId.isNullOrBlank() || eventId.isNullOrBlank()) return
        runCatching {
            http("DELETE", "https://www.googleapis.com/calendar/v3/calendars/$calendarId/events/$eventId", token)
        }
    }

    private fun http(
        method: String,
        url: String,
        token: String,
        body: String? = null,
        contentType: String = "application/json; charset=UTF-8",
    ): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20000
            readTimeout = 20000
            setRequestProperty("Authorization", "Bearer $token")
            if (method == "PATCH") {
                requestMethod = "POST"
                setRequestProperty("X-HTTP-Method-Override", "PATCH")
            } else {
                requestMethod = method
            }
            if (body != null && method != "DELETE") {
                doOutput = true
                setRequestProperty("Content-Type", contentType)
            }
        }
        if (body != null && method != "DELETE") {
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.use { it.readText() }.orEmpty()
        if (code !in 200..299) error(humanize(code, text))
        return text
    }

    private fun humanize(code: Int, text: String): String {
        val lower = text.lowercase()
        return when {
            "accessnotconfigured" in lower || "has not been used" in lower || "service_disabled" in lower ->
                "API درایو یا تقویم در Google Cloud خاموش است."
            code == 401 || code == 403 -> "اجازه کافی نیست یا توکن منقضی شده. دوباره وارد شوید."
            "invalid_client" in lower -> "شناسهٔ کلاینت گوگل نامعتبر است."
            else -> "خطای گوگل ($code)."
        }
    }
}
