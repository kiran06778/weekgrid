package dev.weekgrid.gym.ui

import android.Manifest
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.weekgrid.gym.CardioPlan
import dev.weekgrid.gym.DAYS
import dev.weekgrid.gym.DAY_NAMES
import dev.weekgrid.gym.Exercise
import dev.weekgrid.gym.MOTION_FULL
import dev.weekgrid.gym.MOTION_LEVELS
import dev.weekgrid.gym.MOTION_LITE
import dev.weekgrid.gym.REST_CHOICES
import dev.weekgrid.gym.Store
import dev.weekgrid.gym.Workout
import dev.weekgrid.gym.canPostNotifications
import dev.weekgrid.gym.exKey
import dev.weekgrid.gym.fmtHourAmPm
import dev.weekgrid.gym.fmtKg
import dev.weekgrid.gym.mmss
import dev.weekgrid.gym.normMotion
import dev.weekgrid.gym.postWaterReminderNow
import dev.weekgrid.gym.syncGymNotifications
import dev.weekgrid.gym.syncWaterReminder
import java.time.LocalDate

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(store: Store, edit: (String) -> Unit) {
    val st = store.state
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var confirmReset by remember { mutableStateOf(false) }
    var newItem by remember { mutableStateOf("") }
    var editWaterGoals by remember { mutableStateOf(false) }
    var notifGranted by remember { mutableStateOf(canPostNotifications(ctx)) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notifGranted = canPostNotifications(ctx)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifGranted = granted || canPostNotifications(ctx)
        if (notifGranted) {
            syncGymNotifications(ctx, store)
            syncWaterReminder(ctx, store.state.settings, forceReschedule = false)
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) runCatching {
            ctx.contentResolver.openOutputStream(uri)!!.use { it.write(store.export().toByteArray()) }
            Toast.makeText(ctx, "Backup saved", Toast.LENGTH_SHORT).show()
        }.onFailure { Toast.makeText(ctx, "Could not save the backup", Toast.LENGTH_SHORT).show() }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val ok = runCatching { ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() } }.getOrNull()?.let(store::import) == true
            Toast.makeText(ctx, if (ok) "Backup restored" else "That file isn't a WeekGrid Gym backup", Toast.LENGTH_SHORT).show()
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        T("Settings", 34.sp, weight = FontWeight.Bold)

        Panel {
            Label("3D scene & motion")
            val curMotion = normMotion(st.settings.motion)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MOTION_LEVELS.forEach { level ->
                    val label = when (level) {
                        MOTION_FULL -> "Full"
                        MOTION_LITE -> "Lite"
                        else -> "Off"
                    }
                    Chip(label, curMotion == level, { store.setMotion(level) }, color = C.mint)
                }
            }
            T(
                "Live 8-week 3D background grid, phone tilt, and glass glow. Pauses while logging sets.",
                12.sp,
                C.muted,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        Panel {
            Label("Rest between sets")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                REST_CHOICES.forEach { r -> Chip(mmss(r.toLong()), st.settings.rest == r, { store.update { it.copy(settings = it.settings.copy(rest = r)) } }, color = C.sky) }
            }
            T("Starting rest for each session. Picking a preset on the timer keeps it for that session.", 12.sp, C.muted, modifier = Modifier.padding(top = 8.dp))
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T("Timer sound", 14.sp, modifier = Modifier.weight(1f))
                Btn("Test", { playTimerBeep(ctx) }, small = true)
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = st.settings.sound,
                    onCheckedChange = { on -> store.update { it.copy(settings = it.settings.copy(sound = on)) } },
                    colors = SwitchDefaults.colors(checkedTrackColor = C.sky, checkedThumbColor = C.bg),
                )
            }
        }

        Panel {
            Label("Water intake goals")
            T(
                "Daily total ${st.settings.waterGoal} ml · Regular ${st.settings.waterRegularGoal} ml · Gym ${st.settings.waterGymGoal} ml",
                13.sp,
                C.muted,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            Btn("Edit goals", { editWaterGoals = true }, small = true, color = C.water)
        }

        Panel {
            Label("Notifications")
            if (Build.VERSION.SDK_INT >= 33 && !notifGranted) {
                Btn(
                    "Allow notifications",
                    { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                    Modifier.fillMaxWidth(),
                    primary = true,
                    color = C.water,
                )
                Spacer(Modifier.height(10.dp))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Water reminder", 14.sp, weight = FontWeight.SemiBold)
                    val windowLabel = "${fmtHourAmPm(st.settings.waterRemindStartHour)} – ${fmtHourAmPm(st.settings.waterRemindEndHour)}"
                    T("${st.settings.waterRemindMl} ml every ${st.settings.waterRemindHours}h · $windowLabel", 12.sp, C.muted)
                }
                Btn("Test", { postWaterReminderNow(ctx, st.settings, st) }, small = true)
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = st.settings.waterRemind,
                    onCheckedChange = { on -> store.setWaterReminder(enabled = on) },
                    colors = SwitchDefaults.colors(checkedTrackColor = C.water, checkedThumbColor = C.bg),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(250, 400, 500).forEach { ml ->
                    Chip("$ml ml", st.settings.waterRemindMl == ml, { store.setWaterReminder(ml = ml) }, color = C.water)
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 3).forEach { hrs ->
                    Chip("Every ${hrs}h", st.settings.waterRemindHours == hrs, { store.setWaterReminder(hours = hrs) }, color = C.sky)
                }
            }
            T(
                "Running workout sessions, warmup, rest, timed sets, and cardio also show live notifications.",
                12.sp,
                C.muted,
                modifier = Modifier.padding(top = 10.dp),
            )
        }

        Panel {
            Label("Weekly plan")
            DAYS.forEachIndexed { i, k ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    T(DAY_NAMES[i], 15.sp, modifier = Modifier.weight(1f))
                    Picker(
                        st.workouts.find { it.id == st.schedule[k] }?.name ?: "Rest",
                        listOf<Pair<String, String?>>("Rest" to null) + st.workouts.map { it.name to it.id },
                    ) { id -> store.update { s -> s.copy(schedule = if (id == null) s.schedule - k else s.schedule + (k to id)) } }
                }
            }
        }

        Panel {
            Label("Workouts")
            st.workouts.forEach { w ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable { edit(w.id) }.padding(vertical = 10.dp, horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T(w.name, 16.sp, weight = FontWeight.SemiBold)
                        T("${w.exercises.size} exercises · ${w.exercises.sumOf { it.sets }} sets", 12.sp, C.muted)
                    }
                    T("›", 22.sp, C.muted)
                }
            }
            Spacer(Modifier.height(6.dp))
            Btn("+ New workout", {
                val id = "w" + System.currentTimeMillis().toString(36)
                store.update { it.copy(workouts = it.workouts + Workout(id, "New workout")) }
                edit(id)
            }, small = true)
        }

        if (st.machines.isNotEmpty()) Panel {
            Label("Cardio plan")
            DAYS.forEachIndexed { i, k ->
                val plan = st.cardioPlan[k]
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    T(DAY_NAMES[i].take(3), 14.sp, modifier = Modifier.width(38.dp))
                    Picker(
                        st.machines.find { it.id == plan?.machine }?.name ?: "None",
                        listOf<Pair<String, String?>>("None" to null) + st.machines.map { it.name to it.id },
                        Modifier.weight(1f),
                    ) { id -> store.update { s -> s.copy(cardioPlan = if (id == null) s.cardioPlan - k else s.cardioPlan + (k to CardioPlan(id, plan?.min ?: 10))) } }
                    if (plan != null) {
                        Stepper(plan.min, 1, 180, compact = true) { m ->
                            store.update { s -> s.copy(cardioPlan = s.cardioPlan + (k to plan.copy(min = m))) }
                        }
                        T("m", 13.sp, C.muted)
                    }
                }
            }
        }

        Panel {
            Label("Packing list")
            T("Shown when you mark a workout done.", 12.sp, C.muted, modifier = Modifier.padding(bottom = 6.dp))
            st.settings.pack.forEachIndexed { i, item ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    T(item, 15.sp, modifier = Modifier.weight(1f))
                    T("✕", 15.sp, C.coral, modifier = Modifier.clip(CircleShape).clickable {
                        store.update { s -> s.copy(settings = s.settings.copy(pack = s.settings.pack.filterIndexed { j, _ -> j != i })) }
                    }.padding(8.dp))
                }
            }
            Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val add = {
                    if (newItem.isNotBlank()) store.update { s -> s.copy(settings = s.settings.copy(pack = s.settings.pack + newItem.trim())) }
                    newItem = ""
                }
                Field(newItem, { newItem = it }, Modifier.weight(1f), "Add an item", onDone = add)
                Btn("Add", add, small = true)
            }
        }

        Panel {
            Label("Custom weights")
            if (st.settings.kgCustom.isEmpty()) T("None yet. Add one from the weight list while logging.", 13.sp, C.muted)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                st.settings.kgCustom.sorted().forEach { k ->
                    Chip("${fmtKg(k)} kg  ✕", false, { store.update { s -> s.copy(settings = s.settings.copy(kgCustom = s.settings.kgCustom - k)) } })
                }
            }
        }

        Panel {
            Label("Backup")
            T("Everything stays on this phone. Save a backup file to keep your history safe.", 13.sp, C.muted, modifier = Modifier.padding(bottom = 10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Save backup", { exportLauncher.launch("weekgrid-gym-${LocalDate.now()}.json") }, Modifier.weight(1f), small = true)
                Btn("Restore", { importLauncher.launch(arrayOf("application/json", "*/*")) }, Modifier.weight(1f), small = true)
            }
            Spacer(Modifier.height(8.dp))
            Btn("Reset workouts to defaults", { confirmReset = true }, danger = true, small = true)
        }
        T("WeekGrid Gym 1.4", 12.sp, C.dim, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp))
    }

    if (confirmReset) Confirm("Reset workouts?", "Your workouts, cardio plan, and weekly plan go back to defaults. Logged sets are kept.", "Reset", { confirmReset = false }) {
        store.resetWorkouts(); confirmReset = false
    }
    if (editWaterGoals) WaterGoalsDialog(store) { editWaterGoals = false }
}

@Composable
fun Picker(current: String, options: List<Pair<String, String?>>, modifier: Modifier = Modifier, onPick: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(
            Modifier.clip(RoundedCornerShape(10.dp)).background(C.raise2).clickable { open = true }.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = current,
                fontSize = 14.sp,
                color = if (current == "Rest" || current == "None") C.muted else C.text,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            T("  ▾", 12.sp, C.muted)
        }
        DropdownMenu(open, { open = false }, Modifier.background(C.raise2)) {
            options.forEach { (name, id) -> DropdownMenuItem(text = { Text(name, color = C.text) }, onClick = { onPick(id); open = false }) }
        }
    }
}

@Composable
fun Stepper(value: Int, min: Int, max: Int, compact: Boolean = false, onChange: (Int) -> Unit) {
    val hPad = if (compact) 7.dp else 10.dp
    Row(verticalAlignment = Alignment.CenterVertically) {
        T("−", 18.sp, C.muted, FontWeight.Bold, Modifier.clip(CircleShape).clickable { onChange((value - 1).coerceAtLeast(min)) }.padding(horizontal = hPad, vertical = 4.dp))
        T("$value", 15.sp, weight = FontWeight.Bold)
        T("+", 18.sp, C.muted, FontWeight.Bold, Modifier.clip(CircleShape).clickable { onChange((value + 1).coerceAtMost(max)) }.padding(horizontal = hPad, vertical = 4.dp))
    }
}

@Composable
fun Confirm(title: String, body: String, action: String, dismiss: () -> Unit, ok: () -> Unit) = AlertDialog(
    onDismissRequest = dismiss, containerColor = C.surface,
    title = { Text(title, color = C.text) }, text = { Text(body, color = C.muted) },
    confirmButton = { TextButton(ok) { Text(action, color = C.coral) } },
    dismissButton = { TextButton(dismiss) { Text("Cancel", color = C.text) } },
)

@Composable
fun WorkoutEditor(store: Store, id: String, back: () -> Unit) {
    val w = store.state.workouts.find { it.id == id }
    if (w == null) {
        LaunchedEffect(Unit) { back() }
        return
    }
    var confirmDelete by remember { mutableStateOf(false) }
    fun save(f: (Workout) -> Workout) = store.update { s -> s.copy(workouts = s.workouts.map { if (it.id == id) f(it) else it }) }
    fun saveEx(i: Int, f: (Exercise) -> Exercise) = save { wk -> wk.copy(exercises = wk.exercises.mapIndexed { j, e -> if (j == i) f(e) else e }) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("‹", 30.sp, modifier = Modifier.clip(CircleShape).clickable(onClick = back).padding(horizontal = 10.dp))
            T("Edit workout", 22.sp, weight = FontWeight.Bold)
        }
        Field(w.name, { n -> save { it.copy(name = n) } }, Modifier.fillMaxWidth(), "Workout name", size = 18.sp)
        T("Changes apply to every day that uses this workout. Logged sets stay linked even when you rename an exercise.", 12.sp, C.muted)
        w.exercises.forEachIndexed { i, ex ->
            Panel(pad = 12.dp) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Field(
                        ex.name,
                        { n -> saveEx(i) { cur -> cur.copy(id = cur.id.ifBlank { exKey(cur.name) }, name = n) } },
                        Modifier.weight(1f),
                        "Exercise name",
                    )
                    T("↑", 18.sp, if (i > 0) C.text else C.dim, modifier = Modifier.clip(CircleShape).clickable(enabled = i > 0) {
                        save { wk -> wk.copy(exercises = wk.exercises.toMutableList().apply { add(i - 1, removeAt(i)) }) }
                    }.padding(8.dp))
                    T("↓", 18.sp, if (i < w.exercises.lastIndex) C.text else C.dim, modifier = Modifier.clip(CircleShape).clickable(enabled = i < w.exercises.lastIndex) {
                        save { wk -> wk.copy(exercises = wk.exercises.toMutableList().apply { add(i + 1, removeAt(i)) }) }
                    }.padding(8.dp))
                    T("✕", 16.sp, C.coral, modifier = Modifier.clip(CircleShape).clickable {
                        save { wk -> wk.copy(exercises = wk.exercises.filterIndexed { j, _ -> j != i }) }
                    }.padding(8.dp))
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                    Column { Label("Sets"); Stepper(ex.sets, 1, 20) { n -> saveEx(i) { it.copy(sets = n) } } }
                    Column(Modifier.weight(1f)) { Label("Reps"); Field(ex.reps, { r -> saveEx(i) { it.copy(reps = r) } }, Modifier.fillMaxWidth(), "8-10") }
                    Column(Modifier.weight(1f)) { Label("Heavy"); Field(ex.heavy ?: "", { r -> saveEx(i) { it.copy(heavy = r.ifBlank { null }) } }, Modifier.fillMaxWidth(), "optional") }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("Form first (light weight, small steps)", 13.sp, C.muted, modifier = Modifier.weight(1f))
                    Switch(ex.form, { f -> saveEx(i) { it.copy(form = f) } }, colors = SwitchDefaults.colors(checkedTrackColor = C.sky, checkedThumbColor = C.bg))
                }
                Field(ex.cue ?: "", { c -> saveEx(i) { it.copy(cue = c.ifBlank { null }) } }, Modifier.fillMaxWidth(), "Form cue (optional)", size = 13.sp, singleLine = false)
            }
        }
        Btn("+ Add exercise", {
            val exId = "ex_" + System.currentTimeMillis().toString(36)
            save { it.copy(exercises = it.exercises + Exercise("New exercise", id = exId)) }
        }, Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))
        Btn("Delete this workout", { confirmDelete = true }, danger = true, small = true)
        Spacer(Modifier.height(20.dp))
    }
    if (confirmDelete) Confirm("Delete ${w.name}?", "Days planned with it become rest days. Logged sets are kept.", "Delete", { confirmDelete = false }) {
        store.update { s -> s.copy(workouts = s.workouts.filter { it.id != id }, schedule = s.schedule.filterValues { it != id }) }
        confirmDelete = false
        back()
    }
}
