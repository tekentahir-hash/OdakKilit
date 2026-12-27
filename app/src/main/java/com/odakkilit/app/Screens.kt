@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.odakkilit.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.roundToInt

@Composable
private fun Page(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}, bottom: @Composable () -> Unit = {}, body: @Composable (PaddingValues) -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title, fontWeight = FontWeight.SemiBold) },
                navigationIcon = { if (onBack != null) IconButton(onBack) { Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back)) } },
                actions = actions,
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
        confirmButton = { TextButton({ onPick(s.hour * 60 + s.minute) }) { Text(stringResource(R.string.ok)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun LockConfirm(until: Long, allowedCount: Int, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.confirm_title)) },
    text = {
        val ends = stringResource(R.string.ends_at, Format.moment(LocalContext.current, until))
        Text(ends + "\n\n" + openText(allowedCount) + "\n\n" + stringResource(R.string.confirm_rule))
    },
    confirmButton = { Button(onConfirm) { Text(stringResource(R.string.lock)) } },
    dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
)

/** Kilitte nelerin açık kalacağını anlatan cümle. */
@Composable
private fun openText(count: Int): String =
    if (count == 0) stringResource(R.string.open_none)
    else pluralStringResource(R.plurals.open_apps, count, Format.number(LocalContext.current, count))

/** Seçili dili gösterir; dokununca dil listesi açılır. */
@Composable
private fun LanguageButton(a: MainActivity) {
    var open by remember { mutableStateOf(false) }
    val current = remember { Lang.current(a) }
    TextButton({ open = true }) {
        Icon(painterResource(R.drawable.ic_language), stringResource(R.string.language), Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(Lang.ALL.first { it.first == current }.second)
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(R.string.language)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Lang.ALL.forEach { (code, name) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(code == current, role = Role.RadioButton) { open = false; a.setLanguage(code) }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(code == current, null)
                        Text(name, Modifier.padding(horizontal = 12.dp), style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = { TextButton({ open = false }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Filistin bayrağı biçiminde mesaj: siyah, beyaz, yeşil şerit ve direk tarafında kırmızı üçgen. */
@Composable
private fun PalestineCard() = CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
    val red = Color(0xFFCE1126)
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).drawWithContent {
            drawContent()
            drawPath(Path().apply { lineTo(size.width / 3.6f, size.height / 2); lineTo(0f, size.height); close() }, red)
        },
    ) {
        @Composable
        fun stripe(text: String, back: Color, front: Color) = Box(
            Modifier.fillMaxWidth().background(back).heightIn(min = 54.dp), contentAlignment = Alignment.CenterEnd,
        ) {
            Text(
                text, Modifier.fillMaxWidth(0.72f).padding(horizontal = 8.dp, vertical = 8.dp), color = front,
                fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
            )
        }
        stripe(stringResource(R.string.free1), Color.Black, Color.White)
        stripe(stringResource(R.string.free2), Color.White, red)
        stripe(stringResource(R.string.free3), Color(0xFF007A3D), Color.White)
    }
}

/** Kaydırmalı süre seçimi: 4 saate kadar 15 dk, 8 saate kadar 30 dk, 23 saate kadar 1 saat aralıkla. */
private val QUICK_MINUTES = (15..240 step 15) + (270..480 step 30) + (540..LockMath.MAX_MINUTES step 60)

@Composable
fun HomeScreen(a: MainActivity) {
    val st = a.state
    val locked = st.status.locked
    var picking by remember { mutableStateOf(false) }
    var quickStep by rememberSaveable { mutableIntStateOf(QUICK_MINUTES.indexOf(60)) }
    var confirmUntil by remember { mutableStateOf<Long?>(null) }
    var pendingToggle by remember { mutableStateOf<List<Schedule>?>(null) }

    Page(stringResource(R.string.app_name), null, actions = { LanguageButton(a) }) { pad ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(pad).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!a.granted.all) Card(
                { a.screen = Screen.Setup }, Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(if (a.granted.canLock) stringResource(R.string.perm_some) else stringResource(R.string.perm_need), fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.tap_finish), style = MaterialTheme.typography.bodyMedium)
                }
            }

            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                val until = st.status.lockedUntil
                if (until != null) {
                    Text(stringResource(R.string.lock_active), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    Text(Format.remaining(a, until - a.now), fontSize = 48.sp, fontWeight = FontWeight.Medium)
                    Hint(stringResource(R.string.ends_at, Format.moment(a, until)))
                    Hint(stringResource(R.string.locked_note))
                } else {
                    Text(stringResource(R.string.phone_open), fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                    Hint(st.status.nextStart?.let { stringResource(R.string.next_lock, Format.moment(a, it)) } ?: stringResource(R.string.no_lock))
                }
            }

            if (!locked) Section(stringResource(R.string.lock_now)) {
                Hint(stringResource(R.string.lock_now_hint), Modifier.padding(top = 4.dp, bottom = 8.dp))
                val minutes = QUICK_MINUTES[quickStep]
                Text(Format.duration(a, minutes), Modifier.align(Alignment.CenterHorizontally), fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                Hint(stringResource(R.string.overlay_ends, Format.moment(a, a.now + minutes * 60_000L)), Modifier.align(Alignment.CenterHorizontally))
                Slider(
                    quickStep.toFloat(), { quickStep = it.roundToInt() },
                    Modifier.fillMaxWidth().semantics { stateDescription = Format.duration(a, minutes) },
                    valueRange = 0f..QUICK_MINUTES.lastIndex.toFloat(),
                )
                Button({
                    if (a.granted.canLock) confirmUntil = System.currentTimeMillis() + minutes * 60_000L else a.screen = Screen.Setup
                }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.lock)) }
                OutlinedButton({ if (a.granted.canLock) picking = true else a.screen = Screen.Setup }, Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    Text(stringResource(R.string.pick_end))
                }
            }

            Section(stringResource(R.string.allowed_apps)) {
                Hint(
                    openText(st.allowed.size),
                    Modifier.padding(top = 4.dp, bottom = 8.dp),
                )
                FilledTonalButton({ a.screen = Screen.AppList }, Modifier.fillMaxWidth(), enabled = !locked) { Text(stringResource(R.string.choose_apps)) }
            }

            Section(stringResource(R.string.schedules)) {
                if (st.schedules.isEmpty()) Hint(stringResource(R.string.schedules_hint), Modifier.padding(top = 4.dp))
                st.schedules.forEach { s ->
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = !locked) { a.screen = Screen.Edit(s) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("${Format.minutes(a, s.start)} – ${Format.minutes(a, s.end)}", style = MaterialTheme.typography.titleLarge)
                            Hint(Format.days(a, s))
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
                ) { Text(stringResource(R.string.add_plan)) }
            }

            PalestineCard()
            // Kilit sürerken tarayıcı açılamayabileceği için gösterilmez.
            if (!locked) SupportLink(a)
        }
    }

    if (picking) TimeDialog((LocalTime.now().hour * 60 + LocalTime.now().minute + 60) % 1440, stringResource(R.string.until_when), { picking = false }) { m ->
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
    Page(stringResource(R.string.setup_title), if (g.canLock) ({ a.screen = Screen.Home }) else null, actions = { LanguageButton(a) }, bottom = {
        Button({ a.screen = Screen.Home }, Modifier.fillMaxWidth().padding(16.dp), enabled = g.canLock) { Text(stringResource(R.string.go_on)) }
    }) { pad ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(pad).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Hint(stringResource(R.string.setup_intro))
            Step(stringResource(R.string.usage_t), stringResource(R.string.usage_d), g.usage, a::askUsage)
            Step(stringResource(R.string.overlay_t), stringResource(R.string.overlay_d), g.overlay, a::askOverlay)
            if (Permissions.xiaomi) Step(stringResource(R.string.popup_t), stringResource(R.string.popup_d), g.popup == true, a::askPopup)
            if (remember { Permissions.hasGuard(a) }) Step(stringResource(R.string.guard_t), stringResource(R.string.guard_d), g.guard, a::askGuard)
            Step(stringResource(R.string.battery_t), stringResource(R.string.battery_d), g.battery, a::askBattery)
            Step(stringResource(R.string.notif_t), stringResource(R.string.notif_d), g.notifications, a::askNotifications)
            Hint(stringResource(R.string.restricted_hint))
            Hint(stringResource(R.string.autostart_hint))
        }
    }
}

@Composable
private fun Step(title: String, why: String, done: Boolean, ask: () -> Unit) = Section(title) {
    Hint(why, Modifier.padding(top = 4.dp, bottom = 8.dp))
    if (done) Text(stringResource(R.string.granted), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
    else Button(ask) { Text(stringResource(R.string.allow)) }
}

@Composable
fun AppListScreen(a: MainActivity) {
    var chosen by remember { mutableStateOf(a.state.allowed) }
    var query by remember { mutableStateOf("") }
    val apps by produceState<List<AppInfo>?>(null) { value = withContext(Dispatchers.Default) { Apps.selectable(a) } }
    val scroll = rememberLazyListState()

    /** Seçilen uygulama üstteki izinliler grubuna geçer; liste aşağı kaydırılmışsa bulunulan yer korunur. */
    fun toggle(pkg: String, on: Boolean) {
        val first = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == scroll.firstVisibleItemIndex }
        if (scroll.firstVisibleItemIndex == 0) scroll.requestScrollToItem(0)
        else if (first?.key == pkg) scroll.requestScrollToItem(first.index + if (on) 1 else 0)
        chosen = if (on) chosen + pkg else chosen - pkg
    }

    Page(stringResource(R.string.allowed_apps), { a.screen = Screen.Home }, bottom = {
        Button({
            // Artık yüklü olmayanlar listeden düşer.
            val installed = apps!!.map { it.pkg }.toSet()
            if (a.apply(a.store.setAllowed(chosen intersect installed))) a.screen = Screen.Home
        }, Modifier.fillMaxWidth().padding(16.dp), enabled = apps != null) { Text(stringResource(R.string.save)) }
    }) { pad ->
        Column(Modifier.padding(pad)) {
            Hint(stringResource(R.string.applist_hint), Modifier.padding(horizontal = 16.dp))
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(16.dp), label = { Text(stringResource(R.string.search_app)) }, singleLine = true)
            val list = apps
            if (list == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else LazyColumn(state = scroll) {
                val (allowed, others) = list.filter { it.label.contains(query.trim(), ignoreCase = true) }.partition { it.pkg in chosen }
                if (allowed.isNotEmpty()) item(key = "allowed") { GroupTitle(stringResource(R.string.allowed_apps) + " (" + Format.number(a, allowed.size) + ")") }
                items(allowed, key = { it.pkg }) { AppRow(it, true) { toggle(it.pkg, false) } }
                if (allowed.isNotEmpty() && others.isNotEmpty()) item(key = "others") { GroupTitle(stringResource(R.string.other_apps)) }
                items(others, key = { it.pkg }) { AppRow(it, false) { toggle(it.pkg, true) } }
            }
        }
    }
}

@Composable
private fun GroupTitle(text: String) = Text(
    text, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.primary,
    style = MaterialTheme.typography.titleSmall,
)

@Composable
private fun LazyItemScope.AppRow(app: AppInfo, on: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.animateItem().fillMaxWidth().toggleable(on, role = Role.Checkbox) { onToggle() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val icon = remember(app.pkg) { app.icon.toBitmap(96, 96).asImageBitmap() }
        Image(icon, null, Modifier.size(40.dp))
        Text(app.label, Modifier.weight(1f).padding(horizontal = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Checkbox(on, null)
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

    Page(if (original == null) stringResource(R.string.new_plan) else stringResource(R.string.edit_plan), { a.screen = Screen.Home }, bottom = {
        Button({
            val s = draft.copy(id = original?.id ?: System.currentTimeMillis())
            val list = if (original == null) a.state.schedules + s else a.state.schedules.map { if (it.id == s.id) s else it }
            if (a.store.wouldLockNow(list) != null) confirm = list else save(list)
        }, Modifier.fillMaxWidth().padding(16.dp), enabled = days.isNotEmpty() && !tooLong) { Text(stringResource(R.string.save)) }
    }) { pad ->
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(pad).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(repeat == Repeat.WEEKLY, { repeat = Repeat.WEEKLY }, SegmentedButtonDefaults.itemShape(0, 2)) { Text(stringResource(R.string.week_days)) }
                SegmentedButton(repeat == Repeat.MONTHLY, { repeat = Repeat.MONTHLY }, SegmentedButtonDefaults.itemShape(1, 2)) { Text(stringResource(R.string.month_days)) }
            }
            Section(stringResource(R.string.days)) {
                FlowRow(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (repeat == Repeat.WEEKLY) (1..7).forEach { d ->
                        FilterChip(d in weekDays, { weekDays = if (d in weekDays) weekDays - d else weekDays + d }, { Text(Format.dayName(a, d)) })
                    } else (1..31).forEach { d ->
                        FilterChip(d in monthDays, { monthDays = if (d in monthDays) monthDays - d else monthDays + d }, { Text(Format.number(a, d)) })
                    }
                }
                if (days.isEmpty()) Hint(stringResource(R.string.pick_day))
                else if (repeat == Repeat.MONTHLY && days.any { it > 28 }) Hint(stringResource(R.string.missing_day))
            }
            Section(stringResource(R.string.time_range)) {
                Row(Modifier.padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton({ picking = "start" }, Modifier.weight(1f)) { Text(stringResource(R.string.start_at, Format.minutes(a, start))) }
                    OutlinedButton({ picking = "end" }, Modifier.weight(1f)) { Text(stringResource(R.string.end_at, Format.minutes(a, end))) }
                }
                if (tooLong) Text(stringResource(R.string.too_long), color = MaterialTheme.colorScheme.error)
                else Hint(Format.duration(a, draft.lengthMinutes).let { if (end <= start) stringResource(R.string.next_day, it) else it })
            }
            if (original != null) TextButton({ save(a.state.schedules.filter { it.id != original.id }) }, Modifier.align(Alignment.CenterHorizontally)) {
                Text(stringResource(R.string.delete_plan), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    picking?.let { which ->
        TimeDialog(if (which == "start") start else end, if (which == "start") stringResource(R.string.start_time) else stringResource(R.string.end_time), { picking = null }) {
            if (which == "start") start = it else end = it
            picking = null
        }
    }
    confirm?.let { list ->
        LockConfirm(a.store.wouldLockNow(list) ?: a.now, a.state.allowed.size, { confirm = null }) { confirm = null; save(list) }
    }
}
