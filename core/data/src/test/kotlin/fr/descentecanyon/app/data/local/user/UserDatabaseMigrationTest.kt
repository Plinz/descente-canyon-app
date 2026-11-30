package fr.descentecanyon.app.data.local.user

import android.app.Application
import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import fr.descentecanyon.app.data.local.user.entity.DebitSendEntity
import fr.descentecanyon.app.data.local.user.entity.MySiteReportEntity
import fr.descentecanyon.app.data.local.user.entity.RecentCanyonEntity
import fr.descentecanyon.app.domain.model.LogbookDebit
import fr.descentecanyon.app.domain.model.LogbookEntry
import fr.descentecanyon.app.domain.model.LogbookSource
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.level
import fr.descentecanyon.app.testutil.TestDatabases
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Every user database version must open with today's schema without losing the user's data. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class UserDatabaseMigrationTest {

    private val context = TestDatabases.context

    @After
    fun tearDown() {
        context.deleteDatabase(TEST_DATABASE)
    }

    @Test
    fun `version 1 keeps favorites, pending reports and values and gains recents and notes`() = runTest {
        createDatabase(schemaVersion = 1) { db ->
            db.insert("favorites", null, values("canyonId" to 2224, "addedAt" to 1_000L))
            db.insert(
                "pending_debit_submissions",
                null,
                values(
                    "id" to 3, "canyonId" to 2224, "observerName" to "Antoine", "observerEmail" to "a@example.com",
                    "observationDate" to "2026-10-14", "isDescended" to 1, "debitLevel" to "SEC", "waterTemperature" to "INCONNUE",
                    "airTemperature" to "INCONNUE", "comment" to "", "personalComment" to "", "createdAt" to 2_000L,
                ),
            )
            db.insert("key_values", null, values("key" to "contributor.name", "value" to "Antoine", "updatedAt" to 3_000L))
        }

        val database = Room.databaseBuilder(context, UserDatabase::class.java, TEST_DATABASE)
            .addMigrations(*UserDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(listOf(2224), database.favoriteDao().observeIds().first())
            assertEquals(listOf(3L), database.pendingDebitSubmissionDao().getSendable().map { it.id })
            assertEquals("Antoine", database.keyValueDao().get("contributor.name"))

            database.recentCanyonDao().recordView(RecentCanyonEntity(canyonId = 2224, viewedAt = 4_000L), keep = 30)
            database.canyonNoteDao().upsert(
                fr.descentecanyon.app.data.local.user.entity.CanyonNoteEntity(canyonId = 2224, text = "Parking", updatedAt = 5_000L),
            )
            assertEquals(listOf(2224), database.recentCanyonDao().observeRecentIds(10).first())
            assertEquals("Parking", database.canyonNoteDao().observe(2224).first())
        } finally {
            database.close()
        }
    }

    @Test
    fun `version 2 keeps notes and gains the logbook, one entry per canyon and day`() = runTest {
        createDatabase(schemaVersion = 2) { db ->
            db.insert("canyon_notes", null, values("canyonId" to 7, "text" to "Corde 2x40", "updatedAt" to 1_000L))
        }

        val database = Room.databaseBuilder(context, UserDatabase::class.java, TEST_DATABASE)
            .addMigrations(*UserDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals("Corde 2x40", database.canyonNoteDao().observe(7).first())
            val repository = logbookRepository(database)
            repository.save(LogbookEntry(canyonId = 7, canyonName = "Riolan", date = java.time.LocalDate.of(2026, 7, 14)))
            repository.save(
                LogbookEntry(canyonId = 7, canyonName = "Riolan", date = java.time.LocalDate.of(2026, 7, 14), companions = "Paul"),
            )
            repository.save(LogbookEntry(canyonId = 8, canyonName = "Bollinette", date = java.time.LocalDate.of(2026, 8, 2)))

            val entries = repository.observeAll().first()
            assertEquals(listOf(8, 7), entries.map { it.canyonId })
            assertEquals("Paul", entries.last().companions)
        } finally {
            database.close()
        }
    }

    @Test
    fun `version 3 keeps pending reports, to be sent and not refused, and can keep refused ones`() = runTest {
        createDatabase(schemaVersion = 3) { db ->
            db.insert(
                "pending_debit_submissions",
                null,
                values(
                    "id" to 5, "canyonId" to 2224, "observerName" to "Antoine", "observerEmail" to "a@example.com",
                    "observationDate" to "2026-10-14", "isDescended" to 1, "debitLevel" to "SEC", "waterTemperature" to "INCONNUE",
                    "airTemperature" to "INCONNUE", "comment" to "RAS", "personalComment" to "", "createdAt" to 2_000L,
                ),
            )
        }

        val database = Room.databaseBuilder(context, UserDatabase::class.java, TEST_DATABASE)
            .addMigrations(*UserDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = database.pendingDebitSubmissionDao()
            val pending = dao.getSendable().single()
            assertEquals(0, pending.failedAttempts)
            assertEquals(null, pending.rejectedAt)

            dao.markRejected(pending.id, rejectedAt = 3_000L, reason = "Date invalide")
            assertEquals(emptyList<Any>(), dao.getSendable())
            assertEquals(0, dao.observeCount().first())
            assertEquals("Date invalide", dao.observeAll().first().single().rejectionReason)
        } finally {
            database.close()
        }
    }

    @Test
    fun `version 4 keeps the outings, which gain companions, duration and origin`() = runTest {
        createDatabase(schemaVersion = 4) { db ->
            db.insert(
                "logbook_entries",
                null,
                values(
                    "id" to 1,
                    "canyonId" to 26,
                    "canyonName" to "Furon",
                    "date" to "2026-07-30",
                    "note" to "Super",
                    "createdAt" to 1_000L,
                ),
            )
        }

        val database = Room.databaseBuilder(context, UserDatabase::class.java, TEST_DATABASE)
            .addMigrations(*UserDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val repository = logbookRepository(database)
            val kept = repository.observeAll().first().single()
            assertEquals(LogbookSource.MANUAL, kept.source)
            assertEquals(LogbookDebit.None, kept.debit)

            repository.save(kept.copy(companions = "Paul", durationMinutes = 240))
            val edited = repository.observeAll().first().single()
            assertEquals("Paul", edited.companions)
            assertEquals(240, edited.durationMinutes)
        } finally {
            database.close()
        }
    }

    @Test
    fun `version 5 turns the outing under way into the first planned outing`() = runTest {
        createDatabase(schemaVersion = 5) { db ->
            db.insert(
                "key_values",
                null,
                values(
                    "key" to "outing.current",
                    "value" to "{\"canyonId\":101,\"canyonName\":\"Riolan\",\"startEpochMs\":1000,\"expectedBackEpochMs\":5000," +
                        "\"alertAtEpochMs\":9000}",
                    "updatedAt" to 500L,
                ),
            )
            db.insert("key_values", null, values("key" to "contributor.name", "value" to "Antoine", "updatedAt" to 3_000L))
        }

        val database = Room.databaseBuilder(context, UserDatabase::class.java, TEST_DATABASE)
            .addMigrations(*UserDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val outing = database.plannedOutingDao().observeAll().first().single()
            assertEquals(101, outing.canyonId)
            assertEquals(1000L, outing.start)
            assertEquals(5000L, outing.expectedBack)
            assertEquals(5000L, outing.latestBack)
            assertEquals(9000L, outing.alertAt)
            assertEquals(null, database.keyValueDao().get("outing.current"))
            assertEquals("Antoine", database.keyValueDao().get("contributor.name"))

            val placeId = database.placeDao().upsert(
                fr.descentecanyon.app.data.local.user.entity.PlaceEntity(
                    name = "Camping",
                    latitude = 44.0,
                    longitude = 6.0,
                    createdAt = 1L,
                ),
            )
            assertEquals(listOf("Camping"), database.placeDao().getAll().map { it.name })
            assertEquals(1L, placeId)
        } finally {
            database.close()
        }
    }

    @Test
    fun `version 6 turns the stay dates of places into stays, and its outings stay planned`() = runTest {
        createDatabase(schemaVersion = 6) { db ->
            db.insert(
                "places",
                null,
                values(
                    "id" to 3L,
                    "name" to "Camping",
                    "latitude" to 44.0,
                    "longitude" to 6.0,
                    "stayStart" to "2026-07-12",
                    "stayEnd" to "2026-07-18",
                    "lastUsedAt" to 7L,
                    "createdAt" to 2L,
                ),
            )
            db.insert(
                "places",
                null,
                values("id" to 4L, "name" to "Maison", "latitude" to 45.0, "longitude" to 5.0, "lastUsedAt" to 9L, "createdAt" to 1L),
            )
            listOf(true, false).forEachIndexed { index, informed ->
                db.insert(
                    "planned_outings",
                    null,
                    values(
                        "canyonId" to 101 + index, "canyonName" to "Riolan", "start" to 1000L, "expectedBack" to 5000L,
                        "latestBack" to 6000L, "alertAt" to 9000L, "relativeInformed" to if (informed) 1 else 0,
                        "choicesJson" to "{}", "updatedAt" to 500L,
                    ),
                )
            }
        }

        val database = Room.databaseBuilder(context, UserDatabase::class.java, TEST_DATABASE)
            .addMigrations(*UserDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val stay = database.stayDao().getAll().single()
            assertEquals(Triple(3L, "2026-07-12", "2026-07-18"), Triple(stay.placeId, stay.start, stay.end))
            assertEquals(listOf("Maison" to 9L, "Camping" to 7L), database.placeDao().getAll().map { it.name to it.lastUsedAt })
            val outings = database.plannedOutingDao().observeAll().first().sortedBy { it.canyonId }
            assertEquals(listOf(9000L, null), outings.map { it.informedAlertAt })
            assertEquals(listOf(null, null), outings.map { it.stayId })
            assertEquals("{}", outings.first().choicesJson)
        } finally {
            database.close()
        }
    }

    @Test
    fun `version 7 keeps the canyons of the stays as planned outings and forgets the other drafts`() = runTest {
        createDatabase(schemaVersion = 7) { db ->
            db.insert("stays", null, values("id" to 2L, "placeId" to 3L, "start" to "2026-07-12", "end" to "2026-07-18", "createdAt" to 1L))
            listOf(
                Triple(101, 1, null),
                Triple(102, 0, 2L),
                Triple(103, 0, null),
            ).forEach { (canyonId, tracked, stayId) ->
                db.insert(
                    "planned_outings",
                    null,
                    values(
                        "canyonId" to canyonId, "canyonName" to "Riolan", "start" to 1000L, "expectedBack" to 5000L,
                        "latestBack" to 6000L, "alertAt" to 9000L, "choicesJson" to "{}", "tracked" to tracked,
                        "stayId" to stayId, "updatedAt" to 500L,
                    ),
                )
            }
        }

        val database = Room.databaseBuilder(context, UserDatabase::class.java, TEST_DATABASE)
            .addMigrations(*UserDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val outings = database.plannedOutingDao().observeAll().first().sortedBy { it.canyonId }
            assertEquals(listOf(101 to null, 102 to 2L), outings.map { it.canyonId to it.stayId })
            assertEquals(1, database.stayDao().getAll().size)
        } finally {
            database.close()
        }
    }

    @Test
    fun `recently viewed canyons are trimmed to the most recent ones`() = runTest {
        val database = TestDatabases.user()
        try {
            val dao = database.recentCanyonDao()
            (1..5).forEach { id -> dao.recordView(RecentCanyonEntity(canyonId = id, viewedAt = id.toLong()), keep = 3) }
            dao.recordView(RecentCanyonEntity(canyonId = 3, viewedAt = 10L), keep = 3)

            assertEquals(listOf(3, 5, 4), dao.observeRecentIds(10).first())
        } finally {
            database.close()
        }
    }

    @Test
    fun `version 9 keeps the day, companions and duration of the outings and drops the flow and the note`() = runTest {
        createDatabase(schemaVersion = 8) { db ->
            db.insert(
                "logbook_entries",
                null,
                values(
                    "id" to 1, "canyonId" to 26, "canyonName" to "Furon", "date" to "2026-07-30", "note" to "Super récit",
                    "createdAt" to 1_000L, "debitLevel" to "GROS", "companions" to "Paul", "durationMinutes" to 250,
                    "source" to "SITE", "siteObservationId" to 199338L, "updatedAt" to 2_000L,
                ),
            )
        }

        val database = Room.databaseBuilder(context, UserDatabase::class.java, TEST_DATABASE)
            .addMigrations(*UserDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            val kept = logbookRepository(database).observeAll().first().single()
            assertEquals(
                LogbookEntry(
                    id = 1,
                    canyonId = 26,
                    canyonName = "Furon",
                    date = java.time.LocalDate.of(2026, 7, 30),
                    companions = "Paul",
                    durationMinutes = 250,
                    source = LogbookSource.SITE,
                ),
                kept,
            )
            // The flow is no longer kept here: it comes back from the site's list once read again.
            assertEquals(LogbookDebit.None, kept.debit)

            database.mySiteReportDao().replaceAll(
                listOf(
                    MySiteReportEntity(
                        id = 199338, canyonId = 26, canyonName = "Furon", date = "2026-07-30", isDescended = true, debitLevel = "GROS",
                        waterTemperature = null, airTemperature = null, publicRemark = null, personalComment = null, fetchedAt = 3_000L,
                    ),
                ),
            )
            assertEquals(NiveauDebit.GROS, logbookRepository(database).observeAll().first().single().debit.level)
            database.debitSendDao().insert(
                DebitSendEntity(canyonId = 26, observationDate = "2026-07-30", sentAt = 4_000L, origin = "FORM", confirmed = true),
            )
            assertEquals(4_000L, database.debitSendDao().observeLastSentAt().first())
        } finally {
            database.close()
        }
    }

    @Test
    fun `version 10 drops the weather and the estimates the phone computed and keeps the other values`() = runTest {
        createDatabase(schemaVersion = 9) { db ->
            db.insert(
                "daily_weather",
                null,
                values(
                    "canyonId" to 26, "date" to "2026-11-29", "timezone" to "Europe/Paris", "targetLatitude" to 45.0,
                    "targetLongitude" to 5.6, "targetSource" to "WATERSHED_CENTER", "sourceKind" to "ARCHIVE",
                    "precipitationSum" to 3.5, "temperature2mMean" to 4.2, "fetchedAtEpochMs" to 1_000L,
                ),
            )
            db.insert("key_values", null, values("key" to "prediction.26", "value" to "{}", "updatedAt" to 1_000L))
            db.insert("key_values", null, values("key" to "outing.flowAlerts", "value" to "{}", "updatedAt" to 1_000L))
        }

        val database = Room.databaseBuilder(context, UserDatabase::class.java, TEST_DATABASE)
            .addMigrations(*UserDatabase.MIGRATIONS)
            .allowMainThreadQueries()
            .build()
        try {
            assertEquals(null, database.keyValueDao().get("prediction.26"))
            assertEquals("{}", database.keyValueDao().get("outing.flowAlerts"))
            database.openHelper.readableDatabase.query("SELECT name FROM sqlite_master WHERE name = 'daily_weather'").use { cursor ->
                assertEquals(0, cursor.count)
            }
        } finally {
            database.close()
        }
    }

    private fun logbookRepository(database: UserDatabase) = fr.descentecanyon.app.data.repository.LogbookRepositoryImpl(
        database.logbookDao(),
        database.mySiteReportDao(),
        database.pendingDebitSubmissionDao(),
        database.debitSendDao(),
        java.time.Clock.fixed(java.time.Instant.EPOCH, java.time.ZoneOffset.UTC),
    )

    private fun createDatabase(schemaVersion: Int, fill: (SQLiteDatabase) -> Unit) {
        val schema = File(
            requireNotNull(System.getProperty("repoRoot")),
            "core/data/schemas/fr.descentecanyon.app.data.local.user.UserDatabase/$schemaVersion.json",
        ).readText()
        val database = Json.parseToJsonElement(schema).jsonObject["database"]!!.jsonObject
        val file = context.getDatabasePath(TEST_DATABASE)
        file.parentFile?.mkdirs()
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            database["entities"]!!.jsonArray.forEach { entity ->
                val table = entity.jsonObject["tableName"]!!.jsonPrimitive.content
                db.execSQL(entity.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                entity.jsonObject["indices"]?.jsonArray?.forEach { index ->
                    db.execSQL(index.jsonObject["createSql"]!!.jsonPrimitive.content.replace("\${TABLE_NAME}", table))
                }
            }
            database["setupQueries"]!!.jsonArray.forEach { db.execSQL(it.jsonPrimitive.content) }
            db.version = schemaVersion
            fill(db)
        }
    }

    private fun values(vararg pairs: Pair<String, Any?>) = ContentValues().apply {
        pairs.forEach { (key, value) ->
            when (value) {
                null -> putNull(key)
                is Int -> put(key, value)
                is Long -> put(key, value)
                is Double -> put(key, value)
                is String -> put(key, value)
                else -> error("Unsupported value $value")
            }
        }
    }

    private companion object {
        const val TEST_DATABASE = "user-migration-test.db"
    }
}
