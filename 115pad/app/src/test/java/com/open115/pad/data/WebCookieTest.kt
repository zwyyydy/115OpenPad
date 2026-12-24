package com.open115.pad.data

import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebCookieTest {

    private val login = WebLogin(OkHttpClient(), Json { ignoreUnknownKeys = true })

    @Test
    fun headerKeepsAllFourCookies() {
        val c = WebCookies(uid = "100", cid = "200", seid = "300", kid = "400")
        assertEquals("UID=100; CID=200; SEID=300; KID=400", c.header())
    }

    /** KID 不是每次网页登录都下发：空值不能变成 `KID=` 这种半截 cookie */
    @Test
    fun headerOmitsBlankKid() {
        val c = WebCookies(uid = "100", cid = "200", seid = "300", kid = "")
        assertEquals("UID=100; CID=200; SEID=300", c.header())
    }

    /** 界面只露 UID 的头尾，完整 cookie 等于整个网页会话 */
    @Test
    fun maskedHidesMiddleOfUid() {
        assertEquals("UID 123****89", WebCookies("123456789", "c", "s", "k").masked)
        assertEquals("UID ****", WebCookies("12345", "c", "s", "k").masked)
    }

    @Test
    fun archiveNamesRecognisedCaseInsensitively() {
        assertTrue(isArchiveName("a.ZIP"))
        assertTrue(isArchiveName("剧集.rar"))
        assertTrue(isArchiveName("x.tar.gz"))
        assertTrue(isArchiveName("disk.iso"))
        assertFalse(isArchiveName("poster.jpg"))
        assertFalse(isArchiveName("noext"))
    }

    @Test
    fun loginAppFallsBackToWeb() {
        assertEquals(WebLoginApp.WEB, WebLoginApp.fromId(null))
        assertEquals(WebLoginApp.WEB, WebLoginApp.fromId("nope"))
        assertEquals(WebLoginApp.IOS, WebLoginApp.fromId("ios"))
        assertEquals("苹果端", WebLoginApp.labelOf("ios"))
        assertEquals("网页端", WebLoginApp.labelOf(null))
        assertEquals("手动填写", WebLoginApp.labelOf(WebLoginApp.MANUAL))
    }

    // ---------------- 手动粘贴 cookie 的解析 ----------------

    @Test
    fun parseCookieHeader() {
        val c = login.parseCookieText("UID=1; CID=2; SEID=3; KID=4")!!
        assertEquals("1", c.uid)
        assertEquals("2", c.cid)
        assertEquals("3", c.seid)
        assertEquals("4", c.kid)
        assertEquals(WebLoginApp.MANUAL, c.app)
    }

    @Test
    fun parseCookieNewlinesAndAmpersand() {
        val c = login.parseCookieText("UID=1\nCID=2\r\nSEID=3")!!
        assertEquals("UID=1; CID=2; SEID=3", c.header())
        val b = login.parseCookieText("UID=1&CID=2&SEID=3")!!
        assertEquals("1", b.uid)
    }

    @Test
    fun parseCookieJson() {
        val c = login.parseCookieText("""{"cookie":{"UID":"1","CID":"2","SEID":"3"}}""")!!
        assertEquals("1", c.uid)
        assertEquals("2", c.cid)
        assertEquals("3", c.seid)
        // KID 缺省不发成空串
        assertEquals("UID=1; CID=2; SEID=3", c.header())
    }

    @Test
    fun parseCookieRequiresUidCidSeid() {
        assertNull(login.parseCookieText("UID=1; CID=2"))
        assertNull(login.parseCookieText("   "))
        assertNull(login.parseCookieText("poster.jpg=1"))
    }
}
