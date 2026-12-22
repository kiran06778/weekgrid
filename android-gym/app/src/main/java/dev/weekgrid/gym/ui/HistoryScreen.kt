package dev.weekgrid.gym.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.weekgrid.gym.Store
import dev.weekgrid.gym.exKey
import dev.weekgrid.gym.exLogKey
import dev.weekgrid.gym.exercisesFor
import dev.weekgrid.gym.filled
import dev.weekgrid.gym.fmtKg
import dev.weekgrid.gym.kgNum
import dev.weekgrid.gym.mmss
import dev.weekgrid.gym.waterSummary
import dev.weekgrid.gym.workoutFor
import java.time.LocalDate

@Composable
fun HistoryScreen(store: Store, open: (LocalDate) -> Unit) {
    val st = store.state
    var filter by remember { mutableStateOf("") }
    val days = st.logs.filter { (_, l) ->
        l.gym.values.any { s -> s.any { it.filled() } } || l.cardio != null || l.water.isNotEmpty()
    }.keys.sortedDescending()
    var expanded by remember { mutableStateOf<String?>(null) }

    // Map exercise log keys (including renamed exercises via Exercise.id) back to current display names
    val keyToName = remember(st.workouts, st.logs) {
        buildMap<String, String> {
            st.logs.values.flatMap { it.extra }.forEach { ex ->
                put(exKey(ex.name), ex.name)
                put(exLogKey(ex), ex.name)
            }
            st.workouts.flatMap { it.exercises }.forEach { ex ->
                put(exKey(ex.name), ex.name)
                put(exLogKey(ex), ex.name)
            }
        }
    }

    // Personal bests: heaviest weight per exercise key
    val bests = st.logs.values
        .flatMap { l -> l.gym.entries.flatMap { (k, sets) -> sets.filter { it.filled() && kgNum(it.kg) > 0 }.map { k to kgNum(it.kg) } } }
        .groupBy({ it.first }, { it.second })
        .mapValues { it.value.max() }

    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            T("History", 34.sp, weight = FontWeight.Bold)
            T("${days.size} day${if (days.size == 1) "" else "s"} logged", 14.sp, C.muted)
            Spacer(Modifier.height(10.dp))
            Field(filter, { filter = it }, Modifier.fillMaxWidth(), "Search an exercise")
        }
        if (filter.isNotBlank()) {
            val q = filter.trim().lowercase()
            val hits = days.flatMap { d ->
                st.logs[d]!!.gym.filter { (k, s) ->
                    val display = (keyToName[k] ?: k).lowercase()
                    (k.contains(q) || display.contains(q)) && s.any { it.filled() }
                }.map { (k, s) -> Triple(d, k, s.filter { it.filled() }) }
            }
            items(hits) { (d, k, sets) ->
                val displayName = keyToName[k] ?: k.replaceFirstChar { it.uppercase() }
                Panel(pad = 14.dp) {
                    Row {
                        T(displayName, 15.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        T(LocalDate.parse(d).format(SHORT_DATE), 13.sp, C.muted)
                    }
                    T(sets.joinToString(", ") { "${fmtKg(it.kg)} × ${it.reps}" }, 13.sp, C.muted)
                    bests[k]?.let { b -> if (sets.any { kgNum(it.kg) == b }) T("Best: ${fmtKg(b)} kg", 12.sp, C.mint, FontWeight.SemiBold) }
                }
            }
            if (hits.isEmpty()) item { T("No sets found for that name.", 14.sp, C.muted) }
            return@LazyColumn
        }
        if (days.isEmpty()) item {
            Panel {
                T("Nothing logged yet", 18.sp, weight = FontWeight.Bold)
                T("Your workouts, cardio, and water logs show up here.", 14.sp, C.muted)
            }
        }
        items(days, key = { it }) { d ->
            val day = LocalDate.parse(d)
            val l = st.logs[d]!!
            val w = workoutFor(st, day)
            val setCount = l.gym.values.sumOf { s -> s.count { it.filled() } }
            val volume = l.gym.values.sumOf { s -> s.filter { it.filled() }.sumOf { kgNum(it.kg) * (it.reps.toIntOrNull() ?: 0) } }
            val ws = waterSummary(st, d)
            val title = when {
                setCount > 0 -> w?.name ?: "Extra workout"
                l.cardio != null -> w?.name ?: "Cardio only"
                else -> "Water log"
            }
            Panel(Modifier.clickable { expanded = if (expanded == d) null else d }, border = if (l.done) C.mint.copy(alpha = .35f) else C.rim, pad = 14.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T(title, 17.sp, weight = FontWeight.Bold)
                        T(day.format(FULL_DATE), 13.sp, C.muted)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        when {
                            setCount > 0 -> {
                                T("$setCount set${if (setCount == 1) "" else "s"}", 14.sp, weight = FontWeight.SemiBold)
                                duration(l.start, l.end)?.let { T(it, 12.sp, C.muted) }
                            }
                            l.cardio != null -> {
                                T(mmss(l.cardio.secs.toLong()), 14.sp, C.sky, FontWeight.SemiBold)
                            }
                            ws.total > 0 -> {
                                T("${ws.total} ml", 14.sp, C.water, FontWeight.SemiBold)
                            }
                        }
                    }
                }
                AnimatedVisibility(expanded == d) {
                    Column(Modifier.padding(top = 10.dp)) {
                        val shownKeys = HashSet<String>()
                        exercisesFor(st, day).forEach { ex ->
                            val k = exLogKey(ex)
                            val sets = l.gym[k]?.filter { it.filled() } ?: emptyList()
                            if (sets.isNotEmpty()) {
                                shownKeys.add(k)
                                T(ex.name + (l.mode[k]?.let { if (ex.heavy != null) " · $it" else "" } ?: ""), 14.sp, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                                T(sets.joinToString(", ") { "${fmtKg(it.kg)} × ${it.reps}" }, 13.sp, C.muted)
                            }
                        }
                        // Also show sets from exercises later removed or renamed out of the template
                        l.gym.forEach { (k, rawSets) ->
                            if (k !in shownKeys) {
                                val sets = rawSets.filter { it.filled() }
                                if (sets.isNotEmpty()) {
                                    val displayName = keyToName[k] ?: k.replaceFirstChar { it.uppercase() }
                                    val modeSuffix = l.mode[k]?.let { " · $it" } ?: ""
                                    T(displayName + modeSuffix, 14.sp, weight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
                                    T(sets.joinToString(", ") { "${fmtKg(it.kg)} × ${it.reps}" }, 13.sp, C.muted)
                                }
                            }
                        }
                        if (volume > 0) T("Volume: ${fmtKg(volume)} kg", 12.sp, C.muted, modifier = Modifier.padding(top = 8.dp))
                        l.cardio?.let { c -> T("Cardio: ${c.name} ${mmss(c.secs.toLong())} of ${c.goal / 60} min · ${c.status}", 13.sp, C.sky, modifier = Modifier.padding(top = 6.dp)) }
                        if (l.water.isNotEmpty()) {
                            T("Water: ${ws.total} ml (${ws.regular} regular · ${ws.gym} gym)", 13.sp, C.water, modifier = Modifier.padding(top = 6.dp))
                        }
                        Spacer(Modifier.height(10.dp))
                        Btn("Open this day", { open(day) }, small = true)
                    }
                }
            }
        }
    }
}
