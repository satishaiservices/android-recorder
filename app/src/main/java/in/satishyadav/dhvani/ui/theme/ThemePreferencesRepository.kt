package `in`.satishyadav.dhvani.ui.theme

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.themeDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "dhvani_theme_preferences"
)

data class ThemePreferences(
    val family: ThemeFamily = ThemeFamily.COFFEE,
    val mode: ThemeMode = ThemeMode.AUTO
)

/**
 * Persists the user's selected [ThemeFamily] and [ThemeMode] offline using DataStore Preferences.
 */
class ThemePreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_FAMILY = stringPreferencesKey("theme_family")
        val THEME_MODE = stringPreferencesKey("theme_mode")
    }

    val themePreferences: Flow<ThemePreferences> = context.themeDataStore.data.map { prefs ->
        ThemePreferences(
            family = ThemeFamily.fromId(prefs[Keys.THEME_FAMILY]),
            mode = ThemeMode.fromId(prefs[Keys.THEME_MODE])
        )
    }

    suspend fun setThemeFamily(family: ThemeFamily) {
        context.themeDataStore.edit { prefs ->
            prefs[Keys.THEME_FAMILY] = family.id
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.themeDataStore.edit { prefs ->
            prefs[Keys.THEME_MODE] = mode.id
        }
    }

    suspend fun toggleDayNightInstant(currentlyDark: Boolean) {
        val nextMode = if (currentlyDark) ThemeMode.DAY else ThemeMode.NIGHT
        setThemeMode(nextMode)
    }
}
