package com.sparkdecision.app.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Trip::class, CapturedOffer::class],
    version = 2,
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
                .addMigrations(MIGRATION_1_2)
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
    }
}
