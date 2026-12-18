package com.example.ui

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

fun formatRelativeDateTime(timestamp: Long): String {
    val now = Calendar.getInstance()
    val target = Calendar.getInstance().apply { timeInMillis = timestamp }
    val timeFormat = SimpleDateFormat("HH:mm", Locale.FRENCH)

    val sameYear = now.get(Calendar.YEAR) == target.get(Calendar.YEAR)
    val dayDiff = now.get(Calendar.DAY_OF_YEAR) - target.get(Calendar.DAY_OF_YEAR)

    return when {
        sameYear && dayDiff == 0 -> "Aujourd'hui, ${timeFormat.format(Date(timestamp))}"
        sameYear && dayDiff == 1 -> "Hier, ${timeFormat.format(Date(timestamp))}"
        sameYear -> SimpleDateFormat("d MMM, HH:mm", Locale.FRENCH).format(Date(timestamp))
        else -> SimpleDateFormat("d MMM yyyy", Locale.FRENCH).format(Date(timestamp))
    }
}
