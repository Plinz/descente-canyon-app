package fr.descentecanyon.app.data.local.user

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import fr.descentecanyon.app.data.local.user.dao.CanyonNoteDao
import fr.descentecanyon.app.data.local.user.dao.DebitDao
import fr.descentecanyon.app.data.local.user.dao.DebitSendDao
import fr.descentecanyon.app.data.local.user.dao.DriveTimeDao
import fr.descentecanyon.app.data.local.user.dao.FavoriteDao
import fr.descentecanyon.app.data.local.user.dao.KeyValueDao
import fr.descentecanyon.app.data.local.user.dao.LogbookDao
import fr.descentecanyon.app.data.local.user.dao.MySiteReportDao
import fr.descentecanyon.app.data.local.user.dao.PendingDebitSubmissionDao
import fr.descentecanyon.app.data.local.user.dao.PhotoDao
import fr.descentecanyon.app.data.local.user.dao.PlaceDao
import fr.descentecanyon.app.data.local.user.dao.PlannedOutingDao
import fr.descentecanyon.app.data.local.user.dao.RecentCanyonDao
import fr.descentecanyon.app.data.local.user.dao.StayDao
import fr.descentecanyon.app.data.local.user.entity.CanyonNoteEntity
import fr.descentecanyon.app.data.local.user.entity.DebitEntity
import fr.descentecanyon.app.data.local.user.entity.DebitSendEntity
import fr.descentecanyon.app.data.local.user.entity.DriveTimeEntity
import fr.descentecanyon.app.data.local.user.entity.FavoriteEntity
import fr.descentecanyon.app.data.local.user.entity.KeyValueEntity
import fr.descentecanyon.app.data.local.user.entity.LogbookEntryEntity
import fr.descentecanyon.app.data.local.user.entity.MySiteReportEntity
import fr.descentecanyon.app.data.local.user.entity.PendingDebitSubmissionEntity
import fr.descentecanyon.app.data.local.user.entity.PhotoEntity
import fr.descentecanyon.app.data.local.user.entity.PlaceEntity
import fr.descentecanyon.app.data.local.user.entity.PlannedOutingEntity
import fr.descentecanyon.app.data.local.user.entity.RecentCanyonEntity
import fr.descentecanyon.app.data.local.user.entity.StayEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Data that must survive app updates: favorites, logbook, memos, planned outings, starting places, stays,
 * debit reports waiting to be sent and the caches filled at runtime. Every schema change needs a
 * migration covered by `UserDatabaseMigrationTest`.
 */
@Database(
    entities = [
        FavoriteEntity::class,
        PendingDebitSubmissionEntity::class,
        DebitEntity::class,
        PhotoEntity::class,
        KeyValueEntity::class,
        RecentCanyonEntity::class,
        CanyonNoteEntity::class,
        LogbookEntryEntity::class,
        PlannedOutingEntity::class,
        PlaceEntity::class,
        DriveTimeEntity::class,
        StayEntity::class,
        MySiteReportEntity::class,
        DebitSendEntity::class,
    ],
    version = 10,
    exportSchema = true,
)
abstract class UserDatabase : RoomDatabase() {
    abstract fun favoriteDao(): FavoriteDao
    abstract fun pendingDebitSubmissionDao(): PendingDebitSubmissionDao
    abstract fun debitDao(): DebitDao
    abstract fun photoDao(): PhotoDao
    abstract fun keyValueDao(): KeyValueDao
    abstract fun recentCanyonDao(): RecentCanyonDao
    abstract fun canyonNoteDao(): CanyonNoteDao
    abstract fun logbookDao(): LogbookDao
    abstract fun plannedOutingDao(): PlannedOutingDao
    abstract fun placeDao(): PlaceDao
    abstract fun driveTimeDao(): DriveTimeDao
    abstract fun stayDao(): StayDao
    abstract fun mySiteReportDao(): MySiteReportDao
    abstract fun debitSendDao(): DebitSendDao

    companion object {
        const val DATABASE_NAME = "user.db"

        /** Version 2: recently viewed canyons and personal notes. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `recent_canyons` " +
                        "(`canyonId` INTEGER NOT NULL, `viewedAt` INTEGER NOT NULL, PRIMARY KEY(`canyonId`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `canyon_notes` " +
                        "(`canyonId` INTEGER NOT NULL, `text` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`canyonId`))",
                )
            }
        }

        /** Version 3: logbook of descended canyons. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `logbook_entries` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`canyonId` INTEGER NOT NULL, `canyonName` TEXT NOT NULL, `date` TEXT NOT NULL, `note` TEXT, `createdAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_logbook_entries_canyonId_date` ON `logbook_entries` (`canyonId`, `date`)",
                )
            }
        }

        /** Version 4: reports read back before being sent again, and reports refused by the site kept for the user. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `pending_debit_submissions` ADD COLUMN `failedAttempts` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `pending_debit_submissions` ADD COLUMN `rejectedAt` INTEGER")
                db.execSQL("ALTER TABLE `pending_debit_submissions` ADD COLUMN `rejectionReason` TEXT")
            }
        }

        /** Version 5: logbook outings gain the flow seen, companions, duration, origin and site report. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `logbook_entries` ADD COLUMN `debitLevel` TEXT")
                db.execSQL("ALTER TABLE `logbook_entries` ADD COLUMN `companions` TEXT")
                db.execSQL("ALTER TABLE `logbook_entries` ADD COLUMN `durationMinutes` INTEGER")
                db.execSQL("ALTER TABLE `logbook_entries` ADD COLUMN `source` TEXT NOT NULL DEFAULT 'MANUAL'")
                db.execSQL("ALTER TABLE `logbook_entries` ADD COLUMN `siteObservationId` INTEGER")
                db.execSQL("ALTER TABLE `logbook_entries` ADD COLUMN `updatedAt` INTEGER")
            }
        }

        /**
         * Version 6: several planned outings with the user's choices, starting places and their drive
         * times. The single outing of version 5, kept as a value, becomes the first planned outing.
         */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `planned_outings` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`canyonId` INTEGER NOT NULL, `canyonName` TEXT NOT NULL, `start` INTEGER NOT NULL, " +
                        "`expectedBack` INTEGER NOT NULL, `latestBack` INTEGER NOT NULL, `alertAt` INTEGER NOT NULL, " +
                        "`departure` INTEGER, `groupSize` INTEGER, `relativeInformed` INTEGER NOT NULL, `choicesJson` TEXT, " +
                        "`updatedAt` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_planned_outings_start` ON `planned_outings` (`start`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `places` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `stayStart` TEXT, `stayEnd` TEXT, " +
                        "`lastUsedAt` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `drive_times` (`placeId` INTEGER NOT NULL, `canyonId` INTEGER NOT NULL, " +
                        "`toLatitude` REAL NOT NULL, `toLongitude` REAL NOT NULL, `minutes` INTEGER NOT NULL, `distanceKm` REAL, " +
                        "`source` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`placeId`, `canyonId`))",
                )
                val legacy = db.query("SELECT value, updatedAt FROM key_values WHERE `key` = ?", arrayOf(LEGACY_OUTING_KEY)).use { cursor ->
                    if (cursor.moveToFirst()) LegacyOuting.decode(cursor.getString(0))?.let { it to cursor.getLong(1) } else null
                }
                legacy?.let { (outing, updatedAt) ->
                    db.insert(
                        "planned_outings",
                        SQLiteDatabase.CONFLICT_REPLACE,
                        ContentValues().apply {
                            put("canyonId", outing.canyonId)
                            put("canyonName", outing.canyonName)
                            put("start", outing.startEpochMs)
                            // The return of version 5 was the latest one.
                            put("expectedBack", outing.expectedBackEpochMs)
                            put("latestBack", outing.expectedBackEpochMs)
                            put("alertAt", outing.alertAtEpochMs)
                            put("relativeInformed", 0)
                            put("updatedAt", updatedAt)
                        },
                    )
                }
                db.execSQL("DELETE FROM key_values WHERE `key` = '$LEGACY_OUTING_KEY'")
            }
        }

        /**
         * Version 7: stays get their own table (the stay dates of a place become a stay), planned
         * outings can be drafts, remember the alert time sent to a relative and the stay they belong to.
         * The outings saved before were followed.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `stays` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `placeId` INTEGER NOT NULL, " +
                        "`start` TEXT NOT NULL, `end` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_stays_placeId` ON `stays` (`placeId`)")
                db.execSQL(
                    "INSERT INTO stays (placeId, start, `end`, createdAt) SELECT id, stayStart, stayEnd, createdAt FROM places " +
                        "WHERE stayStart IS NOT NULL AND stayEnd IS NOT NULL AND stayEnd >= stayStart",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `places_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
                        "`latitude` REAL NOT NULL, `longitude` REAL NOT NULL, `lastUsedAt` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "INSERT INTO places_new (id, name, latitude, longitude, lastUsedAt, createdAt) " +
                        "SELECT id, name, latitude, longitude, lastUsedAt, createdAt FROM places",
                )
                db.execSQL("DROP TABLE places")
                db.execSQL("ALTER TABLE places_new RENAME TO places")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `planned_outings_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`canyonId` INTEGER NOT NULL, `canyonName` TEXT NOT NULL, `start` INTEGER NOT NULL, " +
                        "`expectedBack` INTEGER NOT NULL, `latestBack` INTEGER NOT NULL, `alertAt` INTEGER NOT NULL, " +
                        "`departure` INTEGER, `groupSize` INTEGER, `informedAlertAt` INTEGER, `choicesJson` TEXT, " +
                        "`tracked` INTEGER NOT NULL, `stayId` INTEGER, `updatedAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "INSERT INTO planned_outings_new (id, canyonId, canyonName, start, expectedBack, latestBack, alertAt, departure, " +
                        "groupSize, informedAlertAt, choicesJson, tracked, stayId, updatedAt) " +
                        "SELECT id, canyonId, canyonName, start, expectedBack, latestBack, alertAt, departure, groupSize, " +
                        "CASE WHEN relativeInformed THEN alertAt ELSE NULL END, choicesJson, 1, NULL, updatedAt FROM planned_outings",
                )
                db.execSQL("DROP TABLE planned_outings")
                db.execSQL("ALTER TABLE planned_outings_new RENAME TO planned_outings")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_planned_outings_start` ON `planned_outings` (`start`)")
            }
        }

        /**
         * Version 8: no more drafts, an outing is planned or it is not. The canyons given to the days of
         * a stay become planned outings; other drafts, never confirmed, are forgotten.
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DELETE FROM planned_outings WHERE tracked = 0 AND stayId IS NULL")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `planned_outings_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`canyonId` INTEGER NOT NULL, `canyonName` TEXT NOT NULL, `start` INTEGER NOT NULL, " +
                        "`expectedBack` INTEGER NOT NULL, `latestBack` INTEGER NOT NULL, `alertAt` INTEGER NOT NULL, " +
                        "`departure` INTEGER, `groupSize` INTEGER, `informedAlertAt` INTEGER, `choicesJson` TEXT, " +
                        "`stayId` INTEGER, `updatedAt` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "INSERT INTO planned_outings_new (id, canyonId, canyonName, start, expectedBack, latestBack, alertAt, departure, " +
                        "groupSize, informedAlertAt, choicesJson, stayId, updatedAt) " +
                        "SELECT id, canyonId, canyonName, start, expectedBack, latestBack, alertAt, departure, groupSize, " +
                        "informedAlertAt, choicesJson, stayId, updatedAt FROM planned_outings",
                )
                db.execSQL("DROP TABLE planned_outings")
                db.execSQL("ALTER TABLE planned_outings_new RENAME TO planned_outings")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_planned_outings_start` ON `planned_outings` (`start`)")
            }
        }

        /**
         * Version 9: the flow belongs to the site. An outing of the logbook keeps only its day, companions
         * and duration (the flow and the note typed on it are dropped; the site holds the report),
         * the reports of the account are kept as a read-only copy, and each report sent is dated.
         */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `logbook_entries_new` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`canyonId` INTEGER NOT NULL, `canyonName` TEXT NOT NULL, `date` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                        "`companions` TEXT, `durationMinutes` INTEGER, `source` TEXT NOT NULL DEFAULT 'MANUAL', `updatedAt` INTEGER)",
                )
                db.execSQL(
                    "INSERT INTO logbook_entries_new " +
                        "(id, canyonId, canyonName, date, createdAt, companions, durationMinutes, source, updatedAt) " +
                        "SELECT id, canyonId, canyonName, date, createdAt, companions, durationMinutes, source, updatedAt " +
                        "FROM logbook_entries",
                )
                db.execSQL("DROP TABLE logbook_entries")
                db.execSQL("ALTER TABLE logbook_entries_new RENAME TO logbook_entries")
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_logbook_entries_canyonId_date` ON `logbook_entries` (`canyonId`, `date`)",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `my_site_reports` (`id` INTEGER NOT NULL, `canyonId` INTEGER, " +
                        "`canyonName` TEXT NOT NULL, `date` TEXT NOT NULL, `isDescended` INTEGER NOT NULL, `debitLevel` TEXT, " +
                        "`waterTemperature` TEXT, `airTemperature` TEXT, `publicRemark` TEXT, `personalComment` TEXT, " +
                        "`fetchedAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_my_site_reports_canyonId_date` ON `my_site_reports` (`canyonId`, `date`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `debit_sends` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`canyonId` INTEGER NOT NULL, `observationDate` TEXT NOT NULL, `sentAt` INTEGER NOT NULL, " +
                        "`origin` TEXT NOT NULL, `confirmed` INTEGER NOT NULL)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_debit_sends_canyonId_observationDate` " +
                        "ON `debit_sends` (`canyonId`, `observationDate`)",
                )
            }
        }

        /**
         * The flow estimates come from the app's server: the weather the phone kept for its own
         * estimates and the estimates it computed are dropped.
         */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `daily_weather`")
                db.execSQL("DELETE FROM `key_values` WHERE `key` LIKE 'prediction.%'")
            }
        }

        /** Migrations of the user database, oldest first. */
        val MIGRATIONS = arrayOf<Migration>(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
        )

        /** Key of the single outing of version 5. */
        private const val LEGACY_OUTING_KEY = "outing.current"
    }
}

/** The single outing of user database version 5, as it was kept in `key_values`. */
@Serializable
private data class LegacyOuting(
    val canyonId: Int,
    val canyonName: String,
    val startEpochMs: Long,
    val expectedBackEpochMs: Long,
    val alertAtEpochMs: Long,
) {
    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        fun decode(payload: String?): LegacyOuting? = payload?.takeIf { it.isNotBlank() }?.let {
            runCatching { json.decodeFromString(serializer(), it) }.getOrNull()
        }
    }
}
