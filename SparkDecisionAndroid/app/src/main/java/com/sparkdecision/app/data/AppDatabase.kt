package com.sparkdecision.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Trip::class, CapturedOffer::class, ReturnDistance::class],
    version = 5,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tripDao(): TripDao
    abstract fun capturedOfferDao(): CapturedOfferDao
    abstract fun returnDistanceDao(): ReturnDistanceDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "spark_decision.db"
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5)
                .build()
                .also { INSTANCE = it }
        }

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS captured_offers (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        capturedAt INTEGER NOT NULL,
                        pay REAL NOT NULL,
                        stops INTEGER NOT NULL,
                        sparkMiles REAL NOT NULL,
                        sparkMinutes INTEGER NOT NULL,
                        orderType TEXT NOT NULL,
                        apartment INTEGER NOT NULL,
                        rawText TEXT NOT NULL,
                        decisionRaw TEXT NOT NULL,
                        score INTEGER NOT NULL,
                        payPerMile REAL NOT NULL,
                        payPerHour REAL NOT NULL,
                        cashAfterGas REAL NOT NULL,
                        profitAfterVehicleCost REAL NOT NULL
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN arrivedAtStoreAt INTEGER")
                db.execSQL("ALTER TABLE trips ADD COLUMN leftStoreAt INTEGER")
                db.execSQL("ALTER TABLE trips ADD COLUMN dropOffTimestamps TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE captured_offers ADD COLUMN accepted INTEGER NOT NULL DEFAULT 0")
            }
        }

        /**
         * V4 → V5 (v4.0):
         *   - New `return_distances` table for the destination → return-miles cache.
         *   - Two new nullable columns on `trips` for destination area key and measured
         *     return leg (used to auto-feed the cache from completed trip data).
         */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS return_distances (
                        areaKey TEXT PRIMARY KEY NOT NULL,
                        displayName TEXT NOT NULL,
                        returnMiles REAL NOT NULL,
                        source TEXT NOT NULL,
                        sampleCount INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("ALTER TABLE trips ADD COLUMN destinationAreaKey TEXT")
                db.execSQL("ALTER TABLE trips ADD COLUMN measuredReturnMiles REAL")
            }
        }
    }
}
