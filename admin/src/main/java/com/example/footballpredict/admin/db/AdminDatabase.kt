package com.example.footballpredict.admin.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [AdminUserEntity::class, AdminPredictionEntity::class, AdminMatchResultEntity::class, UsedTopupEntity::class, AdminFixtureEntity::class],
    version = 8,
    exportSchema = false
)
abstract class AdminDatabase : RoomDatabase() {

    abstract fun adminDao(): AdminDao

    companion object {
        @Volatile
        private var INSTANCE: AdminDatabase? = null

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

        private fun ensureAdminSchemaUpToV8(db: SupportSQLiteDatabase) {
            // 1. admin_users
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `admin_users` (
                    `deviceId` TEXT NOT NULL,
                    `username` TEXT NOT NULL,
                    `age` INTEGER NOT NULL,
                    `password` TEXT NOT NULL,
                    `activationKey` TEXT NOT NULL,
                    `registeredAtTimestamp` INTEGER NOT NULL,
                    PRIMARY KEY(`deviceId`)
                )
                """.trimIndent()
            )
            val userCols = getExistingColumns(db, "admin_users")
            if ("username" !in userCols) {
                db.execSQL("ALTER TABLE `admin_users` ADD COLUMN `username` TEXT NOT NULL DEFAULT ''")
            }
            if ("age" !in userCols) {
                db.execSQL("ALTER TABLE `admin_users` ADD COLUMN `age` INTEGER NOT NULL DEFAULT 0")
            }
            if ("password" !in userCols) {
                db.execSQL("ALTER TABLE `admin_users` ADD COLUMN `password` TEXT NOT NULL DEFAULT ''")
            }
            if ("activationKey" !in userCols) {
                db.execSQL("ALTER TABLE `admin_users` ADD COLUMN `activationKey` TEXT NOT NULL DEFAULT ''")
            }
            if ("registeredAtTimestamp" !in userCols) {
                db.execSQL("ALTER TABLE `admin_users` ADD COLUMN `registeredAtTimestamp` INTEGER NOT NULL DEFAULT 0")
            }

            // 2. admin_predictions (preserve all existing rows across upgrades!)
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `admin_predictions` (
                    `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    `deviceId` TEXT NOT NULL,
                    `username` TEXT NOT NULL,
                    `matchweek` INTEGER NOT NULL,
                    `predictionsJson` TEXT NOT NULL,
                    `submittedAtTimestamp` INTEGER NOT NULL,
                    `baseUsername` TEXT NOT NULL,
                    `isDuplicateUsername` INTEGER NOT NULL,
                    `isPaid` INTEGER NOT NULL DEFAULT 0,
                    `paidAtTimestamp` INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent()
            )
            val predCols = getExistingColumns(db, "admin_predictions")
            if ("submittedAtTimestamp" !in predCols) {
                db.execSQL("ALTER TABLE `admin_predictions` ADD COLUMN `submittedAtTimestamp` INTEGER NOT NULL DEFAULT 0")
            }
            if ("baseUsername" !in predCols) {
                db.execSQL("ALTER TABLE `admin_predictions` ADD COLUMN `baseUsername` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `admin_predictions` SET `baseUsername` = `username` WHERE `baseUsername` = ''")
            }
            if ("isDuplicateUsername" !in predCols) {
                db.execSQL("ALTER TABLE `admin_predictions` ADD COLUMN `isDuplicateUsername` INTEGER NOT NULL DEFAULT 0")
            }
            if ("isPaid" !in predCols) {
                db.execSQL("ALTER TABLE `admin_predictions` ADD COLUMN `isPaid` INTEGER NOT NULL DEFAULT 0")
            }
            if ("paidAtTimestamp" !in predCols) {
                db.execSQL("ALTER TABLE `admin_predictions` ADD COLUMN `paidAtTimestamp` INTEGER NOT NULL DEFAULT 0")
            }

            // 3. admin_match_results
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `admin_match_results` (
                    `fixtureId` INTEGER NOT NULL,
                    `matchweek` INTEGER NOT NULL,
                    `homeScore` INTEGER NOT NULL,
                    `awayScore` INTEGER NOT NULL,
                    `isCanceled` INTEGER NOT NULL,
                    `isPending` INTEGER NOT NULL,
                    PRIMARY KEY(`fixtureId`)
                )
                """.trimIndent()
            )
            val resultCols = getExistingColumns(db, "admin_match_results")
            if ("isCanceled" !in resultCols) {
                db.execSQL("ALTER TABLE `admin_match_results` ADD COLUMN `isCanceled` INTEGER NOT NULL DEFAULT 0")
            }
            if ("isPending" !in resultCols) {
                db.execSQL("ALTER TABLE `admin_match_results` ADD COLUMN `isPending` INTEGER NOT NULL DEFAULT 0")
            }

            // 4. used_topups
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `used_topups` (
                    `topupId` TEXT NOT NULL,
                    `addCount` INTEGER NOT NULL,
                    `redeemedAt` INTEGER NOT NULL,
                    PRIMARY KEY(`topupId`)
                )
                """.trimIndent()
            )
            val topupCols = getExistingColumns(db, "used_topups")
            if ("redeemedAt" !in topupCols) {
                db.execSQL("ALTER TABLE `used_topups` ADD COLUMN `redeemedAt` INTEGER NOT NULL DEFAULT 0")
            }

            // 5. admin_fixtures
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS `admin_fixtures` (
                    `id` INTEGER NOT NULL,
                    `matchweek` INTEGER NOT NULL,
                    `homeTeamId` INTEGER NOT NULL,
                    `homeTeamName` TEXT NOT NULL,
                    `homeTeamShort` TEXT NOT NULL,
                    `awayTeamId` INTEGER NOT NULL,
                    `awayTeamName` TEXT NOT NULL,
                    `awayTeamShort` TEXT NOT NULL,
                    `kickoffTimestamp` INTEGER NOT NULL,
                    `date` TEXT NOT NULL,
                    `time` TEXT NOT NULL,
                    `league` TEXT NOT NULL,
                    `sortOrder` INTEGER NOT NULL,
                    PRIMARY KEY(`id`)
                )
                """.trimIndent()
            )
            val fixtureCols = getExistingColumns(db, "admin_fixtures")
            if ("homeTeamId" !in fixtureCols) {
                db.execSQL("ALTER TABLE `admin_fixtures` ADD COLUMN `homeTeamId` INTEGER NOT NULL DEFAULT 0")
            }
            if ("homeTeamName" !in fixtureCols) {
                db.execSQL("ALTER TABLE `admin_fixtures` ADD COLUMN `homeTeamName` TEXT NOT NULL DEFAULT 'Home'")
            }
            if ("homeTeamShort" !in fixtureCols) {
                db.execSQL("ALTER TABLE `admin_fixtures` ADD COLUMN `homeTeamShort` TEXT NOT NULL DEFAULT 'HOM'")
            }
            if ("awayTeamId" !in fixtureCols) {
                db.execSQL("ALTER TABLE `admin_fixtures` ADD COLUMN `awayTeamId` INTEGER NOT NULL DEFAULT 0")
            }
            if ("awayTeamName" !in fixtureCols) {
                db.execSQL("ALTER TABLE `admin_fixtures` ADD COLUMN `awayTeamName` TEXT NOT NULL DEFAULT 'Away'")
            }
            if ("awayTeamShort" !in fixtureCols) {
                db.execSQL("ALTER TABLE `admin_fixtures` ADD COLUMN `awayTeamShort` TEXT NOT NULL DEFAULT 'AWY'")
            }
            if ("kickoffTimestamp" !in fixtureCols) {
                db.execSQL("ALTER TABLE `admin_fixtures` ADD COLUMN `kickoffTimestamp` INTEGER NOT NULL DEFAULT 0")
            }
            if ("sortOrder" !in fixtureCols) {
                db.execSQL("ALTER TABLE `admin_fixtures` ADD COLUMN `sortOrder` INTEGER NOT NULL DEFAULT 0")
            }
            if ("league" !in fixtureCols) {
                db.execSQL("ALTER TABLE `admin_fixtures` ADD COLUMN `league` TEXT NOT NULL DEFAULT 'Premier League'")
            }
            if ("date" !in fixtureCols) {
                db.execSQL("ALTER TABLE `admin_fixtures` ADD COLUMN `date` TEXT NOT NULL DEFAULT ''")
            }
            if ("time" !in fixtureCols) {
                db.execSQL("ALTER TABLE `admin_fixtures` ADD COLUMN `time` TEXT NOT NULL DEFAULT '15:00'")
            }

            // 6. Performance indexes (idempotent across upgrades)
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_admin_users_registered_at` ON `admin_users` (`registeredAtTimestamp`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_admin_predictions_mw_time` ON `admin_predictions` (`matchweek`, `submittedAtTimestamp`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_admin_predictions_mw_device` ON `admin_predictions` (`matchweek`, `deviceId`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_admin_predictions_mw_base_user` ON `admin_predictions` (`matchweek`, `baseUsername`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_admin_predictions_mw_paid` ON `admin_predictions` (`matchweek`, `isPaid`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_admin_match_results_mw` ON `admin_match_results` (`matchweek`)")
            db.execSQL("CREATE INDEX IF NOT EXISTS `idx_admin_fixtures_mw_order` ON `admin_fixtures` (`matchweek`, `sortOrder`, `id`)")
        }

        val ALL_MIGRATIONS: Array<Migration> = buildList {
            // Step migrations (1->2, 2->3, ..., 7->8)
            for (fromVersion in 1 until 8) {
                add(
                    object : Migration(fromVersion, fromVersion + 1) {
                        override fun migrate(db: SupportSQLiteDatabase) {
                            ensureAdminSchemaUpToV8(db)
                        }
                    }
                )
            }
            // Direct jump migrations (1->8, 2->8, ..., 6->8) for fast single-pass upgrades from any older release
            for (fromVersion in 1 until 7) {
                add(
                    object : Migration(fromVersion, 8) {
                        override fun migrate(db: SupportSQLiteDatabase) {
                            ensureAdminSchemaUpToV8(db)
                        }
                    }
                )
            }
        }.toTypedArray()

        fun getDatabase(context: Context): AdminDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AdminDatabase::class.java,
                    "admin_football_predict_db"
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
