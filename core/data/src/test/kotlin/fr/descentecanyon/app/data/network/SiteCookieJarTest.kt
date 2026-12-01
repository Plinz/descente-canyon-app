package fr.descentecanyon.app.data.network

import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SiteCookieJarTest {

    private val siteUrl = "https://www.descente-canyon.com/canyoning".toHttpUrl()

    @Test
    fun `only https descente-canyon hosts are trusted`() {
        assertTrue(SiteCookieJar.isTrustedUrl("https://www.descente-canyon.com/canyoning".toHttpUrl()))
        assertTrue(SiteCookieJar.isTrustedUrl("https://descente-canyon.com/login".toHttpUrl()))
        assertTrue(SiteCookieJar.isTrustedUrl("https://app.descente-canyon.com/x".toHttpUrl()))
        assertTrue(SiteCookieJar.isTrustedUrl("https://WWW.DESCENTE-CANYON.COM/x".toHttpUrl()))

        assertFalse(SiteCookieJar.isTrustedUrl("http://www.descente-canyon.com/canyoning".toHttpUrl()))
        assertFalse(SiteCookieJar.isTrustedUrl("https://evil.example.com/x".toHttpUrl()))
        assertFalse(SiteCookieJar.isTrustedUrl("https://descente-canyon.com.evil.example/x".toHttpUrl()))
        assertFalse(SiteCookieJar.isTrustedUrl("https://example.com/descente-canyon.com/x".toHttpUrl()))
    }

    @Test
    fun `cookies set by the site are sent back to it only`() {
        val jar = SiteCookieJar()
        jar.saveFromResponse(siteUrl, listOf(cookie("sid", "abc")))

        assertEquals(listOf("sid"), jar.loadForRequest(siteUrl).map { it.name })
        assertTrue(jar.loadForRequest("http://www.descente-canyon.com/canyoning".toHttpUrl()).isEmpty())
        assertTrue(jar.loadForRequest("https://evil.example.com/".toHttpUrl()).isEmpty())
    }

    @Test
    fun `cookies from other hosts are ignored`() {
        val jar = SiteCookieJar()
        val otherHost = "https://evil.example.com/".toHttpUrl()
        jar.saveFromResponse(otherHost, listOf(Cookie.parse(otherHost, "sid=stolen")!!))

        assertTrue(jar.snapshot().isEmpty())
    }

    @Test
    fun `a cookie is replaced by a newer value and removed when expired`() {
        val jar = SiteCookieJar()
        var notified: List<Cookie>? = null
        jar.onCookiesChanged = { notified = it }

        jar.saveFromResponse(siteUrl, listOf(cookie("sid", "old")))
        jar.saveFromResponse(siteUrl, listOf(cookie("sid", "new")))
        assertEquals(listOf("new"), jar.snapshot().map { it.value })
        assertEquals(listOf("new"), notified?.map { it.value })

        jar.saveFromResponse(siteUrl, listOf(Cookie.parse(siteUrl, "sid=deleted; Max-Age=0")!!))
        assertTrue(jar.snapshot().isEmpty())
    }

    @Test
    fun `clear forgets every cookie`() {
        val jar = SiteCookieJar()
        jar.replaceAll(listOf(cookie("sid", "abc")))
        jar.clear()

        assertTrue(jar.loadForRequest(siteUrl).isEmpty())
    }

    @Test
    fun `the autologin key goes to the site pages and the forum account page only`() {
        val jar = memberJar()

        assertEquals(setOf("phpbb3_t_u", "phpbb3_t_k", "phpbb3_t_sid"), names(jar, "https://www.descente-canyon.com/perso"))
        assertEquals(
            setOf("phpbb3_t_u", "phpbb3_t_k", "phpbb3_t_sid"),
            names(jar, "https://www.descente-canyon.com/forums/ucp.php?mode=logout&sid=s"),
        )
        assertEquals(
            setOf("phpbb3_t_u", "phpbb3_t_sid"),
            names(jar, "https://www.descente-canyon.com/forums/search.php?search_id=active_topics"),
        )
        assertEquals(setOf("phpbb3_t_u", "phpbb3_t_sid"), names(jar, "https://www.descente-canyon.com/forums/"))
        assertTrue(jar.hasAutologinKey())
    }

    @Test
    fun `an anonymous forum answer cannot erase the autologin key`() {
        val jar = memberJar()
        var notified = 0
        jar.onCookiesChanged = { notified++ }
        val forum = "https://www.descente-canyon.com/forums/index.php".toHttpUrl()

        jar.saveFromResponse(forum, listOf(cookie("phpbb3_t_u", "1"), cookie("phpbb3_t_k", ""), cookie("phpbb3_t_sid", "guest")))

        assertEquals(mapOf("phpbb3_t_u" to "42", "phpbb3_t_k" to "key", "phpbb3_t_sid" to "s1"), values(jar))
        assertEquals(0, notified)

        // Other cookies of such an answer are kept.
        jar.saveFromResponse(forum, listOf(cookie("phpbb3_t_k", ""), cookie("dc6_jwt", "token")))
        assertEquals("token", values(jar)["dc6_jwt"])
        assertEquals("key", values(jar)["phpbb3_t_k"])
    }

    @Test
    fun `a renewed autologin key replaces the old one`() {
        val jar = memberJar()

        jar.saveFromResponse(siteUrl, listOf(cookie("phpbb3_t_u", "42"), cookie("phpbb3_t_k", "renewed"), cookie("phpbb3_t_sid", "s2")))

        assertEquals(mapOf("phpbb3_t_u" to "42", "phpbb3_t_k" to "renewed", "phpbb3_t_sid" to "s2"), values(jar))
    }

    @Test
    fun `without a key the phpBB guest cookies are taken, as before a login`() {
        val jar = SiteCookieJar()

        jar.saveFromResponse(siteUrl, listOf(cookie("phpbb3_t_u", "1"), cookie("phpbb3_t_k", ""), cookie("phpbb3_t_sid", "guest")))

        assertEquals(mapOf("phpbb3_t_u" to "1", "phpbb3_t_k" to "", "phpbb3_t_sid" to "guest"), values(jar))
        assertFalse(jar.hasAutologinKey())
    }

    private fun memberJar() = SiteCookieJar().apply {
        saveFromResponse(siteUrl, listOf(cookie("phpbb3_t_u", "42"), cookie("phpbb3_t_k", "key"), cookie("phpbb3_t_sid", "s1")))
    }

    private fun names(jar: SiteCookieJar, url: String): Set<String> = jar.loadForRequest(url.toHttpUrl()).map { it.name }.toSet()

    private fun values(jar: SiteCookieJar): Map<String, String> = jar.snapshot().associate { it.name to it.value }

    private fun cookie(name: String, value: String): Cookie = Cookie.parse(siteUrl, "$name=$value; Path=/; Secure")!!
}
