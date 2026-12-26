@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.odakkilit.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

private val DAY_NAMES = listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz")

private fun Schedule.daysText(): String = when {
    repeat == Repeat.MONTHLY -> "Ayın " + days.sorted().joinToString(", ") + ". " + if (days.size == 1) "günü" else "günleri"
    days.size == 7 -> "Her gün"
    days == setOf(1, 2, 3, 4, 5) -> "Hafta içi"
    days == setOf(6, 7) -> "Hafta sonu"
    else -> days.sorted().joinToString(", ") { DAY_NAMES[it - 1] }
}

private fun durationText(minutes: Int): String =
    listOfNotNull((minutes / 60).takeIf { it > 0 }?.let { "$it saat" }, (minutes % 60).takeIf { it > 0 }?.let { "$it dakika" }).joinToString(" ")

@Composable
private fun Page(title: String, onBack: (() -> Unit)?, bottom: @Composable () -> Unit = {}, body: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.SemiBold) },
                navigationIcon = { if (onBack != null) IconButton(onBack) { Icon(painterResource(R.drawable.ic_back), "Geri") } },
            )
        },
        bottomBar = { Surface { Box(Modifier.navigationBarsPadding()) { bottom() } } },
        content = body,
    )
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun Hint(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun TimeDialog(initial: Int, title: String, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val s = rememberTimePickerState(initial / 60, initial % 60, true)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { TimePicker(s) },
        confirmButton = { TextButton({ onPick(s.hour * 60 + s.minute) }) { Text("Tamam") } },
        dismissButton = { TextButton(onDismiss) { Text("Vazgeç") } },
    )
}

@Composable
private fun LockConfirm(until: Long, allowedCount: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Kilit şimdi başlasın mı?") },
    text = {
        val apps = if (allowedCount == 0) "Yalnızca telefon görüşmeleri" else "Telefon görüşmeleri ve seçtiğiniz $allowedCount uygulama"
        Text("Bitiş: ${Format.moment(until)}.\n\n$apps açık kalacak. Kilit başladıktan sonra iptal edilemez, süresi ve izinli uygulamalar değiştirilemez.")
    },
    confirmButton = { Button(onConfirm) { Text("Kilitle") } },
    dismissButton = { TextButton(onDismiss) { Text("Vazgeç") } },
)

@Composable
fun HomeScreen(a: MainActivity) {
    val st = a.state
    val locked = st.status.locked
    var picking by remember { mutableStateOf(false) }
    var confirmUntil by remember { mutableStateOf<Long?>(null) }
    var pendingToggle by remember { mutableStateOf<List<Schedule>?>(null) }

    Page("OdakKilit", null) { pad ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(pad).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!a.granted.all) Card(
                { a.screen = Screen.Setup }, Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(if (a.granted.canLock) "Bazı izinler eksik" else "Kilit için izin gerekiyor", fontWeight = FontWeight.SemiBold)
                    Text("Tamamlamak için dokunun.", style = MaterialTheme.typography.bodyMedium)
                }
            }

            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val until = st.status.lockedUntil
                if (until != null) {
                    Text("Kilit etkin", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    Text(Format.remaining(until - a.now), fontSize = 48.sp, fontWeight = FontWeight.Medium)
                    Hint("Bitiş: ${Format.moment(until)}")
                    Hint("Kilit bitene kadar ayarlar değiştirilemez.")
                } else {
                    Text("Telefon açık", fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                    Hint(st.status.nextStart?.let { "Sıradaki kilit: ${Format.moment(it)}" } ?: "Planlanmış kilit yok")
                }
            }

            if (!locked) Section("Şimdi kilitle") {
                Hint("Şu andan seçtiğiniz saate kadar. En fazla 23 saat.", Modifier.padding(top = 4.dp, bottom = 8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(30, 60, 120, 240).forEach { m ->
                        FilledTonalButton({
                            if (a.granted.canLock) confirmUntil = System.currentTimeMillis() + m * 60_000L else a.screen = Screen.Setup
                        }) { Text(durationText(m)) }
                    }
                }
                Button({ if (a.granted.canLock) picking = true else a.screen = Screen.Setup }, Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text("Bitiş saati seç")
                }
            }

            Section("İzinli uygulamalar") {
                Hint(
                    if (st.allowed.isEmpty()) "Şu an kilitte yalnızca telefon görüşmeleri açık." else "Telefon görüşmeleri ve ${st.allowed.size} uygulama kilitte açık kalır.",
                    Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
                FilledTonalButton({ a.screen = Screen.AppList }, Modifier.fillMaxWidth(), enabled = !locked) { Text("Uygulamaları seç") }
            }

            Section("Planlı kilitler") {
                if (st.schedules.isEmpty()) Hint("Haftanın veya ayın belirli günlerinde kendiliğinden başlayan kilitler ekleyin.", Modifier.padding(top = 4.dp))
                st.schedules.forEach { s ->
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !locked) { a.screen = Screen.Edit(s) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("${Format.minutes(s.start)} – ${Format.minutes(s.end)}", style = MaterialTheme.typography.titleLarge)
                            Hint(s.daysText())
                        }
                        Switch(s.enabled, { on ->
                            val next = st.schedules.map { if (it.id == s.id) it.copy(enabled = on) else it }
                            if (a.store.wouldLockNow(next) != null) pendingToggle = next else a.apply(a.store.setSchedules(next))
                        }, enabled = !locked)
                    }
                }
                FilledTonalButton(
                    { a.screen = if (a.granted.canLock) Screen.Edit(null) else Screen.Setup },
                    Modifier.fillMaxWidth().padding(top = 8.dp), enabled = !locked,
                ) { Text("Plan ekle") }
            }

            TextButton({ a.screen = Screen.Support }, Modifier.align(Alignment.CenterHorizontally)) { Text("Uygulamaya destek ol") }
        }
    }

    if (picking) TimeDialog((LocalTime.now().hour * 60 + LocalTime.now().minute + 60) % 1440, "Saat kaça kadar?", { picking = false }) { m ->
        picking = false
        val zone = ZoneId.systemDefault()
        var t = LocalDate.now().atStartOfDay().plusMinutes(m.toLong()).atZone(zone)
        if (t.toInstant().toEpochMilli() <= System.currentTimeMillis()) t = t.plusDays(1)
        val until = t.toInstant().toEpochMilli()
        if (until - System.currentTimeMillis() > LockMath.MAX_LOCK) a.apply(Store.Result.LIMIT) else confirmUntil = until
    }
    confirmUntil?.let { u ->
        LockConfirm(u, st.allowed.size, { confirmUntil = null }) { confirmUntil = null; a.apply(a.store.startQuick(u)) }
    }
    pendingToggle?.let { list ->
        LockConfirm(a.store.wouldLockNow(list) ?: a.now, st.allowed.size, { pendingToggle = null }) { pendingToggle = null; a.apply(a.store.setSchedules(list)) }
    }
}

@Composable
fun SetupScreen(a: MainActivity) {
    val g = a.granted
    Page("Gerekli izinler", if (g.canLock) ({ a.screen = Screen.Home }) else null, bottom = {
        Button({ a.screen = Screen.Home }, Modifier.fillMaxWidth().padding(16.dp), enabled = g.canLock) { Text("Devam et") }
    }) { pad ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(pad).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Hint("OdakKilit, kilit saatlerinde diğer uygulamaların önüne geçebilmek için bu izinleri kullanır. Hiçbir bilginiz telefonunuzdan çıkmaz.")
            Step("Kullanım erişimi", "Ekranda hangi uygulamanın açık olduğunu görmek için. Yalnızca kilit sürerken bakılır, kaydedilmez ve kimseyle paylaşılmaz.", g.usage, a::askUsage)
            Step("Diğer uygulamaların üzerinde gösterme", "İzinli olmayan uygulamaların önüne kilit ekranını koymak için.", g.overlay, a::askOverlay)
            Step("Pil kısıtlamasından muaf tutma", "Kilidin tam saatinde başlaması ve sistem tarafından kapatılmaması için.", g.battery, a::askBattery)
            Step("Bildirimler", "Kilit durumunu göstermek için. Reklam bildirimi gönderilmez.", g.notifications, a::askNotifications)
            Hint("Listede OdakKilit gri görünüyorsa: Ayarlar > Uygulamalar > OdakKilit > sağ üstteki üç nokta > \"Kısıtlanmış ayarlara izin ver\". Bu yalnızca Play Store dışından kurulumda gerekir.")
            Hint("Xiaomi, Oppo, Vivo ve Huawei telefonlarda ayrıca uygulama ayarlarından \"Otomatik başlatma\" seçeneğini açın.")
        }
    }
}

@Composable
private fun Step(title: String, why: String, done: Boolean, ask: () -> Unit) = Section(title) {
    Hint(why, Modifier.padding(top = 4.dp, bottom = 8.dp))
    if (done) Text("Verildi", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
    else Button(ask) { Text("İzin ver") }
}

@Composable
fun AppListScreen(a: MainActivity) {
    var chosen by remember { mutableStateOf(a.state.allowed) }
    var query by remember { mutableStateOf("") }
    val apps by produceState<List<AppInfo>?>(null) { value = withContext(Dispatchers.Default) { Apps.selectable(a) } }
    Page("İzinli uygulamalar", { a.screen = Screen.Home }, bottom = {
        Button({
            // Artık yüklü olmayanlar listeden düşer.
            val installed = apps!!.map { it.pkg }.toSet()
            if (a.apply(a.store.setAllowed(chosen intersect installed))) a.screen = Screen.Home
        }, Modifier.fillMaxWidth().padding(16.dp), enabled = apps != null) { Text("Kaydet") }
    }) { pad ->
        Column(Modifier.padding(pad)) {
            Hint("Telefon ve rehber her zaman açıktır. Kilidi aşmaya yarayacağı için Ayarlar ve uygulama mağazaları listede yer almaz.", Modifier.padding(horizontal = 16.dp))
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(16.dp), label = { Text("Uygulama ara") }, singleLine = true)
            val list = apps
            if (list == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LazyColumn {
                items(list.filter { it.label.contains(query.trim(), ignoreCase = true) }, key = { it.pkg }) { app ->
                    val on = app.pkg in chosen
                    Row(
                        Modifier.fillMaxWidth().toggleable(on, role = Role.Checkbox) { chosen = if (it) chosen + app.pkg else chosen - app.pkg }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val icon = remember(app.pkg) { app.icon.toBitmap(96, 96).asImageBitmap() }
                        Image(icon, null, Modifier.size(40.dp))
                        Text(app.label, Modifier.weight(1f).padding(horizontal = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Checkbox(on, null)
                    }
                }
            }
        }
    }
}

@Composable
fun EditScreen(a: MainActivity, original: Schedule?) {
    var repeat by remember { mutableStateOf(original?.repeat ?: Repeat.WEEKLY) }
    var weekDays by remember { mutableStateOf(original?.takeIf { it.repeat == Repeat.WEEKLY }?.days ?: setOf(1, 2, 3, 4, 5)) }
    var monthDays by remember { mutableStateOf(original?.takeIf { it.repeat == Repeat.MONTHLY }?.days ?: emptySet()) }
    var start by remember { mutableIntStateOf(original?.start ?: (9 * 60)) }
    var end by remember { mutableIntStateOf(original?.end ?: (17 * 60)) }
    var picking by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<List<Schedule>?>(null) }

    val days = if (repeat == Repeat.WEEKLY) weekDays else monthDays
    val draft = Schedule(original?.id ?: 0, repeat, days, start, end, original?.enabled ?: true)
    val tooLong = draft.lengthMinutes > LockMath.MAX_MINUTES

    fun save(list: List<Schedule>) { if (a.apply(a.store.setSchedules(list))) a.screen = Screen.Home }

    Page(if (original == null) "Yeni plan" else "Planı düzenle", { a.screen = Screen.Home }, bottom = {
        Button({
            val s = draft.copy(id = original?.id ?: System.currentTimeMillis())
            val list = if (original == null) a.state.schedules + s else a.state.schedules.map { if (it.id == s.id) s else it }
            if (a.store.wouldLockNow(list) != null) confirm = list else save(list)
        }, Modifier.fillMaxWidth().padding(16.dp), enabled = days.isNotEmpty() && !tooLong) { Text("Kaydet") }
    }) { pad ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(pad).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(repeat == Repeat.WEEKLY, { repeat = Repeat.WEEKLY }, SegmentedButtonDefaults.itemShape(0, 2)) { Text("Haftanın günleri") }
                SegmentedButton(repeat == Repeat.MONTHLY, { repeat = Repeat.MONTHLY }, SegmentedButtonDefaults.itemShape(1, 2)) { Text("Ayın günleri") }
            }
            Section("Günler") {
                FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (repeat == Repeat.WEEKLY) (1..7).forEach { d ->
                        FilterChip(d in weekDays, { weekDays = if (d in weekDays) weekDays - d else weekDays + d }, { Text(DAY_NAMES[d - 1]) })
                    } else (1..31).forEach { d ->
                        FilterChip(d in monthDays, { monthDays = if (d in monthDays) monthDays - d else monthDays + d }, { Text("$d") })
                    }
                }
                if (days.isEmpty()) Hint("En az bir gün seçin.")
                else if (repeat == Repeat.MONTHLY && days.any { it > 28 }) Hint("Seçilen gün o ayda yoksa kilit o ay çalışmaz.")
            }
            Section("Saat aralığı") {
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton({ picking = "start" }, Modifier.weight(1f)) { Text("Başlangıç ${Format.minutes(start)}") }
                    OutlinedButton({ picking = "end" }, Modifier.weight(1f)) { Text("Bitiş ${Format.minutes(end)}") }
                }
                if (tooLong) Text("Kilit en fazla 23 saat sürebilir.", color = MaterialTheme.colorScheme.error)
                else Hint(durationText(draft.lengthMinutes) + if (end <= start) ", ertesi gün biter" else "")
            }
            if (original != null) TextButton({ save(a.state.schedules.filter { it.id != original.id }) }, Modifier.align(Alignment.CenterHorizontally)) {
                Text("Planı sil", color = MaterialTheme.colorScheme.error)
            }
        }
    }
    picking?.let { which ->
        TimeDialog(if (which == "start") start else end, if (which == "start") "Başlangıç saati" else "Bitiş saati", { picking = null }) {
            if (which == "start") start = it else end = it
            picking = null
        }
    }
    confirm?.let { list ->
        LockConfirm(a.store.wouldLockNow(list) ?: a.now, a.state.allowed.size, { confirm = null }) { confirm = null; save(list) }
    }
}

@Composable
fun SupportScreen(a: MainActivity) {
    LaunchedEffect(Unit) { a.donation.connect() }
    Page("Destek ol", { a.screen = Screen.Home }) { pad ->
        Column(Modifier.padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("OdakKilit ücretsiz ve reklamsızdır. Bağış yapmasanız da tüm özellikler açık kalır.")
            Hint("İsterseniz tek seferlik bir bağış yapabilirsiniz. Abonelik değildir, tekrar çekim yapılmaz.")
            Donation.PRODUCTS.forEach { p ->
                Button({ a.donation.give(p.id) }, Modifier.fillMaxWidth(), enabled = !a.state.status.locked) {
                    Text((a.donation.details[p.id]?.oneTimePurchaseOfferDetails?.formattedPrice ?: p.fallbackPrice) + " bağışla")
                }
            }
            a.donation.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
    }
}
