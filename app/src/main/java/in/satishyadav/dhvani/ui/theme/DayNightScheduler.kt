package `in`.satishyadav.dhvani.ui.theme

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZonedDateTime

/**
 * Computes and observes the 06:00 AM / 06:00 PM Day/Night schedule.
 * - Daylight window: 06:00:00 .. 17:59:59 local time
 * - Night window:    18:00:00 .. 05:59:59 local time
 */
object DayNightScheduler {
    const val DAY_START_HOUR = 6
    const val NIGHT_START_HOUR = 18

    fun isNightNow(now: ZonedDateTime = ZonedDateTime.now()): Boolean {
        val hour = now.hour
        return hour < DAY_START_HOUR || hour >= NIGHT_START_HOUR
    }

    fun millisUntilNextBoundary(now: ZonedDateTime = ZonedDateTime.now()): Long {
        val nextBoundary = when {
            now.hour < DAY_START_HOUR -> {
                now.withHour(DAY_START_HOUR).withMinute(0).withSecond(0).withNano(0)
            }
            now.hour < NIGHT_START_HOUR -> {
                now.withHour(NIGHT_START_HOUR).withMinute(0).withSecond(0).withNano(0)
            }
            else -> {
                now.plusDays(1).withHour(DAY_START_HOUR).withMinute(0).withSecond(0).withNano(0)
            }
        }
        return Duration.between(now, nextBoundary).toMillis().coerceAtLeast(500L)
    }
}

/**
 * Lifecycle-aware state that tracks whether the current local clock is in the Night window
 * (18:00–05:59). Automatically re-evaluates at exact 06:00 / 18:00 boundaries, on lifecycle
 * resume, and whenever system time, timezone, or date changes.
 */
@Composable
fun rememberScheduledIsNight(enabled: Boolean): State<Boolean> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val isNightState = remember { mutableStateOf(DayNightScheduler.isNightNow()) }

    DisposableEffect(enabled, lifecycleOwner, context) {
        if (!enabled) {
            onDispose { }
        } else {
            val scope = CoroutineScope(Dispatchers.Main.immediate)
            var timerJob: Job? = null

            fun rescheduleBoundaryTimer() {
                isNightState.value = DayNightScheduler.isNightNow()
                timerJob?.cancel()
                timerJob = scope.launch {
                    while (true) {
                        val waitMs = DayNightScheduler.millisUntilNextBoundary()
                        delay(waitMs)
                        isNightState.value = DayNightScheduler.isNightNow()
                    }
                }
            }

            val timeReceiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    when (intent?.action) {
                        Intent.ACTION_TIME_CHANGED,
                        Intent.ACTION_TIMEZONE_CHANGED,
                        Intent.ACTION_DATE_CHANGED -> rescheduleBoundaryTimer()
                    }
                }
            }

            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_TIME_CHANGED)
                addAction(Intent.ACTION_TIMEZONE_CHANGED)
                addAction(Intent.ACTION_DATE_CHANGED)
            }
            ContextCompat.registerReceiver(
                context,
                timeReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )

            val lifecycleObserver = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> rescheduleBoundaryTimer()
                    Lifecycle.Event.ON_PAUSE -> timerJob?.cancel()
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(lifecycleObserver)
            rescheduleBoundaryTimer()

            onDispose {
                timerJob?.cancel()
                lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
                runCatching { context.unregisterReceiver(timeReceiver) }
            }
        }
    }

    return isNightState
}
