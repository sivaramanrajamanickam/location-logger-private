package com.example.locationlogger

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "location_entries")
data class LocationEntry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMillis: Long,
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val sentToTelegram: Boolean = false
)
