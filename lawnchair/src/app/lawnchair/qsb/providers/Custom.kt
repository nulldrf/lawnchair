package app.lawnchair.qsb.providers

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.qsb.ThemingMethod
import app.lawnchair.resolveIntent
import app.lawnchair.search.algorithms.engine.provider.web.SearXNGWebSearchProvider
import com.android.launcher3.Launcher
import com.android.launcher3.R
import com.patrykmichalik.opto.core.first

/**
 * A [QsbSearchProvider] that opens a user-defined website URL (e.g. a self-hosted SearXNG
 * instance, Whoogle, 4get, or intranet search engine).
 */
data object Custom : QsbSearchProvider(
    id = "custom",
    name = R.string.search_provider_custom,
    icon = R.drawable.ic_qsb_search,
    themedIcon = R.drawable.ic_qsb_search,
    themingMethod = ThemingMethod.TINT,
    packageName = "",
    website = "",
    type = QsbSearchProviderType.WEBSITE,
    category = QsbSearchProviderCategory.SEARCH,
) {
    override suspend fun launch(launcher: Launcher, forceWebsite: Boolean) {
        val prefs = PreferenceManager2.getInstance(launcher)
        val rawUrl = prefs.hotseatQsbCustomUrl.first().trim()
        if (!SearXNGWebSearchProvider.isValidInstanceUrl(rawUrl)) {
            Toast.makeText(
                launcher,
                launcher.getString(R.string.custom_qsb_url_not_configured),
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(rawUrl)).addFlags(INTENT_FLAGS)
        if (launcher.resolveIntent(intent) != null) {
            launcher.startActivity(intent)
        }
    }
}
