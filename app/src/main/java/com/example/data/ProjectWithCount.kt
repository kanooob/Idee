package com.example.data

data class ProjectWithCount(
    val id: Long,
    val name: String,
    val iconKey: String,
    val imageBase64: String,
    val isDefaultOther: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
    val noteCount: Int,
    val activeReminderCount: Int = 0,
)
