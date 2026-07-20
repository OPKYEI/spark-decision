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

    /**
     * v3.10 auto-accept-detection: mark the most-recent NOT-already-accepted capture as
     * accepted. Used by [SparkAccessibilityService] when Spark's post-accept screen appears,
     * and by the StartTripDialog confirm path. Returns the number of rows updated.
     *
     * Scoped to recent captures so a stray "Start trip" text in some unrelated Spark screen
     * an hour later can't flip an old row.
     */
    @Query(
        "UPDATE captured_offers SET accepted = 1 " +
            "WHERE id = (SELECT id FROM captured_offers WHERE accepted = 0 AND capturedAt > :sinceMs ORDER BY capturedAt DESC LIMIT 1)",
    )
    suspend fun markLatestAccepted(sinceMs: Long): Int

    /** Mark a specific capture row as accepted by id — used by the StartTripDialog path. */
    @Query("UPDATE captured_offers SET accepted = 1 WHERE id = :id")
    suspend fun markAcceptedById(id: Long): Int

    /** v3.17: most-recent accepted capture, used to fire the trip-start reminder notification. */
    @Query(
        "SELECT * FROM captured_offers WHERE accepted = 1 AND capturedAt > :sinceMs " +
            "ORDER BY capturedAt DESC LIMIT 1",
    )
    suspend fun findLatestAccepted(sinceMs: Long): CapturedOffer?

    /** Find the most-recent unaccepted capture matching the offer the user is starting a trip for. */
    @Query(
        "SELECT * FROM captured_offers WHERE accepted = 0 AND pay = :pay AND sparkMiles = :miles " +
            "AND sparkMinutes = :minutes AND stops = :stops AND capturedAt > :sinceMs " +
            "ORDER BY capturedAt DESC LIMIT 1",
    )
    suspend fun findRecentUnacceptedMatching(
        pay: Double,
        miles: Double,
        minutes: Int,
        stops: Int,
        sinceMs: Long,
    ): CapturedOffer?

    /**
     * Section 7: bump/re-offer detector. Returns all sightings of the same route signature
     * within the past 7 days, oldest first. Miles matched within ±0.5 to absorb OCR jitter
     * (equivalent to 1-decimal rounding). Used to detect Walmart's progressive re-offer pattern
     * and surface "bumped +$X" or "this route peaked at $Y" chips on the offer card.
     */
    @Query(
        """
        SELECT * FROM captured_offers
        WHERE ABS(sparkMiles - :miles) < 0.5
          AND stops = :stops
          AND orderType = :orderType
          AND capturedAt > :since
        ORDER BY capturedAt ASC
        """,
    )
    suspend fun findRouteHistory(
        miles: Double,
        stops: Int,
        orderType: String,
        since: Long,
    ): List<CapturedOffer>
}
