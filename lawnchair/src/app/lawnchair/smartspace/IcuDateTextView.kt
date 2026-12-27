package app.lawnchair.smartspace

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.icu.text.DateFormat
import android.icu.text.DateFormatSymbols
import android.icu.text.DisplayContext
import android.icu.text.SimpleDateFormat
import android.os.SystemClock
import android.text.format.DateFormat.is24HourFormat
import android.util.AttributeSet
import android.util.Log
import android.view.View
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.smartspace.model.SmartspaceCalendar
import app.lawnchair.smartspace.model.SmartspaceCapitalization
import app.lawnchair.smartspace.model.SmartspaceTimeFormat
import app.lawnchair.util.broadcastReceiverFlow
import app.lawnchair.util.createCustomDateTimeFormat
import app.lawnchair.util.repeatOnAttached
import app.lawnchair.util.resolveCustomDateTimeLocale
import app.lawnchair.util.subscribeBlocking
import com.android.launcher3.R
import java.util.Locale
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

typealias FormatterFunction = (Long) -> String

// Thursday and Sunday omit the ZWNJ character in ICU,
// and AM/PM includes a trailing period.
// Override for better rendering.
private val PERSIAN_WEEKDAYS = arrayOf(
    "",
    "یک\u200Cشنبه",
    "دوشنبه",
    "سه\u200Cشنبه",
    "چهارشنبه",
    "پنج\u200Cشنبه",
    "جمعه",
    "شنبه",
)
private val PERSIAN_AM_PM = arrayOf("ق.ظ", "ب.ظ")

class IcuDateTextView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : DoubleShadowTextView(context, attrs) {

    private val prefs = PreferenceManager2.getInstance(context)
    private var calendar: SmartspaceCalendar? = null
    private lateinit var dateTimeOptions: DateTimeOptions
    private var customDateTimeOptions = CustomDateTimeOptions()
    private var formatterFunction: FormatterFunction? = null
    private val ticker = this::onTimeTick

    init {
        repeatOnAttached {
            val calendarFlow = prefs.smartspaceCalendar.get()
            val optionsFlow = DateTimeOptions.fromPrefs(prefs)
            val customOptionsFlow = CustomDateTimeOptions.fromPrefs(prefs)
            combine(calendarFlow, optionsFlow, customOptionsFlow) { calendar, options, customOptions ->
                Triple(calendar, options, customOptions)
            }.subscribeBlocking(this) { (newCalendar, newOptions, newCustomOptions) ->
                calendar = newCalendar
                dateTimeOptions = newOptions
                customDateTimeOptions = newCustomOptions
                onTimeChanged(true)
            }

            val intentFilter = IntentFilter()
            intentFilter.addAction(Intent.ACTION_TIME_CHANGED)
            intentFilter.addAction(Intent.ACTION_TIMEZONE_CHANGED)
            broadcastReceiverFlow(context, intentFilter)
                .onEach { onTimeChanged(it.action != Intent.ACTION_TIME_TICK) }
                .launchIn(this)
        }
    }

    private fun onTimeChanged(updateFormatter: Boolean) {
        // When both date and time are disabled, hide entirely so the weather row
        // moves to the top of the RelativeLayout (layout_below of a GONE view = top).
        if (calendar != SmartspaceCalendar.Custom && !dateTimeOptions.showDate && !dateTimeOptions.showTime) {
            visibility = View.GONE
            text = ""
            formatterFunction = null
            return
        }

        visibility = View.VISIBLE

        if (isShown) {
            val timeText = getTimeText(updateFormatter)
            if (text != timeText) {
                textAlignment = if (shouldAlignToTextEnd()) TEXT_ALIGNMENT_TEXT_END else TEXT_ALIGNMENT_TEXT_START
                text = timeText
                contentDescription = timeText
            }
        } else if (updateFormatter) {
            formatterFunction = null
        }
    }

    private fun shouldAlignToTextEnd(): Boolean {
        val is24HourFormatManual = dateTimeOptions.timeFormat is SmartspaceTimeFormat.TwentyFourHourFormat
        val is24HourFormatOnSystem = dateTimeOptions.timeFormat is SmartspaceTimeFormat.FollowSystem && is24HourFormat(context)
        val is24HourFormat = is24HourFormatManual || is24HourFormatOnSystem
        val shouldNotAlignToEnd = dateTimeOptions.showTime && is24HourFormat && !dateTimeOptions.showDate
        return calendar == SmartspaceCalendar.Persian && !shouldNotAlignToEnd
    }

    private fun getTimeText(updateFormatter: Boolean): String {
        val formatter = getFormatterFunction(updateFormatter)
        return formatter(System.currentTimeMillis())
    }

    private fun getFormatterFunction(updateFormatter: Boolean): FormatterFunction {
        if (formatterFunction != null && !updateFormatter) {
            return formatterFunction!!
        }
        val formatter = when (calendar) {
            SmartspaceCalendar.Hijri -> createHijriFormatter()
            SmartspaceCalendar.Persian -> createPersianFormatter()
            SmartspaceCalendar.Lunar -> createLunarFormatter()
            SmartspaceCalendar.Custom -> createCustomFormatter()
            else -> createGregorianFormatter()
        }
        formatterFunction = formatter
        return formatter
    }

    private fun createCustomFormatter(): FormatterFunction {
        val (format, localeTag, capitalization) = customDateTimeOptions

        if (format.isBlank()) {
            return createGregorianFormatter()
        }

        try {
            val locale = resolveCustomDateTimeLocale(localeTag)
            val formatter = createCustomDateTimeFormat(format, localeTag)
            return { timeMillis ->
                capitalization.applyTo(formatter.format(timeMillis), locale)
            }
        } catch (t: Throwable) {
            Log.w("IcuDateTextView", "Custom formatter falling back to Gregorian: ${t.message}", t)
            return createGregorianFormatter()
        }
    }

    private fun createHijriFormatter(): FormatterFunction {
        val format: String
        if (dateTimeOptions.showTime) {
            val timePattern = context.getString(
                when {
                    dateTimeOptions.timeFormat is SmartspaceTimeFormat.TwelveHourFormat ->
                        R.string.smartspace_icu_date_pattern_gregorian_time_12h

                    dateTimeOptions.timeFormat is SmartspaceTimeFormat.TwentyFourHourFormat ->
                        R.string.smartspace_icu_date_pattern_gregorian_time

                    is24HourFormat(context) ->
                        R.string.smartspace_icu_date_pattern_gregorian_time

                    else ->
                        R.string.smartspace_icu_date_pattern_gregorian_time_12h
                },
            )
            format = if (dateTimeOptions.showDate) {
                timePattern + context.getString(R.string.smartspace_icu_date_pattern_gregorian_date)
            } else {
                timePattern
            }
        } else {
            // showTime = false, showDate = true (both-off case handled in onTimeChanged)
            format = context.getString(R.string.smartspace_icu_date_pattern_gregorian_wday_month_day_no_year)
        }

        val hijriLocale = Locale.Builder()
            .setLocale(Locale.getDefault())
            .setUnicodeLocaleKeyword("ca", "islamic-umalqura")
            .build()
        val formatter = DateFormat.getInstanceForSkeleton(format, hijriLocale)
        formatter.setContext(DisplayContext.CAPITALIZATION_FOR_STANDALONE)
        return { formatter.format(it) }
    }

    private fun createLunarFormatter(): FormatterFunction {
        val format: String
        if (dateTimeOptions.showTime) {
            val timePattern = context.getString(
                when {
                    dateTimeOptions.timeFormat is SmartspaceTimeFormat.TwelveHourFormat ->
                        R.string.smartspace_icu_date_pattern_gregorian_time_12h

                    dateTimeOptions.timeFormat is SmartspaceTimeFormat.TwentyFourHourFormat ->
                        R.string.smartspace_icu_date_pattern_gregorian_time

                    is24HourFormat(context) ->
                        R.string.smartspace_icu_date_pattern_gregorian_time

                    else ->
                        R.string.smartspace_icu_date_pattern_gregorian_time_12h
                },
            )
            format = if (dateTimeOptions.showDate) {
                timePattern + context.getString(R.string.smartspace_icu_date_pattern_gregorian_date)
            } else {
                timePattern
            }
        } else {
            // showTime = false, showDate = true (both-off case handled in onTimeChanged)
            format = context.getString(R.string.smartspace_icu_date_pattern_gregorian_wday_month_day_no_year)
        }

        val chineseLocale = Locale.Builder()
            .setLocale(Locale.CHINESE)
            .setUnicodeLocaleKeyword("ca", "chinese")
            .build()
        val formatter = DateFormat.getInstanceForSkeleton(format, chineseLocale)
        formatter.setContext(DisplayContext.CAPITALIZATION_FOR_STANDALONE)
        return { formatter.format(it) }
    }

    private fun createPersianFormatter(): FormatterFunction {
        val format: String
        if (dateTimeOptions.showTime) {
            val timePattern = context.getString(
                when {
                    dateTimeOptions.timeFormat is SmartspaceTimeFormat.TwelveHourFormat ->
                        R.string.smartspace_icu_date_pattern_persian_time_12h

                    dateTimeOptions.timeFormat is SmartspaceTimeFormat.TwentyFourHourFormat ->
                        R.string.smartspace_icu_date_pattern_persian_time

                    is24HourFormat(context) ->
                        R.string.smartspace_icu_date_pattern_persian_time

                    else ->
                        R.string.smartspace_icu_date_pattern_persian_time_12h
                },
            )
            format = if (dateTimeOptions.showDate) {
                context.getString(R.string.smartspace_icu_date_pattern_persian_date) + timePattern
            } else {
                timePattern
            }
        } else {
            // showTime = false, showDate = true
            format = context.getString(R.string.smartspace_icu_date_pattern_persian_wday_month_day_no_year)
        }
        val persianLocale = Locale.Builder()
            .setLanguage("fa")
            .setExtension('u', "ca-persian")
            .build()

        val symbols = DateFormatSymbols.getInstance(persianLocale)
        symbols.setWeekdays(PERSIAN_WEEKDAYS, DateFormatSymbols.FORMAT, DateFormatSymbols.WIDE)
        symbols.setWeekdays(PERSIAN_WEEKDAYS, DateFormatSymbols.FORMAT, DateFormatSymbols.ABBREVIATED)
        symbols.amPmStrings = PERSIAN_AM_PM
        val formatter = SimpleDateFormat(format, persianLocale)
        formatter.dateFormatSymbols = symbols
        return { formatter.format(it) }
    }

    private fun createGregorianFormatter(): FormatterFunction {
        val format: String
        if (dateTimeOptions.showTime) {
            val timePattern = context.getString(
                when {
                    dateTimeOptions.timeFormat is SmartspaceTimeFormat.TwelveHourFormat ->
                        R.string.smartspace_icu_date_pattern_gregorian_time_12h

                    dateTimeOptions.timeFormat is SmartspaceTimeFormat.TwentyFourHourFormat ->
                        R.string.smartspace_icu_date_pattern_gregorian_time

                    is24HourFormat(context) ->
                        R.string.smartspace_icu_date_pattern_gregorian_time

                    else ->
                        R.string.smartspace_icu_date_pattern_gregorian_time_12h
                },
            )
            format = if (dateTimeOptions.showDate) {
                timePattern + context.getString(R.string.smartspace_icu_date_pattern_gregorian_date)
            } else {
                timePattern
            }
        } else {
            // showTime = false, showDate = true (both-off is handled in onTimeChanged)
            format = context.getString(R.string.smartspace_icu_date_pattern_gregorian_wday_month_day_no_year)
        }
        val formatter = DateFormat.getInstanceForSkeleton(format, Locale.getDefault())
        formatter.setContext(DisplayContext.CAPITALIZATION_FOR_STANDALONE)
        return { formatter.format(it) }
    }

    private fun onTimeTick() {
        onTimeChanged(false)
        val uptimeMillis: Long = SystemClock.uptimeMillis()
        handler?.postAtTime(ticker, uptimeMillis + (1000 - uptimeMillis % 1000))
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        handler?.removeCallbacks(ticker)
        if (isVisible) {
            ticker()
        }
    }
}

data class DateTimeOptions(
    val showDate: Boolean,
    val showTime: Boolean,
    val timeFormat: SmartspaceTimeFormat,
) {
    companion object {
        fun fromPrefs(prefs: PreferenceManager2) = combine(
            prefs.smartspaceShowDate.get(),
            prefs.smartspaceShowTime.get(),
            prefs.smartspaceTimeFormat.get(),
        ) { showDate, showTime, timeFormat ->
            DateTimeOptions(showDate, showTime, timeFormat)
        }
    }
}

data class CustomDateTimeOptions(
    val format: String = "",
    val localeTag: String = "",
    val capitalization: SmartspaceCapitalization = SmartspaceCapitalization.Default,
) {
    companion object {
        fun fromPrefs(prefs: PreferenceManager2) = combine(
            prefs.smartspaceCustomDateTime.get(),
            prefs.smartspaceCustomDateTimeLocale.get(),
            prefs.smartspaceCustomDateTimeCapitalization.get(),
        ) { format, localeTag, capitalization ->
            CustomDateTimeOptions(format, localeTag, capitalization)
        }
    }
}
