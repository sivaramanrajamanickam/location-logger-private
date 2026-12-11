package com.example.locationlogger

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update

@Dao
interface LocationDao {

    @Insert
    suspend fun insert(entry: LocationEntry): Long

    @Update
    suspend fun update(entry: LocationEntry)

    @Query("SELECT * FROM location_entries ORDER BY timestampMillis DESC LIMIT 1")
    suspend fun getLatest(): LocationEntry?

    @Query("SELECT * FROM location_entries ORDER BY timestampMillis DESC LIMIT :limit")
    suspend fun getRecent(limit: Int): List<LocationEntry>

    @Query("SELECT * FROM location_entries WHERE sentToTelegram = 0 ORDER BY timestampMillis ASC")
    suspend fun getUnsent(): List<LocationEntry>

    @Query("SELECT * FROM location_entries ORDER BY timestampMillis ASC")
    suspend fun getAll(): List<LocationEntry>

    @Query("DELETE FROM location_entries WHERE timestampMillis < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long)
}
