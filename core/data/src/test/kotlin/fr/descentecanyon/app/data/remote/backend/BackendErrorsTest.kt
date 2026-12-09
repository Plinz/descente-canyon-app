package fr.descentecanyon.app.data.remote.backend

import fr.descentecanyon.app.domain.error.AppError
import fr.descentecanyon.app.domain.model.FeedbackRefusal
import fr.descentecanyon.app.domain.model.ProposalRefusal
import fr.descentecanyon.app.domain.model.TrackRejection
import org.junit.Assert.assertEquals
import org.junit.Test

/** The status and code to [AppError] mapping of each family of server endpoints. */
class BackendErrorsTest {

    private fun BackendErrorTable.of(status: Int, code: String? = null, field: String? = null) =
        map(status, code?.let { BackendErrorDto(it, field) })

    @Test
    fun `proposals map codes then statuses`() {
        val table = BackendErrors.PROPOSALS
        assertEquals(AppError.ProposalRefused(ProposalRefusal.INVALID, "nom"), table.of(400, "INVALID_FIELD", "nom"))
        assertEquals(AppError.ProposalRefused(ProposalRefusal.INVALID, null), table.of(400, "LICENCE_REQUIRED"))
        assertEquals(AppError.ProposalRefused(ProposalRefusal.BLOCKED, null), table.of(403, "BLOCKED"))
        assertEquals(AppError.ProposalRefused(ProposalRefusal.TOO_MANY_PENDING, null), table.of(429, "TOO_MANY_PENDING"))
        assertEquals(AppError.ProposalRefused(ProposalRefusal.UNKNOWN_CANYON, null), table.of(404, "UNKNOWN_CANYON"))
        assertEquals(AppError.NotFound, table.of(404))
        assertEquals(AppError.NotFound, table.of(400, "NOT_FOUND"))
        assertEquals(AppError.ProposalRefused(ProposalRefusal.RATE_LIMITED), table.of(429))
        assertEquals(AppError.ProposalRefused(ProposalRefusal.RATE_LIMITED), table.of(429, "WHATEVER"))
        assertEquals(AppError.ProposalRefused(ProposalRefusal.TOO_LARGE), table.of(413))
        assertEquals(AppError.UnexpectedResponse, table.of(400, "WHATEVER"))
        assertEquals(AppError.UnexpectedResponse, table.of(403))
        assertEquals(AppError.Http(500), table.of(500))
        assertEquals(AppError.Http(503), table.of(503))
        assertEquals(AppError.ProposalRefused(ProposalRefusal.INVALID, null), table.of(503, "INVALID_FIELD"))
    }

    @Test
    fun `feedback maps codes then statuses`() {
        val table = BackendErrors.FEEDBACK
        assertEquals(AppError.FeedbackRefused(FeedbackRefusal.TOO_MANY_OPEN), table.of(409, "TOO_MANY_OPEN"))
        assertEquals(AppError.FeedbackRefused(FeedbackRefusal.INVALID), table.of(400, "BAD_KIND"))
        assertEquals(AppError.FeedbackRefused(FeedbackRefusal.INVALID), table.of(400, "BAD_REQUEST"))
        assertEquals(AppError.FeedbackRefused(FeedbackRefusal.BAD_EMAIL), table.of(400, "BAD_EMAIL"))
        assertEquals(AppError.FeedbackRefused(FeedbackRefusal.BLOCKED), table.of(403, "BLOCKED"))
        assertEquals(AppError.NotFound, table.of(404))
        assertEquals(AppError.NotFound, table.of(400, "NOT_FOUND"))
        assertEquals(AppError.FeedbackRefused(FeedbackRefusal.RATE_LIMITED), table.of(429))
        assertEquals(AppError.FeedbackRefused(FeedbackRefusal.TEXT_TOO_LONG), table.of(413))
        assertEquals(AppError.UnexpectedResponse, table.of(400, "WHATEVER"))
        assertEquals(AppError.UnexpectedResponse, table.of(403))
        assertEquals(AppError.Http(502), table.of(502))
    }

    @Test
    fun `shares map not found and rejections`() {
        val table = BackendErrors.SHARES
        assertEquals(AppError.NotFound, table.of(404))
        assertEquals(AppError.NotFound, table.of(403))
        assertEquals(AppError.NotFound, table.of(400, "NOT_FOUND"))
        assertEquals(AppError.NotFound, table.of(409, "NOT_AUTHOR"))
        assertEquals(AppError.Rejected(null), table.of(429))
        assertEquals(AppError.Rejected("QUOTA"), table.of(429, "QUOTA"))
        assertEquals(AppError.Rejected("TOO_LARGE"), table.of(413, "TOO_LARGE"))
        assertEquals(AppError.UnexpectedResponse, table.of(400, "BAD_REQUEST"))
        assertEquals(AppError.UnexpectedResponse, table.of(409))
        assertEquals(AppError.Http(500), table.of(500))
    }

    @Test
    fun `tracks map rejections then statuses`() {
        val table = BackendErrors.TRACKS
        assertEquals(AppError.TrackRejected(TrackRejection.INVALID_GPX), table.of(400, "INVALID_GPX"))
        assertEquals(AppError.TrackRejected(TrackRejection.DUPLICATE), table.of(409, "DUPLICATE"))
        assertEquals(AppError.TrackRejected(TrackRejection.NOT_AUTHOR), table.of(403, "NOT_AUTHOR"))
        assertEquals(AppError.NotFound, table.of(404))
        assertEquals(AppError.NotFound, table.of(400, "NOT_FOUND"))
        assertEquals(AppError.NotFound, table.of(400, "UNKNOWN_CANYON"))
        assertEquals(AppError.TrackRejected(TrackRejection.RATE_LIMITED), table.of(429))
        assertEquals(AppError.TrackRejected(TrackRejection.TOO_LARGE), table.of(413))
        assertEquals(AppError.UnexpectedResponse, table.of(400, "WHATEVER"))
        assertEquals(AppError.UnexpectedResponse, table.of(403))
        assertEquals(AppError.Http(500), table.of(500))
    }
}
