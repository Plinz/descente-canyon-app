package fr.descentecanyon.app.domain.model

import java.text.Normalizer

/**
 * The photo at the top of a canyon page. The site lists a gallery in the order it was sent, and a
 * series often starts on the approach ("01 approche", "parking", the road sign): the first photo
 * says little of the canyon. The captions tell where a photo was taken, so the first one inside the
 * canyon (a waterfall, an abseil, a pool, a narrow) is shown; a photo chosen by the user wins.
 */
object HeroPhotoChoice {

    /** From this score a caption names something inside the canyon worth showing. */
    private const val GOOD_SCORE = 3

    fun choose(photos: List<CanyonPhoto>, chosenUrl: String? = null): CanyonPhoto? {
        if (photos.isEmpty()) return null
        chosenUrl?.let { url -> photos.firstOrNull { it.url == url }?.let { return it } }
        val scores = photos.map { score(it.description) }
        val firstGood = scores.indexOfFirst { it >= GOOD_SCORE }
        if (firstGood >= 0) return photos[firstGood]
        // Nothing says "in the canyon": the best caption, the earliest photo on a tie (no caption
        // at all keeps the site's first photo).
        val best = scores.indices.maxWith(compareBy<Int> { scores[it] }.thenByDescending { it })
        return photos[best]
    }

    /** How much a caption points inside the canyon (above 0) or around it (below 0); 0 without one. */
    fun score(caption: String?): Int {
        if (caption.isNullOrBlank()) return 0
        val text = normalize(caption)
        return WORDS.sumOf { (pattern, weight) -> if (pattern.containsMatchIn(text)) weight else 0 }
    }

    private fun normalize(text: String): String = Normalizer.normalize(text.lowercase(), Normalizer.Form.NFD)
        .replace(DIACRITICS, "")

    private val DIACRITICS = Regex("\\p{Mn}+")

    private fun word(pattern: String, weight: Int) = Regex("(?<![a-z0-9])(?:$pattern)(?![a-z])") to weight

    private val WORDS = listOf(
        // Around the canyon: the way there and back, the car, maps and diagrams.
        word("approche|acces|access|approach|zustieg", -3),
        word("parking|voiture|car park|parcheggio|aparcamiento", -4),
        word("route|piste|sentier|sente|chemin|path|trail|sentiero|sendero", -2),
        word("panneau|pancarte|sign", -4),
        word("retour|return|ruckweg|navette", -3),
        word("topo|plan|carte|map|schema|croquis|sketch", -4),
        word("cairn|spit|pont|bridge", -2),
        word("relais|amarrage|anchor|depart|sortie|exit|echappatoire|main courante", -1),
        // Inside: what the descent is about.
        word("cascades?|waterfalls?|cascata|cascate|cascada|wasserfall", 3),
        word("tob(?:oggan|ogan|bogan|oga)?s?|slides?|scivolo", 3),
        word("vasques?|pools?|pozza|poza|marmites?|bassine?s?", 3),
        word("encaisse(?:ment)?|gorges?|goulets?|goulottes?|etroit(?:ure)?s?|narrows?|forra|klamm", 3),
        word("rappels?|abseils?|calata", 2),
        word("sauts?|jumps?|salto", 2),
        word("c ?\\d+", 2),
        word("r ?\\d+|t ?\\d+", 1),
        word("grotte|arche|arch|cave", 2),
        word("beaux?|belles?|superbe|magnifique|grandiose|splendide|jolie?s?|sublime|regalade|beautiful|bellissim[ao]|precios[ao]", 2),
        word("finale?|terminale|actif|resurgence|couleurs?", 1),
    )
}
