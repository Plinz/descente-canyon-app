package fr.descentecanyon.app.data.repository

import fr.descentecanyon.app.data.remote.backend.ServerCanyonPredictionDto
import fr.descentecanyon.app.data.remote.backend.ServerPredictionsDto
import fr.descentecanyon.app.data.remote.backend.ServerRiverGaugeDto
import fr.descentecanyon.app.domain.model.DailyFlow
import fr.descentecanyon.app.domain.model.FlowTrend
import fr.descentecanyon.app.domain.model.FlowZone
import fr.descentecanyon.app.domain.model.NiveauDebit
import fr.descentecanyon.app.domain.model.PredictedDebitLevel
import fr.descentecanyon.app.domain.model.RiverGaugeSource
import fr.descentecanyon.app.domain.model.UsualBand
import fr.descentecanyon.app.domain.model.ZonePosition
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.zip.GZIPOutputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerPredictionStoreTest {

    private val directory: File = Files.createTempDirectory("server-predictions").toFile()
    private val json = Json { ignoreUnknownKeys = true }
    private val fixture: ByteArray = javaClass.classLoader!!.getResourceAsStream("backend/predictions.json.gz")!!.use { it.readBytes() }

    @After
    fun tearDown() {
        directory.deleteRecursively()
    }

    private fun store(at: String) = ServerPredictionStore(directory, json, Clock.fixed(Instant.parse(at), ZoneOffset.UTC))

    @Test
    fun `the server's estimate of today is read with its basis and the live check`() {
        store(MORNING).install(fixture, SHA)
        val store = store(MORNING)

        val predictions = checkNotNull(store.predictions(23222))
        assertFalse(predictions.isFromCache)
        assertEquals("Europe/Paris", predictions.timezone)
        assertEquals(Instant.parse("2026-11-25T07:00:00Z"), predictions.computedAt)
        assertEquals(listOf(0, 1, 2), predictions.predictions.map { it.horizonDays })
        val today = predictions.predictions.first()
        assertEquals(LocalDate.of(2026, 11, 25), today.date)
        assertEquals(NiveauDebit.GROS, today.ordinalLevel)
        assertEquals(PredictedDebitLevel.HIGH, today.level)
        assertEquals(1.0, today.levelProbabilities.values.sum(), 1e-3)
        assertEquals(LocalDate.of(2026, 11, 25).minusDays(1133), predictions.basis?.lastReportDate)
        assertEquals(19649L, store.lastReportDay(23222))
        assertNull(store.predictions(1))

        val check = checkNotNull(store.liveCheck())
        assertEquals(LocalDate.of(2026, 8, 27), check.since)
        assertEquals(listOf(40, 38, 0), check.horizons.map { it.reportCount })
        assertEquals(31, check.horizons.first().exactCount)
        assertEquals(5, check.horizons.first().highCaughtCount)
    }

    @Test
    fun `an earlier file shows its days still to come as an earlier estimate, while it has some`() {
        store(MORNING).install(fixture, SHA)

        assertFalse(checkNotNull(store("2026-11-25T20:30:00Z").predictions(23222)).isFromCache)
        // More than fourteen hours: no newer file came, the same days are shown as an earlier estimate.
        val late = checkNotNull(store("2026-11-25T21:30:00Z").predictions(23222))
        assertTrue(late.isFromCache)
        assertEquals(LocalDate.of(2026, 11, 25), late.predictions.first().date)
        assertNotNull(late.basis)
        // The next day in Paris (no network in the mountains): tomorrow's estimate is today's.
        val nextDay = checkNotNull(store("2026-11-25T23:30:00Z").predictions(23222))
        assertTrue(nextDay.isFromCache)
        assertEquals(listOf(LocalDate.of(2026, 11, 26), LocalDate.of(2026, 11, 27)), nextDay.predictions.map { it.date })
        assertEquals(listOf(0, 1), nextDay.predictions.map { it.horizonDays })
        // The inputs were read for the file's first day: not shown with another day.
        assertNull(nextDay.basis)
        assertEquals(listOf(0), checkNotNull(store("2026-11-27T05:00:00Z").predictions(23222)).predictions.map { it.horizonDays })
        // Four days later the file has nothing left to show.
        assertNull(store("2026-11-29T07:00:01Z").predictions(23222))
        assertNull(store("2026-11-29T07:00:01Z").lastReportDay(23222))
    }

    @Test
    fun `the estimates of one day are read at once for a list, any day still to come`() {
        store(MORNING).install(fixture, SHA)
        val ids = listOf(23222, 2257, 1)

        val today = store(MORNING).dailyFor(ids, LocalDate.of(2026, 11, 25))
        assertEquals(setOf(23222, 2257), today.keys)
        val whole = checkNotNull(store(MORNING).predictions(23222))
        assertEquals(whole.predictions.first(), today.getValue(23222))
        val dayAfter = store(MORNING).dailyFor(ids, LocalDate.of(2026, 11, 27))
        assertEquals(whole.predictions[2], dayAfter.getValue(23222))
        assertEquals(2, dayAfter.getValue(23222).horizonDays)

        assertTrue(store(MORNING).dailyFor(ids, LocalDate.of(2026, 11, 28)).isEmpty())
        // The next day (in Paris): tomorrow's estimate is today's, yesterday's is gone.
        assertEquals(0, store("2026-11-25T23:30:00Z").dailyFor(ids, LocalDate.of(2026, 11, 26)).getValue(23222).horizonDays)
        assertTrue(store("2026-11-25T23:30:00Z").dailyFor(ids, LocalDate.of(2026, 11, 25)).isEmpty())
        assertTrue(store("2026-11-29T07:00:01Z").dailyFor(ids, LocalDate.of(2026, 11, 27)).isEmpty())
    }

    @Test
    fun `a file of another schema is refused and the kept one stays, clear removes it`() {
        val store = store(MORNING)
        store.install(fixture, SHA)
        val other = gzip("""{"schema":2,"computedAt":0}""")

        runCatching { store.install(other, "other") }
        assertEquals(SHA, store.installedSha256())
        assertNotNull(store.predictions(23222))

        store.clear()
        assertNull(store.installedSha256())
        assertNull(store.predictions(23222))
    }

    @Test
    fun `the risk bucket follows the app's decision rule`() {
        fun level(rank: Int, probabilities: List<Double>): PredictedDebitLevel {
            val day = JsonArray(
                listOf(
                    JsonPrimitive("2026-11-25"),
                    JsonPrimitive(0),
                    JsonArray(probabilities.map(::JsonPrimitive)),
                    JsonPrimitive(rank),
                    JsonPrimitive(rank.toDouble()),
                    JsonPrimitive(0.27),
                ),
            )
            val canyon = ServerCanyonPredictionDto(tz = "UTC", days = listOf(day))
            val file = ServerPredictionsDto(schema = 1, computedAt = 0, canyons = mapOf("1" to canyon))
            return checkNotNull(ServerPredictionStore.toDomain(file, canyon, null, Instant.parse(MORNING))).predictions.single().level
        }

        assertEquals(PredictedDebitLevel.LOW, level(1, listOf(0.1, 0.6, 0.2, 0.05, 0.03, 0.02)))
        assertEquals(PredictedDebitLevel.MEDIUM, level(2, listOf(0.05, 0.15, 0.6, 0.15, 0.03, 0.02)))
        // Below GROS but P(GROS or more) above the threshold of the balanced policy.
        assertEquals(PredictedDebitLevel.HIGH, level(2, listOf(0.05, 0.1, 0.55, 0.2, 0.05, 0.05)))
        assertEquals(PredictedDebitLevel.HIGH, level(4, listOf(0.0, 0.0, 0.1, 0.3, 0.4, 0.2)))
    }

    @Test
    fun `the gauge of a canyon is read with its zones and history, its measure dropped when old`() {
        val gauge = """
            {"code":"Y6424010","name":"L'Esteron à Sigale","river":"L'Esteron","kind":"downstream","km":6.1,"areaRatio":1.66,
             "q":1.2,"at":${Instant.parse("2026-11-25T09:30:00Z").epochSecond},"q24h":0.9,"qYesterday":1.0,
             "ranges":{"CORRECT":[0.6,0.9,1.3,120]},
             "zones":[{"low":"FILET","high":"FILET","from":0.1,"to":0.5},{"low":"CORRECT","high":"GROS","from":0.5,"to":4.4},
                      {"low":"UNKNOWN","high":"CRUE","from":4.4}],
             "historyFrom":${LocalDate.parse("2026-11-22").toEpochDay()},"history":[0.7,null,1.0],"later":true}
        """.trimIndent()
        val canyon = json.decodeFromString(ServerCanyonPredictionDto.serializer(), """{"tz":"Europe/Paris","gauge":$gauge}""")
        val computedAt = Instant.parse("2026-11-25T07:00:00Z")

        val flow = checkNotNull(ServerPredictionStore.measuredFlowOf(checkNotNull(canyon.gauge), computedAt, Instant.parse(MORNING)))
        assertEquals("L'Esteron à Sigale", flow.stationName)
        assertEquals(RiverGaugeSource.HUBEAU, flow.source)
        assertFalse(flow.isUpstream)
        assertEquals(6.1, checkNotNull(flow.kmDownstream), 1e-9)
        assertEquals(1.2, checkNotNull(flow.flowM3s), 1e-9)
        assertEquals(FlowTrend.RISING, flow.trend)
        // A zone of a level this app does not know is left out.
        val high = FlowZone(NiveauDebit.CORRECT, NiveauDebit.GROS, 0.5, 4.4)
        assertEquals(listOf(FlowZone(NiveauDebit.FILET, NiveauDebit.FILET, 0.1, 0.5), high), flow.zones)
        assertEquals(ZonePosition.Within(high), flow.position)
        assertEquals(ZonePosition.Above(high), flow.copy(flowM3s = 6.0).position)
        assertEquals(ZonePosition.Below(flow.zones.first()), flow.copy(flowM3s = 0.05).position)
        // A day without a mean is left out.
        assertEquals(
            listOf(DailyFlow(LocalDate.parse("2026-11-22"), 0.7), DailyFlow(LocalDate.parse("2026-11-24"), 1.0)),
            flow.history,
        )

        // In the evening the measure of the morning is too old, yesterday's mean is still right.
        val evening = checkNotNull(ServerPredictionStore.measuredFlowOf(canyon.gauge!!, computedAt, Instant.parse("2026-11-25T22:00:00Z")))
        assertNull(evening.flowM3s)
        assertNull(evening.trend)
        assertEquals(1.0, checkNotNull(evening.shownFlowM3s), 1e-9)
        // The next day nothing of the file is current.
        assertNull(ServerPredictionStore.measuredFlowOf(canyon.gauge!!, computedAt, Instant.parse("2026-11-26T09:00:00Z")))
    }

    @Test
    fun `a gauge of a later source comes under flowGauge and is credited to it`() {
        val gauge = """
            {"code":"2086","source":"bafu","name":"Brenno - Loderio","river":"Brenno","kind":"downstream","km":8.5,
             "q":6.0,"at":${Instant.parse("2026-11-25T09:30:00Z").epochSecond},"q24h":3.0,"qYesterday":3.0}
        """.trimIndent()
        val canyon = json.decodeFromString(ServerCanyonPredictionDto.serializer(), """{"tz":"Europe/Zurich","flowGauge":$gauge}""")
        val flow =
            checkNotNull(
                ServerPredictionStore.measuredFlowOf(
                    checkNotNull(canyon.flowGauge),
                    Instant.parse("2026-11-25T07:00:00Z"),
                    Instant.parse(MORNING),
                ),
            )
        assertEquals(RiverGaugeSource.BAFU, flow.source)
        assertEquals(FlowTrend.RISING, flow.trend)
        assertEquals(RiverGaugeSource.ACA, ServerPredictionStore.gaugeSourceOf("aca"))
        assertEquals(RiverGaugeSource.ARPA_PIEMONTE, ServerPredictionStore.gaugeSourceOf("arpap"))
        assertEquals(RiverGaugeSource.ARSO, ServerPredictionStore.gaugeSourceOf("arso"))
        assertEquals(RiverGaugeSource.HIDROSUR, ServerPredictionStore.gaugeSourceOf("hidrosur"))
        assertEquals(RiverGaugeSource.HUBEAU, ServerPredictionStore.gaugeSourceOf(null))
        // A gauge this app cannot credit is not shown.
        assertNull(ServerPredictionStore.gaugeSourceOf("other"))
    }

    @Test
    fun `a neighbouring river without zones comes with the usual flows and the reports`() {
        val day = LocalDate.parse("2026-11-20").toEpochDay()
        val gauge = """
            {"code":"V1237410","source":"hubeau","name":"Le Laudon","river":"Le Laudon","kind":"neighbour","km":5.2,
             "q":6.0,"at":${Instant.parse("2026-11-25T09:30:00Z").epochSecond},"usual":[0.4,0.8,3.0,5.0],
             "reports":[[$day,"CORRECT",1.2],[${day + 2},"GROS",4.5],[${day + 3},"UNKNOWN",4.5]]}
        """.trimIndent()
        val canyon = json.decodeFromString(ServerCanyonPredictionDto.serializer(), """{"tz":"Europe/Paris","nearGauge":$gauge}""")
        val flow = checkNotNull(
            ServerPredictionStore.measuredFlowOf(checkNotNull(canyon.nearGauge), Instant.parse(MORNING), Instant.parse(MORNING)),
        )
        assertTrue(flow.isNeighbour)
        assertEquals(5.2, flow.neighbourKm)
        assertNull(flow.kmDownstream)
        assertEquals(UsualBand.VERY_HIGH, flow.usualBand)
        // Newest first, a level this app does not know left out.
        assertEquals(listOf(NiveauDebit.GROS, NiveauDebit.CORRECT), flow.reports.map { it.level })
        assertEquals(LocalDate.parse("2026-11-22"), flow.reports.first().date)
    }

    @Test
    fun `a gauge of another source comes apart from the hubeau one and is credited to it`() {
        val day = JsonArray(
            listOf(
                JsonPrimitive("2026-11-25"),
                JsonPrimitive(0),
                JsonArray(listOf(0.1, 0.6, 0.2, 0.05, 0.03, 0.02).map(::JsonPrimitive)),
                JsonPrimitive(1),
                JsonPrimitive(1.0),
                JsonPrimitive(0.27),
            ),
        )
        val gauge = """
            {"code":"A091","source":"saih","name":"Río Alcanadre en Lascellas","river":"Alcanadre","kind":"downstream","km":32.9,
             "q":2.9,"at":${Instant.parse("2026-11-25T09:30:00Z").epochSecond},"q24h":3.1,"qYesterday":3.0}
        """.trimIndent()
        val canyon = json.decodeFromString(ServerCanyonPredictionDto.serializer(), """{"tz":"Europe/Madrid","riverGauge":$gauge}""")
            .copy(days = listOf(day))
        val file =
            ServerPredictionsDto(
                schema = 1,
                computedAt = Instant.parse("2026-11-25T07:00:00Z").epochSecond,
                canyons = mapOf("2551" to canyon),
            )

        val flow = checkNotNull(checkNotNull(ServerPredictionStore.toDomain(file, canyon, null, Instant.parse(MORNING))).measuredFlow)
        assertEquals(RiverGaugeSource.SAIH_EBRO, flow.source)
        assertEquals("Río Alcanadre en Lascellas", flow.stationName)
        assertEquals(2.9, checkNotNull(flow.flowM3s), 1e-9)
    }

    @Test
    fun `a canyon without gauge has no measured flow`() {
        store(MORNING).install(fixture, SHA)
        assertNull(checkNotNull(store(MORNING).predictions(23222)).measuredFlow)
        val upstream = ServerRiverGaugeDto(code = "X", name = "Gauge", kind = "upstream", km = 3.0, qYesterday = 0.4)
        val flow = checkNotNull(ServerPredictionStore.measuredFlowOf(upstream, Instant.parse(MORNING), Instant.parse(MORNING)))
        assertTrue(flow.isUpstream)
        assertNull(flow.kmDownstream)
        assertTrue(flow.zones.isEmpty())
        assertTrue(flow.history.isEmpty())
        assertNull(flow.position)
    }

    @Test
    fun `the days three and four ahead come apart and follow the others`() {
        val store = store(MORNING)
        store.install(gzip(fileWith(gaugeAt = "2026-11-25T06:00:00Z")), SHA)

        val predictions = checkNotNull(store.predictions(42))
        assertEquals(listOf(0, 3, 4), predictions.predictions.map { it.horizonDays })
        assertEquals(4, store.dailyFor(listOf(42), LocalDate.of(2026, 11, 29)).getValue(42).horizonDays)
        assertEquals(listOf(0, 3), checkNotNull(store.liveCheck()).horizons.map { it.horizonDays })
        // Four days of estimates: three days later the last ones are still there.
        assertEquals(listOf(0, 1), checkNotNull(store("2026-11-28T06:00:00Z").predictions(42)).predictions.map { it.horizonDays })
    }

    @Test
    fun `the latest river flow replaces the one of the estimates only when it is newer`() {
        val store = store(MORNING)
        val rivers = """{"schema":1,"gauges":{"Y1":[${Instant.parse("2026-11-25T09:00:00Z").epochSecond},2.5,1.0]}}"""
        store.install(gzip(fileWith(gaugeAt = "2026-11-25T06:00:00Z")), SHA)
        assertTrue(store.hasGauge(42))
        assertFalse(store.hasGauge(1))
        assertEquals(1.0, checkNotNull(checkNotNull(store.predictions(42)).measuredFlow).flowM3s)

        store.installRivers(gzip(rivers), "rivers")
        val flow = checkNotNull(checkNotNull(store.predictions(42)).measuredFlow)
        assertEquals(2.5, flow.flowM3s)
        assertEquals(Instant.parse("2026-11-25T09:00:00Z"), flow.measuredAt)
        assertEquals(FlowTrend.RISING, flow.trend)

        store.install(gzip(fileWith(gaugeAt = "2026-11-25T09:30:00Z")), "newer")
        assertEquals(1.0, checkNotNull(checkNotNull(store.predictions(42)).measuredFlow).flowM3s)
    }

    private fun fileWith(gaugeAt: String): String {
        fun day(date: String, horizon: Int) = """["$date",$horizon,[0.1,0.6,0.2,0.05,0.03,0.02],1,1.0,0.27]"""
        fun check(horizon: Int) = """{"horizon":$horizon,"reports":10,"exact":7,"withinOne":10,"high":1,"highCaught":1}"""
        val later = "${day("2026-11-28", 3)},${day("2026-11-29", 4)}"
        val gauge = """{"code":"Y1","name":"Station","kind":"downstream","q":1.0,"at":${Instant.parse(gaugeAt).epochSecond},"q24h":1.0}"""
        return """
            {"schema":1,"computedAt":${Instant.parse("2026-11-25T07:00:00Z").epochSecond},
             "liveCheck":{"days":90,"since":"2026-08-27","byHorizon":[${check(0)}],"laterByHorizon":[${check(3)}]},
             "canyons":{"42":{"tz":"Europe/Paris","days":[${day("2026-11-25", 0)}],"later":[$later],"gauge":$gauge}}}
        """.trimIndent()
    }

    private fun gzip(text: String): ByteArray = ByteArrayOutputStream().also { out ->
        GZIPOutputStream(out).use { it.write(text.toByteArray()) }
    }.toByteArray()

    private companion object {
        const val MORNING = "2026-11-25T10:00:00Z"
        const val SHA = "fixture"
    }
}
