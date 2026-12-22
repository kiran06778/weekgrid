package dev.weekgrid.gym

import kotlinx.serialization.Serializable

@Serializable
data class Exercise(
    val name: String,
    val sets: Int = 3,
    val reps: String = "10",
    val heavy: String? = null,   // second, heavier range like "6-8"
    val form: Boolean = false,   // form-first: progress by reps and control
    val cue: String? = null,     // short form reminder
    val step: Double? = null,    // weight jump for the "try more" tip
    val id: String = "",         // stable log key preserved across exercise renames
)

@Serializable
data class Workout(val id: String, val name: String, val exercises: List<Exercise> = emptyList())

@Serializable
data class SetLog(val kg: String = "", val reps: String = "", val at: Long = 0)

@Serializable
data class Machine(val id: String, val name: String, val mode: String = "up") // up = count up, down = countdown

@Serializable
data class CardioPlan(val machine: String, val min: Int = 10)

@Serializable
data class CardioLog(val machine: String, val name: String, val goal: Int, val secs: Int, val status: String)

@Serializable
data class WaterLog(val ml: Int, val at: Long, val type: String = "regular")

@Serializable
data class DayLog(
    val workoutId: String? = null,                      // picked for this day (overrides the schedule)
    val gym: Map<String, List<SetLog>> = emptyMap(),    // exercise key → sets
    val mode: Map<String, String> = emptyMap(),         // exercise key → heavy | form
    val extra: List<Exercise> = emptyList(),            // added for this day only
    val cardio: CardioLog? = null,
    val start: Long? = null,
    val end: Long? = null,
    val done: Boolean = false,
    val rest: Int? = null,
    val water: List<WaterLog> = emptyList(),
)

@Serializable
data class Settings(
    val rest: Int = 90,
    val pack: List<String> = listOf("Water bottle", "Towel", "Phone", "Earphones", "Keys", "Wallet or ID card", "Locker emptied"),
    val kgCustom: List<Double> = emptyList(),
    val sound: Boolean = true,
    val waterGoal: Int = 3000,
    val waterRegularGoal: Int = 2000,
    val waterGymGoal: Int = 1000,
    val waterRemind: Boolean = true,
    val waterRemindMl: Int = 400,
    val waterRemindHours: Int = 2,
    val waterRemindStartHour: Int = 7,
    val waterRemindEndHour: Int = 22,
    val motion: String = "full",
)

@Serializable
data class AppState(
    val workouts: List<Workout> = emptyList(),
    val schedule: Map<String, String> = emptyMap(),     // mon..sun → workout id (missing = rest day)
    val machines: List<Machine> = emptyList(),
    val cardioPlan: Map<String, CardioPlan> = emptyMap(),
    val logs: Map<String, DayLog> = emptyMap(),         // yyyy-MM-dd → log
    val settings: Settings = Settings(),
)

// Running cardio timer (kept outside the saved log until stopped)
@Serializable
data class CardioRun(val date: String, val machine: String, val goal: Int, val startedAt: Long = 0, val acc: Long = 0, val running: Boolean = false, val rang: Boolean = false)

// Running timed-exercise set (e.g. Plank, Farmer's carry)
@Serializable
data class HoldRun(
    val date: String,
    val key: String,
    val j: Int,
    val name: String,
    val sub: String = "",
    val kg: String = "",
    val total: Int,
    val end: Long = 0,
    val leftMs: Long = 0,
    val running: Boolean = true,
)
