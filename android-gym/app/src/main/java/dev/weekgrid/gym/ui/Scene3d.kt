package dev.weekgrid.gym.ui

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.weekgrid.gym.MOTION_FULL
import dev.weekgrid.gym.MOTION_LITE
import dev.weekgrid.gym.MOTION_OFF
import dev.weekgrid.gym.Pt3
import dev.weekgrid.gym.SCENE_GAP
import dev.weekgrid.gym.SceneCell
import dev.weekgrid.gym.Store
import dev.weekgrid.gym.buildSceneCells
import dev.weekgrid.gym.iso
import dev.weekgrid.gym.normMotion
import dev.weekgrid.gym.projectScenePoint
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.sin

private val SIDE_FACES = arrayOf(
    intArrayOf(0, 1, 5, 4),
    intArrayOf(1, 2, 6, 5),
    intArrayOf(2, 3, 7, 6),
    intArrayOf(3, 0, 4, 7),
)

private data class DepthCell(val cell: SceneCell, val height: Float, val depth: Float)

private fun shadeColor(base: Color, light: Float, alpha: Float): Color = Color(
    red = (base.red * light).coerceIn(0f, 1f),
    green = (base.green * light).coerceIn(0f, 1f),
    blue = (base.blue * light).coerceIn(0f, 1f),
    alpha = alpha.coerceIn(0f, 1f),
)

/**
 * Live 3D 8-week bar scene behind WeekGrid Gym screens, ported from WeekGrid's Svelte scene.js.
 * Unregisters sensors & pauses frame updates when backgrounded, and preserves continuous rotation across data updates.
 */
@Composable
fun SceneBackground(store: Store, focusDate: LocalDate, paused: Boolean = false) {
    val ctx = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val st = store.state
    val motion = normMotion(st.settings.motion)

    var isResumed by remember { mutableStateOf(true) }
    var today by remember { mutableStateOf(LocalDate.now()) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    isResumed = true
                    today = LocalDate.now()
                }
                Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val active = !paused && isResumed
    val todayStr = iso(today)
    val focusStr = iso(focusDate)
    val cells = remember(st.logs, st.workouts, st.schedule, st.cardioPlan, st.settings.waterGoal, todayStr) {
        buildSceneCells(st, today)
    }

    val latestCells by rememberUpdatedState(cells)
    val latestTodayStr by rememberUpdatedState(todayStr)
    val latestFocusStr by rememberUpdatedState(focusStr)

    var tiltTargetX by remember { mutableFloatStateOf(0f) }
    var tiltTargetY by remember { mutableFloatStateOf(0f) }
    var mx by remember { mutableFloatStateOf(0f) }
    var my by remember { mutableFloatStateOf(0f) }
    var timeSec by remember { mutableFloatStateOf(0f) }
    var frameTick by remember { mutableLongStateOf(0L) }
    val heights = remember { FloatArray(56) { 0.1f } }
    val path = remember { Path() }

    DisposableEffect(active, motion) {
        if (!active || motion != MOTION_FULL) {
            onDispose { }
        } else {
            var sm: SensorManager? = null
            var listener: SensorEventListener? = null
            runCatching {
                val mgr = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
                val accel = mgr?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
                if (mgr != null && accel != null) {
                    val l = object : SensorEventListener {
                        override fun onSensorChanged(event: SensorEvent?) {
                            val v = event?.values ?: return
                            if (v.size >= 2) {
                                tiltTargetX = (-v[0] / 12f).coerceIn(-0.5f, 0.5f)
                                tiltTargetY = ((v[1] - 4.5f) / 12f).coerceIn(-0.5f, 0.5f)
                            }
                        }
                        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
                    }
                    mgr.registerListener(l, accel, SensorManager.SENSOR_DELAY_UI)
                    sm = mgr
                    listener = l
                }
            }
            onDispose {
                runCatching { if (listener != null) sm?.unregisterListener(listener) }
            }
        }
    }

    // Immediate static height update when motion is OFF (without resetting timeSec)
    LaunchedEffect(cells, motion) {
        if (motion == MOTION_OFF) {
            cells.forEachIndexed { idx, c ->
                if (idx < heights.size) {
                    heights[idx] = when {
                        c.score >= 0f -> 0.16f + c.score * 2.45f
                        c.date == todayStr || c.date == focusStr -> 0.24f
                        else -> 0.10f
                    }
                }
            }
            frameTick++
        }
    }

    // Continuous frame loop keyed only on (active, motion) so logging sets/water never resets rotation
    LaunchedEffect(active, motion) {
        if (!active || motion == MOTION_OFF) return@LaunchedEffect

        val minStepNs = if (motion == MOTION_LITE) 66_000_000L else 32_000_000L
        var lastNs = 0L
        while (true) {
            withFrameNanos { nowNs ->
                if (lastNs == 0L) {
                    lastNs = nowNs
                } else if (nowNs - lastNs >= minStepNs) {
                    val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
                    lastNs = nowNs
                    timeSec += dt
                    mx += (tiltTargetX - mx) * 0.08f
                    my += (tiltTargetY - my) * 0.08f
                    val curCells = latestCells
                    val curToday = latestTodayStr
                    val curFocus = latestFocusStr
                    curCells.forEachIndexed { idx, c ->
                        if (idx < heights.size) {
                            val pulse = if (c.date == curFocus) 0.18f else 0f
                            val target = when {
                                c.score >= 0f -> 0.16f + c.score * 2.45f + pulse
                                c.date == curToday || c.date == curFocus -> 0.26f
                                else -> 0.10f
                            }
                            heights[idx] += (target - heights[idx]) * 0.10f
                        }
                    }
                    frameTick++
                }
            }
        }
    }

    Canvas(Modifier.fillMaxSize()) {
        val tick = frameTick
        if (tick < 0L || size.width < 4f || size.height < 4f) return@Canvas

        val w = size.width
        val h = size.height
        val sceneOpacity = if (motion == MOTION_OFF) 0.42f else 0.74f
        val yaw = -0.62f + (if (motion == MOTION_OFF) 0f else sin(timeSec * 0.14f) * 0.22f) + mx * 0.35f
        val pitch = 0.78f + my * 0.12f

        val sorted = ArrayList<DepthCell>(cells.size)
        for (i in cells.indices) {
            val c = cells[i]
            val x = c.col * SCENE_GAP
            val z = c.row * SCENE_GAP
            val barH = if (i < heights.size) heights[i] else 0.10f
            val center = projectScenePoint(x + 0.5f, 0f, z + 0.5f, w, h, yaw, pitch)
            sorted.add(DepthCell(c, barH, center.z))
        }
        sorted.sortByDescending { it.depth }

        val verts = Array(8) { Pt3(0f, 0f, 0f) }
        val restingSlate = Color(0xFF3E3E4A)

        for (item in sorted) {
            val c = item.cell
            val x = c.col * SCENE_GAP
            val z = c.row * SCENE_GAP
            val y = item.height
            verts[0] = projectScenePoint(x, 0f, z, w, h, yaw, pitch)
            verts[1] = projectScenePoint(x + 1f, 0f, z, w, h, yaw, pitch)
            verts[2] = projectScenePoint(x + 1f, 0f, z + 1f, w, h, yaw, pitch)
            verts[3] = projectScenePoint(x, 0f, z + 1f, w, h, yaw, pitch)
            verts[4] = projectScenePoint(x, y, z, w, h, yaw, pitch)
            verts[5] = projectScenePoint(x + 1f, y, z, w, h, yaw, pitch)
            verts[6] = projectScenePoint(x + 1f, y, z + 1f, w, h, yaw, pitch)
            verts[7] = projectScenePoint(x, y, z + 1f, w, h, yaw, pitch)

            val dayColor = C.dayColors[c.col.mod(7)]
            val isToday = c.date == todayStr
            val isFocus = c.date == focusStr
            val baseColor = if (c.score < 0f && !isToday && !isFocus) {
                Color(
                    red = restingSlate.red * 0.76f + dayColor.red * 0.24f,
                    green = restingSlate.green * 0.76f + dayColor.green * 0.24f,
                    blue = restingSlate.blue * 0.76f + dayColor.blue * 0.24f,
                    alpha = 1f,
                )
            } else {
                dayColor
            }
            val baseAlpha = (if (c.score < 0f && !isToday && !isFocus) 0.42f else (0.42f + c.score.coerceAtLeast(0.15f) * 0.58f)) * sceneOpacity

            var best1 = 0
            var best1Z = Float.POSITIVE_INFINITY
            var best2 = 1
            var best2Z = Float.POSITIVE_INFINITY
            for (fi in SIDE_FACES.indices) {
                val f = SIDE_FACES[fi]
                val avgZ = (verts[f[0]].z + verts[f[1]].z) * 0.5f
                if (avgZ < best1Z) {
                    best2 = best1; best2Z = best1Z
                    best1 = fi; best1Z = avgZ
                } else if (avgZ < best2Z) {
                    best2 = fi; best2Z = avgZ
                }
            }

            for (fi in intArrayOf(best2, best1)) {
                val f = SIDE_FACES[fi]
                path.reset()
                path.moveTo(verts[f[0]].x, verts[f[0]].y)
                path.lineTo(verts[f[1]].x, verts[f[1]].y)
                path.lineTo(verts[f[2]].x, verts[f[2]].y)
                path.lineTo(verts[f[3]].x, verts[f[3]].y)
                path.close()
                val light = if (fi % 2 == 1) 0.44f else 0.62f
                drawPath(path, shadeColor(baseColor, light, baseAlpha))
            }

            path.reset()
            path.moveTo(verts[4].x, verts[4].y)
            path.lineTo(verts[5].x, verts[5].y)
            path.lineTo(verts[6].x, verts[6].y)
            path.lineTo(verts[7].x, verts[7].y)
            path.close()
            drawPath(path, shadeColor(baseColor, 1f, baseAlpha))

            if (c.score >= 0.7f || isToday || isFocus) {
                val rimColor = if (isToday) Color.White else dayColor
                if (motion != MOTION_OFF) {
                    drawPath(
                        path,
                        color = dayColor.copy(alpha = 0.30f * sceneOpacity),
                        style = Stroke(width = 5.dp.toPx()),
                    )
                }
                drawPath(
                    path,
                    color = rimColor.copy(alpha = 0.90f * sceneOpacity),
                    style = Stroke(width = 1.4.dp.toPx()),
                )
            }
        }

        drawRect(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to Color(0x26000000),
                    0.52f to Color(0x99000000),
                    1.0f to Color(0xEB000000),
                ),
                center = Offset(w * 0.5f, h * 0.34f),
                radius = max(w, h) * 0.78f,
            ),
        )
    }
}
