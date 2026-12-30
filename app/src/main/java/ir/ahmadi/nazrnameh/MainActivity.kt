package ir.ahmadi.nazrnameh

import android.Manifest
import android.app.Activity
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.time.ZonedDateTime

private val Ink = Color(0xFF14352C)
private val Gold = Color(0xFFC4A265)
private val Cream = Color(0xFFF6F1E6)
private val Vazir = FontFamily(Font(R.font.vazir))
private val months = listOf(
    "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
    "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند",
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        rescheduleAll(this)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme(
                    colorScheme = lightColorScheme(
                        primary = Ink,
                        secondary = Gold,
                        background = Cream,
                        surface = Color.White,
                    ),
                    typography = MaterialTheme.typography.run {
                        copy(
                            bodyLarge = bodyLarge.copy(fontFamily = Vazir),
                            bodyMedium = bodyMedium.copy(fontFamily = Vazir),
                            titleLarge = titleLarge.copy(fontFamily = Vazir),
                            titleMedium = titleMedium.copy(fontFamily = Vazir),
                        )
                    },
                ) {
                    NazrApp()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NazrApp() {
    val activity = LocalContext.current as Activity
    val scope = rememberCoroutineScope()
    var book by remember { mutableStateOf(NazrStore.load(activity)) }
    var editing by remember { mutableStateOf<Nazr?>(null) }
    var token by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun persist(next: Book) {
        NazrStore.save(activity, next)
        book = next
        rescheduleAll(activity)
    }

    val notify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode != Activity.RESULT_OK) {
            status = "اجازه داده نشد."
            return@rememberLauncherForActivityResult
        }
        runCatching { GoogleSync.tokenFromIntent(activity, res.data) }
            .onSuccess { token = it; status = "اجازهٔ درایو و تقویم گرفته شد." }
            .onFailure { status = it.message ?: "خطا" }
    }

    fun ensureToken(then: (String) -> Unit) {
        val have = token
        if (have != null) {
            then(have)
            return
        }
        scope.launch {
            busy = true
            val got = runCatching { GoogleSync.accessToken(activity) }
            busy = false
            got.onSuccess { token = it; then(it) }
            got.onFailure { err ->
                val pending = (err as? GoogleSync.NeedsConsent)?.pending
                if (pending != null) {
                    consent.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                } else {
                    status = err.message ?: "خطا"
                }
            }
        }
    }

    if (editing != null) {
        Editor(
            initial = editing!!,
            onCancel = { editing = null },
            onSave = { nazr ->
                val rest = book.items.filterNot { it.id == nazr.id }
                persist(book.copy(items = listOf(nazr) + rest))
                editing = null
            },
            onDelete = { nazr ->
                cancelOne(activity, nazr)
                if (token != null && nazr.calendarEventId != null) {
                    scope.launch(Dispatchers.IO) {
                        runCatching { GoogleSync.deleteEvent(token!!, book.calendarId, nazr.calendarEventId) }
                    }
                }
                persist(book.copy(items = book.items.filterNot { it.id == nazr.id }))
                editing = null
            },
        )
        return
    }

    Scaffold(
        containerColor = Cream,
        topBar = {
            TopAppBar(
                title = { Text("نذرنامه", fontFamily = Vazir, color = Cream) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Ink),
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                containerColor = Gold,
                contentColor = Ink,
                onClick = {
                    if (Build.VERSION.SDK_INT >= 33) notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                    val now = ZonedDateTime.now(ZoneId.of("Asia/Tehran"))
                    val j = Jalali.toJalali(now.year, now.monthValue, now.dayOfMonth)
                    editing = Nazr(title = "", year = j.year, month = j.month, day = j.day)
                },
            ) { Text("＋", fontSize = 22.sp) }
        },
    ) { pad ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(pad).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Canvas(Modifier.fillMaxWidth().height(28.dp)) {
                    val path = Path().apply {
                        moveTo(0f, size.height)
                        lineTo(size.width * 0.5f, 0f)
                        lineTo(size.width, size.height)
                        close()
                    }
                    drawPath(path, Gold.copy(alpha = 0.85f))
                    drawCircle(Ink, 4.dp.toPx(), Offset(size.width / 2, size.height * 0.55f))
                }
                Text(status.ifBlank { book.accountEmail ?: "یادآوری روی همین گوشی است." }, fontFamily = Vazir, color = Ink)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("تقویم گوگل", fontFamily = Vazir, modifier = Modifier.weight(1f))
                    Switch(checked = book.syncCalendar, onCheckedChange = { persist(book.copy(syncCalendar = it)) })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        scope.launch {
                            busy = true
                            val mail = runCatching { GoogleSync.signIn(activity) }
                            busy = false
                            mail.onSuccess { persist(book.copy(accountEmail = it)); status = it }
                            mail.onFailure { status = it.message ?: "ورود نشد" }
                        }
                    }, enabled = !busy) { Text("ورود", fontFamily = Vazir) }
                    OutlinedButton(onClick = { ensureToken { status = "آمادهٔ همگام‌سازی." } }, enabled = !busy) {
                        Text("اجازه", fontFamily = Vazir)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        ensureToken { t ->
                            scope.launch {
                                busy = true
                                val pushed = withContext(Dispatchers.IO) { runCatching { GoogleSync.push(t, book) } }
                                busy = false
                                pushed.onSuccess { persist(it); status = "روی درایو ذخیره شد." }
                                pushed.onFailure { status = it.message ?: "ارسال نشد" }
                            }
                        }
                    }, enabled = !busy) { Text("ارسال", fontFamily = Vazir) }
                    Button(onClick = {
                        ensureToken { t ->
                            scope.launch {
                                busy = true
                                val pulled = withContext(Dispatchers.IO) { runCatching { GoogleSync.pull(t) } }
                                busy = false
                                pulled.onSuccess { persist(it); status = "از درایو خوانده شد." }
                                pulled.onFailure { status = it.message ?: "دریافت نشد" }
                            }
                        }
                    }, enabled = !busy) { Text("دریافت", fontFamily = Vazir) }
                }
            }
            if (book.items.isEmpty()) {
                item { Text("هنوز نذری نیست. دکمهٔ به‌علاوه را بزنید.", fontFamily = Vazir, modifier = Modifier.padding(top = 12.dp)) }
            }
            items(book.items, key = { it.id }) { nazr ->
                Card(
                    onClick = { editing = nazr },
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(nazr.title.ifBlank { "بدون عنوان" }, fontFamily = Vazir, color = Ink)
                        val month = months.getOrNull(nazr.month - 1) ?: nazr.month.toString()
                        Text(
                            "${nazr.day} $month ${nazr.year}  ${"%02d".format(nazr.hour)}:${"%02d".format(nazr.minute)}" +
                                (if (nazr.done) "  · انجام‌شده" else ""),
                            fontFamily = Vazir,
                            color = Ink.copy(alpha = 0.75f),
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(72.dp)) }
        }
    }
}

@Composable
private fun Editor(initial: Nazr, onCancel: () -> Unit, onSave: (Nazr) -> Unit, onDelete: (Nazr) -> Unit) {
    var title by remember { mutableStateOf(initial.title) }
    var note by remember { mutableStateOf(initial.note) }
    var year by remember { mutableStateOf(initial.year.toString()) }
    var month by remember { mutableStateOf(initial.month.toString()) }
    var day by remember { mutableStateOf(initial.day.toString()) }
    var hour by remember { mutableStateOf(initial.hour.toString()) }
    var minute by remember { mutableStateOf(initial.minute.toString()) }
    var remind by remember { mutableStateOf(initial.remind) }
    var done by remember { mutableStateOf(initial.done) }
    var error by remember { mutableStateOf("") }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (initial.title.isBlank() && initial.note.isBlank()) "نذر تازه" else "ویرایش", fontFamily = Vazir, color = Ink, fontSize = 22.sp)
        OutlinedTextField(title, { title = it }, label = { Text("عنوان", fontFamily = Vazir) }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(note, { note = it }, label = { Text("یادداشت", fontFamily = Vazir) }, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(year, { year = it }, label = { Text("سال", fontFamily = Vazir) }, modifier = Modifier.weight(1f))
            OutlinedTextField(month, { month = it }, label = { Text("ماه", fontFamily = Vazir) }, modifier = Modifier.weight(1f))
            OutlinedTextField(day, { day = it }, label = { Text("روز", fontFamily = Vazir) }, modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(hour, { hour = it }, label = { Text("ساعت", fontFamily = Vazir) }, modifier = Modifier.weight(1f))
            OutlinedTextField(minute, { minute = it }, label = { Text("دقیقه", fontFamily = Vazir) }, modifier = Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("یادآوری روی گوشی", fontFamily = Vazir, modifier = Modifier.weight(1f))
            Switch(remind, { remind = it })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("انجام شد", fontFamily = Vazir, modifier = Modifier.weight(1f))
            Switch(done, { done = it })
        }
        if (error.isNotBlank()) Text(error, color = Color(0xFF8C2F2F), fontFamily = Vazir)
        Row {
            Button(onClick = {
                val y = year.toIntOrNull()
                val m = month.toIntOrNull()
                val d = day.toIntOrNull()
                val h = hour.toIntOrNull()
                val min = minute.toIntOrNull()
                if (title.isBlank() || y == null || m == null || d == null || h == null || min == null ||
                    m !in 1..12 || d !in 1..Jalali.monthLength(y, m.coerceIn(1, 12)) || h !in 0..23 || min !in 0..59
                ) {
                    error = "تاریخ شمسی یا ساعت درست نیست."
                    return@Button
                }
                onSave(initial.copy(title = title.trim(), note = note.trim(), year = y, month = m, day = d, hour = h, minute = min, remind = remind, done = done))
            }) { Text("ذخیره", fontFamily = Vazir) }
            TextButton(onClick = onCancel) { Text("انصراف", fontFamily = Vazir) }
            if (initial.title.isNotBlank()) {
                TextButton(onClick = { onDelete(initial) }) { Text("حذف", fontFamily = Vazir) }
            }
        }
    }
}
