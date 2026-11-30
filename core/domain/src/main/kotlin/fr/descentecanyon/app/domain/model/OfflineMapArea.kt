package fr.descentecanyon.app.domain.model

/** The base map around a canyon, kept on the phone for use without network. */
data class OfflineMapArea(
    val canyonId: Int,
    val name: String,
    /** Kept for an outing to come, and removed once it is over (else asked for, kept until removed). */
    val forOuting: Boolean,
    /** Bytes downloaded so far. */
    val sizeBytes: Long,
    /** Share of the area downloaded, 0 to 1. */
    val progress: Float,
    val complete: Boolean,
    /** The last download attempt failed (it starts again with the network). */
    val failed: Boolean = false,
)
