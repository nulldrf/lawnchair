package app.lawnchair.theme.color.tokens

import android.content.Context
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached

fun ColorToken.setAlpha(alpha: Float) = SetAlphaColorToken(this, alpha)
fun ColorToken.setLStar(lStar: Double) = SetLStarColorToken(this, lStar)
fun ColorToken.withContext(transform: ColorToken.(Context) -> ColorToken) = WithContextColorToken(this, transform)
inline fun ColorToken.withPreferences(
    crossinline transform: ColorToken.(PreferenceManager2) -> ColorToken,
) = withContext { context ->
    val prefs = PreferenceManager2.getInstance(context)
    transform(this, prefs)
}

fun ColorToken.amoledDark(amoledColor: Long): ColorToken = withPreferences { prefs ->
    if (prefs.amoledDarkTheme.firstCached()) StaticColorToken(amoledColor) else this
}
