package app.lawnchair.smartspace.model

import androidx.annotation.StringRes
import app.lawnchair.util.toTitleCase
import com.android.launcher3.R
import java.util.Locale

/**
 * Controls how custom Smartspace date/time text is capitalized.
 */
sealed class SmartspaceCapitalization(@StringRes val nameResourceId: Int) {

    fun applyTo(text: String, locale: Locale): String = when (this) {
        Default -> text
        Titlecase -> text.toTitleCase(locale)
        Uppercase -> text.uppercase(locale)
        Lowercase -> text.lowercase(locale)
    }

    companion object {
        fun fromString(value: String): SmartspaceCapitalization = when (value) {
            "titlecase" -> Titlecase
            "uppercase" -> Uppercase
            "lowercase" -> Lowercase
            else -> Default
        }

        fun values() = listOf(Default, Titlecase, Uppercase, Lowercase)
    }

    data object Default : SmartspaceCapitalization(nameResourceId = R.string.smartspace_capitalization_default) {
        override fun toString() = "default"
    }

    data object Titlecase : SmartspaceCapitalization(nameResourceId = R.string.smartspace_capitalization_titlecase) {
        override fun toString() = "titlecase"
    }

    data object Uppercase : SmartspaceCapitalization(nameResourceId = R.string.smartspace_capitalization_uppercase) {
        override fun toString() = "uppercase"
    }

    data object Lowercase : SmartspaceCapitalization(nameResourceId = R.string.smartspace_capitalization_lowercase) {
        override fun toString() = "lowercase"
    }
}
