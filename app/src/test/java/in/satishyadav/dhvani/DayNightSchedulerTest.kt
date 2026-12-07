package `in`.satishyadav.dhvani

import androidx.compose.ui.graphics.Color
import `in`.satishyadav.dhvani.ui.theme.DayNightScheduler
import `in`.satishyadav.dhvani.ui.theme.ThemeFamily
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class DayNightSchedulerTest {

    private val zone: ZoneId = ZoneId.of("Asia/Kolkata")
    private val sampleDate: LocalDate = LocalDate.of(2026, 12, 7)

    private fun atTime(hour: Int, minute: Int): ZonedDateTime =
        ZonedDateTime.of(sampleDate, LocalTime.of(hour, minute, 0), zone)

    @Test
    fun boundary0559ResolvesToNightEspresso() {
        val now = atTime(5, 59)
        val isNight = DayNightScheduler.isNightNow(now)
        assertTrue(isNight)

        val scheme = if (isNight) {
            ThemeFamily.COFFEE.nightColorScheme
        } else {
            ThemeFamily.COFFEE.dayColorScheme
        }
        assertEquals(Color(0xFF18110D), scheme.background)
        assertEquals(Color(0xFF261B14), scheme.surface)
        assertEquals(Color(0xFFDFB48C), scheme.primary)
        assertEquals(Color(0xFFF4ECE4), scheme.onSurface)
        assertEquals(60_000L, DayNightScheduler.millisUntilNextBoundary(now))
    }

    @Test
    fun boundary0600ResolvesToDaylightLatte() {
        val now = atTime(6, 0)
        val isNight = DayNightScheduler.isNightNow(now)
        assertFalse(isNight)

        val scheme = if (isNight) {
            ThemeFamily.COFFEE.nightColorScheme
        } else {
            ThemeFamily.COFFEE.dayColorScheme
        }
        assertEquals(Color(0xFFFAF4EE), scheme.background)
        assertEquals(Color(0xFFEFE4D8), scheme.surface)
        assertEquals(Color(0xFF5C341E), scheme.primary)
        assertEquals(Color(0xFF23150D), scheme.onSurface)
        assertEquals(12 * 60 * 60 * 1000L, DayNightScheduler.millisUntilNextBoundary(now))
    }

    @Test
    fun boundary1759ResolvesToDaylightLatte() {
        val now = atTime(17, 59)
        val isNight = DayNightScheduler.isNightNow(now)
        assertFalse(isNight)

        val scheme = if (isNight) {
            ThemeFamily.COFFEE.nightColorScheme
        } else {
            ThemeFamily.COFFEE.dayColorScheme
        }
        assertEquals(Color(0xFFFAF4EE), scheme.background)
        assertEquals(Color(0xFF5C341E), scheme.primary)
        assertEquals(60_000L, DayNightScheduler.millisUntilNextBoundary(now))
    }

    @Test
    fun boundary1800ResolvesToNightEspresso() {
        val now = atTime(18, 0)
        val isNight = DayNightScheduler.isNightNow(now)
        assertTrue(isNight)

        val scheme = if (isNight) {
            ThemeFamily.COFFEE.nightColorScheme
        } else {
            ThemeFamily.COFFEE.dayColorScheme
        }
        assertEquals(Color(0xFF18110D), scheme.background)
        assertEquals(Color(0xFFDFB48C), scheme.primary)
        assertEquals(12 * 60 * 60 * 1000L, DayNightScheduler.millisUntilNextBoundary(now))
    }
}
