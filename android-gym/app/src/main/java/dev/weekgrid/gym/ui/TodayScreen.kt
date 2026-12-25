package dev.weekgrid.gym.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.weekgrid.gym.REST_OVERRIDE
import dev.weekgrid.gym.Store
import dev.weekgrid.gym.dayKey
import dev.weekgrid.gym.daySceneScore
import dev.weekgrid.gym.exercisesFor
import dev.weekgrid.gym.isWorkoutOverridden
import dev.weekgrid.gym.iso
import dev.weekgrid.gym.mmss
import dev.weekgrid.gym.progress
import dev.weekgrid.gym.scheduledWorkoutFor
import dev.weekgrid.gym.workoutFor
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

val FULL_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMM")
val SHORT_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM")
private val HERO_DAY_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE")
private val HERO_FULL_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM yyyy")
private val STRIP_DOW_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEEE")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TodayScreen(store: Store, open: (LocalDate) -> Unit) {
    val lifecycleOwner = LocalLifecycleOwner.current
    var today by remember { mutableStateOf(LocalDate.now()) }
    var selS by rememberSaveable { mutableStateOf(iso(today)) }

    fun syncToday() {
        val fresh = LocalDate.now()
        if (fresh != today) {
            if (selS == iso(today)) selS = iso(fresh)
            today = fresh
        }
    }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) syncToday()
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    LaunchedEffect(today) {
        val nowDt = LocalDateTime.now()
        val nextMidnight = today.plusDays(1).atStartOfDay()
        val waitMs = Duration.between(nowDt, nextMidnight).toMillis().coerceAtLeast(1000L) + 500L
        delay(waitMs)
        syncToday()
    }

    val sel = LocalDate.parse(selS)
    val st = store.state
    val ctx = LocalContext.current
    var cardio by remember { mutableStateOf(false) }
    var swapDate by remember { mutableStateOf<LocalDate?>(null) }

    val accent = dayAccent(sel)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(
                    Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.20f), Color.Transparent),
                        radius = 520f,
                    )
                )
                .padding(vertical = 6.dp),
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    T(
                        sel.format(HERO_DAY_FMT),
                        36.sp,
                        color = accent,
                        weight = FontWeight.ExtraBold,
                    )
                    val relBadge = when (sel) {
                        today -> "Today"
                        today.minusDays(1) -> "Yesterday"
                        today.plusDays(1) -> "Tomorrow"
                        else -> null
                    }
                    if (relBadge != null) {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(accent)
                                .padding(horizontal = 10.dp, vertical = 3.dp),
                        ) {
                            T(relBadge, 12.sp, Color.Black, FontWeight.ExtraBold)
                        }
                    }
                }
                T(sel.format(HERO_FULL_FMT), 14.sp, C.muted, FontWeight.Medium)
            }
        }
        Spacer(Modifier.height(12.dp))
        WeekStrip(store, sel, today) { selS = iso(it); swapDate = null }
        Spacer(Modifier.height(16.dp))

        AnimatedContent(sel, transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) }, label = "day") { d ->
            val dAccent = dayAccent(d)
            val dIso = iso(d)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val w = workoutFor(st, d)
                val scheduled = scheduledWorkoutFor(st, d)
                val overridden = isWorkoutOverridden(st, d)
                val log = st.logs[dIso]
                val exs = exercisesFor(st, d)
                val p = progress(st, d)
                if (w == null && exs.isEmpty()) {
                    Panel(border = dAccent.copy(alpha = 0.30f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                T("Rest day", 22.sp, weight = FontWeight.Bold)
                                T(
                                    if (overridden) "Swapped · usually ${scheduled?.name ?: "Rest"}"
                                    else "Nothing planned. Recover, or swap with a gym day.",
                                    14.sp,
                                    if (overridden) dAccent else C.muted,
                                )
                            }
                            SwapPill(active = overridden, accent = dAccent) { swapDate = d }
                        }
                        Spacer(Modifier.height(14.dp))
                        Btn("⇄ Swap with another day", { swapDate = d }, Modifier.fillMaxWidth(), color = dAccent)
                        if (st.workouts.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Label("Or train today only")
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                st.workouts.forEach { wk ->
                                    Chip(wk.name, false, { store.pickWorkout(dIso, wk.id); buzz(ctx, 16) })
                                }
                            }
                        }
                    }
                } else {
                    Panel(border = if (log?.done == true) C.mint.copy(alpha = .55f) else dAccent.copy(alpha = .36f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                T(w?.name ?: "Extra workout", 24.sp, weight = FontWeight.Bold)
                                T("${exs.size} exercises · ${p.total} sets", 14.sp, C.muted)
                                if (overridden) {
                                    T("Swapped · usually ${scheduled?.name ?: "Rest"}", 12.sp, dAccent, FontWeight.SemiBold)
                                }
                            }
                            SwapPill(active = overridden, accent = dAccent) { swapDate = d }
                        }
                        Spacer(Modifier.height(14.dp))
                        Bar(if (p.total > 0) p.done.toFloat() / p.total else 0f, if (log?.done == true) C.mint else C.gym)
                        Spacer(Modifier.height(6.dp))
                        T(
                            when {
                                log?.done == true -> "Done · ${p.done} of ${p.total} sets" + (duration(log.start, log.end)?.let { " · $it" } ?: "")
                                p.done > 0 -> "${p.done} of ${p.total} sets logged"
                                else -> "Not started"
                            }, 13.sp, C.muted,
                        )
                        Spacer(Modifier.height(14.dp))
                        exs.take(8).forEach { ex ->
                            Row(Modifier.padding(vertical = 3.dp)) {
                                T(ex.name, 14.sp, C.text, modifier = Modifier.weight(1f), maxLines = 1)
                                T("${ex.sets} × ${ex.heavy?.let { "$it / ${ex.reps}" } ?: ex.reps}", 13.sp, C.muted)
                            }
                        }
                        if (exs.size > 8) T("+ ${exs.size - 8} more", 13.sp, C.muted)
                        Spacer(Modifier.height(16.dp))
                        Btn(
                            when { log?.done == true -> "View workout"; p.done > 0 -> "Continue"; else -> "Start workout" },
                            { open(d) }, Modifier.fillMaxWidth(), primary = log?.done != true,
                        )
                    }
                }
                WaterCard(store, d)
                CardioCard(store, d) {
                    if (store.cardioRun?.let { it.date == dIso && it.running } == true) store.openDial("cardio") else cardio = true
                }
                if (d.isAfter(today)) T("Logging works on any day, including ahead.", 12.sp, C.dim, modifier = Modifier.padding(start = 4.dp))
                Spacer(Modifier.height(20.dp))
            }
        }
    }
    if (cardio) CardioDialog(store, sel) { cardio = false }
    swapDate?.let { target ->
        SwapWorkoutDialog(store = store, date = target, close = { swapDate = null })
    }
}

fun duration(start: Long?, end: Long?): String? {
    if (start == null || end == null || end <= start) return null
    val m = (end - start) / 60000
    return if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
}

@Composable
fun WeekStrip(store: Store, sel: LocalDate, today: LocalDate, pick: (LocalDate) -> Unit) {
    val monday = sel.minusDays((sel.dayOfWeek.value - 1).toLong())
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(C.glass)
                .border(1.dp, C.rim, CircleShape)
                .clickable { pick(sel.minusWeeks(1)) },
            contentAlignment = Alignment.Center,
        ) {
            T("‹", 22.sp, C.muted, FontWeight.Bold)
        }
        Spacer(Modifier.width(6.dp))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            (0..6).forEach { i ->
                val d = monday.plusDays(i.toLong())
                val isSel = d == sel
                val dc = dayAccent(d)
                val log = store.state.logs[iso(d)]
                val p = progress(store.state, d)
                val rawScore = daySceneScore(store.state, d, today).coerceIn(0f, 1f)
                val dot: Color? = when {
                    log?.done == true -> C.mint
                    p.done > 0 || (log?.water?.isNotEmpty() == true) -> dc
                    workoutFor(store.state, d) != null -> C.dim
                    else -> null
                }
                val shape = RoundedCornerShape(14.dp)
                val borderCol = when {
                    isSel -> dc
                    d == today -> dc.copy(alpha = 0.45f)
                    else -> C.rim
                }
                Box(
                    Modifier
                        .weight(1f)
                        .height(64.dp)
                        .graphicsLayer { translationY = if (isSel) -3.dp.toPx() else 0f }
                        .clip(shape)
                        .background(if (isSel) dc.copy(alpha = 0.14f) else C.glass)
                        .border(if (isSel) 1.4.dp else 1.dp, borderCol, shape)
                        .clickable { pick(d) },
                ) {
                    if (rawScore > 0f) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .fillMaxHeight(rawScore.coerceIn(0.08f, 1f))
                                .background(
                                    Brush.verticalGradient(
                                        listOf(dc.copy(alpha = 0.30f), dc.copy(alpha = 0.10f))
                                    )
                                ),
                        )
                    }
                    Column(
                        Modifier.fillMaxSize().padding(vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        T(d.format(STRIP_DOW_FMT), 11.sp, if (isSel) dc else C.muted, FontWeight.Bold)
                        T(d.dayOfMonth.toString(), 16.sp, if (isSel) C.text else C.text.copy(alpha = 0.85f), FontWeight.ExtraBold)
                        Box(Modifier.size(5.dp).clip(CircleShape).background(dot ?: Color.Transparent))
                    }
                }
            }
        }
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(C.glass)
                .border(1.dp, C.rim, CircleShape)
                .clickable { pick(sel.plusWeeks(1)) },
            contentAlignment = Alignment.Center,
        ) {
            T("›", 22.sp, C.muted, FontWeight.Bold)
        }
    }
    if (ChronoUnit.WEEKS.between(today.minusDays((today.dayOfWeek.value - 1).toLong()), monday) != 0L || sel != today) {
        T("Back to today", 13.sp, dayAccent(today), FontWeight.SemiBold, Modifier.padding(top = 8.dp).clip(RoundedCornerShape(8.dp)).clickable { pick(today) }.padding(4.dp))
    }
}

@Composable
fun SwapPill(active: Boolean, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (active) accent.copy(alpha = 0.16f) else C.raise2)
            .border(1.dp, if (active) accent.copy(alpha = 0.55f) else C.line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        T("⇄ Swap", 12.sp, if (active) accent else C.text, FontWeight.Bold)
    }
}

private val SWAP_DOW_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE")
private val SWAP_SHORT_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SwapWorkoutDialog(
    store: Store,
    date: LocalDate,
    close: () -> Unit,
    onChanged: (() -> Unit)? = null,
) {
    val st = store.state
    val ctx = LocalContext.current
    val dIso = iso(date)
    val dAccent = dayAccent(date)
    val curW = workoutFor(st, date)
    val curName = curW?.name ?: "Rest"
    val scheduled = scheduledWorkoutFor(st, date)
    val overridden = isWorkoutOverridden(st, date)
    val baseMonday = date.minusDays((date.dayOfWeek.value - 1).toLong())
    var weekOffset by remember(date) { mutableStateOf(0) }
    val shownMonday = baseMonday.plusWeeks(weekOffset.toLong())
    val shownSunday = shownMonday.plusDays(6)

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Panel(
            Modifier
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            bg = C.surface,
            pad = 20.dp,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Swap workout day", 22.sp, weight = FontWeight.Bold)
                    T(
                        "${date.format(FULL_DATE)} · Currently $curName" +
                            if (overridden) " (usually ${scheduled?.name ?: "Rest"})" else "",
                        13.sp,
                        if (overridden) dAccent else C.muted,
                    )
                }
                T("✕", 18.sp, C.muted, modifier = Modifier.clip(CircleShape).clickable(onClick = close).padding(8.dp))
            }

            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Label("Swap with another day", Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(C.raise2)
                            .border(1.dp, C.line, CircleShape)
                            .clickable { weekOffset -= 1 },
                        contentAlignment = Alignment.Center,
                    ) {
                        T("‹", 16.sp, C.text, FontWeight.Bold)
                    }
                    T(
                        if (weekOffset == 0) "This week" else "${shownMonday.format(SWAP_SHORT_FMT)} – ${shownSunday.format(SWAP_SHORT_FMT)}",
                        12.sp,
                        C.muted,
                        FontWeight.SemiBold,
                    )
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(C.raise2)
                            .border(1.dp, C.line, CircleShape)
                            .clickable { weekOffset += 1 },
                        contentAlignment = Alignment.Center,
                    ) {
                        T("›", 16.sp, C.text, FontWeight.Bold)
                    }
                }
            }
            T("Exchanges both days so neither workout is lost or duplicated.", 12.sp, C.muted)
            Spacer(Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                (0..6).map { shownMonday.plusDays(it.toLong()) }.filter { it != date }.forEach { other ->
                    val otherW = workoutFor(st, other)
                    val otherName = otherW?.name ?: "Rest"
                    val otherSched = scheduledWorkoutFor(st, other)
                    val otherOver = isWorkoutOverridden(st, other)
                    val otherLog = st.logs[iso(other)]
                    val otherAccent = dayAccent(other)
                    val rowShape = RoundedCornerShape(12.dp)
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(C.raise)
                            .border(1.dp, if (otherOver) otherAccent.copy(alpha = 0.45f) else C.line, rowShape)
                            .clickable {
                                store.swapWorkouts(date, other)
                                buzz(ctx, 20)
                                Toast.makeText(
                                    ctx,
                                    "Swapped ${date.format(SWAP_DOW_FMT)} ($otherName) ↔ ${other.format(SWAP_DOW_FMT)} ($curName)",
                                    Toast.LENGTH_SHORT,
                                ).show()
                                onChanged?.invoke()
                                close()
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .width(58.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(otherAccent.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            T("${other.format(SWAP_DOW_FMT)} ${other.dayOfMonth}", 12.sp, otherAccent, FontWeight.ExtraBold)
                        }
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                T(
                                    otherName,
                                    15.sp,
                                    if (otherW != null) C.text else C.muted,
                                    FontWeight.Bold,
                                )
                                if (otherLog?.done == true) {
                                    Tag("Done", C.mint)
                                }
                            }
                            val subParts = buildList {
                                add("${date.format(SWAP_DOW_FMT)} → $otherName · ${other.format(SWAP_DOW_FMT)} → $curName")
                                if (otherOver) add("usually ${otherSched?.name ?: "Rest"}")
                            }
                            T(subParts.joinToString(" · "), 11.sp, C.muted, maxLines = 1)
                        }
                        Spacer(Modifier.width(8.dp))
                        T("⇄", 16.sp, otherAccent, FontWeight.ExtraBold)
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Label("Or switch ${date.format(SWAP_DOW_FMT)} only")
            T("Only changes ${date.format(SHORT_DATE)}; other days stay as planned.", 12.sp, C.muted)
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                st.workouts.forEach { wk ->
                    val isSched = scheduled?.id == wk.id
                    Chip(
                        wk.name + if (isSched) " ★" else "",
                        curW?.id == wk.id,
                        {
                            store.pickWorkout(dIso, wk.id)
                            buzz(ctx, 16)
                            onChanged?.invoke()
                            close()
                        },
                    )
                }
                Chip(
                    "Rest" + if (scheduled == null) " ★" else "",
                    curW == null,
                    {
                        store.pickWorkout(dIso, REST_OVERRIDE)
                        buzz(ctx, 16)
                        onChanged?.invoke()
                        close()
                    },
                    color = C.muted,
                )
            }

            if (overridden) {
                Spacer(Modifier.height(12.dp))
                Btn(
                    "Reset ${date.format(SWAP_DOW_FMT)} to usual (${scheduled?.name ?: "Rest"})",
                    {
                        store.pickWorkout(dIso, scheduled?.id ?: REST_OVERRIDE)
                        buzz(ctx, 16)
                        onChanged?.invoke()
                        close()
                    },
                    Modifier.fillMaxWidth(),
                    small = true,
                    color = dAccent,
                )
            }

            Spacer(Modifier.height(12.dp))
            Btn("Close", close, Modifier.fillMaxWidth(), small = true)
        }
    }
}

@Composable
fun CardioCard(store: Store, d: LocalDate, open: () -> Unit) {
    val st = store.state
    val plan = st.cardioPlan[dayKey(d)]
    val saved = st.logs[iso(d)]?.cardio
    val run = store.cardioRun?.takeIf { it.date == iso(d) }
    if (st.machines.isEmpty()) return
    val m = st.machines.find { it.id == (run?.machine ?: saved?.machine ?: plan?.machine) } ?: st.machines.first()
    Panel(Modifier.clickable(onClick = open)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("Cardio")
                T(m.name, 18.sp, weight = FontWeight.Bold)
                T(
                    when {
                        run != null -> if (run.running) "Running…" else "Paused"
                        saved != null -> "${mmss(saved.secs.toLong())} of ${saved.goal / 60} min · ${saved.status}"
                        plan != null -> "Recommended: ${plan.min} min"
                        else -> "Not planned today"
                    }, 13.sp, if (saved?.status == "done") C.mint else C.muted,
                )
            }
            val statusColor = when (saved?.status) { "done" -> C.mint; "partial" -> C.amber; "missed" -> C.coral; else -> C.dim }
            Box(Modifier.size(10.dp).clip(CircleShape).background(if (run != null) C.sky else statusColor))
            Spacer(Modifier.width(4.dp))
        }
    }
}
