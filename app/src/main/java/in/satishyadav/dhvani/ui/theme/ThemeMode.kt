package `in`.satishyadav.dhvani.ui.theme

/**
 * Day/Night appearance mode.
 * - [AUTO]: Switches automatically at 06:00 (Day) and 18:00 (Night).
 * - [DAY]: Forces the Daylight variant of the selected [ThemeFamily].
 * - [NIGHT]: Forces the Night variant of the selected [ThemeFamily].
 */
enum class ThemeMode(val id: String, val label: String) {
    AUTO("auto", "Auto (06:00 / 18:00)"),
    DAY("day", "Daylight"),
    NIGHT("night", "Night");

    companion object {
        fun fromId(id: String?): ThemeMode =
            entries.firstOrNull { it.id == id } ?: AUTO
    }
}
