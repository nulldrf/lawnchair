package app.lawnchair.ui.preferences.destinations

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.lawnchair.gestures.handlers.SleepMode
import app.lawnchair.preferences.getAdapter
import app.lawnchair.preferences2.preferenceManager2
import app.lawnchair.ui.preferences.LocalIsExpandedScreen
import app.lawnchair.ui.preferences.components.GestureHandlerPreference
import app.lawnchair.ui.preferences.components.controls.ListPreference
import app.lawnchair.ui.preferences.components.layout.PreferenceGroup
import app.lawnchair.ui.preferences.components.layout.PreferenceLayout
import app.lawnchair.ui.preferences.components.layout.ScrollAnchor
import app.lawnchair.ui.preferences.components.layout.ScrollKeys
import app.lawnchair.ui.preferences.components.layout.rememberPreferenceScrollState
import com.android.launcher3.R

@Composable
fun GesturePreferences(
    modifier: Modifier = Modifier,
) {
    val prefs = preferenceManager2()
    val scrollState = rememberPreferenceScrollState()
    PreferenceLayout(
        label = stringResource(id = R.string.gestures_label),
        backArrowVisible = !LocalIsExpandedScreen.current,
        modifier = modifier,
    ) {
        PreferenceGroup {
            ScrollAnchor(ScrollKeys.GESTURE_DOUBLE_TAP, scrollState) {
                GestureHandlerPreference(
                    adapter = prefs.doubleTapGestureHandler.getAdapter(),
                    label = stringResource(id = R.string.gesture_double_tap),
                )
            }
            ScrollAnchor(ScrollKeys.GESTURE_SWIPE_UP, scrollState) {
                GestureHandlerPreference(
                    adapter = prefs.swipeUpGestureHandler.getAdapter(),
                    label = stringResource(id = R.string.gesture_swipe_up),
                )
            }
            ScrollAnchor(ScrollKeys.GESTURE_SWIPE_DOWN, scrollState) {
                GestureHandlerPreference(
                    adapter = prefs.swipeDownGestureHandler.getAdapter(),
                    label = stringResource(id = R.string.gesture_swipe_down),
                )
            }
            ScrollAnchor(ScrollKeys.GESTURE_2F_UP, scrollState) {
                GestureHandlerPreference(
                    adapter = prefs.twoFingerSwipeUpGestureHandler.getAdapter(),
                    label = stringResource(id = R.string.gesture_two_finger_swipe_up),
                )
            }
            ScrollAnchor(ScrollKeys.GESTURE_2F_DOWN, scrollState) {
                GestureHandlerPreference(
                    adapter = prefs.twoFingerSwipeDownGestureHandler.getAdapter(),
                    label = stringResource(id = R.string.gesture_two_finger_swipe_down),
                )
            }
            ScrollAnchor(ScrollKeys.GESTURE_PINCH_IN, scrollState) {
                GestureHandlerPreference(
                    adapter = prefs.pinchInGestureHandler.getAdapter(),
                    label = stringResource(id = R.string.gesture_pinch_in),
                )
            }
            ScrollAnchor(ScrollKeys.GESTURE_PINCH_OUT, scrollState) {
                GestureHandlerPreference(
                    adapter = prefs.pinchOutGestureHandler.getAdapter(),
                    label = stringResource(id = R.string.gesture_pinch_out),
                )
            }
            ScrollAnchor(ScrollKeys.GESTURE_2F_ROTATE_CCW, scrollState) {
                GestureHandlerPreference(
                    adapter = prefs.twoFingerRotateCounterClockwiseGestureHandler.getAdapter(),
                    label = stringResource(id = R.string.gesture_two_finger_rotate_ccw),
                )
            }
            ScrollAnchor(ScrollKeys.GESTURE_2F_ROTATE_CW, scrollState) {
                GestureHandlerPreference(
                    adapter = prefs.twoFingerRotateClockwiseGestureHandler.getAdapter(),
                    label = stringResource(id = R.string.gesture_two_finger_rotate_cw),
                )
            }
            ScrollAnchor(ScrollKeys.GESTURE_HOME, scrollState) {
                GestureHandlerPreference(
                    adapter = prefs.homePressGestureHandler.getAdapter(),
                    label = stringResource(id = R.string.gesture_home_tap),
                )
            }
            ScrollAnchor(ScrollKeys.GESTURE_BACK, scrollState) {
                GestureHandlerPreference(
                    adapter = prefs.backPressGestureHandler.getAdapter(),
                    label = stringResource(id = R.string.gesture_back_tap),
                )
            }
        }
        PreferenceGroup(heading = stringResource(id = R.string.sleep_mode_label)) {
            ScrollAnchor(ScrollKeys.GESTURE_SLEEP_MODE, scrollState) {
                ListPreference(
                    adapter = prefs.sleepMode.getAdapter(),
                    entries = SleepMode.entries(),
                    label = stringResource(id = R.string.sleep_mode_label),
                )
            }
        }
    }
}
