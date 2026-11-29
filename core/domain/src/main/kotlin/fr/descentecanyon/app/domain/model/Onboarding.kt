package fr.descentecanyon.app.domain.model

/**
 * A hint shown once, at the first visit of its screen, over the element it explains. When several
 * elements of a screen have one, the first in this order comes first.
 */
enum class Hint {
    CANYON_PLAN,
    CANYON_MAP,
    CANYON_REPORT,
    CANYON_MAP_LAYERS,
    EXPLORE_MODE,
    HOME_FEED,
    OUTINGS_STAY,
    PLAN_ALERT,
    ME_ACCOUNT,
    ME_FOLLOWS,
}

/** A presentation in pages, seen in one go before the app: the welcome of a new install, or the news of an update. */
enum class Tour {
    WELCOME,
    WHATS_NEW,
}

/**
 * A page of a [Tour]. [coveredHint] is the hint it makes needless: the page shows the same element,
 * so the hint is not shown again once the page was seen.
 */
enum class TourPage(val coveredHint: Hint? = null) {
    // The welcome.
    WELCOME,
    FIND(Hint.EXPLORE_MODE),
    CANYON_MAP(Hint.CANYON_MAP),
    HOME_FEED(Hint.HOME_FEED),
    SAFETY,
    ZONE,
    ACCOUNT(Hint.ME_ACCOUNT),

    // The news of version 2 (the app since 2.10.2): five tabs, the canyon page, the canyon map…
    NEW_NAVIGATION,
    NEW_EXPLORE(Hint.EXPLORE_MODE),
    NEW_CANYON_PAGE,
    NEW_OUTINGS,
    NEW_ME,
}

/** The pages of [tour]: the whole welcome, or the news newer than [whatsNewSeen]; the account page only for someone not [connected]. */
fun tourPages(tour: Tour, whatsNewSeen: Int, connected: Boolean): List<TourPage> {
    val pages = when (tour) {
        Tour.WELCOME -> listOf(
            TourPage.WELCOME,
            TourPage.FIND,
            TourPage.CANYON_MAP,
            TourPage.HOME_FEED,
            TourPage.SAFETY,
            TourPage.ZONE,
            TourPage.ACCOUNT,
        )

        Tour.WHATS_NEW -> WHATS_NEW_PAGES.filter { (_, version) -> version > whatsNewSeen }.map { it.first }
    }
    return pages.filterNot { it == TourPage.ACCOUNT && connected }
}

/**
 * Each page of news with the version of [OnboardingState.WHATS_NEW_VERSION] that brought it, in the
 * order shown. Version 2 ends with what was already there but too little known: the forum on the
 * home screen and the account.
 */
private val WHATS_NEW_PAGES = listOf(
    TourPage.NEW_NAVIGATION to 2,
    TourPage.NEW_EXPLORE to 2,
    TourPage.NEW_CANYON_PAGE to 2,
    TourPage.CANYON_MAP to 2,
    TourPage.NEW_OUTINGS to 2,
    TourPage.NEW_ME to 2,
    TourPage.HOME_FEED to 2,
    TourPage.ACCOUNT to 2,
)

/**
 * Where the user is in the onboarding. It is decided once ([isSetUp]): a new install gets the
 * welcome, an update the news ([pendingTour]); the hints come afterwards, screen by screen.
 */
data class OnboardingState(
    val isSetUp: Boolean = false,
    val welcomeDone: Boolean = true,
    val seenHints: Set<Hint> = emptySet(),
    /** The last news seen, compared with [WHATS_NEW_VERSION]. */
    val whatsNewSeen: Int = WHATS_NEW_VERSION,
) {
    /** The presentation to show before the app, if any: the welcome first, the news otherwise. */
    val pendingTour: Tour?
        get() = when {
            !isSetUp -> null
            !welcomeDone -> Tour.WELCOME
            whatsNewSeen < WHATS_NEW_VERSION -> Tour.WHATS_NEW
            else -> null
        }

    companion object {
        /**
         * Raised with each release that brings news pages (see WHATS_NEW_PAGES). 1 was a card on the
         * home screen (3.2); 2 is the new app, for those who update from 2.10.2.
         */
        const val WHATS_NEW_VERSION = 2
    }
}

/**
 * The hint to show among those whose element is on screen ([requested]): one at a time, each once,
 * the first in [Hint] order, and never a second one during the same visit of a screen ([blocked]:
 * those on screen when a hint was closed, until they leave it).
 */
fun currentHint(requested: Collection<Hint>, seen: Set<Hint>, blocked: Set<Hint>, enabled: Boolean): Hint? =
    if (enabled) requested.filter { it !in seen && it !in blocked }.minByOrNull { it.ordinal } else null
