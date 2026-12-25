package dev.weekgrid.gym.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.weekgrid.gym.AppState
import dev.weekgrid.gym.Exercise
import dev.weekgrid.gym.Last
import dev.weekgrid.gym.SetLog
import dev.weekgrid.gym.Store
import dev.weekgrid.gym.WATER_GYM
import dev.weekgrid.gym.WATER_PRESETS
import dev.weekgrid.gym.activeExercise
import dev.weekgrid.gym.cleanKg
import dev.weekgrid.gym.exKey
import dev.weekgrid.gym.exLogKey
import dev.weekgrid.gym.exercisesFor
import dev.weekgrid.gym.filled
import dev.weekgrid.gym.fmtKg
import dev.weekgrid.gym.hasModes
import dev.weekgrid.gym.isWorkoutOverridden
import dev.weekgrid.gym.iso
import dev.weekgrid.gym.kgList
import dev.weekgrid.gym.kgNum
import dev.weekgrid.gym.lastSession
import dev.weekgrid.gym.mmss
import dev.weekgrid.gym.modeOf
import dev.weekgrid.gym.parseReps
import dev.weekgrid.gym.planned
import dev.weekgrid.gym.progress
import dev.weekgrid.gym.repButtons
import dev.weekgrid.gym.repsFor
import dev.weekgrid.gym.restFor
import dev.weekgrid.gym.scheduledWorkoutFor
import dev.weekgrid.gym.secButtons
import dev.weekgrid.gym.sessionStarted
import dev.weekgrid.gym.setsFor
import dev.weekgrid.gym.suggestedKg
import dev.weekgrid.gym.suggestion
import dev.weekgrid.gym.waterSummary
import dev.weekgrid.gym.workoutFor
import kotlinx.coroutines.delay
import java.time.LocalDate

/** Everything one exercise card needs. */
class ExView(st: AppState, date: String, val ex: Exercise) {
    val key = exLogKey(ex)
    val mode = modeOf(st, date, ex)
    val repsNow = repsFor(ex, mode)
    private val parsed = parseReps(repsNow)
    val target = parsed.target
    val unit = parsed.unit
    val last: Last? = lastSession(st, key, date, if (hasModes(ex)) mode else null)
    val tip = suggestion(ex, last, mode)
    val sugKg = suggestedKg(tip)
    val lastKg = last?.sets?.maxOfOrNull { kgNum(it.kg) } ?: 0.0
    val sets: List<SetLog> = setsFor(st, date, key, planned(ex))
    val done = sets.count { it.filled() }
    val modePicked = st.logs[date]?.mode?.containsKey(key) == true
    val isExtra = st.logs[date]?.extra?.any { exLogKey(it) == key || exKey(it.name) == key } == true

    /** Weight to suggest for set j: previous set today, else the tip, else last time's top. */
    fun hint(j: Int): String {
        val prev = sets.take(j).lastOrNull { it.kg.isNotBlank() }?.kg
        return prev ?: sugKg?.let { fmtKg(it) } ?: if (lastKg > 0) fmtKg(lastKg) else ""
    }
    fun activeSet(picked: Int?): Int {
        if (picked != null && picked < sets.size) return picked
        val free = sets.indexOfFirst { !it.filled() }
        return if (free == -1) sets.lastIndex else free
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WorkoutScreen(
    store: Store,
    d: LocalDate,
    back: () -> Unit,
    pendingOpenKey: String? = null,
    onConsumeOpenKey: (() -> Unit)? = null,
) {
    val st = store.state
    val date = iso(d)
    val ctx = LocalContext.current
    val view = LocalView.current
    DisposableEffect(Unit) { view.keepScreenOn = true; onDispose { view.keepScreenOn = false } }

    val w = workoutFor(st, d)
    val scheduled = scheduledWorkoutFor(st, d)
    val overridden = isWorkoutOverridden(st, d)
    val exs = exercisesFor(st, d)
    val log = st.logs[date]
    val p = progress(st, d)
    val views = exs.map { ExView(st, date, it) }
    var openKey by rememberSaveable(date) { mutableStateOf(views.firstOrNull { it.done < planned(it.ex) }?.key ?: views.firstOrNull()?.key) }
    LaunchedEffect(pendingOpenKey) {
        if (!pendingOpenKey.isNullOrBlank()) {
            openKey = pendingOpenKey
            onConsumeOpenKey?.invoke()
        }
    }
    val pick = remember(date) { mutableStateMapOf<String, Int>() }
    var adding by remember { mutableStateOf(false) }
    var packing by remember { mutableStateOf(false) }
    var waterDialog by remember { mutableStateOf(false) }
    var swapping by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val clockTicking = log?.start != null && log.end == null && !log.done
    LaunchedEffect(clockTicking) {
        now = System.currentTimeMillis()
        while (clockTicking) {
            delay(1000)
            now = System.currentTimeMillis()
        }
    }
    val list = rememberLazyListState()

    fun finish() { if (st.settings.pack.isNotEmpty()) packing = true else { store.finish(date); buzz(ctx, 40) } }

    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = list, contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 140.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    T("‹", 30.sp, C.text, modifier = Modifier.clip(CircleShape).clickable(onClick = back).padding(horizontal = 10.dp))
                    Column(Modifier.weight(1f)) {
                        T(w?.name ?: if (exs.isNotEmpty()) "Extra workout" else "Rest day", 24.sp, weight = FontWeight.Bold)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            T(
                                d.format(FULL_DATE) + if (overridden) " · usually ${scheduled?.name ?: "Rest"}" else "",
                                13.sp,
                                if (overridden) dayAccent(d) else C.muted,
                                modifier = Modifier.weight(1f, fill = false),
                                maxLines = 1,
                            )
                            SwapPill(active = overridden, accent = dayAccent(d)) { swapping = true }
                        }
                    }
                    val start = log?.start
                    if (start != null) {
                        val end = log.end ?: now
                        Column(
                            Modifier.clip(RoundedCornerShape(10.dp)).clickable { store.openSessionDial() }.padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalAlignment = Alignment.End,
                        ) {
                            T(mmss((end - start) / 1000), 18.sp, if (log.done) C.mint else C.text, FontWeight.Bold)
                            T(if (log.done) "finished ↗" else "in the gym ↗", 11.sp, C.muted)
                        }
                    } else if (log?.done != true && exs.isNotEmpty()) {
                        Chip("Start session", true, { store.startSessionWithWarmup(date); buzz(ctx, 20) }, color = C.mint)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Bar(if (p.total > 0) p.done.toFloat() / p.total else 0f, if (log?.done == true) C.mint else C.gym)
                T("${p.done} of ${p.total} sets logged", 13.sp, C.muted, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
                if (sessionStarted(st, date)) {
                    val ws = waterSummary(st, date)
                    Spacer(Modifier.height(8.dp))
                    Panel(pad = 12.dp) {
                        WaterGoalLine("Gym water", ws.gym, st.settings.waterGymGoal, C.gym)
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            WATER_PRESETS.forEach { ml ->
                                Chip("+$ml ml", false, {
                                    if (store.addWater(date, ml, WATER_GYM)) buzz(ctx, 12)
                                })
                            }
                            Chip("Custom", false, { waterDialog = true }, color = C.water)
                        }
                    }
                }
            }
            if (views.isEmpty()) {
                item {
                    Panel(border = dayAccent(d).copy(alpha = 0.35f)) {
                        T("Rest day", 20.sp, weight = FontWeight.Bold)
                        T("No exercises scheduled on this day right now.", 13.sp, C.muted)
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Btn("⇄ Swap workout", { swapping = true }, Modifier.weight(1f), color = dayAccent(d))
                            Btn("Back to Today", back, Modifier.weight(1f))
                        }
                    }
                }
            }
            itemsIndexed(views, key = { _, v -> v.key }) { _, v ->
                ExerciseCard(
                    store, date, exs, v, open = openKey == v.key, picked = pick[v.key],
                    toggle = { openKey = if (openKey == v.key) null else v.key },
                    setPick = { j -> if (j == null) pick.remove(v.key) else pick[v.key] = j },
                    onNextKey = { nextKey -> openKey = nextKey },
                )
            }
            item {
                Spacer(Modifier.height(4.dp))
                Btn("+ Add an exercise for today", { adding = true }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(10.dp))
                if (log?.done == true) {
                    Panel(border = C.mint.copy(alpha = .5f)) {
                        T("Workout done", 18.sp, C.mint, FontWeight.Bold)
                        T("${p.done} of ${p.total} sets" + (duration(log.start, log.end)?.let { " in $it" } ?: ""), 13.sp, C.muted)
                        Spacer(Modifier.height(10.dp))
                        Btn("Reopen", { store.reopen(date) }, small = true)
                    }
                } else if (views.isNotEmpty()) {
                    Btn("Mark workout done", ::finish, Modifier.fillMaxWidth(), primary = true)
                }
            }
        }
        RestBar(store, Modifier.align(Alignment.BottomCenter))
    }

    if (adding) AddExerciseDialog(store, date, close = { adding = false }) { openKey = it }
    if (packing) PackDialog(st.settings.pack, close = { packing = false }) { packing = false; store.finish(date); buzz(ctx, 40) }
    if (waterDialog) GymWaterDialog(store, date) { waterDialog = false }
    if (swapping) {
        SwapWorkoutDialog(
            store = store,
            date = d,
            close = { swapping = false },
            onChanged = {
                pick.clear()
                val updatedViews = exercisesFor(store.state, d).map { ExView(store.state, date, it) }
                openKey = updatedViews.firstOrNull { it.done < planned(it.ex) }?.key ?: updatedViews.firstOrNull()?.key
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExerciseCard(
    store: Store, date: String, exs: List<Exercise>, v: ExView, open: Boolean, picked: Int?,
    toggle: () -> Unit, setPick: (Int?) -> Unit, onNextKey: (String) -> Unit,
) {
    val ctx = LocalContext.current
    val ex = v.ex
    val complete = v.done >= planned(ex)
    val border by animateColorAsState(if (open) C.gym.copy(alpha = .45f) else if (complete) C.mint.copy(alpha = .35f) else C.line, label = "b")
    val shape = RoundedCornerShape(18.dp)
    val aj = v.activeSet(picked)

    fun pin() { if (hasModes(ex) && !v.modePicked) store.setMode(date, v.key, v.mode) }
    fun pickKg(j: Int, kg: Double) { store.writeSet(date, v.key, j, kg = fmtKg(kg)); setPick(j); pin(); buzz(ctx, 8) }
    fun pickReps(j: Int, r: Int) {
        val kgNow = v.sets.getOrNull(j)?.kg ?: ""
        store.writeSet(date, v.key, j, reps = r.toString(), kg = if (kgNow.isBlank() && v.unit != "s") v.hint(j).ifBlank { null } else null)
        pin()
        setPick(null)
        buzz(ctx, 18)
        val nxt = activeExercise(store.state, date, exs, v.key)
        store.startRest(restFor(store.state, date), nxt.name, nxt.sub, date = date)
        if (nxt.next && nxt.key != null) onNextKey(nxt.key)
    }
    fun startSetTimer(j: Int) {
        val secs = v.target ?: 30
        val kgNow = v.sets.getOrNull(j)?.kg?.ifBlank { v.hint(j) } ?: ""
        pin()
        buzz(ctx, 18)
        store.startHold(
            date = date, key = v.key, j = j, name = ex.name,
            sub = "Set ${j + 1} of ${v.sets.size} · ${secs}s target",
            secs = secs, kg = kgNow,
        )
    }

    Column(Modifier.fillMaxWidth().clip(shape).background(C.raise).border(1.dp, border, shape).animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))) {
        Row(Modifier.fillMaxWidth().clickable(onClick = toggle).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(ex.name, 16.sp, weight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    when {
                        v.mode == "heavy" -> Tag("Heavy", C.amber)
                        ex.form || (v.mode == "form" && hasModes(ex)) -> Tag("Form", C.sky)
                    }
                }
                T("${ex.sets} × ${v.repsNow}", 13.sp, C.muted)
            }
            T("${v.done}", 18.sp, if (complete) C.mint else C.text, FontWeight.Bold)
            T("/${v.sets.size}", 14.sp, C.muted)
        }
        AnimatedVisibility(open, enter = expandVertically(tween(260)) + fadeIn(tween(260)), exit = shrinkVertically(tween(200)) + fadeOut(tween(150))) {
            Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
                if (hasModes(ex)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ModeBtn("Heavy · ${ex.heavy}", "Fewer reps, more weight", v.mode == "heavy", C.amber, Modifier.weight(1f)) { store.setMode(date, v.key, "heavy") }
                        ModeBtn("Form · ${ex.reps}", "Usual range, controlled, lighter", v.mode == "form", C.sky, Modifier.weight(1f)) { store.setMode(date, v.key, "form") }
                    }
                    Spacer(Modifier.height(10.dp))
                } else if (ex.form) {
                    T("Form first: light weight is fine. Full range beats heavy.", 13.sp, C.sky, modifier = Modifier.padding(bottom = 8.dp))
                }
                ex.cue?.let { T(it, 13.sp, C.text.copy(alpha = .8f), modifier = Modifier.padding(bottom = 6.dp)) }
                T(
                    v.last?.let { l -> "Last ${if (v.mode == "heavy") "heavy " else if (hasModes(ex)) "form " else ""}session, ${LocalDate.parse(l.date).format(SHORT_DATE)}: " + l.sets.joinToString(", ") { "${fmtKg(it.kg)} × ${it.reps}" } }
                        ?: if (hasModes(ex)) "First ${v.mode} session of this one." else "First time logging this one.",
                    13.sp, C.muted,
                )
                v.tip?.let { T(it, 13.sp, C.mint, FontWeight.SemiBold, Modifier.padding(top = 4.dp)) }
                Spacer(Modifier.height(10.dp))
                v.sets.forEachIndexed { j, s ->
                    val extra = j >= planned(ex)
                    SetRow(
                        j, s, v, active = j == aj, extra = extra,
                        onTap = { setPick(j) },
                        onClear = { store.clearSet(date, v.key, j); setPick(j); buzz(ctx, 30) },
                        onDelete = { store.deleteSet(date, v.key, j); setPick(null) },
                    )
                    AnimatedVisibility(j == aj, enter = expandVertically(tween(240)) + fadeIn(tween(240)), exit = shrinkVertically(tween(180)) + fadeOut(tween(120))) {
                        QuickPick(store, v, j, onKg = { pickKg(j, it) }, onReps = { pickReps(j, it) }, onStartTimer = { startSetTimer(j) })
                    }
                }
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn("+ Add a set", { store.addSet(date, v.key, v.sets.size); setPick(v.sets.size) }, Modifier.weight(1f), small = true)
                    if (v.isExtra) Btn("Remove exercise", { store.removeExtra(date, v.key) }, Modifier.weight(1f), danger = true, small = true)
                }
                T("Long-press a set to clear it.", 11.sp, C.dim, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

@Composable
fun Tag(text: String, color: Color) {
    T(text, 10.sp, color, FontWeight.Bold, Modifier.padding(start = 8.dp).clip(RoundedCornerShape(6.dp)).background(color.copy(alpha = .14f)).padding(horizontal = 6.dp, vertical = 2.dp))
}

@Composable
fun ModeBtn(title: String, sub: String, sel: Boolean, color: Color, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val bg by animateColorAsState(if (sel) color.copy(alpha = .14f) else C.raise2, label = "m")
    Column(modifier.clip(shape).background(bg).border(1.dp, if (sel) color else C.line, shape).clickable(onClick = onClick).padding(10.dp)) {
        T(title, 13.sp, if (sel) color else C.text, FontWeight.Bold)
        T(sub, 11.sp, C.muted)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SetRow(j: Int, s: SetLog, v: ExView, active: Boolean, extra: Boolean, onTap: () -> Unit, onClear: () -> Unit, onDelete: () -> Unit) {
    val hit = s.filled() && v.target != null && (s.reps.toIntOrNull() ?: 0) >= v.target
    val circle by animateColorAsState(when { hit -> C.mint; s.filled() -> C.gym.copy(alpha = .35f); else -> C.raise2 }, label = "c")
    val border by animateColorAsState(if (active) C.gym.copy(alpha = .7f) else C.line, label = "r")
    val shape = RoundedCornerShape(12.dp)
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(30.dp).clip(CircleShape).background(circle), contentAlignment = Alignment.Center) {
            T((if (extra) "+" else "") + (j + 1), 13.sp, if (hit) Color.Black else if (s.filled()) C.text else C.muted, FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Row(
            Modifier.weight(1f).clip(shape).background(if (active) C.raise2 else C.raise).border(1.dp, border, shape)
                .combinedClickable(onClick = onTap, onLongClick = onClear).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (v.unit != "s") {
                val kgShown = s.kg.ifBlank { v.hint(j) }
                T(if (kgShown.isBlank()) "– kg" else "${fmtKg(kgNum(kgShown))} kg", 16.sp, if (s.kg.isBlank()) C.dim else C.text, FontWeight.Bold, Modifier.weight(1f))
            } else Spacer(Modifier.weight(1f))
            T(s.reps.ifBlank { (v.target ?: "?").toString() }, 16.sp, if (s.filled()) C.text else C.dim, FontWeight.Bold)
            T(" / ${v.target ?: "?"}${if (v.unit == "s") " s" else ""}", 13.sp, C.muted)
        }
        if (extra) T("✕", 16.sp, C.coral, modifier = Modifier.padding(start = 6.dp).clip(CircleShape).clickable(onClick = onDelete).padding(8.dp))
    }
}

/** Under the set being filled: a scrolling weight list and rep buttons. Tapping reps logs the set. */
@Composable
fun QuickPick(store: Store, v: ExView, j: Int, onKg: (Double) -> Unit, onReps: (Int) -> Unit, onStartTimer: () -> Unit = {}) {
    val s = v.sets.getOrElse(j) { SetLog() }
    val timed = v.unit == "s"
    val kgs = kgList(store.state)
    val chosen = if (s.kg.isBlank()) null else kgNum(s.kg)
    val near = v.hint(j).toDoubleOrNull()
    val listState = rememberLazyListState()
    val nestedTrap = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
                Offset(0f, available.y)
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity =
                Velocity(0f, available.y)
        }
    }
    val focus = kgs.indexOfFirst { it == (chosen ?: near) }
    LaunchedEffect(focus) { if (focus >= 0) listState.animateScrollToItem(maxOf(0, focus - 2)) }
    var custom by remember(v.key, j) { mutableStateOf("") }
    val shape = RoundedCornerShape(14.dp)

    Column(Modifier.fillMaxWidth().padding(start = 40.dp, top = 4.dp, bottom = 8.dp).clip(shape).background(C.gym.copy(alpha = .05f)).border(1.dp, C.line, shape).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("Set ${j + 1}", 13.sp, C.text, FontWeight.Bold)
            if (chosen != null) T(" · ${fmtKg(chosen)} kg", 13.sp, C.muted)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (!timed) {
                Column(Modifier.width(108.dp)) {
                    Label("Weight")
                    LazyColumn(state = listState, modifier = Modifier.height(232.dp).nestedScroll(nestedTrap), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        itemsIndexed(kgs, key = { _, k -> k }) { _, k ->
                            val sel = chosen == k
                            val isNear = chosen == null && near == k
                            val b = RoundedCornerShape(10.dp)
                            Row(
                                Modifier.fillMaxWidth().clip(b).background(if (sel) C.gym else C.raise)
                                    .border(1.dp, if (sel) C.gym else if (isNear) C.gym.copy(alpha = .8f) else C.line, b)
                                    .clickable { onKg(k) }.padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.Bottom,
                            ) {
                                T(fmtKg(k), 15.sp, if (sel) Color.Black else C.text, FontWeight.Bold)
                                T(" kg", 11.sp, if (sel) Color.Black else C.muted, FontWeight.SemiBold)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        val add = {
                            cleanKg(custom)?.let { n -> store.addCustomKg(n); onKg(n); custom = "" }
                            Unit
                        }
                        Field(custom, { custom = it.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(6) }, Modifier.weight(1f), "Other", number = true, size = 13.sp, onDone = add)
                        Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(C.raise).border(1.dp, C.line, RoundedCornerShape(10.dp)).clickable(onClick = add), contentAlignment = Alignment.Center) {
                            T("+", 18.sp, weight = FontWeight.Bold)
                        }
                    }
                }
            }
            Column(Modifier.weight(1f)) {
                Label(if (timed) "Timed set" else "Reps")
                if (timed) {
                    Btn("Start ${v.target ?: 30}s timer", onStartTimer, Modifier.fillMaxWidth(), primary = true)
                    Spacer(Modifier.height(8.dp))
                }
                val nums = if (timed) secButtons(v.target) else repButtons(v.target)
                nums.chunked(if (timed) 4 else 5).forEach { row ->
                    Row(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { r ->
                            val sel = s.filled() && s.reps.toIntOrNull() == r
                            val goal = r == v.target
                            val b = RoundedCornerShape(10.dp)
                            Box(
                                Modifier.weight(1f).aspectRatio(if (timed) 1.3f else 1f).clip(b).background(if (sel) C.gym else C.raise)
                                    .border(1.dp, if (sel) C.gym else if (goal) C.mint else C.line, b).clickable { onReps(r) },
                                contentAlignment = Alignment.Center,
                            ) { T(r.toString(), 15.sp, if (sel) Color.Black else if (goal) C.mint else C.text, FontWeight.Bold) }
                        }
                        repeat((if (timed) 4 else 5) - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                T("Tap ${if (timed) "seconds" else "reps"} to log the set and start rest.", 11.sp, C.muted, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
}

@Composable
fun RestBar(store: Store, modifier: Modifier) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val kind = store.activeDialKind(now)
    LaunchedEffect(store.warmEnd, store.restEnd, store.holdRun, store.cardioRun) {
        while (store.activeDialKind(System.currentTimeMillis()).isNotEmpty()) {
            now = System.currentTimeMillis()
            delay(250)
        }
        now = System.currentTimeMillis()
    }
    val showPill = !store.dialOpen && kind.isNotEmpty()
    AnimatedVisibility(showPill, modifier, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
        val label = when (kind) {
            "warm" -> "Warmup"
            "hold" -> "Set · ${store.holdRun?.name ?: ""}"
            "rest" -> if (store.restLabel.isNotBlank()) "Rest · ${store.restLabel}" else "Rest"
            "cardio" -> store.state.machines.find { it.id == store.cardioRun?.machine }?.name ?: "Cardio"
            else -> "Timer"
        }
        val left = when (kind) {
            "warm" -> maxOf(0L, (store.warmEnd - now + 999) / 1000)
            "hold" -> {
                val h = store.holdRun
                if (h == null) 0L else ((if (h.running) maxOf(0L, h.end - now) else h.leftMs) + 999) / 1000
            }
            "rest" -> maxOf(0L, (store.restEnd - now + 999) / 1000)
            "cardio" -> {
                val r = store.cardioRun
                if (r == null) 0L else {
                    val el = (r.acc + if (r.running) now - r.startedAt else 0L) / 1000
                    val down = store.state.machines.find { it.id == r.machine }?.mode == "down"
                    if (down) maxOf(0L, r.goal - el) else el
                }
            }
            else -> 0L
        }
        Panel(
            Modifier.padding(12.dp).clickable { store.openDial(kind) },
            bg = C.surface, border = C.gym.copy(alpha = 0.5f), pad = 14.dp,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("$label · Full screen ↗", 12.sp, C.gym, FontWeight.Bold, maxLines = 1)
                    T(mmss(left), 26.sp, weight = FontWeight.Bold)
                }
                if (kind == "rest") {
                    Btn("+15s", { store.addRest(15) }, small = true)
                    Spacer(Modifier.width(8.dp))
                    Btn("Skip", { store.stopRest() }, small = true)
                } else if (kind == "warm") {
                    Btn("Skip", { store.stopWarmup() }, small = true)
                } else {
                    Btn("Dial", { store.openDial(kind) }, small = true, primary = true)
                }
            }
        }
    }
}

@Composable
fun AddExerciseDialog(store: Store, date: String, close: () -> Unit, added: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var sets by remember { mutableStateOf("3") }
    var reps by remember { mutableStateOf("10") }
    var err by remember { mutableStateOf("") }
    val known = (store.state.workouts.flatMap { w -> w.exercises.map { it.name } } + store.state.logs.values.flatMap { l -> l.extra.map { it.name } }).distinct().sorted()
    val matches = if (name.length >= 2) known.filter { it.contains(name, true) && !it.equals(name, true) }.take(4) else emptyList()
    Dialog(onDismissRequest = close) {
        Panel(bg = C.surface, pad = 20.dp) {
            T("Add an exercise", 20.sp, weight = FontWeight.Bold)
            T("Only added to this day.", 13.sp, C.muted)
            Spacer(Modifier.height(14.dp))
            Field(name, { name = it; err = "" }, Modifier.fillMaxWidth(), "Name, like Dips")
            matches.forEach { m -> T(m, 14.sp, C.muted, modifier = Modifier.fillMaxWidth().clickable { name = m }.padding(vertical = 8.dp, horizontal = 4.dp)) }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) { Label("Sets"); Field(sets, { sets = it.filter(Char::isDigit).take(2) }, Modifier.fillMaxWidth(), "3", number = true) }
                Column(Modifier.weight(1f)) { Label("Target reps"); Field(reps, { reps = it.take(16) }, Modifier.fillMaxWidth(), "10") }
            }
            if (err.isNotEmpty()) T(err, 13.sp, C.coral, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Cancel", close, Modifier.weight(1f))
                Btn("Add", {
                    val n = name.trim()
                    val day = LocalDate.parse(date)
                    when {
                        n.isEmpty() -> err = "Type the exercise name first"
                        exercisesFor(store.state, day).any { exLogKey(it) == exKey(n) || exKey(it.name) == exKey(n) } -> err = "That exercise is already in this workout"
                        else -> {
                            val newEx = Exercise(
                                name = n,
                                sets = (sets.toIntOrNull() ?: 3).coerceIn(1, 20),
                                reps = reps.trim().ifEmpty { "10" },
                                id = "ex_" + System.currentTimeMillis().toString(36),
                            )
                            store.addExtra(date, newEx)
                            added(exLogKey(newEx)); close()
                        }
                    }
                }, Modifier.weight(1f), primary = true)
            }
        }
    }
}

@Composable
fun PackDialog(items: List<String>, close: () -> Unit, done: () -> Unit) {
    val ticked = remember { mutableStateMapOf<Int, Boolean>() }
    val left = items.indices.count { ticked[it] != true }
    Dialog(onDismissRequest = close) {
        Panel(bg = C.surface, pad = 20.dp) {
            T("Don't forget your things", 22.sp, weight = FontWeight.Bold)
            T("Tick each one as you pack it.", 13.sp, C.muted)
            Spacer(Modifier.height(12.dp))
            items.forEachIndexed { i, t ->
                val on = ticked[i] == true
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { ticked[i] = !on }.padding(vertical = 10.dp, horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(if (on) C.mint else C.raise).border(1.dp, if (on) C.mint else C.line, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                        if (on) T("✓", 13.sp, Color.Black, FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    T(t, 15.sp, if (on) C.muted else C.text)
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Back", close, Modifier.weight(1f))
                Btn(if (left > 0) "$left still to pack" else "Mark done", done, Modifier.weight(1.4f), primary = true, enabled = left == 0, color = C.mint)
            }
        }
    }
}

