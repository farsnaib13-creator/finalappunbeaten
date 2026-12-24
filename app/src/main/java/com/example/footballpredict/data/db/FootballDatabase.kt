package com.example.footballpredict.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [TeamEntity::class, FixtureEntity::class, PredictionEntity::class, LeaderboardEntity::class, ParticipantPredictionEntity::class],
    version = 12,
    exportSchema = false
)
abstract class FootballDatabase : RoomDatabase() {

    abstract fun footballDao(): FootballDao

    companion object {
        @Volatile
        private var INSTANCE: FootballDatabase? = null

        private fun getExistingColumns(db: SupportSQLiteDatabase, tableName: String): Set<String> {
            val cols = mutableSetOf<String>()
            db.query("PRAGMA table_info(`$tableName`)").use { cursor ->
                val nameIndex = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIndex >= 0) {
                        cols.add(cursor.getString(nameIndex))
                    }
                }
            }
            return cols
        }

        private fun ensureAppSchemaUpToV12(db: SupportSQLiteDatabase) {
            // 1. teams
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `teams` (
                    `id` INTEGER NOT NULL,
                    `name` TEXT NOT NULL,
                    `shortName` TEXT NOT NULL,
                    `logoUrl` TEXT NOT NULL,
                    `primaryColorHex` TEXT NOT NULL,
                    `played` INTEGER NOT NULL,
                    `won` INTEGER NOT NULL,
                    `drawn` INTEGER NOT NULL,
                    `lost` INTEGER NOT NULL,
                    `goalsFor` INTEGER NOT NULL,
                    `goalsAgainst` INTEGER NOT NULL,
                    `points` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            val teamCols = getExistingColumns(db, "teams")
            if ("logoUrl" !in teamCols) db.execSQL("ALTER TABLE `teams` ADD COLUMN `logoUrl` TEXT NOT NULL DEFAULT ''")
            if ("primaryColorHex" !in teamCols) db.execSQL("ALTER TABLE `teams` ADD COLUMN `primaryColorHex` TEXT NOT NULL DEFAULT '#000000'")

            // 2. fixtures
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `fixtures` (
                    `id` INTEGER NOT NULL,
                    `matchweek` INTEGER NOT NULL,
                    `homeTeamId` INTEGER NOT NULL,
                    `awayTeamId` INTEGER NOT NULL,
                    `kickoffTimestamp` INTEGER NOT NULL,
                    `homeScore` INTEGER,
                    `awayScore` INTEGER,
                    `isFinished` INTEGER NOT NULL,
                    `isCanceled` INTEGER NOT NULL,
                    `league` TEXT NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            val fixtureCols = getExistingColumns(db, "fixtures")
            if ("isCanceled" !in fixtureCols) db.execSQL("ALTER TABLE `fixtures` ADD COLUMN `isCanceled` INTEGER NOT NULL DEFAULT 0")
            if ("league" !in fixtureCols) db.execSQL("ALTER TABLE `fixtures` ADD COLUMN `league` TEXT NOT NULL DEFAULT 'Premier League'")
            if ("sortOrder" !in fixtureCols) db.execSQL("ALTER TABLE `fixtures` ADD COLUMN `sortOrder` INTEGER NOT NULL DEFAULT 0")

            // 3. predictions
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `predictions` (
                    `fixtureId` INTEGER NOT NULL,
                    `predictedHomeScore` INTEGER NOT NULL,
                    `predictedAwayScore` INTEGER NOT NULL,
                    `isSubmitted` INTEGER NOT NULL,
                    `pointsEarned` INTEGER NOT NULL,
                    PRIMARY KEY(`fixtureId`)
                )
                """.trimIndent()
            )
            val predCols = getExistingColumns(db, "predictions")
            if ("isSubmitted" !in predCols) db.execSQL("ALTER TABLE `predictions` ADD COLUMN `isSubmitted` INTEGER NOT NULL DEFAULT 1")
            if ("pointsEarned" !in predCols) db.execSQL("ALTER TABLE `predictions` ADD COLUMN `pointsEarned` INTEGER NOT NULL DEFAULT 0")

            // 4. participant_leaderboard
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `participant_leaderboard` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `matchweek` INTEGER NOT NULL,
                    `username` TEXT NOT NULL,
                    `deviceId` TEXT NOT NULL,
                    `points` INTEGER NOT NULL,
                    `exactScores` INTEGER NOT NULL,
                    `marginScores` INTEGER NOT NULL,
                    `outcomeScores` INTEGER NOT NULL,
                    `prizeText` TEXT NOT NULL,
                    `prizeAmount` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            val lbCols = getExistingColumns(db, "participant_leaderboard")
            if ("marginScores" !in lbCols) db.execSQL("ALTER TABLE `participant_leaderboard` ADD COLUMN `marginScores` INTEGER NOT NULL DEFAULT 0")
            if ("outcomeScores" !in lbCols) db.execSQL("ALTER TABLE `participant_leaderboard` ADD COLUMN `outcomeScores` INTEGER NOT NULL DEFAULT 0")
            if ("prizeText" !in lbCols) db.execSQL("ALTER TABLE `participant_leaderboard` ADD COLUMN `prizeText` TEXT NOT NULL DEFAULT ''")
            if ("prizeAmount" !in lbCols) db.execSQL("ALTER TABLE `participant_leaderboard` ADD COLUMN `prizeAmount` INTEGER NOT NULL DEFAULT 0")

            // 5. participant_predictions
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `participant_predictions` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `matchweek` INTEGER NOT NULL,
                    `username` TEXT NOT NULL,
                    `deviceId` TEXT NOT NULL,
                    `predictionsJson` TEXT NOT NULL,
                    `isSharedToAdmin` INTEGER NOT NULL,
                    `submittedAtTimestamp` INTEGER NOT NULL
                )
                """.trimIndent()
            )
            val ppCols = getExistingColumns(db, "participant_predictions")
            if ("isSharedToAdmin" !in ppCols) db.execSQL("ALTER TABLE `participant_predictions` ADD COLUMN `isSharedToAdmin` INTEGER NOT NULL DEFAULT 0")
            if ("submittedAtTimestamp" !in ppCols) db.execSQL("ALTER TABLE `participant_predictions` ADD COLUMN `submittedAtTimestamp` INTEGER NOT NULL DEFAULT 0")

            // 6. Performance indexes (idempotent across upgrades)
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_fixtures_matchweek_order` ON `fixtures` (`matchweek`, `sortOrder`, `id`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_participant_predictions_mw_time` ON `participant_predictions` (`matchweek`, `submittedAtTimestamp`, `username`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_participant_predictions_mw_device` ON `participant_predictions` (`matchweek`, `deviceId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_participant_leaderboard_mw_pts` ON `participant_leaderboard` (`matchweek`, `points`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_participant_leaderboard_user_device` ON `participant_leaderboard` (`username`, `deviceId`)")
        }

        val ALL_MIGRATIONS: Array<Migration> = buildList {
            for (fromVersion in 1 until 12) {
                add(
                    object : Migration(fromVersion, fromVersion + 1) {
                        override fun migrate(db: SupportSQLiteDatabase) {
                            ensureAppSchemaUpToV12(db)
                        }
                    }
                )
            }
            for (fromVersion in 1 until 11) {
                add(
                    object : Migration(fromVersion, 12) {
                        override fun migrate(db: SupportSQLiteDatabase) {
                            ensureAppSchemaUpToV12(db)
                        }
                    }
                )
            }
        }.toTypedArray()

        fun getDatabase(context: Context): FootballDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    FootballDatabase::class.java,
                    "football_predict_db"
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .fallbackToDestructiveMigrationOnDowngrade(true)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
