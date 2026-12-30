package app.linkgrab

import android.content.Context
import android.content.SharedPreferences

/** The user's settings. */
object Prefs {
    const val VISIBILITY = "visibility"
    const val LOWEST_VISIBILITY = 15
    private const val NORMAL_VISIBILITY = 40

    fun of(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    /** How solid the waiting icon looks, in percent. Never so low that the icon cannot be found. */
    fun visibility(context: Context): Int =
        of(context).getInt(VISIBILITY, NORMAL_VISIBILITY).coerceIn(LOWEST_VISIBILITY, 100)

    fun setVisibility(context: Context, percent: Int) =
        of(context).edit().putInt(VISIBILITY, percent.coerceIn(LOWEST_VISIBILITY, 100)).apply()
}
