package com.example.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private val timeFormatThreadLocal = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("HH:mm", Locale.FRENCH)
}

private val dayMonthFormatThreadLocal = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("d MMM", Locale.FRENCH)
}

private val dayMonthYearFormatThreadLocal = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("d MMM yyyy", Locale.FRENCH)
}

private val shortDateLabelFormatThreadLocal = object : ThreadLocal<SimpleDateFormat>() {
    override fun initialValue(): SimpleDateFormat = SimpleDateFormat("EEE d MMM", Locale.FRENCH)
}

private val calendarThreadLocal = object : ThreadLocal<Calendar>() {
    override fun initialValue(): Calendar = Calendar.getInstance()
}

private const val MILLIS_PER_DAY = 86_400_000.0

fun formatRelativeDateTime(timestamp: Long): String {
    val cal = calendarThreadLocal.get() ?: Calendar.getInstance()
    cal.timeInMillis = System.currentTimeMillis()
    val nowYear = cal.get(Calendar.YEAR)
    val nowMonth = cal.get(Calendar.MONTH)
    val nowDay = cal.get(Calendar.DAY_OF_MONTH)
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    val startOfNowMillis = cal.timeInMillis

    cal.timeInMillis = timestamp
    val targetYear = cal.get(Calendar.YEAR)
    val targetMonth = cal.get(Calendar.MONTH)
    val targetDay = cal.get(Calendar.DAY_OF_MONTH)
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    val startOfTargetMillis = cal.timeInMillis

    val dayDiff = if (nowYear == targetYear && nowMonth == targetMonth && nowDay == targetDay) {
        0
    } else {
        Math.round((startOfTargetMillis - startOfNowMillis) / MILLIS_PER_DAY).toInt()
    }

    val date = Date(timestamp)
    val timeStr = (timeFormatThreadLocal.get() ?: SimpleDateFormat("HH:mm", Locale.FRENCH)).format(date)

    return when {
        dayDiff == 0 -> "Aujourd'hui, $timeStr"
        dayDiff == -1 -> "Hier, $timeStr"
        dayDiff == 1 -> "Demain, $timeStr"
        nowYear == targetYear -> {
            val dateStr = (dayMonthFormatThreadLocal.get() ?: SimpleDateFormat("d MMM", Locale.FRENCH)).format(date)
            "$dateStr, $timeStr"
        }
        else -> {
            val dateStr = (dayMonthYearFormatThreadLocal.get() ?: SimpleDateFormat("d MMM yyyy", Locale.FRENCH)).format(date)
            "$dateStr, $timeStr"
        }
    }
}

fun formatShortDateLabel(year: Int, month: Int, dayOfMonth: Int): String {
    val cal = calendarThreadLocal.get() ?: Calendar.getInstance()
    cal.clear()
    cal.set(year, month, dayOfMonth)
    return (shortDateLabelFormatThreadLocal.get() ?: SimpleDateFormat("EEE d MMM", Locale.FRENCH)).format(cal.time)
}
