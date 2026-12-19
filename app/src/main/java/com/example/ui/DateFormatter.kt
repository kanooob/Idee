package com.example.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun formatRelativeDateTime(timestamp: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestamp }
    val timeFormat = SimpleDateFormat("HH:mm", Locale.FRENCH)

    val startOfNow = Calendar.getInstance().apply {
        set(now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val startOfTarget = Calendar.getInstance().apply {
        set(target.get(Calendar.YEAR), target.get(Calendar.MONTH), target.get(Calendar.DAY_OF_MONTH), 0, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val dayDiff = Math.round((startOfTarget.timeInMillis - startOfNow.timeInMillis) / 86_400_000.0).toInt()
    val timeStr = timeFormat.format(Date(timestamp))

    return when {
        dayDiff == 0 -> "Aujourd'hui, $timeStr"
        dayDiff == -1 -> "Hier, $timeStr"
        dayDiff == 1 -> "Demain, $timeStr"
        now.get(Calendar.YEAR) == target.get(Calendar.YEAR) -> {
            val dateStr = SimpleDateFormat("d MMM", Locale.FRENCH).format(Date(timestamp))
            "$dateStr, $timeStr"
        }
        else -> {
            val dateStr = SimpleDateFormat("d MMM yyyy", Locale.FRENCH).format(Date(timestamp))
            "$dateStr, $timeStr"
        }
    }
}

fun formatShortDateLabel(year: Int, month: Int, dayOfMonth: Int): String {
    val cal = Calendar.getInstance().apply {
        set(Calendar.YEAR, year)
        set(Calendar.MONTH, month)
        set(Calendar.DAY_OF_MONTH, dayOfMonth)
    }
    return SimpleDateFormat("EEE d MMM", Locale.FRENCH).format(cal.time)
}
