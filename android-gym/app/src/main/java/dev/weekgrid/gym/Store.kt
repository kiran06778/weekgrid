package dev.weekgrid.gym

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDate

val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }

@Serializable
private data class Seed(val workouts: List<Workout>, val schedule: Map<String, String> = emptyMap(), val cardio: SeedCardio? = null)

@Serializable
private data class SeedCardio(val machines: List<Machine> = emptyList(), val plan: Map<String, CardioPlan> = emptyMap())

@Serializable
private data class Saved(
    val state: AppState,
    val cardioRun: CardioRun? = null,
    val restEnd: Long = 0,
    val restLen: Int = 0,
    val restLabel: String = "",
    val restSub: String = "",
    val holdRun: HoldRun? = null,
    val restDate: String = "",
    val warmEnd: Long = 0,
    val warmLen: Int = WARMUP_SECS,
)

/** All app state lives here. Every change is saved to a file on the phone shortly after, or immediately on flush(). */
class Store(private val ctx: Context) {
    var state by mutableStateOf(AppState())
        private set
    var cardioRun by mutableStateOf<CardioRun?>(null)
        private set
    var restEnd by mutableStateOf(0L)     // epoch ms when the rest timer finishes; 0 = off
        private set
    var restLen by mutableStateOf(0)
        private set
    var restLabel by mutableStateOf("")
        private set
    var restSub by mutableStateOf("")
        private set
    var restDate by mutableStateOf("")
        private set

    // Warmup timer (5 min on explicit Start session, persisted across background process kills)
    var warmEnd by mutableStateOf(0L)
        private set
    var warmLen by mutableStateOf(WARMUP_SECS)
        private set

    // Timed exercise set (Plank, Farmer's carry, etc.)
    var holdRun by mutableStateOf<HoldRun?>(null)
        private set

    // Full-screen circular dial state: "warm" | "hold" | "rest" | "session" | "cardio"
    var dialKind by mutableStateOf("")
        private set
    var dialOpen by mutableStateOf(false)
        private set

    private val file = File(ctx.filesDir, "weekgrid-gym.json")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pending: Job? = null

    init {
        val saved = runCatching { json.decodeFromString<Saved>(file.readText()) }.getOrNull()
        val now = System.currentTimeMillis()
        if (saved != null) {
            state = saved.state
            cardioRun = saved.cardioRun
            restEnd = saved.restEnd
            restLen = saved.restLen
            restLabel = saved.restLabel
            restSub = saved.restSub
            restDate = saved.restDate
            holdRun = saved.holdRun
            warmEnd = saved.warmEnd
            warmLen = saved.warmLen.takeIf { it > 0 } ?: WARMUP_SECS
            val active = activeDialKind(now)
            if (active.isNotEmpty() && (holdRun != null || warmEnd > now || restEnd > now || cardioRun?.running == true)) {
                dialKind = active
                dialOpen = true
            }
        } else {
            state = seedState()
        }
        syncGymNotifications(ctx, this)
        syncWaterReminder(ctx, state.settings, forceReschedule = false)
    }

    fun seedState(): AppState {
        val seed = runCatching { json.decodeFromString<Seed>(ctx.assets.open("seed.json").bufferedReader().readText()) }.getOrNull()
            ?: return AppState()
        return AppState(workouts = seed.workouts, schedule = seed.schedule, machines = seed.cardio?.machines ?: emptyList(), cardioPlan = seed.cardio?.plan ?: emptyMap())
    }

    private fun currentSnapshot(): Saved = Saved(
        state = state,
        cardioRun = cardioRun,
        restEnd = restEnd,
        restLen = restLen,
        restLabel = restLabel,
        restSub = restSub,
        holdRun = holdRun,
        restDate = restDate,
        warmEnd = warmEnd,
        warmLen = warmLen,
    )

    private fun writeSnapshot(snap: Saved) {
        runCatching {
            val encoded = json.encodeToString(Saved.serializer(), snap)
            val tmp = File(file.path + ".tmp")
            tmp.writeText(encoded)
            if (!tmp.renameTo(file)) {
                file.writeText(encoded)
                tmp.delete()
            }
        }
    }

    private fun persist() {
        pending?.cancel()
        val snap = currentSnapshot()
        pending = scope.launch {
            delay(250)
            writeSnapshot(snap)
        }
    }

    /** Immediately writes any pending debounced state to disk (called on pause/stop & broadcast actions). */
    fun flush() {
        if (pending?.isActive == true) {
            pending?.cancel()
            pending = null
            writeSnapshot(currentSnapshot())
        }
    }

    fun update(f: (AppState) -> AppState) { state = f(state); persist() }

    fun setRun(r: CardioRun?) {
        cardioRun = r
        if (r == null && dialKind == "cardio") dialOpen = false
        persist()
        syncGymNotifications(ctx, this)
    }

    // ---- Dial helpers ----
    fun activeDialKind(now: Long = System.currentTimeMillis()): String = when {
        holdRun != null -> "hold"
        warmEnd > now -> "warm"
        restEnd > now -> "rest"
        cardioRun != null && (cardioRun!!.running || cardioRun!!.acc > 0) -> "cardio"
        else -> ""
    }

    fun openDial(kind: String = activeDialKind()) {
        if (kind.isEmpty()) return
        dialKind = kind
        dialOpen = true
    }

    fun hideDial() { dialOpen = false }
    fun openSessionDial() { dialKind = "session"; dialOpen = true }

    // ---- Day log helpers ----
    private fun AppState.withLog(date: String, f: (DayLog) -> DayLog) = copy(logs = logs + (date to f(logs[date] ?: DayLog())))

    fun writeSet(
        date: String,
        key: String,
        j: Int,
        kg: String? = null,
        reps: String? = null,
        now: Long = System.currentTimeMillis(),
        sync: Boolean = true,
    ) {
        update { st ->
            st.withLog(date) { log ->
                val arr = (log.gym[key] ?: emptyList()).toMutableList()
                while (arr.size <= j) arr.add(SetLog())
                var s = arr[j]
                if (kg != null) s = s.copy(kg = kg)
                if (reps != null) s = s.copy(reps = reps, at = if (reps.isBlank()) 0 else if (s.at == 0L) now else s.at)
                arr[j] = s
                log.copy(gym = log.gym + (key to arr), start = log.start ?: if (reps?.isNotBlank() == true) now else null)
            }
        }
        if (sync) syncGymNotifications(ctx, this)
    }

    fun clearSet(date: String, key: String, j: Int) = update { st ->
        st.withLog(date) { log ->
            val arr = (log.gym[key] ?: emptyList()).toMutableList()
            if (j < arr.size) arr[j] = SetLog()
            log.copy(gym = log.gym + (key to arr))
        }
    }

    fun deleteSet(date: String, key: String, j: Int) = update { st ->
        st.withLog(date) { log ->
            val arr = (log.gym[key] ?: emptyList()).toMutableList()
            if (j < arr.size) arr.removeAt(j)
            log.copy(gym = log.gym + (key to arr))
        }
    }

    fun addSet(date: String, key: String, n: Int) = update { st ->
        st.withLog(date) { log ->
            val arr = (log.gym[key] ?: emptyList()).toMutableList()
            while (arr.size < n + 1) arr.add(SetLog())
            log.copy(gym = log.gym + (key to arr))
        }
    }

    fun setMode(date: String, key: String, mode: String) = update { st -> st.withLog(date) { it.copy(mode = it.mode + (key to mode)) } }

    fun addExtra(date: String, ex: Exercise) = update { st -> st.withLog(date) { it.copy(extra = it.extra + ex) } }

    fun removeExtra(date: String, key: String) = update { st ->
        st.withLog(date) { log ->
            log.copy(
                extra = log.extra.filter { exLogKey(it) != key && exKey(it.name) != key },
                gym = log.gym - key,
            )
        }
    }

    fun pickWorkout(date: String, id: String?) {
        val parsed = runCatching { LocalDate.parse(date) }.getOrNull() ?: return
        update { st -> withDayWorkout(st, parsed, id) }
        syncGymNotifications(ctx, this)
    }

    fun swapWorkouts(dateA: LocalDate, dateB: LocalDate) {
        if (dateA == dateB) return
        update { st -> swapDayWorkouts(st, dateA, dateB) }
        syncGymNotifications(ctx, this)
    }

    fun finish(date: String) {
        update { st -> st.withLog(date) { it.copy(done = true, end = it.end ?: System.currentTimeMillis()) } }
        syncGymNotifications(ctx, this)
    }
    fun reopen(date: String) {
        update { st -> st.withLog(date) { it.copy(done = false, end = null) } }
        syncGymNotifications(ctx, this)
    }
    fun endSessionClock(date: String) {
        update { st -> st.withLog(date) { it.copy(end = System.currentTimeMillis()) } }
        syncGymNotifications(ctx, this)
    }
    fun resumeSessionClock(date: String) {
        update { st -> st.withLog(date) { it.copy(end = null) } }
        syncGymNotifications(ctx, this)
    }

    fun addCustomKg(v: Double) = update { st ->
        if (v in KG_PRESETS || v in st.settings.kgCustom) st else st.copy(settings = st.settings.copy(kgCustom = st.settings.kgCustom + v))
    }

    fun saveCardio(date: String, machine: Machine, goal: Int, secs: Int) = update { st ->
        st.withLog(date) { it.copy(cardio = CardioLog(machine.id, machine.name, goal, secs, cardioStatus(secs, goal))) }
    }

    // ---- Session start + 5-min warmup ----
    fun startSessionWithWarmup(date: String, now: Long = System.currentTimeMillis()) {
        update { st -> st.withLog(date) { it.copy(start = it.start ?: now, end = null) } }
        warmLen = WARMUP_SECS
        warmEnd = now + WARMUP_SECS * 1000L
        dialKind = "warm"
        dialOpen = true
        persist()
        syncGymNotifications(ctx, this)
    }

    fun addWarmup(secs: Int) {
        val now = System.currentTimeMillis()
        if (warmEnd > now) {
            warmEnd += secs * 1000L
            warmLen = maxOf(warmLen, ((warmEnd - now + 999) / 1000).toInt())
        } else {
            warmLen = WARMUP_SECS + secs
            warmEnd = now + warmLen * 1000L
        }
        dialKind = "warm"
        dialOpen = true
        persist()
        syncGymNotifications(ctx, this)
    }

    fun stopWarmup(sync: Boolean = true) {
        warmEnd = 0L
        if (dialKind == "warm") dialOpen = false
        persist()
        if (sync) syncGymNotifications(ctx, this)
    }

    // ---- Timed exercise set ----
    fun startHold(
        date: String,
        key: String,
        j: Int,
        name: String,
        sub: String,
        secs: Int,
        kg: String = "",
        now: Long = System.currentTimeMillis(),
    ) {
        val dur = secs.coerceAtLeast(5)
        stopRest(sync = false)
        stopWarmup(sync = false)
        holdRun = HoldRun(
            date = date, key = key, j = j, name = name, sub = sub, kg = kg,
            total = dur, end = now + dur * 1000L, leftMs = dur * 1000L, running = true,
        )
        dialKind = "hold"
        dialOpen = true
        persist()
        syncGymNotifications(ctx, this)
    }

    fun toggleHold(now: Long = System.currentTimeMillis()) {
        val h = holdRun ?: return
        holdRun = if (h.running) {
            h.copy(running = false, leftMs = (h.end - now).coerceAtLeast(0L))
        } else {
            h.copy(running = true, end = now + h.leftMs)
        }
        persist()
        syncGymNotifications(ctx, this)
    }

    fun cancelHold() {
        holdRun = null
        if (dialKind == "hold") dialOpen = false
        persist()
        syncGymNotifications(ctx, this)
    }

    fun finishHold(secsOverride: Int? = null, now: Long = System.currentTimeMillis()): ActiveEx? {
        val h = holdRun ?: return null
        val leftMs = if (h.running) (h.end - now).coerceAtLeast(0L) else h.leftMs
        val elapsedSecs = h.total - ((leftMs + 999) / 1000).toInt()
        val doneSecs = (secsOverride ?: if (elapsedSecs > 0) elapsedSecs else h.total).coerceAtLeast(1)
        holdRun = null
        writeSet(h.date, h.key, h.j, kg = h.kg.ifBlank { null }, reps = doneSecs.toString(), now = now, sync = false)
        val exs = exercisesFor(state, LocalDate.parse(h.date))
        val nxt = activeExercise(state, h.date, exs, h.key)
        startRest(restFor(state, h.date), nxt.name, nxt.sub, date = h.date, now = now)
        return nxt
    }

    // ---- Rest timer ----
    fun startRest(secs: Int, label: String = restLabel, sub: String = restSub, date: String = restDate, now: Long = System.currentTimeMillis()) {
        if (warmEnd > 0) warmEnd = 0L
        if (holdRun != null) holdRun = null
        restLen = secs
        restEnd = now + secs * 1000L
        if (label.isNotBlank()) { restLabel = label; restSub = sub }
        if (date.isNotBlank()) restDate = date
        dialKind = "rest"
        dialOpen = true
        persist()
        syncGymNotifications(ctx, this)
    }

    fun setSessionRest(date: String, secs: Int, restartIfStopped: Boolean = false) {
        val targetDate = date.ifBlank { restDate }
        if (targetDate.isNotBlank()) update { st -> st.withLog(targetDate) { it.copy(rest = secs) } }
        if (restEnd > System.currentTimeMillis() || restartIfStopped) startRest(secs, date = targetDate)
    }

    fun addRest(secs: Int) {
        val now = System.currentTimeMillis()
        if (restEnd > now) {
            restEnd += secs * 1000L
            restLen = maxOf(restLen, ((restEnd - now + 999) / 1000).toInt())
            dialKind = "rest"
            dialOpen = true
            persist()
            syncGymNotifications(ctx, this)
        } else {
            val base = if (restDate.isNotBlank()) restFor(state, restDate) else state.settings.rest
            startRest(base + secs)
        }
    }

    fun stopRest(sync: Boolean = true) {
        restEnd = 0L
        if (dialKind == "rest") dialOpen = false
        persist()
        if (sync) syncGymNotifications(ctx, this)
    }

    // ---- Water intake ----
    fun addWater(date: String, ml: Int, type: String = WATER_REGULAR, now: Long = System.currentTimeMillis()): Boolean {
        if (ml !in 1..10000) return false
        val normType = if (type == WATER_GYM) WATER_GYM else WATER_REGULAR
        if (normType == WATER_GYM && !sessionStarted(state, date)) return false
        update { st -> st.withLog(date) { it.copy(water = it.water + WaterLog(ml, now, normType)) } }
        syncGymNotifications(ctx, this)
        return true
    }

    fun removeWater(date: String, index: Int) {
        update { st ->
            val current = st.logs[date]?.water ?: return@update st
            if (index !in current.indices) return@update st
            st.withLog(date) { it.copy(water = current.filterIndexed { i, _ -> i != index }) }
        }
        syncGymNotifications(ctx, this)
    }

    fun setWaterGoals(total: Int, regular: Int, gym: Int) {
        update { st ->
            st.copy(
                settings = st.settings.copy(
                    waterGoal = total.coerceIn(100, 20000),
                    waterRegularGoal = regular.coerceIn(100, 20000),
                    waterGymGoal = gym.coerceIn(100, 20000),
                )
            )
        }
    }

    fun setWaterReminder(
        enabled: Boolean = state.settings.waterRemind,
        ml: Int = state.settings.waterRemindMl,
        hours: Int = state.settings.waterRemindHours,
    ) {
        update { st ->
            st.copy(
                settings = st.settings.copy(
                    waterRemind = enabled,
                    waterRemindMl = ml.coerceIn(50, 2000),
                    waterRemindHours = hours.coerceIn(1, 12),
                )
            )
        }
        syncWaterReminder(ctx, state.settings, forceReschedule = true)
    }

    fun setMotion(level: String) = update {
        it.copy(settings = it.settings.copy(motion = normMotion(level)))
    }

    // ---- Backup ----
    fun export(): String = json.encodeToString(AppState.serializer(), state)
    fun import(text: String): Boolean {
        val st = runCatching { json.decodeFromString<AppState>(text) }.getOrNull() ?: return false
        if (st.workouts.isEmpty() && st.logs.isEmpty()) return false
        cardioRun = null
        holdRun = null
        restEnd = 0L
        restLen = 0
        restLabel = ""
        restSub = ""
        restDate = ""
        warmEnd = 0L
        warmLen = WARMUP_SECS
        dialKind = ""
        dialOpen = false
        update { st }
        flush()
        syncGymNotifications(ctx, this)
        syncWaterReminder(ctx, state.settings, forceReschedule = true)
        return true
    }
    fun resetWorkouts() = update {
        val seed = seedState()
        it.copy(workouts = seed.workouts, schedule = seed.schedule, machines = seed.machines, cardioPlan = seed.cardioPlan)
    }
}

internal fun ensureStore(ctx: Context): Store {
    val appCtx = ctx.applicationContext ?: ctx
    if (!App.isReady()) App.store = Store(appCtx)
    return App.store
}
