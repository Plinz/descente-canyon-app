package fr.descentecanyon.app.data.remote.auth

import fr.descentecanyon.app.data.network.SiteCookieJar
import fr.descentecanyon.app.data.remote.SiteUrls
import fr.descentecanyon.app.domain.error.AppError
import fr.descentecanyon.app.domain.error.AppException
import fr.descentecanyon.app.testutil.FakeSiteHttpClient
import fr.descentecanyon.app.testutil.InMemoryCredentialStore
import fr.descentecanyon.app.testutil.SitePages
import kotlinx.coroutines.test.runTest
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SessionManagerTest {

    private val siteClient = FakeSiteHttpClient()
    private val cookieJar = SiteCookieJar()
    private val store = InMemoryCredentialStore()
    private val sessionManager = SessionManager(siteClient, cookieJar, store)
    private val siteUrl = SiteUrls.HOME.toHttpUrl()

    @Test
    fun `initial state is anonymous`() {
        assertEquals(SessionState.Anonymous, sessionManager.state.value)
        assertFalse(sessionManager.isLoggedIn)
        assertNull(sessionManager.loggedInUsername)
    }

    @Test
    fun `login goes through the forum with autologin and checks the site`() = runTest {
        siteClient.scriptForumLogin("Antoine")

        assertEquals("Antoine", sessionManager.login("Antoine", "secret"))

        assertEquals(SessionState.Active("Antoine"), sessionManager.state.value)
        assertEquals("Antoine", store.storedUsername)
        val post = siteClient.posts.single()
        assertEquals(SitePages.FORUM_LOGIN_ACTION, post.url)
        assertEquals(
            mapOf(
                "redirect" to "index.php",
                "creation_time" to "1796122360",
                "form_token" to "797287d87c",
                "sid" to "0123abcd",
                "username" to "Antoine",
                "password" to "secret",
                "autologin" to "on",
                "login" to "Connexion",
            ),
            post.fields,
        )
        assertEquals(listOf(SiteUrls.FORUM_LOGIN, SiteUrls.HOME), siteClient.gets)
    }

    @Test
    fun `a forum login refused for the password is invalid credentials`() = runTest {
        siteClient.onGet(SiteUrls.FORUM_LOGIN, SitePages.forumLoginForm())
        siteClient.onPost(SitePages.FORUM_LOGIN_ACTION, SitePages.forumLoginForm(error = "Vous avez indiqué un mot de passe incorrect."))

        assertEquals(AppError.InvalidCredentials, loginFailure("Antoine"))
        assertEquals(SessionState.Anonymous, sessionManager.state.value)
        assertNull(store.storedUsername)
        assertEquals(listOf(SitePages.FORUM_LOGIN_ACTION), siteClient.posts.map { it.url })
    }

    @Test
    fun `a visual confirmation asked by the forum falls back to the site form`() = runTest {
        siteClient.onGet(SiteUrls.FORUM_LOGIN, SitePages.forumLoginForm())
        siteClient.onPost(
            SitePages.FORUM_LOGIN_ACTION,
            SitePages.forumLoginForm(
                error = "Vous avez dépassé le nombre maximal de tentatives de connexion.",
                extraFields = """<input type="text" name="confirm_code" />""",
            ),
        )
        siteClient.onPost(SiteUrls.LOGIN, SitePages.loggedIn("Antoine"))

        assertEquals("Antoine", sessionManager.login("Antoine", "secret"))

        assertEquals(listOf(SitePages.FORUM_LOGIN_ACTION, SiteUrls.LOGIN), siteClient.posts.map { it.url })
        assertEquals(mapOf("username" to "Antoine", "password" to "secret"), siteClient.posts.last().fields)
    }

    @Test
    fun `a forum session the site does not take falls back to the site form`() = runTest {
        siteClient.onGet(SiteUrls.FORUM_LOGIN, SitePages.forumLoginForm())
        siteClient.onPost(SitePages.FORUM_LOGIN_ACTION, SitePages.forumIndex(logoutSid = "abcd"))
        siteClient.onGet(SiteUrls.HOME, SitePages.anonymous())
        siteClient.onPost(SiteUrls.LOGIN, SitePages.loggedIn("Antoine"))

        assertEquals("Antoine", sessionManager.login("Antoine", "secret"))
        assertEquals(SessionState.Active("Antoine"), sessionManager.state.value)
    }

    @Test
    fun `without the forum form the site form is used`() = runTest {
        siteClient.scriptNoForumForm()
        siteClient.onPost(SiteUrls.LOGIN, SitePages.loggedIn("Antoine"))

        assertEquals("Antoine", sessionManager.login("Antoine", "secret"))

        assertEquals(SessionState.Active("Antoine"), sessionManager.state.value)
        assertEquals(mapOf("username" to "Antoine", "password" to "secret"), siteClient.posts.single().fields)
    }

    @Test
    fun `the site form fails with invalid credentials when the login form is still shown`() = runTest {
        siteClient.scriptNoForumForm()
        siteClient.onPost(SiteUrls.LOGIN, SitePages.anonymous())

        assertEquals(AppError.InvalidCredentials, loginFailure("Antoine"))
        assertEquals(SessionState.Anonymous, sessionManager.state.value)
        assertNull(store.storedUsername)
    }

    @Test
    fun `a username that appears in an anonymous navbar is not a success`() = runTest {
        // "S'identifier" contains "identifier": the old check accepted this page for that username.
        siteClient.scriptNoForumForm()
        siteClient.onPost(SiteUrls.LOGIN, SitePages.anonymous())

        assertEquals(AppError.InvalidCredentials, loginFailure("identifier"))
    }

    @Test
    fun `login fails on a page that is not a regular site page`() = runTest {
        siteClient.scriptNoForumForm()
        siteClient.onPost(SiteUrls.LOGIN, SitePages.NOT_A_SITE_PAGE)

        assertEquals(AppError.UnexpectedResponse, loginFailure("Antoine"))
        assertFalse(sessionManager.isLoggedIn)
    }

    @Test
    fun `an offline login leaves no cookie behind`() = runTest {
        siteClient.onGetFailure(SiteUrls.FORUM_LOGIN, AppException(AppError.Offline))

        assertEquals(AppError.Offline, loginFailure("Antoine"))
        assertTrue(cookieJar.snapshot().isEmpty())
    }

    @Test
    fun `restore loads the saved cookies into the jar`() {
        store.saveSession("antoine", listOf(Cookie.parse(siteUrl, "sid=abc; Secure")!!))

        assertTrue(sessionManager.restoreSession())

        assertEquals(SessionState.Active("antoine"), sessionManager.state.value)
        assertEquals(listOf("sid"), cookieJar.loadForRequest(siteUrl).map { it.name })
    }

    @Test
    fun `restore without cookies keeps the user anonymous`() {
        store.storedUsername = "antoine"

        assertFalse(sessionManager.restoreSession())
        assertEquals(SessionState.Anonymous, sessionManager.state.value)
    }

    @Test
    fun `validation marks the session expired when the site shows the login form`() = runTest {
        store.saveSession("antoine", listOf(Cookie.parse(siteUrl, "sid=abc; Secure")!!))
        sessionManager.restoreSession()
        siteClient.onGet(SiteUrls.HOME, SitePages.anonymous())

        assertEquals(SessionState.Expired("antoine"), sessionManager.validateSession())

        assertTrue(cookieJar.snapshot().isEmpty())
        assertTrue(store.storedCookies.isEmpty())
        assertEquals("antoine", store.storedUsername)
    }

    @Test
    fun `validation keeps the session when the answer cannot be read`() = runTest {
        store.saveSession("antoine", listOf(Cookie.parse(siteUrl, "sid=abc; Secure")!!))
        sessionManager.restoreSession()
        siteClient.onGet(SiteUrls.HOME, SitePages.NOT_A_SITE_PAGE)

        assertEquals(SessionState.Active("antoine"), sessionManager.validateSession())
    }

    @Test
    fun `rotated session cookies are persisted while the session is open`() = runTest {
        siteClient.scriptForumLogin("Antoine")
        sessionManager.login("Antoine", "secret")

        cookieJar.saveFromResponse(siteUrl, listOf(Cookie.parse(siteUrl, "sid=rotated; Secure")!!))

        assertEquals(listOf("rotated"), store.storedCookies.map { it.value })
    }

    @Test
    fun `logout forgets the session and the username`() = runTest {
        siteClient.scriptForumLogin("Antoine")
        sessionManager.login("Antoine", "secret")

        sessionManager.logout()

        assertEquals(SessionState.Anonymous, sessionManager.state.value)
        assertNull(store.storedUsername)
        assertFalse("no key, nothing to revoke", siteClient.gets.contains(SiteUrls.FORUM_ACCOUNT))
    }

    @Test
    fun `logout revokes the autologin key through the forum logout link`() = runTest {
        loginWithAutologinKey()
        siteClient.onGet(SiteUrls.FORUM_ACCOUNT, SitePages.forumIndex(logoutSid = "s2"))
        siteClient.onGet("https://www.descente-canyon.com/forums/ucp.php?mode=logout&sid=s2", SitePages.forumIndex())

        sessionManager.logout()

        assertEquals(
            listOf(SiteUrls.FORUM_ACCOUNT, "https://www.descente-canyon.com/forums/ucp.php?mode=logout&sid=s2"),
            siteClient.gets.takeLast(2),
        )
        assertEquals(SessionState.Anonymous, sessionManager.state.value)
        assertTrue(cookieJar.snapshot().isEmpty())
        assertTrue(store.storedCookies.isEmpty())
        assertNull(store.storedUsername)
    }

    @Test
    fun `an offline logout still forgets the session`() = runTest {
        loginWithAutologinKey()
        siteClient.onGetFailure(SiteUrls.FORUM_ACCOUNT, AppException(AppError.Offline))

        sessionManager.logout()

        assertEquals(SessionState.Anonymous, sessionManager.state.value)
        assertTrue(cookieJar.snapshot().isEmpty())
        assertNull(store.storedUsername)
    }

    /** A forum login whose answer set the phpBB cookies, autologin key included. */
    private suspend fun loginWithAutologinKey() {
        siteClient.scriptForumLogin("Antoine")
        sessionManager.login("Antoine", "secret")
        cookieJar.saveFromResponse(
            siteUrl,
            listOf("phpbb3_test_u=42", "phpbb3_test_k=key", "phpbb3_test_sid=s1").map { Cookie.parse(siteUrl, "$it; Path=/; Secure")!! },
        )
        assertTrue(cookieJar.hasAutologinKey())
    }

    private suspend fun loginFailure(username: String): AppError {
        try {
            sessionManager.login(username, "secret")
        } catch (exception: AppException) {
            return exception.error
        }
        fail("Expected the login to fail")
        throw AssertionError()
    }
}
