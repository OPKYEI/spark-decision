package com.sparkdecision.app.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CapturedOfferDao {
    @Query("SELECT * FROM captured_offers ORDER BY capturedAt DESC LIMIT 200")
    fun observeRecent(): Flow<List<CapturedOffer>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(offer: CapturedOffer): Long

    @Delete
    suspend fun delete(offer: CapturedOffer)

    @Query("DELETE FROM captured_offers")
    suspend fun deleteAll()

    /** Lookup the most recent capture matching this offer signature, used to debounce reposts. */
    @Query(
        "SELECT * FROM captured_offers WHERE pay = :pay AND sparkMiles = :miles " +
            "AND sparkMinutes = :minutes AND stops = :stops " +
            "AND capturedAt > :sinceMs ORDER BY capturedAt DESC LIMIT 1",
    )
    suspend fun findRecentMatching(
        pay: Double,
        miles: Double,
        minutes: Int,
        stops: Int,
        sinceMs: Long,
    ): CapturedOffer?
}
