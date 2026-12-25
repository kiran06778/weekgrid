package dev.weekgrid.gym

import dev.weekgrid.gym.ui.TIMER_BEEP_SAMPLE_RATE
import dev.weekgrid.gym.ui.generateMicrowaveBeepPcm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.math.abs

class LogicTest {
    private val bench = Exercise("Flat barbell bench", 4, "8-10", heavy = "4-6")
    private val lateral = Exercise("Lateral raise", 3, "12-15", form = true)
    private val plank = Exercise("Plank", 3, "45-60 sec")

    @Test fun parsesReps() {
        assertEquals(Reps(10, "reps"), parseReps("8-10"))
        assertEquals(Reps(60, "s"), parseReps("45-60 sec"))
        assertEquals(Reps(40, "s"), parseReps("40s"))
        assertEquals(Reps(60, "s"), parseReps("45-60s"))
        assertEquals(Reps(30, "s"), parseReps("30 s"))
        assertEquals(Reps(10, "reps"), parseReps("8-10 per leg"))
        assertEquals(Reps(10, "reps"), parseReps("10 reps"))
        assertEquals(Reps(null, "reps"), parseReps(""))
    }

    @Test fun weightPresets() {
        assertEquals(20, KG_PRESETS.size)
        assertEquals(2.5, KG_PRESETS.first(), 0.0)
        assertEquals(5.0, KG_PRESETS[1], 0.0)
        assertEquals(50.0, KG_PRESETS.last(), 0.0)
        val st = AppState(settings = Settings(kgCustom = listOf(62.5, 1.25)))
        assertEquals(1.25, kgList(st).first(), 0.0)
        assertEquals(62.5, kgList(st).last(), 0.0)
        assertEquals(41.25, cleanKg("41,25")!!, 0.0)
        assertNull(cleanKg("-2"))
    }

    @Test fun repButtonsFollowTheTarget() {
        assertEquals(10, repButtons(6).size)
        assertEquals(10, repButtons(10).size)
        assertEquals(15, repButtons(12).size)
        assertEquals(20, repButtons(20).size)
        assertEquals(10, secButtons(60).first())
        assertEquals(80, secButtons(60).last())
    }

    @Test fun modesAndSuggestions() {
        val d1 = "2026-11-16"
        val st = AppState(logs = mapOf(d1 to DayLog(
            gym = mapOf("flat barbell bench" to List(4) { SetLog("40", "6", 1) }),
            mode = mapOf("flat barbell bench" to "heavy"),
        )))
        assertEquals("heavy", modeOf(st, "2026-11-23", bench))
        assertEquals("form", modeOf(st, "2026-11-23", lateral))
        val last = lastSession(st, "flat barbell bench", "2026-11-23", "heavy")!!
        assertEquals("Try 42.5 kg", suggestion(bench, last, "heavy"))
        assertEquals(42.5, suggestedKg(suggestion(bench, last, "heavy"))!!, 0.0)
        assertNull(lastSession(st, "flat barbell bench", "2026-11-23", "form"))
        val miss = Last(d1, listOf(SetLog("40", "5"), SetLog("40", "4")))
        assertEquals("Stay at 40 kg until you get 6 on every set", suggestion(bench, miss, "heavy"))
        assertEquals("Aim for 60 s on every set", suggestion(plank, Last(d1, listOf(SetLog("", "50"))), "normal"))
    }

    @Test fun progressCountsPlannedSets() {
        val mon = LocalDate.of(2026, 11, 23)
        val st = AppState(
            workouts = listOf(Workout("pushA", "Push A", listOf(bench, lateral))),
            schedule = mapOf("mon" to "pushA"),
            logs = mapOf("2026-11-23" to DayLog(gym = mapOf("flat barbell bench" to listOf(SetLog("40", "6"), SetLog("40", "")))))
        )
        assertEquals("Push A", workoutFor(st, mon)!!.name)
        assertEquals(Progress(1, 7), progress(st, mon))
        assertNull(workoutFor(st, mon.plusDays(2)))
    }

    @Test fun activeExerciseStaysUntilAllSetsDoneThenAdvances() {
        val d = "2026-11-23"
        val exs = listOf(bench, lateral, plank)
        val st1 = AppState(logs = mapOf(d to DayLog(gym = mapOf("flat barbell bench" to listOf(SetLog("40", "6"))))))
        assertEquals(ActiveEx("Flat barbell bench", "Set 2 of 4", false, "flat barbell bench"), activeExercise(st1, d, exs, "flat barbell bench"))

        val stDoneBench = AppState(logs = mapOf(d to DayLog(gym = mapOf("flat barbell bench" to List(4) { SetLog("40", "6") }))))
        assertEquals(ActiveEx("Lateral raise", "Up next · Set 1 of 3", true, "lateral raise"), activeExercise(stDoneBench, d, exs, "flat barbell bench"))
    }

    @Test fun sessionRestPresetPersistsForSessionAndResetsNextDay() {
        val day1 = "2026-11-23"
        val day2 = "2026-11-24"
        assertEquals(90, restFor(AppState(), day1))

        val stDay1 = AppState(logs = mapOf(day1 to DayLog(rest = 60)))
        assertEquals(60, restFor(stDay1, day1))
        assertEquals(90, restFor(stDay1, day2))

        val stCustomDefault = AppState(settings = Settings(rest = 120), logs = mapOf(day1 to DayLog(rest = 60)))
        assertEquals(60, restFor(stCustomDefault, day1))
        assertEquals(120, restFor(stCustomDefault, day2))
    }

    @Test fun microwaveBeepPcmHasThreeBeepsAndSilentGaps() {
        val pcm = generateMicrowaveBeepPcm()
        assertEquals(TIMER_BEEP_SAMPLE_RATE * 800 / 1000, pcm.size)

        val peak = pcm.maxOf { abs(it.toInt()) }
        assertTrue(peak in 10000..25000)

        fun windowMax(center: Int) = (center - 50..center + 50).maxOf { abs(pcm[it].toInt()) }
        val beepSamples = TIMER_BEEP_SAMPLE_RATE * 180 / 1000
        val gapSamples = TIMER_BEEP_SAMPLE_RATE * 130 / 1000
        val step = beepSamples + gapSamples

        assertTrue(windowMax(beepSamples / 2) > 10000)
        assertTrue(windowMax(step + beepSamples / 2) > 10000)
        assertTrue(windowMax(2 * step + beepSamples / 2) > 10000)
        assertEquals(0, windowMax(beepSamples + gapSamples / 2))
        assertEquals(0, windowMax(step + beepSamples + gapSamples / 2))
    }

    @Test fun waterSummarySplitsRegularGymAndTotal() {
        val d = "2026-12-01"
        assertEquals(WaterSummary(0, 0, 0), waterSummary(AppState(), d))

        val st = AppState(
            logs = mapOf(
                d to DayLog(
                    water = listOf(
                        WaterLog(200, 1000L, WATER_REGULAR),
                        WaterLog(400, 2000L, WATER_REGULAR),
                        WaterLog(350, 3000L, WATER_GYM),
                        WaterLog(250, 4000L, WATER_GYM),
                    )
                )
            )
        )
        assertEquals(WaterSummary(regular = 600, gym = 600, total = 1200), waterSummary(st, d))
    }

    @Test fun waterSessionGateAndCleaners() {
        val d = "2026-12-01"
        assertFalse(sessionStarted(AppState(), d))
        assertFalse(sessionStarted(AppState(logs = mapOf(d to DayLog(start = null))), d))
        assertTrue(sessionStarted(AppState(logs = mapOf(d to DayLog(start = 12345L))), d))

        assertNull(cleanMl("0"))
        assertNull(cleanMl("abc"))
        assertNull(cleanMl("15000"))
        assertEquals(250, cleanMl(" 250 "))

        assertNull(cleanWaterGoal("50"))
        assertNull(cleanWaterGoal("25000"))
        assertEquals(3500, cleanWaterGoal("3500"))

        assertEquals(0f, waterProgress(500, 0), 0.0001f)
        assertEquals(0.5f, waterProgress(1500, 3000), 0.0001f)
        assertEquals(1f, waterProgress(4000, 3000), 0.0001f)
    }

    @Test fun nextWaterReminderRespectsIntervalAndWakingWindow() {
        assertEquals(
            LocalDateTime.of(2026, 12, 1, 7, 0),
            nextWaterReminderAt(LocalDateTime.of(2026, 12, 1, 5, 30)),
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 1, 9, 0),
            nextWaterReminderAt(LocalDateTime.of(2026, 12, 1, 7, 0)),
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 1, 21, 30),
            nextWaterReminderAt(LocalDateTime.of(2026, 12, 1, 19, 30)),
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 1, 22, 0),
            nextWaterReminderAt(LocalDateTime.of(2026, 12, 1, 20, 0)),
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 2, 7, 0),
            nextWaterReminderAt(LocalDateTime.of(2026, 12, 1, 21, 0)),
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 2, 7, 0),
            nextWaterReminderAt(LocalDateTime.of(2026, 12, 1, 23, 30)),
        )
        assertEquals(
            LocalDateTime.of(2026, 12, 1, 13, 15),
            nextWaterReminderAt(LocalDateTime.of(2026, 12, 1, 10, 15), intervalHours = 3),
        )
    }

    @Test fun sceneCellsAndScoresHandleEmptyAndLoggedHistory() {
        val today = LocalDate.of(2026, 12, 22) // Tuesday
        val emptyCells = buildSceneCells(AppState(), today)
        assertEquals(56, emptyCells.size)
        assertTrue(emptyCells.all { it.score == -1f })

        val mon = "2026-12-21"
        val tue = "2026-12-22"
        val wedFuture = "2026-12-23"
        val w = Workout("push", "Push A", listOf(bench))
        val st = AppState(
            workouts = listOf(w),
            schedule = mapOf("mon" to "push", "tue" to "push"),
            logs = mapOf(
                mon to DayLog(gym = mapOf("flat barbell bench" to List(4) { SetLog("40", "8") }), done = true),
                tue to DayLog(water = listOf(WaterLog(1500, 1000L, WATER_REGULAR))),
                wedFuture to DayLog(done = true),
            ),
            settings = Settings(waterGoal = 3000),
        )
        val cells = buildSceneCells(st, today)
        assertEquals(1f, cells.first { it.date == mon }.score, 0.001f)
        val tueScore = cells.first { it.date == tue }.score
        assertTrue(tueScore in 0.2f..0.6f)
        assertEquals(-1f, cells.first { it.date == wedFuture }.score, 0.001f)
    }

    @Test fun projectScenePointAndMotionNormalizerStayFiniteAndBackwardsCompatible() {
        assertEquals(MOTION_FULL, normMotion(null))
        assertEquals(MOTION_FULL, normMotion("unknown"))
        assertEquals(MOTION_LITE, normMotion("LITE"))
        assertEquals(MOTION_OFF, normMotion("off"))

        val p = projectScenePoint(3f, 2f, 4f, width = 1080f, height = 2400f, yaw = -0.62f, pitch = 0.78f)
        assertTrue(p.x.isFinite() && p.y.isFinite() && p.z.isFinite())

        val extreme = projectScenePoint(0f, -50f, -50f, width = 1080f, height = 2400f, yaw = 1.2f, pitch = 1.4f)
        assertTrue(extreme.x.isFinite() && extreme.y.isFinite() && extreme.z.isFinite())

        val legacyJson = """{"workouts":[],"schedule":{},"logs":{"2026-12-01":{"done":true}},"settings":{"rest":90}}"""
        val restored = json.decodeFromString(AppState.serializer(), legacyJson)
        assertEquals(MOTION_FULL, restored.settings.motion)
        assertTrue(restored.logs["2026-12-01"]!!.water.isEmpty())
    }

    @Test fun restOverriderenamedExerciseKeyAndAmPmFormatting() {
        val mon = LocalDate.of(2026, 12, 21) // Monday
        val renamedBench = bench.copy(name = "Barbell Bench Press", id = "flat barbell bench")
        assertEquals("flat barbell bench", exLogKey(renamedBench))

        val stScheduled = AppState(
            workouts = listOf(Workout("pushA", "Push A", listOf(renamedBench))),
            schedule = mapOf("mon" to "pushA"),
            logs = mapOf("2026-12-21" to DayLog(gym = mapOf("flat barbell bench" to listOf(SetLog("45", "8"))))),
        )
        assertEquals(Progress(1, 4), progress(stScheduled, mon))

        // Overriding a scheduled workout day to REST_OVERRIDE returns null workout
        val stRestOverride = stScheduled.copy(
            logs = mapOf("2026-12-21" to DayLog(workoutId = REST_OVERRIDE)),
        )
        assertNull(workoutFor(stRestOverride, mon))

        // Unpinned dual-mode session defaults consistently to heavy in both modeOf and lastSession
        val stUnpinned = AppState(
            logs = mapOf("2026-12-14" to DayLog(gym = mapOf("flat barbell bench" to List(4) { SetLog("40", "6") }))),
        )
        assertEquals("heavy", modeOf(stUnpinned, "2026-12-21", renamedBench))
        assertEquals(4, lastSession(stUnpinned, exLogKey(renamedBench), "2026-12-21", "heavy")?.sets?.size)

        assertEquals("12 AM", fmtHourAmPm(0))
        assertEquals("7 AM", fmtHourAmPm(7))
        assertEquals("12 PM", fmtHourAmPm(12))
        assertEquals("10 PM", fmtHourAmPm(22))
    }

    @Test fun swapDayWorkoutsExchangesWorkoutDaysRestDaysAndRestoresDefaults() {
        val pushA = Workout("pushA", "Push A", listOf(bench))
        val pullA = Workout("pullA", "Pull A", listOf(lateral))
        val legs = Workout("legs", "Legs", listOf(plank))
        val base = AppState(
            workouts = listOf(pushA, pullA, legs),
            schedule = mapOf("mon" to "pushA", "tue" to "pullA", "sat" to "legs"),
        )
        val mon = LocalDate.of(2026, 12, 21) // Push A
        val tue = LocalDate.of(2026, 12, 22) // Pull A
        val wed = LocalDate.of(2026, 12, 23) // Rest
        val sat = LocalDate.of(2026, 12, 26) // Legs
        val nextMon = mon.plusWeeks(1)

        // 1. Swap Monday (Push A) <-> Saturday (Legs)
        val s1 = swapDayWorkouts(base, mon, sat)
        assertEquals("legs", workoutFor(s1, mon)?.id)
        assertEquals("pushA", workoutFor(s1, sat)?.id)
        assertTrue(isWorkoutOverridden(s1, mon))
        assertTrue(isWorkoutOverridden(s1, sat))
        // Next week remains untouched
        assertEquals("pushA", workoutFor(s1, nextMon)?.id)
        assertFalse(isWorkoutOverridden(s1, nextMon))

        // 2. Swap Monday (currently Legs) <-> Wednesday (currently Rest)
        val s2 = swapDayWorkouts(s1, mon, wed)
        assertNull(workoutFor(s2, mon))
        assertEquals(REST_OVERRIDE, s2.logs[iso(mon)]?.workoutId)
        assertEquals("legs", workoutFor(s2, wed)?.id)
        assertEquals("pushA", workoutFor(s2, sat)?.id)

        // 3. Swap back Wednesday (Legs) <-> Monday (Rest), then Monday (Legs) <-> Saturday (Push A) -> clean null overrides
        val s3 = swapDayWorkouts(swapDayWorkouts(s2, wed, mon), mon, sat)
        assertEquals("pushA", workoutFor(s3, mon)?.id)
        assertNull(workoutFor(s3, wed))
        assertEquals("legs", workoutFor(s3, sat)?.id)
        assertFalse(isWorkoutOverridden(s3, mon))
        assertFalse(isWorkoutOverridden(s3, wed))
        assertFalse(isWorkoutOverridden(s3, sat))
        assertNull(s3.logs[iso(mon)]?.workoutId)
        assertNull(s3.logs[iso(wed)]?.workoutId)
        assertNull(s3.logs[iso(sat)]?.workoutId)
        assertEquals("pullA", workoutFor(s3, tue)?.id)
    }
}
