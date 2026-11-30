package dev.weekgrid.gym.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.weekgrid.gym.CardioRun
import dev.weekgrid.gym.Store
import dev.weekgrid.gym.dayKey
import dev.weekgrid.gym.iso
import dev.weekgrid.gym.mmss
import kotlinx.coroutines.delay
import java.time.LocalDate

@Composable
fun CardioDialog(store: Store, d: LocalDate, close: () -> Unit) {
    val st = store.state
    val ctx = LocalContext.current
    val date = iso(d)
    val plan = st.cardioPlan[dayKey(d)]
    val saved = st.logs[date]?.cardio
    // A run for another day is left alone; start a fresh one for this day
    val run = store.cardioRun?.takeIf { it.date == date }
        ?: CardioRun(date, saved?.machine ?: plan?.machine ?: st.machines.first().id, (plan?.min ?: 10) * 60)
    val m = st.machines.find { it.id == run.machine } ?: st.machines.first()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(run.running) { while (run.running) { now = System.currentTimeMillis(); delay(250) } }
    val elapsed = (run.acc + if (run.running) now - run.startedAt else 0) / 1000
    val down = m.mode == "down"
    val shown = if (down) maxOf(0, run.goal - elapsed) else elapsed
    val reached = elapsed >= run.goal
    LaunchedEffect(reached, run.running) {
        if (reached && run.running && !run.rang) { buzz(ctx, pattern = longArrayOf(0, 300, 150, 300, 150, 500)); store.setRun(run.copy(rang = true)) }
    }
    fun set(r: CardioRun) = store.setRun(r)
    val started = run.acc > 0 || run.running

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Panel(Modifier.padding(16.dp), bg = C.surface, pad = 20.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                T("Cardio", 24.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                T("✕", 18.sp, C.muted, modifier = Modifier.clip(CircleShape).clickable(onClick = close).padding(8.dp))
            }
            T(d.format(FULL_DATE) + (plan?.let { " · recommended ${st.machines.find { m -> m.id == it.machine }?.name ?: ""} ${it.min} min" } ?: ""), 13.sp, C.muted)
            Spacer(Modifier.height(16.dp))
            Label("Machine")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                st.machines.forEach { mm -> Chip(mm.name + if (plan?.machine == mm.id) " ★" else "", mm.id == run.machine, { if (!started) set(run.copy(machine = mm.id)) }) }
            }
            Spacer(Modifier.height(14.dp))
            Label("Goal")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(5, 10, 15, 20, 30).forEach { mins -> Chip("$mins", run.goal == mins * 60, { set(run.copy(goal = mins * 60, rang = false)) }, color = C.sky) }
                T("min", 13.sp, C.muted)
            }
            Spacer(Modifier.height(22.dp))
            T(mmss(shown), 64.sp, if (reached) C.mint else C.text, FontWeight.Bold, Modifier.align(Alignment.CenterHorizontally))
            T(
                if (reached) "Goal reached" else if (down) "left of ${run.goal / 60} min" else "of ${run.goal / 60} min",
                14.sp, if (reached) C.mint else C.muted, modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Spacer(Modifier.height(10.dp))
            Bar(elapsed.toFloat() / run.goal, if (reached) C.mint else C.sky)
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn(
                    if (run.running) "Pause" else if (started) "Resume" else "Start",
                    {
                        val t = System.currentTimeMillis()
                        if (run.running) {
                            set(run.copy(running = false, acc = run.acc + t - run.startedAt))
                        } else {
                            set(run.copy(running = true, startedAt = t))
                            store.openDial("cardio")
                            close()
                        }
                    },
                    Modifier.weight(1f), primary = true, color = C.sky,
                )
                Btn(
                    "Save", {
                        store.saveCardio(date, m, run.goal, elapsed.toInt())
                        store.setRun(null); close()
                    }, Modifier.weight(1f), enabled = started,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (started) Btn("Discard", { store.setRun(null) }, Modifier.weight(1f), danger = true, small = true)
                Btn("Close", close, Modifier.weight(1f), small = true)
            }
            if (saved != null && !started) {
                Spacer(Modifier.height(12.dp))
                T("Saved: ${saved.name} ${mmss(saved.secs.toLong())} · ${saved.status}. Saving again replaces it.", 12.sp, C.muted)
            }
            Spacer(Modifier.height(4.dp).fillMaxWidth())
        }
    }
}
