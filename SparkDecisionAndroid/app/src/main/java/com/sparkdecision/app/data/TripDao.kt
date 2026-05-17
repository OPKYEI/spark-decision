package com.sparkdecision.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TripDao {
    @Query("SELECT * FROM trips ORDER BY endTimestamp DESC")
    fun observeAll(): Flow<List<Trip>>

    /** v3.16: one-shot read of all trips for the auto-backup snapshot writer. */
    @Query("SELECT * FROM trips ORDER BY endTimestamp DESC")
    suspend fun getAllSync(): List<Trip>

    @Query("SELECT * FROM trips WHERE id = :id")
    suspend fun getById(id: Long): Trip?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(trip: Trip): Long

    @Update
    suspend fun update(trip: Trip)

    @Delete
    suspend fun delete(trip: Trip)

    @Query("DELETE FROM trips")
    suspend fun deleteAll()

    /**
     * v3.16: idempotency check for backup import. A trip is identified by its
     * (startTimestamp, pay) tuple — both Spark and the user-entered values are
     * deterministic, so re-importing the same CSV won't insert duplicates.
     */
    @Query("SELECT * FROM trips WHERE startTimestamp = :startTimestamp AND pay = :pay LIMIT 1")
    suspend fun findByStartAndPay(startTimestamp: Long, pay: Double): Trip?
}
