package fr.descentecanyon.app.data.remote.auth

import fr.descentecanyon.app.data.network.SiteCookieJar
import fr.descentecanyon.app.data.network.SiteHttpClient
import fr.descentecanyon.app.data.remote.SiteUrls
import fr.descentecanyon.app.domain.error.AppError
import fr.descentecanyon.app.domain.error.AppException
import fr.descentecanyon.app.domain.error.suspendRunCatching
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jsoup.nodes.Element

/** State of the descente-canyon.com session. */
sealed interface SessionState {
    data object Anonymous : SessionState
    data class Active(val username: String) : SessionState

    /** The site no longer recognizes the saved session; the user has to log in again. */
    data class Expired(val username: String) : SessionState
}

/**
 * Single owner of the descente-canyon.com session: logs in, persists the session cookies while the
 * session is open and detects its expiry.
 *
 * The site's own session lasts as long as the phpBB session behind it: an hour without visit, or a
 * change of IP address, ends it. Logging in through the forum with "Se souvenir de moi" adds a phpBB
 * autologin key, from which the site reopens the session for a year; the site's /login form has no
 * such option and stays the fallback.
 */
@Singleton
class SessionManager @Inject constructor(
    private val siteClient: SiteHttpClient,
    private val cookieJar: SiteCookieJar,
    private val credentialStore: CredentialStore,
) {

    private val loginMutex = Mutex()
    private val _state = MutableStateFlow<SessionState>(SessionState.Anonymous)
    val state: StateFlow<SessionState> = _state.asStateFlow()

    val loggedInUsername: String? get() = (_state.value as? SessionState.Active)?.username
    val isLoggedIn: Boolean get() = _state.value is SessionState.Active

    init {
        cookieJar.onCookiesChanged = { cookies ->
            // The site may rotate its session cookie: keep the stored copy current.
            if (_state.value is SessionState.Active) credentialStore.updateSessionCookies(cookies)
        }
    }

    /**
     * Logs in and returns the username.
     * @throws AppException [AppError.InvalidCredentials] when the site still shows the login form,
     * [AppError.UnexpectedResponse] when the answer cannot be interpreted, or a transport error.
     */
    suspend fun login(username: String, password: String): String = loginMutex.withLock {
        cookieJar.clear()
        val status = try {
            loginThroughForum(username, password) ?: run {
                cookieJar.clear()
                loginThroughSite(username, password)
            }
        } catch (exception: Exception) {
            cookieJar.clear()
            throw exception
        }
        when (status) {
            SiteSessionInspector.Status.LOGGED_IN -> {
                credentialStore.saveSession(username, cookieJar.snapshot())
                _state.value = SessionState.Active(username)
                username
            }

            SiteSessionInspector.Status.LOGGED_OUT -> {
                cookieJar.clear()
                throw AppException(AppError.InvalidCredentials)
            }

            SiteSessionInspector.Status.UNKNOWN -> {
                cookieJar.clear()
                throw AppException(AppError.UnexpectedResponse)
            }
        }
    }

    /**
     * Logs in with the forum form, "Se souvenir de moi" ticked, and checks that the site took the
     * session. Null when that route cannot be used (form not found, visual confirmation asked after
     * failed attempts, session not taken by the site): the site form is tried instead.
     */
    private suspend fun loginThroughForum(username: String, password: String): SiteSessionInspector.Status? {
        val form = siteClient.get(SiteUrls.FORUM_LOGIN).document.selectFirst("form#login") ?: return null
        val action = form.absUrl("action")
        if (!action.startsWith(SiteUrls.FORUM_ACCOUNT) || form.selectFirst("input[name=autologin]") == null) return null
        val fields = form.select("input[type=hidden][name]").associate { it.attr("name") to it.attr("value") } + mapOf(
            "username" to username,
            "password" to password,
            "autologin" to "on",
            "login" to "Connexion",
        )
        // phpBB refuses a form sent back within the second it was displayed.
        delay(FORUM_FORM_MIN_AGE_MS)
        val answer = siteClient.postForm(url = action, fields = fields, referer = SiteUrls.FORUM_LOGIN, origin = SiteUrls.BASE_URL)
        val refusedForm = answer.document.selectFirst("form#login")?.takeIf { it.selectFirst("input[name=password]") != null }
        if (refusedForm != null) {
            return if (refusedForm.asksVisualConfirmation()) null else SiteSessionInspector.Status.LOGGED_OUT
        }
        // The forum pages have no site navigation bar: ask the site itself.
        val home = siteClient.get(SiteUrls.HOME).document
        return SiteSessionInspector.inspect(home, username).takeIf { it == SiteSessionInspector.Status.LOGGED_IN }
    }

    /** POST /login with "username" and "password": a session without autologin key. */
    private suspend fun loginThroughSite(username: String, password: String): SiteSessionInspector.Status {
        val page = siteClient.postForm(
            url = SiteUrls.LOGIN,
            fields = mapOf("username" to username, "password" to password),
        )
        return SiteSessionInspector.inspect(page.document, username)
    }

    /** Restores the persisted session without network access; returns whether one was found. */
    fun restoreSession(): Boolean {
        val username = credentialStore.getUsername() ?: return false
        val cookies = credentialStore.getSessionCookies()
        if (cookies.isEmpty()) return false
        cookieJar.replaceAll(cookies)
        _state.value = SessionState.Active(username)
        return true
    }

    /**
     * Asks the site whether the open session is still valid and marks it expired otherwise.
     * An unreadable answer (maintenance page...) keeps the session.
     */
    suspend fun validateSession(): SessionState {
        val active = _state.value as? SessionState.Active ?: return _state.value
        val page = siteClient.get(SiteUrls.HOME)
        if (SiteSessionInspector.inspect(page.document, active.username) == SiteSessionInspector.Status.LOGGED_OUT) {
            markExpired()
        }
        return _state.value
    }

    /** Called when a page answered as if the user were anonymous although a session was open. */
    fun markExpired() {
        val username = loggedInUsername ?: return
        cookieJar.clear()
        credentialStore.clearSession(keepUsername = true)
        _state.value = SessionState.Expired(username)
    }

    /**
     * Forgets the session at once, then asks the forum to revoke the autologin key, which would
     * otherwise stay valid for a year (the site's own logout leaves it). Offline, the key is only
     * forgotten by the phone.
     */
    suspend fun logout() {
        loginMutex.withLock {
            credentialStore.clearSession(keepUsername = false)
            _state.value = SessionState.Anonymous
            try {
                if (cookieJar.hasAutologinKey()) {
                    suspendRunCatching { revokeAutologinKey() }
                }
            } finally {
                cookieJar.clear()
            }
        }
    }

    /** The forum's logout link carries the session id; following it deletes the key of the session. */
    private suspend fun revokeAutologinKey() {
        val account = siteClient.get(SiteUrls.FORUM_ACCOUNT, REVOKE_TIMEOUT_MS).document
        val logoutUrl = account.selectFirst("a[href*=mode=logout]")?.absUrl("href")
            ?.takeIf { it.startsWith(SiteUrls.FORUM_ACCOUNT) }
            ?: return
        siteClient.get(logoutUrl, REVOKE_TIMEOUT_MS)
    }

    /** Username remembered from the last session, used to prefill the login form. */
    fun rememberedUsername(): String? = credentialStore.getUsername()

    /** A field the phone cannot fill (picture, question, reCAPTCHA...) next to the usual ones. */
    private fun Element.asksVisualConfirmation(): Boolean = select("input[name], textarea[name], select[name]").any { field ->
        field.attr("type") !in PASSIVE_INPUT_TYPES && field.attr("name") !in USUAL_LOGIN_FIELDS
    } || selectFirst(".g-recaptcha, .h-captcha, [data-sitekey], iframe") != null

    private companion object {
        const val FORUM_FORM_MIN_AGE_MS = 1_100L
        const val REVOKE_TIMEOUT_MS = 10_000L
        val PASSIVE_INPUT_TYPES = setOf("hidden", "submit", "button", "reset")
        val USUAL_LOGIN_FIELDS = setOf("username", "password", "autologin", "viewonline")
    }
}
