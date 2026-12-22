package dev.weekgrid.gym

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.weekgrid.gym.ui.C
import dev.weekgrid.gym.ui.GymTheme
import dev.weekgrid.gym.ui.HistoryScreen
import dev.weekgrid.gym.ui.RestBar
import dev.weekgrid.gym.ui.SceneBackground
import dev.weekgrid.gym.ui.SettingsScreen
import dev.weekgrid.gym.ui.T
import dev.weekgrid.gym.ui.TimerRingOverlay
import dev.weekgrid.gym.ui.TodayScreen
import dev.weekgrid.gym.ui.WorkoutEditor
import dev.weekgrid.gym.ui.WorkoutScreen
import java.time.LocalDate

sealed interface Screen {
    data object Today : Screen
    data object History : Screen
    data object Settings : Screen
    data class Log(val date: LocalDate) : Screen
    data class Edit(val id: String) : Screen
}

object App {
    lateinit var store: Store
    @Volatile var foreground: Boolean = false
    fun isReady(): Boolean = ::store.isInitialized
}

class MainActivity : ComponentActivity() {
    private val notifPermLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && App.isReady()) {
            syncGymNotifications(applicationContext, App.store)
            syncWaterReminder(applicationContext, App.store.state.settings, forceReschedule = false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(C.bg.toArgb()), SystemBarStyle.dark(C.bg.toArgb()))
        createNotificationChannels(applicationContext)
        val alreadyReady = App.isReady()
        if (!alreadyReady) {
            App.store = Store(applicationContext)
        } else {
            syncGymNotifications(applicationContext, App.store)
            syncWaterReminder(applicationContext, App.store.state.settings, forceReschedule = false)
        }
        if (Build.VERSION.SDK_INT >= 33 && !canPostNotifications(applicationContext)) {
            runCatching { notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        setContent { GymTheme { Root(App.store) } }
    }

    override fun onResume() {
        super.onResume()
        App.foreground = true
        if (App.isReady()) {
            cancelTimerDoneAlert(applicationContext)
            syncGymNotifications(applicationContext, App.store)
        }
    }

    override fun onPause() {
        App.foreground = false
        if (App.isReady()) App.store.flush()
        super.onPause()
    }

    override fun onStop() {
        if (App.isReady()) App.store.flush()
        super.onStop()
    }
}

@Composable
fun Root(store: Store) {
    val stack = remember { mutableStateListOf<Screen>(Screen.Today) }
    val top = stack.last()
    val tabs = listOf(Screen.Today to "Today", Screen.History to "History", Screen.Settings to "Settings")
    var pendingOpenKey by remember { mutableStateOf<String?>(null) }

    fun go(s: Screen) { stack.add(s) }
    fun back() {
        if (store.dialOpen) {
            store.hideDial()
            return
        }
        if (stack.size > 1) {
            stack.removeAt(stack.lastIndex)
        }
    }
    BackHandler(enabled = stack.size > 1 && !store.dialOpen) { back() }

    Box(Modifier.fillMaxSize().background(C.bg)) {
        SceneBackground(
            store = store,
            focusDate = (top as? Screen.Log)?.date ?: LocalDate.now(),
            paused = top is Screen.Log || store.dialOpen,
        )
        Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    AnimatedContent(
                        targetState = top,
                        transitionSpec = {
                            val deeper = targetState is Screen.Log || targetState is Screen.Edit
                            val shallower = initialState is Screen.Log || initialState is Screen.Edit
                            when {
                                deeper -> (slideInHorizontally(tween(320)) { it / 3 } + fadeIn(tween(320))) togetherWith fadeOut(tween(200))
                                shallower -> fadeIn(tween(250)) togetherWith (slideOutHorizontally(tween(280)) { it / 3 } + fadeOut(tween(220)))
                                else -> fadeIn(tween(220)) togetherWith fadeOut(tween(160))
                            }
                        },
                        label = "screens",
                    ) { s ->
                        when (s) {
                            Screen.Today -> TodayScreen(store) { go(Screen.Log(it)) }
                            Screen.History -> HistoryScreen(store) { go(Screen.Log(it)) }
                            Screen.Settings -> SettingsScreen(store) { go(Screen.Edit(it)) }
                            is Screen.Log -> WorkoutScreen(
                                store = store,
                                d = s.date,
                                back = ::back,
                                pendingOpenKey = pendingOpenKey,
                                onConsumeOpenKey = { pendingOpenKey = null },
                            )
                            is Screen.Edit -> WorkoutEditor(store, s.id, ::back)
                        }
                    }
                }
                if (top !is Screen.Log && top !is Screen.Edit) {
                    RestBar(store, Modifier.fillMaxWidth())
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 34.dp, vertical = 10.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(C.glassSolid)
                            .border(1.dp, C.rim, RoundedCornerShape(18.dp))
                            .padding(4.dp),
                    ) {
                        tabs.forEach { (s, name) ->
                            val sel = top == s
                            val ink = when (s) {
                                Screen.Today -> C.mint
                                Screen.History -> C.dayColors[0]
                                else -> C.dayColors[6]
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(if (sel) ink.copy(alpha = 0.16f) else C.bg.copy(alpha = 0f))
                                    .then(if (sel) Modifier.border(1.dp, ink.copy(alpha = 0.45f), RoundedCornerShape(13.dp)) else Modifier)
                                    .clickable { stack.clear(); stack.add(s) }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                T(name, 14.sp, if (sel) ink else C.muted, if (sel) FontWeight.Bold else FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
        TimerRingOverlay(
            store = store,
            activeDate = (top as? Screen.Log)?.date ?: LocalDate.now(),
            onHoldTransition = { nextKey -> pendingOpenKey = nextKey },
        )
    }
}
