package dev.weekgrid.gym.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.weekgrid.gym.App
import dev.weekgrid.gym.MOTION_OFF
import dev.weekgrid.gym.NOTIF_CARDIO_DONE
import dev.weekgrid.gym.NOTIF_TIMER_DONE
import dev.weekgrid.gym.REST_CHOICES
import dev.weekgrid.gym.Store
import dev.weekgrid.gym.cancelTimerDoneAlert
import dev.weekgrid.gym.hms
import dev.weekgrid.gym.iso
import dev.weekgrid.gym.mmss
import dev.weekgrid.gym.normMotion
import dev.weekgrid.gym.postTimerDoneAlert
import dev.weekgrid.gym.progress
import dev.weekgrid.gym.restFor
import dev.weekgrid.gym.sessionStarted
import dev.weekgrid.gym.waterSummary
import dev.weekgrid.gym.workoutFor
import kotlinx.coroutines.delay
import java.time.LocalDate

private data class DialSpec(
    val kind: String,
    val tag: String,
    val name: String,
    val time: String,
    val sub: String,
    val frac: Float,
    val accent: Color,
    val rang: Boolean = false,
)

/**
 * Full-screen edge-to-edge circular timer overlay for all 5 gym timers:
 * warmup (5:00), timed exercise set, rest between sets, workout session clock, and cardio.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TimerRingOverlay(store: Store, activeDate: LocalDate, onHoldTransition: ((String) -> Unit)? = null) {
    val ctx = LocalContext.current
    val view = LocalView.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var restGoFlash by remember { mutableStateOf(false) }
    var warmGoFlash by remember { mutableStateOf(false) }
    var cardioGoFlash by remember { mutableStateOf(false) }
    var cardioFlashName by remember { mutableStateOf("Cardio") }
    var cardioFlashGoal by remember { mutableStateOf("") }
    var waterDialogDate by remember { mutableStateOf<String?>(null) }

    val anyTick = store.warmEnd > 0 || store.restEnd > 0 || store.holdRun?.running == true ||
        store.cardioRun?.running == true || store.dialOpen || restGoFlash || warmGoFlash || cardioGoFlash

    DisposableEffect(anyTick) {
        if (anyTick) view.keepScreenOn = true
        onDispose { if (anyTick) view.keepScreenOn = false }
    }

    LaunchedEffect(anyTick) {
        while (anyTick) {
            now = System.currentTimeMillis()
            if (store.warmEnd > 0 && now >= store.warmEnd) {
                val showFlash = store.dialOpen && store.dialKind == "warm"
                buzz(ctx, pattern = longArrayOf(0, 220, 120, 220))
                if (store.state.settings.sound) playTimerBeep(ctx)
                cancelTimerDoneAlert(ctx, "workout")
                if (!App.foreground) postTimerDoneAlert(ctx, "Warmup done!", "Hit your first set", NOTIF_TIMER_DONE)
                store.stopWarmup()
                warmGoFlash = showFlash
            }
            val h = store.holdRun
            if (h != null && h.running && now >= h.end) {
                buzz(ctx, pattern = longArrayOf(0, 260, 100, 260))
                if (store.state.settings.sound) playTimerBeep(ctx)
                cancelTimerDoneAlert(ctx, "workout")
                if (!App.foreground) postTimerDoneAlert(ctx, "Timed set done!", "${h.name} complete", NOTIF_TIMER_DONE)
                val nxt = store.finishHold(h.total, now = now)
                if (nxt?.next == true && nxt.key != null) onHoldTransition?.invoke(nxt.key)
            }
            if (store.restEnd > 0 && now >= store.restEnd) {
                val showFlash = store.dialOpen && store.dialKind == "rest"
                val doneLabel = store.restLabel
                buzz(ctx, pattern = longArrayOf(0, 250, 120, 250))
                if (store.state.settings.sound) playTimerBeep(ctx)
                cancelTimerDoneAlert(ctx, "workout")
                if (!App.foreground) postTimerDoneAlert(ctx, "Rest done!", "Next set · ${doneLabel.ifBlank { "Go!" }}", NOTIF_TIMER_DONE)
                store.stopRest()
                restGoFlash = showFlash
            }
            val cRun = store.cardioRun
            if (cRun != null && cRun.running) {
                val el = (cRun.acc + (now - cRun.startedAt)) / 1000
                if (el >= cRun.goal && !cRun.rang) {
                    val showFlash = store.dialOpen && store.dialKind == "cardio"
                    buzz(ctx, pattern = longArrayOf(0, 300, 150, 300, 150, 500))
                    if (store.state.settings.sound) playTimerBeep(ctx)
                    cancelTimerDoneAlert(ctx, "cardio")
                    val m = store.state.machines.find { it.id == cRun.machine }
                    if (!App.foreground) {
                        postTimerDoneAlert(ctx, "Cardio goal reached!", "${m?.name ?: "Cardio"} · ${mmss(cRun.goal.toLong())}", NOTIF_CARDIO_DONE)
                    }
                    if (m?.mode == "down") {
                        cardioFlashName = m.name
                        cardioFlashGoal = mmss(cRun.goal.toLong())
                        store.saveCardio(cRun.date, m, cRun.goal, cRun.goal)
                        store.setRun(null)
                        cardioGoFlash = showFlash
                    } else {
                        store.setRun(cRun.copy(rang = true))
                    }
                }
            }
            delay(200)
        }
    }

    LaunchedEffect(restGoFlash) {
        if (restGoFlash) { delay(2400); restGoFlash = false }
    }
    LaunchedEffect(warmGoFlash) {
        if (warmGoFlash) { delay(2200); warmGoFlash = false }
    }
    LaunchedEffect(cardioGoFlash) {
        if (cardioGoFlash) { delay(2200); cardioGoFlash = false }
    }

    val st = store.state
    val spec: DialSpec? = when {
        warmGoFlash -> DialSpec(
            kind = "warm", tag = "Warmup", name = "Warmup", time = "Go",
            sub = "Warmup done · hit your first set", frac = 1f, accent = C.mint, rang = true,
        )
        restGoFlash -> DialSpec(
            kind = "rest", tag = "Rest", name = store.restLabel.ifBlank { "Rest" }, time = "Go",
            sub = "Next set!", frac = 1f, accent = C.mint, rang = true,
        )
        cardioGoFlash -> DialSpec(
            kind = "cardio_done", tag = "Cardio", name = cardioFlashName, time = "Done",
            sub = "Goal $cardioFlashGoal saved", frac = 1f, accent = C.mint, rang = true,
        )
        !store.dialOpen -> null
        store.dialKind == "warm" && store.warmEnd > now -> {
            val left = maxOf(0L, (store.warmEnd - now + 999) / 1000)
            DialSpec(
                kind = "warm", tag = "Warmup", name = "Warmup", time = mmss(left),
                sub = "Session started · loosen up",
                frac = if (store.warmLen > 0) (store.warmEnd - now).toFloat() / (store.warmLen * 1000f) else 0f,
                accent = C.amber,
            )
        }
        store.dialKind == "hold" && store.holdRun != null -> {
            val h = store.holdRun!!
            val leftMs = if (h.running) maxOf(0L, h.end - now) else h.leftMs
            val left = (leftMs + 999) / 1000
            val subText = listOfNotNull(h.sub.takeIf { it.isNotBlank() }, h.kg.takeIf { it.isNotBlank() }?.let { "$it kg" }).joinToString(" · ")
            DialSpec(
                kind = "hold", tag = if (h.running) "Timed set" else "Paused",
                name = h.name, time = mmss(left), sub = subText,
                frac = if (h.total > 0) leftMs.toFloat() / (h.total * 1000f) else 0f,
                accent = C.gym,
            )
        }
        store.dialKind == "rest" && store.restEnd > now -> {
            val left = maxOf(0L, (store.restEnd - now + 999) / 1000)
            DialSpec(
                kind = "rest", tag = "Rest",
                name = store.restLabel.ifBlank { workoutFor(st, activeDate)?.name ?: "Rest" },
                time = mmss(left), sub = store.restSub,
                frac = if (store.restLen > 0) (store.restEnd - now).toFloat() / (store.restLen * 1000f) else 0f,
                accent = C.gym,
            )
        }
        store.dialKind == "session" -> {
            val dateStr = iso(activeDate)
            val log = st.logs[dateStr]
            val start = log?.start
            if (start == null) null else {
                val end = log.end ?: now
                val elapsed = maxOf(0L, (end - start) / 1000)
                val p = progress(st, activeDate)
                val wName = workoutFor(st, activeDate)?.name ?: "Workout"
                DialSpec(
                    kind = "session", tag = if (log.end != null) "Session ended" else "Workout time",
                    name = wName, time = hms(elapsed),
                    sub = "${p.done} of ${p.total} sets logged",
                    frac = (elapsed.toFloat() / 3600f).coerceIn(0f, 1f),
                    accent = C.mint,
                )
            }
        }
        store.dialKind == "cardio" && store.cardioRun != null -> {
            val r = store.cardioRun!!
            val m = st.machines.find { it.id == r.machine }
            val elapsed = (r.acc + if (r.running) now - r.startedAt else 0L) / 1000
            val down = m?.mode == "down"
            val shown = if (down) maxOf(0L, r.goal - elapsed) else elapsed
            val reached = elapsed >= r.goal
            val rawFrac = if (r.goal > 0) {
                if (down) (r.goal - elapsed).toFloat() / r.goal else elapsed.toFloat() / r.goal
            } else 0f
            DialSpec(
                kind = "cardio", tag = if (r.running) "Cardio" else "Cardio paused",
                name = m?.name ?: "Cardio", time = mmss(shown),
                sub = if (reached) "Goal ${mmss(r.goal.toLong())} reached"
                else if (down) "Counting down · ${mmss(r.goal.toLong())}"
                else "Goal ${mmss(r.goal.toLong())}",
                frac = rawFrac.coerceIn(0f, 1f),
                accent = if (reached) C.mint else C.sky,
                rang = reached,
            )
        }
        else -> null
    }

    val dismissDial = {
        restGoFlash = false
        warmGoFlash = false
        cardioGoFlash = false
        waterDialogDate = null
        store.hideDial()
    }

    BackHandler(enabled = spec != null) { dismissDial() }

    AnimatedVisibility(visible = spec != null, enter = fadeIn(tween(200)), exit = fadeOut(tween(160))) {
        val s = spec ?: return@AnimatedVisibility
        val sweep by animateFloatAsState(s.frac.coerceIn(0f, 1f) * 360f, tween(200), label = "dialSweep")
        val bgBrush = Brush.radialGradient(
            colors = listOf(s.accent.copy(alpha = if (s.rang) 0.24f else 0.14f), Color(0xFF040407)),
            radius = 900f,
        )

        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xF5040407))
                .background(bgBrush)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { }
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(s.accent.copy(alpha = 0.14f))
                        .border(1.dp, s.accent.copy(alpha = 0.45f), RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    T(s.tag.uppercase(), 12.sp, s.accent, FontWeight.ExtraBold)
                }
                Spacer(Modifier.weight(1f))
                if (s.kind in listOf("warm", "rest", "session")) {
                    val timerDate = if (s.kind == "rest") store.restDate.ifBlank { iso(activeDate) } else iso(activeDate)
                    if (sessionStarted(st, timerDate)) {
                        val gymMl = waterSummary(st, timerDate).gym
                        Box(
                            Modifier
                                .padding(end = 8.dp)
                                .clip(RoundedCornerShape(50))
                                .background(C.water.copy(alpha = 0.14f))
                                .border(1.dp, C.water.copy(alpha = 0.5f), RoundedCornerShape(50))
                                .clickable { waterDialogDate = timerDate }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            T(if (gymMl > 0) "+ Water · $gymMl ml" else "+ Water", 12.sp, C.water, FontWeight.Bold)
                        }
                    }
                }
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(C.raise)
                        .border(1.dp, C.line, CircleShape)
                        .clickable { dismissDial() },
                    contentAlignment = Alignment.Center,
                ) {
                    T("✕", 18.sp, C.text, FontWeight.Bold)
                }
            }

            Box(
                Modifier
                    .fillMaxWidth(0.88f)
                    .aspectRatio(1f),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(Modifier.fillMaxSize().padding(16.dp)) {
                    val stroke = Stroke(width = 15.dp.toPx(), cap = StrokeCap.Round)
                    drawArc(
                        color = Color.White.copy(alpha = 0.08f),
                        startAngle = 0f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = stroke,
                    )
                    if (sweep > 0.5f) {
                        if (normMotion(st.settings.motion) != MOTION_OFF) {
                            drawArc(
                                color = s.accent.copy(alpha = if (s.rang) 0.34f else 0.22f),
                                startAngle = -90f,
                                sweepAngle = sweep,
                                useCenter = false,
                                style = Stroke(width = 28.dp.toPx(), cap = StrokeCap.Round),
                            )
                        }
                        drawArc(
                            color = s.accent,
                            startAngle = -90f,
                            sweepAngle = sweep,
                            useCenter = false,
                            style = stroke,
                        )
                    }
                }
                Column(
                    Modifier.fillMaxWidth(0.76f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = s.name,
                        color = C.text,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.ExtraBold,
                        lineHeight = 29.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = s.time,
                        color = if (s.rang) C.mint else s.accent,
                        fontSize = 64.sp,
                        fontWeight = FontWeight.Black,
                        lineHeight = 68.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                    )
                    if (s.sub.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = s.sub,
                            color = C.muted,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 19.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                        )
                    }
                }
            }

            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                when (s.kind) {
                    "warm" -> {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Btn("+1 min", { warmGoFlash = false; store.addWarmup(60) }, Modifier.weight(1f))
                            Btn(
                                if (s.rang) "Done" else "Skip warmup",
                                { warmGoFlash = false; store.stopWarmup() },
                                Modifier.weight(1f), primary = true, color = C.amber,
                            )
                        }
                    }
                    "hold" -> {
                        val h = store.holdRun
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Btn(if (h?.running == true) "Pause" else "Resume", { store.toggleHold() }, Modifier.weight(1f))
                            Btn("Log set", {
                                val nxt = store.finishHold()
                                if (nxt?.next == true && nxt.key != null) onHoldTransition?.invoke(nxt.key)
                            }, Modifier.weight(1f), primary = true)
                        }
                        Spacer(Modifier.height(8.dp))
                        Btn("Cancel", { store.cancelHold() }, Modifier.fillMaxWidth(), danger = true, small = true)
                    }
                    "rest" -> {
                        val restDate = store.restDate.ifBlank { iso(activeDate) }
                        val chosenRest = restFor(st, restDate)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            REST_CHOICES.forEach { sec ->
                                Chip(mmss(sec.toLong()), chosenRest == sec, {
                                    val wasFlashing = restGoFlash
                                    restGoFlash = false
                                    store.setSessionRest(restDate, sec, restartIfStopped = wasFlashing)
                                })
                            }
                            Chip("+15s", false, { restGoFlash = false; store.addRest(15) })
                        }
                        Spacer(Modifier.height(12.dp))
                        Btn(
                            if (s.rang) "Done" else "Skip rest",
                            { restGoFlash = false; store.stopRest() },
                            Modifier.fillMaxWidth(), primary = true,
                        )
                    }
                    "session" -> {
                        val dateStr = iso(activeDate)
                        val ended = st.logs[dateStr]?.end != null
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Btn(
                                if (ended) "Resume clock" else "End clock",
                                { if (ended) store.resumeSessionClock(dateStr) else store.endSessionClock(dateStr) },
                                Modifier.weight(1f),
                            )
                            Btn("Back to sets", { store.hideDial() }, Modifier.weight(1f), primary = true, color = C.mint)
                        }
                    }
                    "cardio" -> {
                        val r = store.cardioRun
                        if (r != null) {
                            val m = st.machines.find { it.id == r.machine } ?: st.machines.firstOrNull()
                            val elapsed = ((r.acc + if (r.running) now - r.startedAt else 0L) / 1000).toInt()
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Btn(
                                    if (r.running) "Pause" else "Resume",
                                    {
                                        val t = System.currentTimeMillis()
                                        store.setRun(
                                            if (r.running) r.copy(running = false, acc = r.acc + t - r.startedAt)
                                            else r.copy(running = true, startedAt = t)
                                        )
                                    },
                                    Modifier.weight(1f), primary = true, color = C.sky,
                                )
                                Btn(
                                    "Finish & save",
                                    {
                                        if (m != null) store.saveCardio(r.date, m, r.goal, elapsed)
                                        store.setRun(null)
                                    },
                                    Modifier.weight(1f),
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Btn("Discard", { store.setRun(null) }, Modifier.fillMaxWidth(), danger = true, small = true)
                        }
                    }
                    "cardio_done" -> {
                        Btn("Done", { cardioGoFlash = false }, Modifier.fillMaxWidth(), primary = true, color = C.mint)
                    }
                }
            }
        }
    }

    waterDialogDate?.let { d ->
        GymWaterDialog(store, d) { waterDialogDate = null }
    }
}
