package com.sparkdecision.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReturnDistanceDao {

    @Query("SELECT * FROM return_distances WHERE areaKey = :areaKey LIMIT 1")
    suspend fun get(areaKey: String): ReturnDistance?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: ReturnDistance)

    @Query("SELECT * FROM return_distances ORDER BY displayName ASC")
    fun observeAll(): Flow<List<ReturnDistance>>

    @Query("DELETE FROM return_distances WHERE areaKey = :areaKey")
    suspend fun delete(areaKey: String)

    /**
     * Fold a new measured return-leg distance into the running average for [areaKey].
     * Called at trip-end when [actualMiles] > [sparkMiles] (the excess is the return leg).
     */
    suspend fun foldMeasuredReturn(
        areaKey: String,
        displayName: String,
        measuredReturnMiles: Double,
    ) {
        val existing = get(areaKey)
        val newEntry = if (existing == null) {
            ReturnDistance(
                areaKey = areaKey,
                displayName = displayName,
                returnMiles = measuredReturnMiles,
                source = "MEASURED",
                sampleCount = 1,
                updatedAt = System.currentTimeMillis(),
            )
        } else {
            val n = existing.sampleCount
            val updated = (existing.returnMiles * n + measuredReturnMiles) / (n + 1)
            existing.copy(
                returnMiles = updated,
                source = "MEASURED",
                sampleCount = n + 1,
                updatedAt = System.currentTimeMillis(),
            )
        }
        upsert(newEntry)
    }
}
