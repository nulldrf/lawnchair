package app.lawnchair.views.overlay

import android.annotation.StringRes
import com.android.launcher3.R

/**
 * Controls the overlay/animation shown when closing an app (returning to launcher).
 * Works standalone on Home return across all OEMs (without Quickstep or GestureNavContract)
 * and also serves as the optional overlay when GestureNavContract is active.
 */
enum class FullScreenOverlayMode(val value: String, @StringRes val labelRes: Int) {
    NONE("none", R.string.overlay_none),
    LAUNCHER3("launcher3", R.string.overlay_launcher3),
    FADE_IN("fade_in", R.string.overlay_fade_in),
    SUCK_IN("suck_in", R.string.overlay_suck_in),
    ;

    companion object {
        fun fromValue(value: String): FullScreenOverlayMode {
            return entries.find { it.value == value } ?: FADE_IN
        }
    }
}
