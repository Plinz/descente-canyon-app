package fr.descentecanyon.app.data.remote.backend

import fr.descentecanyon.app.domain.error.AppError
import fr.descentecanyon.app.domain.model.FeedbackRefusal
import fr.descentecanyon.app.domain.model.ProposalRefusal
import fr.descentecanyon.app.domain.model.TrackRejection

/**
 * How one family of server endpoints turns a failed response (HTTP status and the optional
 * `{"error": code, "field": ...}` body) into an [AppError]. Same steps for every family, in this order:
 * a refusal named by the server's code, then "not found" (by code or status), then the family's
 * answer for a given status (rate limit, size limit), then [AppError.UnexpectedResponse] for any
 * other 4xx and [AppError.Http] for the rest.
 */
internal class BackendErrorTable(
    private val refusalOf: (code: String, field: String?) -> AppError? = { _, _ -> null },
    private val notFoundCodes: Set<String>,
    private val notFoundStatuses: Set<Int> = setOf(404),
    private val statusErrors: Map<Int, (code: String?) -> AppError>,
) {
    fun map(status: Int, body: BackendErrorDto?): AppError {
        val code = body?.error
        if (code != null) refusalOf(code, body.field)?.let { return it }
        if (status in notFoundStatuses || (code != null && code in notFoundCodes)) return AppError.NotFound
        statusErrors[status]?.let { return it(code) }
        return if (status in 400..499) AppError.UnexpectedResponse else AppError.Http(status)
    }
}

internal object BackendErrors {

    /** Proposed canyons and edits: every server code of a refusal is a [ProposalRefusal]. */
    val PROPOSALS = BackendErrorTable(
        refusalOf = { code, field ->
            val refusal = if (code.startsWith("INVALID_") || code == "LICENCE_REQUIRED") {
                ProposalRefusal.INVALID
            } else {
                ProposalRefusal.entries.firstOrNull { it.name == code }
            }
            refusal?.let { AppError.ProposalRefused(it, field) }
        },
        notFoundCodes = setOf("NOT_FOUND"),
        statusErrors = mapOf(
            429 to { _ -> AppError.ProposalRefused(ProposalRefusal.RATE_LIMITED) },
            413 to { _ -> AppError.ProposalRefused(ProposalRefusal.TOO_LARGE) },
        ),
    )

    /** Idea box messages. */
    val FEEDBACK = BackendErrorTable(
        refusalOf = { code, _ ->
            val refusal = when (code) {
                "TOO_MANY_OPEN" -> FeedbackRefusal.TOO_MANY_OPEN
                "BAD_KIND", "BAD_REQUEST" -> FeedbackRefusal.INVALID
                else -> FeedbackRefusal.entries.firstOrNull { it.name == code }
            }
            refusal?.let { AppError.FeedbackRefused(it) }
        },
        notFoundCodes = setOf("NOT_FOUND"),
        statusErrors = mapOf(
            429 to { _ -> AppError.FeedbackRefused(FeedbackRefusal.RATE_LIMITED) },
            413 to { _ -> AppError.FeedbackRefused(FeedbackRefusal.TEXT_TOO_LONG) },
        ),
    )

    /** A link that does not exist, expired, or is not this phone's (to change): NotFound. */
    val SHARES = BackendErrorTable(
        notFoundCodes = setOf("NOT_FOUND", "NOT_AUTHOR"),
        notFoundStatuses = setOf(404, 403),
        statusErrors = mapOf(
            429 to { code -> AppError.Rejected(code) },
            413 to { code -> AppError.Rejected(code) },
        ),
    )

    /** Community tracks, and any other endpoint without its own table. */
    val TRACKS = BackendErrorTable(
        refusalOf = { code, _ -> TrackRejection.entries.firstOrNull { it.name == code }?.let { AppError.TrackRejected(it) } },
        notFoundCodes = setOf("NOT_FOUND", "UNKNOWN_CANYON"),
        statusErrors = mapOf(
            429 to { _ -> AppError.TrackRejected(TrackRejection.RATE_LIMITED) },
            413 to { _ -> AppError.TrackRejected(TrackRejection.TOO_LARGE) },
        ),
    )
}
