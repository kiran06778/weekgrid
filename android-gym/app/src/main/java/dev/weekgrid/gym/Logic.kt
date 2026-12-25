package dev.weekgrid.gym

import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

// Pure gym logic: state in, results out. Mirrors the WeekGrid website's gym.js.

const val KG_STEP = 2.5
const val KG_MAX = 50.0
const val WARMUP_SECS = 300
const val REST_OVERRIDE = "__rest__"
const val WATER_REGULAR = "regular"
const val WATER_GYM = "gym"
const val MOTION_FULL = "full"
const val MOTION_LITE = "lite"
const val MOTION_OFF = "off"
val MOTION_LEVELS = listOf(MOTION_FULL, MOTION_LITE, MOTION_OFF)
const val SCENE_COLS = 7
const val SCENE_ROWS = 8
const val SCENE_GAP = 1.25f
val WATER_PRESETS = listOf(150, 200, 250, 400, 500)
val REST_CHOICES = listOf(60, 90, 120)
val DAYS = listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun")
val DAY_NAMES = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

fun exKey(name: String) = name.trim().lowercase().replace(Regex("\\s+"), " ")
fun exLogKey(ex: Exercise): String = ex.id.takeIf { it.isNotBlank() }?.let(::exKey) ?: exKey(ex.name)
fun dayKey(d: LocalDate) = DAYS[d.dayOfWeek.value - 1]
fun iso(d: LocalDate) = d.toString()

data class Reps(val target: Int?, val unit: String) // unit: reps | s

fun parseReps(s: String?): Reps {
    val nums = Regex("\\d+(\\.\\d+)?").findAll(s ?: "").map { it.value.toDouble() }.toList()
    val timed = Regex("sec|(?:\\d|\\s)s\\b|\\bs\\b", RegexOption.IGNORE_CASE).containsMatchIn(s ?: "")
    return Reps(nums.lastOrNull()?.roundToInt(), if (timed) "s" else "reps")
}

fun SetLog.filled() = reps.isNotBlank()
fun planned(ex: Exercise) = ex.sets.coerceAtLeast(1)
fun kgNum(s: String) = s.toDoubleOrNull() ?: 0.0
fun fmtKg(v: Double): String = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString().trimEnd('0').trimEnd('.')
fun fmtKg(s: String): String = if (s.isBlank()) "–" else "${fmtKg(kgNum(s))} kg"
fun mmss(s: Long): String = "%d:%02d".format(s / 60, s % 60)
fun hms(s: Long): String = if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60) else mmss(s.coerceAtLeast(0))

// ---- Heavy vs form ----
fun hasModes(ex: Exercise) = !ex.heavy.isNullOrBlank()
fun repsFor(ex: Exercise, mode: String) = if (mode == "heavy" && hasModes(ex)) ex.heavy!! else ex.reps
fun stepFor(ex: Exercise) = ex.step ?: if (ex.form) 1.0 else KG_STEP
private fun modeOn(st: AppState, d: String, key: String) = st.logs[d]?.mode?.get(key) ?: "heavy"

/** The mode for this exercise on this day: what was picked, else what was used last time, else heavy. */
fun modeOf(st: AppState, date: String, ex: Exercise): String {
    if (!hasModes(ex)) return if (ex.form) "form" else "normal"
    val key = exLogKey(ex)
    st.logs[date]?.mode?.get(key)?.let { return it }
    val prev = st.logs.keys.filter { it < date && st.logs[it]?.mode?.containsKey(key) == true }.maxOrNull()
    return prev?.let { st.logs[it]!!.mode[key] } ?: "heavy"
}

data class Last(val date: String, val sets: List<SetLog>)

fun lastSession(st: AppState, key: String, before: String, mode: String? = null): Last? {
    val d = st.logs.keys.filter { day ->
        day < before && (st.logs[day]?.gym?.get(key) ?: emptyList()).any { it.filled() } &&
            (mode == null || modeOn(st, day, key) == mode)
    }.maxOrNull() ?: return null
    return Last(d, st.logs[d]!!.gym[key]!!.filter { it.filled() })
}

fun suggestion(ex: Exercise, last: Last?, mode: String): String? {
    if (last == null) return null
    val (target, unit) = parseReps(repsFor(ex, mode))
    val top = last.sets.maxOfOrNull { kgNum(it.kg) } ?: 0.0
    val hit = target != null && last.sets.size >= ex.sets && last.sets.all { (it.reps.toIntOrNull() ?: 0) >= target }
    val next = fmtKg(((top + stepFor(ex)) * 100).roundToInt() / 100.0)
    val topS = fmtKg(top)
    if (unit == "s") return if (hit) "Hold ${target!! + 5} s this time" else "Aim for $target s on every set"
    if (top == 0.0) return if (hit) "You hit every set. Add weight or reps" else "Aim for $target reps on every set"
    return when (mode) {
        "form" -> if (hit) "Try $next kg, same slow form" else "Stay at $topS kg. Full range and a slow lowering beat more weight"
        "heavy" -> if (hit) "Try $next kg" else "Stay at $topS kg until you get $target on every set"
        else -> if (hit) "Try $next kg" else "Stay at $topS kg until you hit $target on every set"
    }
}

/** The weight a "Try X kg" tip suggests, if any. */
fun suggestedKg(tip: String?): Double? = tip?.let { Regex("^Try ([\\d.]+) kg").find(it)?.groupValues?.get(1)?.toDoubleOrNull() }

// ---- Day context ----
fun scheduledWorkoutFor(st: AppState, date: LocalDate): Workout? {
    val id = st.schedule[dayKey(date)] ?: return null
    return st.workouts.find { it.id == id }
}

fun workoutFor(st: AppState, date: LocalDate): Workout? {
    val picked = st.logs[iso(date)]?.workoutId
    if (picked == REST_OVERRIDE) return null
    if (picked != null) return st.workouts.find { it.id == picked }
    return scheduledWorkoutFor(st, date)
}

fun isWorkoutOverridden(st: AppState, date: LocalDate): Boolean =
    workoutFor(st, date)?.id != scheduledWorkoutFor(st, date)?.id

fun withDayWorkout(st: AppState, date: LocalDate, workoutId: String?): AppState {
    val dStr = iso(date)
    val scheduledId = scheduledWorkoutFor(st, date)?.id
    val validTargetId = workoutId?.takeIf { id -> id != REST_OVERRIDE && st.workouts.any { it.id == id } }
    val storedId = when {
        validTargetId == null -> if (scheduledId != null) REST_OVERRIDE else null
        validTargetId == scheduledId -> null
        else -> validTargetId
    }
    val cur = st.logs[dStr]
    if (cur == null && storedId == null) return st
    val nextLog = (cur ?: DayLog()).copy(workoutId = storedId)
    return st.copy(logs = st.logs + (dStr to nextLog))
}

/** Swaps the active workout (or Rest day) between two calendar dates without altering the repeating weekly schedule. */
fun swapDayWorkouts(st: AppState, dateA: LocalDate, dateB: LocalDate): AppState {
    if (dateA == dateB) return st
    val wA = workoutFor(st, dateA)?.id
    val wB = workoutFor(st, dateB)?.id
    return withDayWorkout(withDayWorkout(st, dateA, wB), dateB, wA)
}

fun exercisesFor(st: AppState, date: LocalDate): List<Exercise> =
    (workoutFor(st, date)?.exercises ?: emptyList()) + (st.logs[iso(date)]?.extra ?: emptyList())

fun setsFor(st: AppState, date: String, key: String, n: Int): List<SetLog> {
    val arr = st.logs[date]?.gym?.get(key) ?: emptyList()
    return List(maxOf(n, arr.size)) { arr.getOrElse(it) { SetLog() } }
}

data class Progress(val done: Int, val total: Int)

fun progress(st: AppState, date: LocalDate): Progress {
    var done = 0; var total = 0
    for (ex in exercisesFor(st, date)) {
        val n = planned(ex)
        total += n
        done += minOf(n, setsFor(st, iso(date), exLogKey(ex), n).count { it.filled() })
    }
    return Progress(done, total)
}

data class ActiveEx(val name: String, val sub: String, val next: Boolean, val key: String?)

private data class OpenSet(val ex: Exercise, val key: String, val j: Int, val total: Int)

/** Which exercise the rest dial should show: same exercise if sets remain, else the next unfinished one. */
fun activeExercise(st: AppState, date: String, exs: List<Exercise>, justKey: String? = null, fallbackKey: String? = null): ActiveEx {
    if (exs.isEmpty()) return ActiveEx("Rest", "", false, null)
    fun openSetOf(ex: Exercise): OpenSet? {
        val k = exLogKey(ex)
        val sets = setsFor(st, date, k, planned(ex))
        val j = sets.indexOfFirst { !it.filled() }
        return if (j == -1) null else OpenSet(ex, k, j, sets.size)
    }
    val focus = justKey ?: fallbackKey
    val idx = if (focus != null) exs.indexOfFirst { exLogKey(it) == focus || exKey(it.name) == focus } else -1
    if (idx >= 0) {
        openSetOf(exs[idx])?.let { return ActiveEx(it.ex.name, "Set ${it.j + 1} of ${it.total}", false, it.key) }
        for (ex in exs.drop(idx + 1) + exs.take(idx)) {
            openSetOf(ex)?.let { return ActiveEx(it.ex.name, "Up next · Set ${it.j + 1} of ${it.total}", true, it.key) }
        }
        return ActiveEx(exs[idx].name, "All sets logged", false, exLogKey(exs[idx]))
    }
    for (ex in exs) {
        openSetOf(ex)?.let { return ActiveEx(it.ex.name, "Set ${it.j + 1} of ${it.total}", false, it.key) }
    }
    return ActiveEx(exs.first().name, "All sets logged", false, exLogKey(exs.first()))
}

// ---- Quick pick ----
val KG_PRESETS: List<Double> = (1..(KG_MAX / KG_STEP).toInt()).map { it * KG_STEP }

/** Rep buttons: 1-10, 1-15 when the target is past 10, 1-20 past 15. */
fun repButtons(target: Int?): List<Int> = (1..when {
    target == null || target <= 10 -> 10
    target <= 15 -> 15
    else -> 20
}).toList()

/** Second buttons for timed holds, in 5 s steps, a bit past the target. */
fun secButtons(target: Int?): List<Int> = (10..maxOf(60, (target ?: 30) + 20) step 5).toList()

fun kgList(st: AppState): List<Double> = (KG_PRESETS + st.settings.kgCustom.filter { it > 0 }).distinct().sorted()

fun cleanKg(v: String): Double? {
    val n = v.replace(',', '.').toDoubleOrNull() ?: return null
    if (n <= 0 || n > 500) return null
    return (n * 100).roundToInt() / 100.0
}

// ---- Cardio ----
fun cardioStatus(secs: Int, goal: Int) = when {
    secs >= goal - 1 -> "done"
    secs >= goal / 2 -> "partial"
    else -> "missed"
}

fun restFor(st: AppState, date: String): Int = st.logs[date]?.rest ?: st.settings.rest

// ---- Water intake ----
data class WaterSummary(val regular: Int, val gym: Int, val total: Int)

fun sessionStarted(st: AppState, date: String): Boolean = st.logs[date]?.start != null

fun waterSummary(st: AppState, date: String): WaterSummary {
    var regular = 0
    var gym = 0
    for (entry in st.logs[date]?.water ?: emptyList()) {
        if (entry.type == WATER_GYM) gym += entry.ml else regular += entry.ml
    }
    return WaterSummary(regular = regular, gym = gym, total = regular + gym)
}

fun waterProgress(ml: Int, goal: Int): Float =
    if (goal <= 0) 0f else (ml.toFloat() / goal).coerceIn(0f, 1f)

fun cleanMl(v: String): Int? = v.trim().toIntOrNull()?.takeIf { it in 1..10000 }
fun cleanWaterGoal(v: String): Int? = v.trim().toIntOrNull()?.takeIf { it in 100..20000 }

fun fmtHourAmPm(hour: Int): String {
    val h = hour.mod(24)
    return when {
        h == 0 -> "12 AM"
        h < 12 -> "$h AM"
        h == 12 -> "12 PM"
        else -> "${h - 12} PM"
    }
}

fun nextWaterReminderAt(
    now: LocalDateTime,
    intervalHours: Int = 2,
    startHour: Int = 7,
    endHour: Int = 22,
): LocalDateTime {
    val step = intervalHours.coerceIn(1, 12)
    val start = startHour.coerceIn(0, 23)
    val end = endHour.coerceIn(start, 23)
    val todayStart = now.toLocalDate().atTime(start, 0)
    if (now < todayStart) return todayStart
    val next = now.plusHours(step.toLong()).withSecond(0).withNano(0)
    val nextStart = next.toLocalDate().atTime(start, 0)
    val nextEnd = next.toLocalDate().atTime(end, 0)
    return when {
        next < nextStart -> nextStart
        next > nextEnd -> next.toLocalDate().plusDays(1).atTime(start, 0)
        else -> next
    }
}

// ---- 3D 8-week scene & motion ----
fun normMotion(raw: String?): String = when (raw?.trim()?.lowercase()) {
    MOTION_LITE -> MOTION_LITE
    MOTION_OFF -> MOTION_OFF
    else -> MOTION_FULL
}

data class SceneCell(val date: String, val col: Int, val row: Int, val score: Float)
data class Pt3(val x: Float, val y: Float, val z: Float)

private fun DayLog.hasActivity(): Boolean =
    done || start != null || cardio != null || water.isNotEmpty() || gym.values.any { sets -> sets.any { it.filled() } }

fun firstLoggedDate(st: AppState): String? =
    st.logs.entries.filter { it.value.hasActivity() }.minOfOrNull { it.key }

fun daySceneScore(st: AppState, date: LocalDate, today: LocalDate): Float {
    if (date.isAfter(today)) return -1f
    val first = firstLoggedDate(st) ?: return -1f
    val dStr = iso(date)
    if (dStr < first) return -1f

    val log = st.logs[dStr]
    val pillars = mutableListOf<Float>()

    val p = progress(st, date)
    if (p.total > 0 || log?.done == true) {
        val wScore = when {
            log?.done == true -> 1f
            p.total > 0 -> (p.done.toFloat() / p.total).coerceIn(0f, 1f)
            else -> 0f
        }
        pillars.add(wScore)
    }

    val cLog = log?.cardio
    val cPlan = st.cardioPlan[dayKey(date)]
    if (cLog != null) {
        val cScore = when (cLog.status) {
            "done" -> 1f
            "partial" -> 0.5f
            else -> if (cLog.goal > 0) (cLog.secs.toFloat() / cLog.goal).coerceIn(0f, 1f) else 0f
        }
        pillars.add(cScore)
    } else if (cPlan != null && date.isBefore(today)) {
        pillars.add(0f)
    }

    val ws = waterSummary(st, dStr)
    if (ws.total > 0) {
        pillars.add(waterProgress(ws.total, st.settings.waterGoal))
    }

    return if (pillars.isEmpty()) -1f else (pillars.sum() / pillars.size).coerceIn(0f, 1f)
}

fun buildSceneCells(st: AppState, today: LocalDate): List<SceneCell> {
    val curMonday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val out = ArrayList<SceneCell>(SCENE_ROWS * SCENE_COLS)
    for (r in 0 until SCENE_ROWS) {
        val wk = curMonday.minusWeeks((SCENE_ROWS - 1 - r).toLong())
        for (c in 0 until SCENE_COLS) {
            val d = wk.plusDays(c.toLong())
            out.add(SceneCell(iso(d), c, r, daySceneScore(st, d, today)))
        }
    }
    return out
}

fun projectScenePoint(
    x: Float,
    y: Float,
    z: Float,
    width: Float,
    height: Float,
    yaw: Float,
    pitch: Float,
): Pt3 {
    val cx = x - (SCENE_COLS - 1) * SCENE_GAP / 2f
    val cz = z - (SCENE_ROWS - 1) * SCENE_GAP / 2f
    val cy = cos(yaw)
    val sy = sin(yaw)
    val cp = cos(pitch)
    val sp = sin(pitch)
    val x1 = cx * cy - cz * sy
    val z1 = cx * sy + cz * cy
    val y1 = y * cp - z1 * sp
    val z2 = y * sp + z1 * cp
    val denom = (9f + z2).coerceAtLeast(0.5f)
    val f = 9f / denom
    val scale = min(width * 0.075f, height * 0.06f)
    val ox = width * 0.5f
    val oy = height * 0.58f
    return Pt3(ox + x1 * scale * f, oy - y1 * scale * f, z2)
}
