package fr.descentecanyon.app.data.network

import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/**
 * Cookie store of the descente-canyon.com client.
 *
 * Cookies are only accepted from, and only sent to, descente-canyon.com (and its subdomains) over
 * HTTPS, so the session can never leak to another host or travel in clear text. The jar itself is
 * in memory; [SessionManager][fr.descentecanyon.app.data.remote.auth.SessionManager] persists it
 * while a session is open through [onCookiesChanged].
 *
 * The phpBB autologin key (cookie `<prefix>_k`, set by a forum login with "Se souvenir de moi")
 * is what keeps a member logged in once the phpBB session has ended: the site reopens the session
 * from it without changing it. The forum, however, replaces the key each time it reopens a
 * session, so two forum pages loaded at the same time with the same key would leave one of them
 * anonymous and that answer would erase the key. Hence the key is sent to the site's pages and to
 * the forum's account page (login, logout) only, and while a key is held an anonymous answer
 * cannot overwrite the phpBB cookies.
 */
@Singleton
class SiteCookieJar @Inject constructor() : CookieJar {

    private val lock = Any()
    private var cookies: List<Cookie> = emptyList()

    /** Called with the full cookie list every time the site changes a cookie. */
    @Volatile
    var onCookiesChanged: ((List<Cookie>) -> Unit)? = null

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isEmpty() || !isTrustedUrl(url)) return
        val updated = synchronized(lock) {
            val accepted = if (holdsAutologinKey() && cookies.any { it.isAnonymousPhpbbCookie() }) {
                cookies.filterNot { it.phpbbRole() != null }
            } else {
                cookies
            }
            if (accepted.isEmpty()) return
            val replaced = this.cookies.filterNot { existing -> accepted.any { it.sameIdentityAs(existing) } }
            this.cookies = (replaced + accepted).withoutExpired()
            this.cookies
        }
        onCookiesChanged?.invoke(updated)
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (!isTrustedUrl(url)) return emptyList()
        val now = System.currentTimeMillis()
        val sendKey = !url.isForumPage() || url.encodedPath == FORUM_ACCOUNT_PATH
        return synchronized(lock) {
            cookies.filter { it.expiresAt > now && it.matches(url) && (sendKey || !it.isAutologinKey()) }
        }
    }

    /** Whether the jar holds a phpBB autologin key, from which the site reopens an ended session. */
    fun hasAutologinKey(): Boolean = synchronized(lock) { holdsAutologinKey() }

    fun snapshot(): List<Cookie> = synchronized(lock) { cookies.withoutExpired() }

    fun replaceAll(cookies: List<Cookie>) {
        synchronized(lock) { this.cookies = cookies.withoutExpired() }
    }

    fun clear() {
        synchronized(lock) { cookies = emptyList() }
    }

    private fun holdsAutologinKey(): Boolean {
        val now = System.currentTimeMillis()
        return cookies.any { it.isAutologinKey() && it.value.isNotEmpty() && it.expiresAt > now }
    }

    private fun Cookie.sameIdentityAs(other: Cookie): Boolean = name == other.name && domain == other.domain && path == other.path

    private fun List<Cookie>.withoutExpired(): List<Cookie> {
        val now = System.currentTimeMillis()
        return filter { it.expiresAt > now }
    }

    companion object {
        const val TRUSTED_HOST = "descente-canyon.com"
        private const val FORUM_PATH = "/forums/"
        private const val FORUM_ACCOUNT_PATH = "/forums/ucp.php"

        /** phpBB's own cookies, `<prefix>_u` (user id), `<prefix>_k` (autologin key) and `<prefix>_sid`. */
        private val PHPBB_COOKIE = Regex("""phpbb\w*_(u|k|sid)""")

        /** User id phpBB gives to guests. */
        private const val ANONYMOUS_USER_ID = "1"

        fun isTrustedUrl(url: HttpUrl): Boolean {
            val host = url.host.lowercase()
            return url.isHttps && (host == TRUSTED_HOST || host.endsWith(".$TRUSTED_HOST"))
        }

        private fun HttpUrl.isForumPage(): Boolean = encodedPath.startsWith(FORUM_PATH) || encodedPath == FORUM_PATH.trimEnd('/')

        private fun Cookie.phpbbRole(): String? = PHPBB_COOKIE.matchEntire(name)?.groupValues?.get(1)

        private fun Cookie.isAutologinKey(): Boolean = phpbbRole() == "k"

        /** What phpBB sets for a guest: an empty key or the guest user id. */
        private fun Cookie.isAnonymousPhpbbCookie(): Boolean = when (phpbbRole()) {
            "k" -> value.isEmpty()
            "u" -> value == ANONYMOUS_USER_ID
            else -> false
        }
    }
}
