package com.sparkdecision.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Trip::class, CapturedOffer::class],
    version = 4,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun tripDao(): TripDao
    abstract fun capturedOfferDao(): CapturedOfferDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "spark_decision.db"
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
                .also { INSTANCE = it }
        }

        /**
         * V1 (Trip only) → V2 (adds captured_offers). Pure additive — no existing data is
         * touched. Manual migration instead of [androidx.room.AutoMigration] because we don't
         * configure Room's KSP schema-export directory.
         */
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

        /**
         * V2 → V3 (v3.7): adds per-phase timestamps to trips so we can record arrival at
         * store, leaving the store, and per-drop-off arrival times. Existing rows get NULL
         * for the nullable columns and an empty string for the dropOff CSV — safe defaults
         * that preserve all current data without rewriting any row.
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE trips ADD COLUMN arrivedAtStoreAt INTEGER")
                db.execSQL("ALTER TABLE trips ADD COLUMN leftStoreAt INTEGER")
                db.execSQL("ALTER TABLE trips ADD COLUMN dropOffTimestamps TEXT NOT NULL DEFAULT ''")
            }
        }

        /**
         * V3 → V4 (v3.10): adds the accepted flag to captured_offers. Lets us distinguish
         * offers the user actually took from the broader set of every offer the verdict
         * notification fired for. Set asynchronously by the post-accept-screen detector in
         * the accessibility service or by the StartTripDialog confirm path. Default 0 (false)
         * for legacy rows.
         */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE captured_offers ADD COLUMN accepted INTEGER NOT NULL DEFAULT 0")
            }
        }
    }
}
