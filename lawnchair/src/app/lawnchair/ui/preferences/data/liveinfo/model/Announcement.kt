package app.lawnchair.ui.preferences.data.liveinfo.model

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import app.lawnchair.ui.theme.Symbols
import com.android.launcher3.BuildConfig
import kotlinx.serialization.Serializable

@Serializable
data class Announcement(
    val text: String,
    val url: String? = null,
    private val active: Boolean = true,
    private val test: Boolean = false,
    private val channel: String? = null,
    private val icon: String? = null,
) {

    val id: AnnouncementId get() = text to url

    val iconVector: ImageVector
        @Composable
        get() = when (icon) {
            "bug-report" -> Symbols.BugReport
            "check-circle" -> Symbols.CheckCircle
            "error" -> Symbols.Error
            "favorite" -> Symbols.Favorite
            "feedback" -> Symbols.Feedback
            "forum" -> Symbols.Forum
            "hub" -> Symbols.Hub
            "loyalty" -> Symbols.Loyalty
            "priority-high" -> Symbols.PriorityHigh
            "privacy-tip" -> Symbols.PrivacyTip
            "sos" -> Symbols.Sos
            "star" -> Symbols.Star
            "support" -> Symbols.Support
            "warning" -> Symbols.Warning
            else -> Symbols.NewReleases
        }

    val shouldBeVisible
        get(): Boolean {
            if (active.not()) return false
            if (text.isBlank()) return false
            if (test) return false
            if (channel != null && channel != BuildConfig.FLAVOR_channel) return false
            return true
        }
}
