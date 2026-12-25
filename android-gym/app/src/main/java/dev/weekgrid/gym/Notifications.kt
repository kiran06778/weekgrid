package dev.weekgrid.gym

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.weekgrid.gym.ui.buzz
import dev.weekgrid.gym.ui.playTimerBeep
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

const val CH_TIMER_LIVE = "gym_timers_live"
const val CH_TIMER_DONE = "gym_timers_done"
const val CH_WATER = "water_reminders"

const val NOTIF_TIMER_LIVE = 1001
const val NOTIF_SESSION_LIVE = 1002
const val NOTIF_TIMER_DONE = 1003
const val NOTIF_WATER = 1004
const val NOTIF_CARDIO_LIVE = 1005
const val NOTIF_CARDIO_DONE = 1006

const val ACTION_WATER_REMINDER = "dev.weekgrid.gym.app.ACTION_WATER_REMINDER"
const val ACTION_TIMER_DONE = "dev.weekgrid.gym.app.ACTION_TIMER_DONE"
const val ACTION_LOG_WATER = "dev.weekgrid.gym.app.ACTION_LOG_WATER"
const val ACTION_SKIP_REST = "dev.weekgrid.gym.app.ACTION_SKIP_REST"
const val ACTION_ADD_REST = "dev.weekgrid.gym.app.ACTION_ADD_REST"
const val ACTION_SKIP_WARMUP = "dev.weekgrid.gym.app.ACTION_SKIP_WARMUP"

private const val PREFS_ALARMS = "weekgrid_alarms"
private const val KEY_NEXT_WATER_MS = "next_water_ms"

private const val EXTRA_TITLE = "title"
private const val EXTRA_BODY = "body"
private const val EXTRA_ML = "ml"
private const val EXTRA_TYPE = "type"
private const val EXTRA_DATE = "date"
private const val EXTRA_TIMER_KIND = "timer_kind"

private const val REQ_OPEN_APP = 10
private const val REQ_TIMER_DONE = 20
private const val REQ_WATER_REMINDER = 21
private const val REQ_CARDIO_DONE = 22
private const val REQ_LOG_WATER_REMIND = 30
private const val REQ_LOG_WATER_SESSION = 31
private const val REQ_SKIP_REST = 40
private const val REQ_ADD_REST = 41
private const val REQ_SKIP_WARMUP = 42

private const val PI_FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE

fun canPostNotifications(ctx: Context): Boolean =
    Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

fun createNotificationChannels(ctx: Context) {
    runCatching {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val live = NotificationChannel(CH_TIMER_LIVE, "Active gym timers", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Live countdown for active workout sessions, warmup, rest, timed sets, and cardio"
            setShowBadge(false)
        }
        val done = NotificationChannel(CH_TIMER_DONE, "Timer alerts", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Alerts when a rest, warmup, timed set, or cardio timer finishes"
        }
        val water = NotificationChannel(CH_WATER, "Water reminders", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Periodic reminders to drink water"
        }
        nm.createNotificationChannels(listOf(live, done, water))
    }
}

private fun openAppIntent(ctx: Context): PendingIntent {
    val i = Intent(ctx, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    return PendingIntent.getActivity(ctx, REQ_OPEN_APP, i, PI_FLAGS)
}

private fun receiverPi(ctx: Context, actionName: String, reqCode: Int): PendingIntent {
    val i = Intent(ctx, NotificationActionReceiver::class.java).apply { action = actionName }
    return PendingIntent.getBroadcast(ctx, reqCode, i, PI_FLAGS)
}

private fun baseLiveBuilder(ctx: Context, openApp: PendingIntent): NotificationCompat.Builder =
    NotificationCompat.Builder(ctx, CH_TIMER_LIVE)
        .setSmallIcon(R.drawable.ic_notif_gym)
        .setContentIntent(openApp)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .setSilent(true)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setCategory(NotificationCompat.CATEGORY_STOPWATCH)

@SuppressLint("MissingPermission")
private fun notifySafe(ctx: Context, id: Int, notif: android.app.Notification) {
    if (!canPostNotifications(ctx)) return
    runCatching { NotificationManagerCompat.from(ctx).notify(id, notif) }
}

private fun cancelNotification(ctx: Context, id: Int) {
    runCatching { NotificationManagerCompat.from(ctx).cancel(id) }
}

private fun scheduleAlarm(ctx: Context, triggerAtMs: Long, pi: PendingIntent) {
    runCatching {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
            am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
        }
    }
}

private fun cancelAlarm(ctx: Context, pi: PendingIntent) {
    runCatching {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(pi)
    }
}

private fun timerDonePi(ctx: Context, kind: String, title: String = "", body: String = ""): PendingIntent {
    val req = if (kind == "cardio") REQ_CARDIO_DONE else REQ_TIMER_DONE
    val i = Intent(ctx, NotificationActionReceiver::class.java).apply {
        action = ACTION_TIMER_DONE
        putExtra(EXTRA_TIMER_KIND, kind)
        putExtra(EXTRA_TITLE, title)
        putExtra(EXTRA_BODY, body)
    }
    return PendingIntent.getBroadcast(ctx, req, i, PI_FLAGS)
}

private fun scheduleTimerDoneAlarm(ctx: Context, kind: String, triggerAtMs: Long, title: String, body: String) {
    scheduleAlarm(ctx, triggerAtMs, timerDonePi(ctx, kind, title, body))
}

private fun cancelTimerDoneAlarm(ctx: Context, kind: String) {
    cancelAlarm(ctx, timerDonePi(ctx, kind))
}

fun cancelTimerDoneAlert(ctx: Context, kind: String = "all") {
    if (kind == "all" || kind == "workout") {
        cancelNotification(ctx, NOTIF_TIMER_DONE)
        cancelTimerDoneAlarm(ctx, "workout")
    }
    if (kind == "all" || kind == "cardio") {
        cancelNotification(ctx, NOTIF_CARDIO_DONE)
        cancelTimerDoneAlarm(ctx, "cardio")
    }
}

fun postTimerDoneAlert(ctx: Context, title: String, body: String, notifId: Int = NOTIF_TIMER_DONE) {
    createNotificationChannels(ctx)
    val notif = NotificationCompat.Builder(ctx, CH_TIMER_DONE)
        .setSmallIcon(R.drawable.ic_notif_gym)
        .setContentTitle(title.ifBlank { "Timer done!" })
        .setContentText(body.ifBlank { "Time's up" })
        .setContentIntent(openAppIntent(ctx))
        .setAutoCancel(true)
        .setSilent(true)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .build()
    notifySafe(ctx, notifId, notif)
}

/**
 * Synchronizes ongoing live notifications for workout interval timers (timed set / warmup / rest),
 * independent cardio timers, and the active workout session clock, plus schedules/cancels their completion alarms.
 */
fun syncGymNotifications(ctx: Context, store: Store) {
    createNotificationChannels(ctx)
    val now = System.currentTimeMillis()
    val st = store.state
    val openApp = openAppIntent(ctx)

    // 1A. Workout interval timer notification (timed set / warmup / rest)
    val h = store.holdRun
    if (h != null) {
        val b = baseLiveBuilder(ctx, openApp)
            .setContentTitle("Timed set · ${h.name}")
        if (h.running && h.end > now) {
            b.setContentText(h.sub.ifBlank { "Timed set running" })
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setWhen(h.end)
            scheduleTimerDoneAlarm(ctx, "workout", h.end, "Timed set done!", "${h.name} complete")
        } else {
            val left = ((h.leftMs + 999) / 1000).coerceAtLeast(0L)
            b.setContentText("Paused · ${mmss(left)} left")
                .setUsesChronometer(false)
                .setShowWhen(false)
            cancelTimerDoneAlarm(ctx, "workout")
        }
        notifySafe(ctx, NOTIF_TIMER_LIVE, b.build())
    } else if (store.warmEnd > now) {
        val b = baseLiveBuilder(ctx, openApp)
            .setContentTitle("Warmup")
            .setContentText("Session started · loosen up")
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(store.warmEnd)
            .addAction(0, "Skip", receiverPi(ctx, ACTION_SKIP_WARMUP, REQ_SKIP_WARMUP))
        scheduleTimerDoneAlarm(ctx, "workout", store.warmEnd, "Warmup done!", "Hit your first set")
        notifySafe(ctx, NOTIF_TIMER_LIVE, b.build())
    } else if (store.restEnd > now) {
        val title = if (store.restLabel.isNotBlank()) "Rest · ${store.restLabel}" else "Rest timer"
        val sub = store.restSub.ifBlank { "Rest between sets" }
        val b = baseLiveBuilder(ctx, openApp)
            .setContentTitle(title)
            .setContentText(sub)
            .setUsesChronometer(true)
            .setChronometerCountDown(true)
            .setWhen(store.restEnd)
            .addAction(0, "+15s", receiverPi(ctx, ACTION_ADD_REST, REQ_ADD_REST))
            .addAction(0, "Skip", receiverPi(ctx, ACTION_SKIP_REST, REQ_SKIP_REST))
        scheduleTimerDoneAlarm(ctx, "workout", store.restEnd, "Rest done!", "Next set · ${store.restLabel.ifBlank { "Go!" }}")
        notifySafe(ctx, NOTIF_TIMER_LIVE, b.build())
    } else {
        cancelNotification(ctx, NOTIF_TIMER_LIVE)
        cancelTimerDoneAlarm(ctx, "workout")
    }

    // 1B. Independent cardio timer notification & alarm (never clobbered by rest/warmup)
    val cRun = store.cardioRun
    if (cRun != null && (cRun.running || cRun.acc > 0)) {
        val m = st.machines.find { it.id == cRun.machine }
        val name = m?.name ?: "Cardio"
        val down = m?.mode == "down"
        val b = baseLiveBuilder(ctx, openApp)
            .setContentTitle("Cardio · $name")
        if (cRun.running) {
            val goalEnd = cRun.startedAt + (cRun.goal * 1000L - cRun.acc)
            if (down && goalEnd > now) {
                b.setContentText("Counting down · ${mmss(cRun.goal.toLong())}")
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setWhen(goalEnd)
            } else {
                b.setContentText("Goal ${mmss(cRun.goal.toLong())}")
                    .setUsesChronometer(true)
                    .setChronometerCountDown(false)
                    .setWhen(cRun.startedAt - cRun.acc)
            }
            if (!cRun.rang && goalEnd > now) {
                scheduleTimerDoneAlarm(ctx, "cardio", goalEnd, "Cardio goal reached!", "$name · ${mmss(cRun.goal.toLong())}")
            } else {
                cancelTimerDoneAlarm(ctx, "cardio")
            }
        } else {
            val elapsed = (cRun.acc / 1000L).coerceAtLeast(0L)
            val shown = if (down) (cRun.goal - elapsed).coerceAtLeast(0L) else elapsed
            b.setContentText("Paused · ${mmss(shown)}")
                .setUsesChronometer(false)
                .setShowWhen(false)
            cancelTimerDoneAlarm(ctx, "cardio")
        }
        notifySafe(ctx, NOTIF_CARDIO_LIVE, b.build())
    } else {
        cancelNotification(ctx, NOTIF_CARDIO_LIVE)
        cancelTimerDoneAlarm(ctx, "cardio")
    }

    // 2. Active workout session notification
    val activeSession = st.logs.entries
        .filter { it.value.start != null && it.value.end == null && !it.value.done }
        .maxByOrNull { it.key }
    if (activeSession != null) {
        val (dStr, log) = activeSession
        val d = runCatching { LocalDate.parse(dStr) }.getOrNull()
        val wName = d?.let { workoutFor(st, it)?.name } ?: "Workout"
        val p = d?.let { progress(st, it) }
        val ws = waterSummary(st, dStr)
        val setsText = if (p != null) "${p.done}/${p.total} sets · " else ""
        val ml = st.settings.waterRemindMl
        val waterIntent = Intent(ctx, NotificationActionReceiver::class.java).apply {
            action = ACTION_LOG_WATER
            putExtra(EXTRA_ML, ml)
            putExtra(EXTRA_TYPE, WATER_GYM)
            putExtra(EXTRA_DATE, dStr)
        }
        val waterPi = PendingIntent.getBroadcast(ctx, REQ_LOG_WATER_SESSION, waterIntent, PI_FLAGS)
        val sb = baseLiveBuilder(ctx, openApp)
            .setContentTitle("Session active · $wName")
            .setContentText("${setsText}Gym water ${ws.gym} ml")
            .setUsesChronometer(true)
            .setChronometerCountDown(false)
            .setWhen(log.start!!)
            .addAction(0, "+$ml ml water", waterPi)
        notifySafe(ctx, NOTIF_SESSION_LIVE, sb.build())
    } else {
        cancelNotification(ctx, NOTIF_SESSION_LIVE)
    }
}

private fun waterReminderPi(ctx: Context): PendingIntent =
    receiverPi(ctx, ACTION_WATER_REMINDER, REQ_WATER_REMINDER)

/**
 * Schedules the recurring water reminder. When forceReschedule is false (normal app launch/resume),
 * preserves any already-scheduled future reminder time so opening the app doesn't push reminders back.
 */
fun syncWaterReminder(
    ctx: Context,
    settings: Settings,
    forceReschedule: Boolean = false,
    now: LocalDateTime = LocalDateTime.now(),
) {
    createNotificationChannels(ctx)
    val pi = waterReminderPi(ctx)
    val prefs = runCatching { ctx.getSharedPreferences(PREFS_ALARMS, Context.MODE_PRIVATE) }.getOrNull()
    if (!settings.waterRemind) {
        runCatching { prefs?.edit()?.remove(KEY_NEXT_WATER_MS)?.apply() }
        cancelAlarm(ctx, pi)
        return
    }
    val nowMs = now.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    val savedMs = runCatching { prefs?.getLong(KEY_NEXT_WATER_MS, 0L) ?: 0L }.getOrDefault(0L)
    val triggerMs = if (!forceReschedule && savedMs > nowMs) {
        savedMs
    } else {
        val next = nextWaterReminderAt(
            now = now,
            intervalHours = settings.waterRemindHours,
            startHour = settings.waterRemindStartHour,
            endHour = settings.waterRemindEndHour,
        )
        next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli().also { ms ->
            runCatching { prefs?.edit()?.putLong(KEY_NEXT_WATER_MS, ms)?.apply() }
        }
    }
    scheduleAlarm(ctx, triggerMs, pi)
}

fun postWaterReminderNow(ctx: Context, settings: Settings, state: AppState?) {
    createNotificationChannels(ctx)
    val today = iso(LocalDate.now())
    val ml = settings.waterRemindMl
    val body = if (state != null) {
        val ws = waterSummary(state, today)
        "Today: ${ws.total} / ${settings.waterGoal} ml · Every ${settings.waterRemindHours}h reminder"
    } else {
        "Every ${settings.waterRemindHours}h hydration reminder"
    }
    val logIntent = Intent(ctx, NotificationActionReceiver::class.java).apply {
        action = ACTION_LOG_WATER
        putExtra(EXTRA_ML, ml)
        putExtra(EXTRA_TYPE, WATER_REGULAR)
        putExtra(EXTRA_DATE, today)
    }
    val logPi = PendingIntent.getBroadcast(ctx, REQ_LOG_WATER_REMIND, logIntent, PI_FLAGS)
    val notif = NotificationCompat.Builder(ctx, CH_WATER)
        .setSmallIcon(R.drawable.ic_notif_water)
        .setContentTitle("Drink $ml ml of water")
        .setContentText(body)
        .setContentIntent(openAppIntent(ctx))
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .addAction(0, "+$ml ml", logPi)
        .build()
    notifySafe(ctx, NOTIF_WATER, notif)
}

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val appCtx = context.applicationContext ?: context
        when (intent.action) {
            ACTION_WATER_REMINDER -> {
                val store = ensureStore(appCtx)
                val settings = store.state.settings
                if (settings.waterRemind) {
                    postWaterReminderNow(appCtx, settings, store.state)
                    syncWaterReminder(appCtx, settings, forceReschedule = true)
                }
            }
            ACTION_LOG_WATER -> {
                val ml = intent.getIntExtra(EXTRA_ML, 400)
                val type = intent.getStringExtra(EXTRA_TYPE) ?: WATER_REGULAR
                val date = intent.getStringExtra(EXTRA_DATE) ?: iso(LocalDate.now())
                val store = ensureStore(appCtx)
                store.addWater(date, ml, type)
                store.flush()
                cancelNotification(appCtx, NOTIF_WATER)
            }
            ACTION_SKIP_REST -> {
                val store = ensureStore(appCtx)
                store.stopRest()
                store.flush()
            }
            ACTION_ADD_REST -> {
                val store = ensureStore(appCtx)
                store.addRest(15)
                store.flush()
            }
            ACTION_SKIP_WARMUP -> {
                val store = ensureStore(appCtx)
                store.stopWarmup()
                store.flush()
            }
            ACTION_TIMER_DONE -> {
                if (!App.foreground) {
                    val store = ensureStore(appCtx)
                    val kind = intent.getStringExtra(EXTRA_TIMER_KIND) ?: "workout"
                    val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                    val body = intent.getStringExtra(EXTRA_BODY).orEmpty()
                    val now = System.currentTimeMillis()
                    if (kind == "cardio") {
                        val cRun = store.cardioRun
                        if (cRun != null && cRun.running) {
                            val m = store.state.machines.find { it.id == cRun.machine }
                            if (m?.mode == "down") {
                                store.saveCardio(cRun.date, m, cRun.goal, cRun.goal)
                                store.setRun(null)
                            } else {
                                store.setRun(cRun.copy(rang = true))
                            }
                        }
                        postTimerDoneAlert(appCtx, title, body, NOTIF_CARDIO_DONE)
                    } else {
                        if (store.warmEnd in 1..now) store.stopWarmup()
                        val h = store.holdRun
                        if (h != null && h.running && now >= h.end) store.finishHold(h.total, now = now)
                        if (store.restEnd in 1..now) store.stopRest()
                        postTimerDoneAlert(appCtx, title, body, NOTIF_TIMER_DONE)
                    }
                    store.flush()
                    runCatching { buzz(appCtx, pattern = longArrayOf(0, 250, 120, 250)) }
                    if (store.state.settings.sound) {
                        val pending = runCatching { goAsync() }.getOrNull()
                        playTimerBeep(appCtx) { runCatching { pending?.finish() } }
                    }
                }
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val appCtx = context.applicationContext ?: context
            createNotificationChannels(appCtx)
            val store = ensureStore(appCtx)
            syncGymNotifications(appCtx, store)
            syncWaterReminder(appCtx, store.state.settings, forceReschedule = false)
        }
    }
}
