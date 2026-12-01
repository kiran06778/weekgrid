package dev.weekgrid.gym.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import dev.weekgrid.gym.Store
import dev.weekgrid.gym.WATER_GYM
import dev.weekgrid.gym.WATER_PRESETS
import dev.weekgrid.gym.WATER_REGULAR
import dev.weekgrid.gym.WaterLog
import dev.weekgrid.gym.cleanMl
import dev.weekgrid.gym.cleanWaterGoal
import dev.weekgrid.gym.iso
import dev.weekgrid.gym.sessionStarted
import dev.weekgrid.gym.waterProgress
import dev.weekgrid.gym.waterSummary
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val WATER_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")

private fun fmtWaterTime(at: Long): String =
    Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(WATER_TIME_FMT)

/**
 * Single straight horizontal line filling left-to-right from 0 ml toward the goal endpoint.
 */
@Composable
fun WaterGoalLine(
    title: String,
    currentMl: Int,
    goalMl: Int,
    color: Color,
    subtitle: String? = null,
    muted: Boolean = false,
) {
    val hit = goalMl > 0 && currentMl >= goalMl
    val activeColor = if (hit) C.mint else color
    val frac by animateFloatAsState(waterProgress(currentMl, goalMl), tween(400), label = "waterLine")

    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T(title, 13.sp, if (muted) C.muted else C.text, FontWeight.SemiBold)
                if (!subtitle.isNullOrBlank()) {
                    T(subtitle, 11.sp, C.dim)
                }
            }
            T(
                "$currentMl / $goalMl ml",
                13.sp,
                if (hit) C.mint else if (muted) C.dim else C.text,
                FontWeight.Bold,
            )
        }
        Spacer(Modifier.height(4.dp))
        Canvas(Modifier.fillMaxWidth().height(18.dp)) {
            val cy = size.height / 2f
            val r = 5.dp.toPx()
            val startX = r
            val endX = (size.width - r).coerceAtLeast(startX + 1f)
            val strokePx = 5.dp.toPx()

            drawLine(
                color = C.line,
                start = Offset(startX, cy),
                end = Offset(endX, cy),
                strokeWidth = strokePx,
                cap = StrokeCap.Round,
            )

            if (frac > 0f) {
                val fillX = startX + (endX - startX) * frac
                drawLine(
                    color = activeColor,
                    start = Offset(startX, cy),
                    end = Offset(fillX, cy),
                    strokeWidth = strokePx,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = activeColor,
                    radius = r,
                    center = Offset(fillX, cy),
                )
            }

            if (hit) {
                drawCircle(color = C.mint, radius = r, center = Offset(endX, cy))
            } else {
                drawCircle(
                    color = C.muted.copy(alpha = 0.6f),
                    radius = r,
                    center = Offset(endX, cy),
                    style = Stroke(width = 1.8.dp.toPx()),
                )
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            T("0 ml", 10.sp, C.dim)
            T(if (hit) "Goal reached ✓" else "$goalMl ml", 10.sp, if (hit) C.mint else C.dim)
        }
    }
}

@Composable
private fun WaterLogRow(entry: WaterLog, showType: Boolean, onRemove: () -> Unit) {
    val isGym = entry.type == WATER_GYM
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(C.raise2)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        T(fmtWaterTime(entry.at), 12.sp, C.muted, modifier = Modifier.width(68.dp))
        T("${entry.ml} ml", 14.sp, C.text, FontWeight.Bold, modifier = Modifier.weight(1f))
        if (showType) {
            val tagColor = if (isGym) C.gym else C.sky
            T(
                if (isGym) "Gym" else "Regular",
                10.sp,
                tagColor,
                FontWeight.Bold,
                Modifier
                    .padding(end = 8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(tagColor.copy(alpha = 0.14f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
        T(
            "Remove",
            12.sp,
            C.coral,
            FontWeight.SemiBold,
            Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable(onClick = onRemove)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

/**
 * Daily water intake card on TodayScreen with separate visualizations for
 * Daily Total, Regular, and Gym Session, plus quick/custom logging and timestamped log entries.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WaterCard(store: Store, d: LocalDate) {
    val ctx = LocalContext.current
    val date = iso(d)
    val st = store.state
    val ws = waterSummary(st, date)
    val entries = st.logs[date]?.water ?: emptyList()
    val canGym = sessionStarted(st, date)

    var selectedType by remember(date) { mutableStateOf(WATER_REGULAR) }
    val activeType = if (selectedType == WATER_GYM && canGym) WATER_GYM else WATER_REGULAR
    var customMl by remember(date) { mutableStateOf("") }
    var showGoals by remember { mutableStateOf(false) }
    var showAll by remember(date) { mutableStateOf(false) }

    Panel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("Water intake")
                T("${ws.total} ml", 22.sp, C.water, FontWeight.Bold)
            }
            T(
                "Edit goals",
                12.sp,
                C.water,
                FontWeight.SemiBold,
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(C.water.copy(alpha = 0.12f))
                    .border(1.dp, C.water.copy(alpha = 0.4f), RoundedCornerShape(50))
                    .clickable { showGoals = true }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
        }

        Spacer(Modifier.height(14.dp))
        WaterGoalLine("Daily total", ws.total, st.settings.waterGoal, C.water)
        Spacer(Modifier.height(12.dp))
        WaterGoalLine("Regular", ws.regular, st.settings.waterRegularGoal, C.sky)
        Spacer(Modifier.height(12.dp))
        WaterGoalLine(
            "Gym session",
            ws.gym,
            st.settings.waterGymGoal,
            C.gym,
            subtitle = if (!canGym && ws.gym == 0) "Unlocks when session starts" else null,
            muted = !canGym && ws.gym == 0,
        )

        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Chip("Regular", activeType == WATER_REGULAR, { selectedType = WATER_REGULAR }, color = C.sky)
            if (canGym) {
                Chip("Gym session", activeType == WATER_GYM, { selectedType = WATER_GYM }, color = C.gym)
            } else {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(C.raise2)
                        .border(1.dp, C.line, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    T("Gym · start session", 12.sp, C.dim, FontWeight.SemiBold)
                }
            }
        }

        Spacer(Modifier.height(10.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WATER_PRESETS.forEach { ml ->
                Chip(
                    "+$ml ml",
                    false,
                    {
                        if (store.addWater(date, ml, activeType)) buzz(ctx, 12)
                    },
                    color = if (activeType == WATER_GYM) C.gym else C.water,
                )
            }
        }

        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            val addCustom = {
                cleanMl(customMl)?.let { ml ->
                    if (store.addWater(date, ml, activeType)) {
                        customMl = ""
                        buzz(ctx, 12)
                    }
                }
                Unit
            }
            Field(
                customMl,
                { customMl = it.filter(Char::isDigit).take(5) },
                Modifier.weight(1f),
                "Custom ml (e.g. 350)",
                number = true,
                size = 14.sp,
                onDone = addCustom,
            )
            Btn(
                "Add",
                addCustom,
                primary = true,
                color = if (activeType == WATER_GYM) C.gym else C.water,
                enabled = cleanMl(customMl) != null,
                small = true,
            )
        }

        if (entries.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T("Logged today (${entries.size})", 12.sp, C.muted, FontWeight.Bold, modifier = Modifier.weight(1f))
                if (entries.size > 4) {
                    T(
                        if (showAll) "Show less" else "Show all",
                        12.sp,
                        C.water,
                        FontWeight.SemiBold,
                        Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { showAll = !showAll }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            val indexed = entries.withIndex().toList().asReversed()
            val visible = if (showAll || indexed.size <= 4) indexed else indexed.take(4)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                visible.forEach { (idx, entry) ->
                    WaterLogRow(entry, showType = true) { store.removeWater(date, idx) }
                }
            }
        }
    }

    if (showGoals) WaterGoalsDialog(store) { showGoals = false }
}

/**
 * Quick dialog to log Gym Session water during active workout timers (warmup, rest, session clock).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GymWaterDialog(store: Store, date: String, close: () -> Unit) {
    val ctx = LocalContext.current
    val st = store.state
    val ws = waterSummary(st, date)
    val gymEntries = (st.logs[date]?.water ?: emptyList()).withIndex().filter { it.value.type == WATER_GYM }.asReversed()
    var customMl by remember(date) { mutableStateOf("") }

    Dialog(onDismissRequest = close) {
        Panel(bg = C.surface, pad = 20.dp) {
            T("Gym water", 22.sp, weight = FontWeight.Bold)
            T("Added to your gym session and daily total.", 13.sp, C.muted)
            Spacer(Modifier.height(14.dp))
            WaterGoalLine("Gym session", ws.gym, st.settings.waterGymGoal, C.gym)
            Spacer(Modifier.height(10.dp))
            WaterGoalLine("Daily total", ws.total, st.settings.waterGoal, C.water)
            Spacer(Modifier.height(14.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WATER_PRESETS.forEach { ml ->
                    Chip("+$ml ml", false, {
                        if (store.addWater(date, ml, WATER_GYM)) buzz(ctx, 12)
                    })
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                val addCustom = {
                    cleanMl(customMl)?.let { ml ->
                        if (store.addWater(date, ml, WATER_GYM)) {
                            customMl = ""
                            buzz(ctx, 12)
                        }
                    }
                    Unit
                }
                Field(
                    customMl,
                    { customMl = it.filter(Char::isDigit).take(5) },
                    Modifier.weight(1f),
                    "Custom ml",
                    number = true,
                    size = 14.sp,
                    onDone = addCustom,
                )
                Btn("Add", addCustom, primary = true, enabled = cleanMl(customMl) != null, small = true)
            }

            if (gymEntries.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                T("This session", 11.sp, C.muted, FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    gymEntries.take(3).forEach { (idx, entry) ->
                        WaterLogRow(entry, showType = false) { store.removeWater(date, idx) }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Btn("Done", close, Modifier.fillMaxWidth(), primary = true, color = C.water)
        }
    }
}

/**
 * Dialog for editing Daily Total, Regular, and Gym Session water intake goals in ml.
 */
@Composable
fun WaterGoalsDialog(store: Store, close: () -> Unit) {
    val s = store.state.settings
    var total by remember { mutableStateOf(s.waterGoal.toString()) }
    var regular by remember { mutableStateOf(s.waterRegularGoal.toString()) }
    var gym by remember { mutableStateOf(s.waterGymGoal.toString()) }
    var err by remember { mutableStateOf("") }

    val regVal = cleanWaterGoal(regular)
    val gymVal = cleanWaterGoal(gym)
    val totVal = cleanWaterGoal(total)

    Dialog(onDismissRequest = close) {
        Panel(bg = C.surface, pad = 20.dp) {
            T("Water goals", 22.sp, weight = FontWeight.Bold)
            T("Set custom targets in ml anytime.", 13.sp, C.muted)
            Spacer(Modifier.height(14.dp))

            Label("Daily total goal (ml)")
            Field(total, { total = it.filter(Char::isDigit).take(5); err = "" }, Modifier.fillMaxWidth(), "3000", number = true)
            Spacer(Modifier.height(10.dp))

            Label("Regular goal (ml)")
            Field(regular, { regular = it.filter(Char::isDigit).take(5); err = "" }, Modifier.fillMaxWidth(), "2000", number = true)
            Spacer(Modifier.height(10.dp))

            Label("Gym session goal (ml)")
            Field(gym, { gym = it.filter(Char::isDigit).take(5); err = "" }, Modifier.fillMaxWidth(), "1000", number = true)

            if (regVal != null && gymVal != null && regVal + gymVal != totVal) {
                Spacer(Modifier.height(10.dp))
                Chip(
                    "Set total = ${regVal + gymVal} ml (Regular + Gym)",
                    false,
                    { total = (regVal + gymVal).toString(); err = "" },
                    color = C.water,
                )
            }

            if (err.isNotEmpty()) {
                T(err, 12.sp, C.coral, modifier = Modifier.padding(top = 8.dp))
            }

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Btn("Cancel", close, Modifier.weight(1f))
                Btn(
                    "Save",
                    {
                        val t = cleanWaterGoal(total)
                        val r = cleanWaterGoal(regular)
                        val g = cleanWaterGoal(gym)
                        if (t == null || r == null || g == null) {
                            err = "Enter goals between 100 and 20000 ml"
                        } else {
                            store.setWaterGoals(t, r, g)
                            close()
                        }
                    },
                    Modifier.weight(1f),
                    primary = true,
                    color = C.water,
                )
            }
        }
    }
}
