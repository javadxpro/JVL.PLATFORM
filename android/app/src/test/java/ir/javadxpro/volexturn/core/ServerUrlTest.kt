package ir.javadxpro.volexturn.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** تست واحد منطق خالصِ آدرس سرور — در CI با testDebugUnitTest اجرا می‌شود. */
class ServerUrlTest {

    @Test
    fun addsHttpSchemeAndTrimsSlash() {
        assertEquals("http://192.168.1.5:3000", ServerUrl.normalize(" 192.168.1.5:3000/ "))
    }

    @Test
    fun keepsHttps() {
        assertEquals(
            "https://abc.trycloudflare.com",
            ServerUrl.normalize("https://abc.trycloudflare.com/"),
        )
    }

    @Test
    fun dropsPathAfterHost() {
        assertEquals(
            "http://localhost:3000",
            ServerUrl.normalize("http://localhost:3000/api/health"),
        )
    }

    @Test
    fun emptyIsNull() {
        assertNull(ServerUrl.normalize(""))
        assertNull(ServerUrl.normalize(null))
        assertNull(ServerUrl.normalize("   "))
    }

    @Test
    fun validityCheck() {
        assertTrue(ServerUrl.isValidHttp("https://x.y"))
        assertTrue(ServerUrl.isValidHttp("http://10.0.2.2:3000"))
        assertTrue(!ServerUrl.isValidHttp("ftp://x.y"))
        assertTrue(!ServerUrl.isValidHttp(null))
    }
}
