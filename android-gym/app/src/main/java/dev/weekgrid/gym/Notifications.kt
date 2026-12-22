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

const val ACTION_WATER_REMINDER = "dev.weekgrid.gym.app.ACTION_WATER_REMINDER"
const val ACTION_TIMER_DONE = "dev.weekgrid.gym.app.ACTION_TIMER_DONE"
const val ACTION_LOG_WATER = "dev.weekgrid.gym.app.ACTION_LOG_WATER"
const val ACTION_SKIP_REST = "dev.weekgrid.gym.app.ACTION_SKIP_REST"
const val ACTION_ADD_REST = "dev.weekgrid.gym.app.ACTION_ADD_REST"
const val ACTION_SKIP_WARMUP = "dev.weekgrid.gym.app.ACTION_SKIP_WARMUP"

private const val EXTRA_TITLE = "title"
private const val EXTRA_BODY = "body"
private const val EXTRA_ML = "ml"
private const val EXTRA_TYPE = "type"
private const val EXTRA_DATE = "date"

private const val REQ_OPEN_APP = 10
private const val REQ_TIMER_DONE = 20
private const val REQ_WATER_REMINDER = 21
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

private fun timerDonePi(ctx: Context, title: String = "", body: String = ""): PendingIntent {
    val i = Intent(ctx, NotificationActionReceiver::class.java).apply {
        action = ACTION_TIMER_DONE
        putExtra(EXTRA_TITLE, title)
        putExtra(EXTRA_BODY, body)
    }
    return PendingIntent.getBroadcast(ctx, REQ_TIMER_DONE, i, PI_FLAGS)
}

private fun scheduleTimerDoneAlarm(ctx: Context, triggerAtMs: Long, title: String, body: String) {
    scheduleAlarm(ctx, triggerAtMs, timerDonePi(ctx, title, body))
}

private fun cancelTimerDoneAlarm(ctx: Context) {
    cancelAlarm(ctx, timerDonePi(ctx))
}

fun cancelTimerDoneAlert(ctx: Context) {
    cancelNotification(ctx, NOTIF_TIMER_DONE)
    cancelTimerDoneAlarm(ctx)
}

fun postTimerDoneAlert(ctx: Context, title: String, body: String) {
    createNotificationChannels(ctx)
    val notif = NotificationCompat.Builder(ctx, CH_TIMER_DONE)
        .setSmallIcon(R.drawable.ic_notif_gym)
        .setContentTitle(title.ifBlank { "Timer done!" })
        .setContentText(body.ifBlank { "Time's up" })
        .setContentIntent(openAppIntent(ctx))
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setCategory(NotificationCompat.CATEGORY_ALARM)
        .build()
    notifySafe(ctx, NOTIF_TIMER_DONE, notif)
}

/**
 * Synchronizes ongoing live notifications for both the active gym timer (timed set / warmup / rest / cardio)
 * and the active workout session clock, plus schedules/cancels the background timer-completion alarm.
 */
fun syncGymNotifications(ctx: Context, store: Store) {
    createNotificationChannels(ctx)
    val now = System.currentTimeMillis()
    val st = store.state
    val openApp = openAppIntent(ctx)

    // 1. Active countdown/cardio timer notification
    val h = store.holdRun
    if (h != null) {
        val b = baseLiveBuilder(ctx, openApp)
            .setContentTitle("Timed set · ${h.name}")
        if (h.running && h.end > now) {
            b.setContentText(h.sub.ifBlank { "Timed set running" })
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .setWhen(h.end)
            scheduleTimerDoneAlarm(ctx, h.end, "Timed set done!", "${h.name} complete")
        } else {
            val left = ((h.leftMs + 999) / 1000).coerceAtLeast(0L)
            b.setContentText("Paused · ${mmss(left)} left")
                .setUsesChronometer(false)
                .setShowWhen(false)
            cancelTimerDoneAlarm(ctx)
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
        scheduleTimerDoneAlarm(ctx, store.warmEnd, "Warmup done!", "Hit your first set")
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
        scheduleTimerDoneAlarm(ctx, store.restEnd, "Rest done!", "Next set · ${store.restLabel.ifBlank { "Go!" }}")
        notifySafe(ctx, NOTIF_TIMER_LIVE, b.build())
    } else if (store.cardioRun != null && (store.cardioRun!!.running || store.cardioRun!!.acc > 0)) {
        val r = store.cardioRun!!
        val m = st.machines.find { it.id == r.machine }
        val name = m?.name ?: "Cardio"
        val down = m?.mode == "down"
        val b = baseLiveBuilder(ctx, openApp)
            .setContentTitle("Cardio · $name")
        if (r.running) {
            val goalEnd = r.startedAt + (r.goal * 1000L - r.acc)
            if (down && goalEnd > now) {
                b.setContentText("Counting down · ${mmss(r.goal.toLong())}")
                    .setUsesChronometer(true)
                    .setChronometerCountDown(true)
                    .setWhen(goalEnd)
            } else {
                b.setContentText("Goal ${mmss(r.goal.toLong())}")
                    .setUsesChronometer(true)
                    .setChronometerCountDown(false)
                    .setWhen(r.startedAt - r.acc)
            }
            if (!r.rang && goalEnd > now) {
                scheduleTimerDoneAlarm(ctx, goalEnd, "Cardio goal reached!", "$name · ${mmss(r.goal.toLong())}")
            } else {
                cancelTimerDoneAlarm(ctx)
            }
        } else {
            val elapsed = (r.acc / 1000L).coerceAtLeast(0L)
            val shown = if (down) (r.goal - elapsed).coerceAtLeast(0L) else elapsed
            b.setContentText("Paused · ${mmss(shown)}")
                .setUsesChronometer(false)
                .setShowWhen(false)
            cancelTimerDoneAlarm(ctx)
        }
        notifySafe(ctx, NOTIF_TIMER_LIVE, b.build())
    } else {
        cancelNotification(ctx, NOTIF_TIMER_LIVE)
        cancelTimerDoneAlarm(ctx)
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

fun syncWaterReminder(ctx: Context, settings: Settings, now: LocalDateTime = LocalDateTime.now()) {
    createNotificationChannels(ctx)
    val pi = waterReminderPi(ctx)
    if (!settings.waterRemind) {
        cancelAlarm(ctx, pi)
        return
    }
    val next = nextWaterReminderAt(
        now = now,
        intervalHours = settings.waterRemindHours,
        startHour = settings.waterRemindStartHour,
        endHour = settings.waterRemindEndHour,
    )
    val triggerMs = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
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
                val st = if (App.isReady()) App.store.state else readSavedAppState(appCtx)
                val settings = st?.settings ?: Settings()
                if (settings.waterRemind) {
                    postWaterReminderNow(appCtx, settings, st)
                    syncWaterReminder(appCtx, settings)
                }
            }
            ACTION_LOG_WATER -> {
                val ml = intent.getIntExtra(EXTRA_ML, 400)
                val type = intent.getStringExtra(EXTRA_TYPE) ?: WATER_REGULAR
                val date = intent.getStringExtra(EXTRA_DATE) ?: iso(LocalDate.now())
                if (App.isReady()) {
                    App.store.addWater(date, ml, type)
                } else {
                    appendWaterOffline(appCtx, date, ml, type)
                }
                cancelNotification(appCtx, NOTIF_WATER)
            }
            ACTION_SKIP_REST -> {
                if (App.isReady()) App.store.stopRest()
                else {
                    cancelNotification(appCtx, NOTIF_TIMER_LIVE)
                    cancelTimerDoneAlarm(appCtx)
                }
            }
            ACTION_ADD_REST -> {
                if (App.isReady()) App.store.addRest(15)
            }
            ACTION_SKIP_WARMUP -> {
                if (App.isReady()) App.store.stopWarmup()
                else {
                    cancelNotification(appCtx, NOTIF_TIMER_LIVE)
                    cancelTimerDoneAlarm(appCtx)
                }
            }
            ACTION_TIMER_DONE -> {
                if (!App.foreground) {
                    val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
                    val body = intent.getStringExtra(EXTRA_BODY).orEmpty()
                    postTimerDoneAlert(appCtx, title, body)
                    cancelNotification(appCtx, NOTIF_TIMER_LIVE)
                    runCatching { buzz(appCtx, pattern = longArrayOf(0, 250, 120, 250)) }
                    val soundOn = if (App.isReady()) App.store.state.settings.sound
                    else readSavedAppState(appCtx)?.settings?.sound ?: true
                    if (soundOn) runCatching { playTimerBeep(appCtx) }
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
            val settings = readSavedAppState(appCtx)?.settings ?: Settings()
            syncWaterReminder(appCtx, settings)
        }
    }
}
