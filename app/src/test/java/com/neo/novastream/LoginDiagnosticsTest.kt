package com.neo.novastream

import com.neo.novastream.data.LoginDiagnostics
import com.neo.novastream.data.LoginHtmlException
import com.neo.novastream.data.Profile
import com.neo.novastream.data.XtreamApi
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LoginDiagnosticsTest {
    private fun profile(server: String, backup: String = "") = Profile(
        id = "test",
        name = "Test",
        server = server,
        username = "secret-user",
        backupServer = backup,
    )

    private fun html(title: String, body: String = "") = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "text/html; charset=UTF-8")
        .setBody("<!doctype html><html><head><title>$title</title></head><body>$body</body></html>")

    private fun authJson() = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json")
        .setBody("""{"user_info":{"auth":1,"status":"Active","exp_date":"1893456000","max_connections":"1","active_cons":"0"}}""")

    @Test
    fun html200IsClassifiedWithSafeDiagnostics() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(
                html("Just a moment... secret-user https://example.test/path?password=secret-pass")
                    .setHeader("Server", "cloudflare")
                    .setHeader("CF-Ray", "abc123")
            )
            server.start()
            try {
                XtreamApi("Streamora/test").authenticate(
                    profile(server.url("/").toString()),
                    "secret-pass",
                )
                fail("Expected LoginHtmlException")
            } catch (e: LoginHtmlException) {
                assertEquals(200, e.diagnostic.httpCode)
                assertEquals("text/html", e.diagnostic.contentType)
                assertEquals(server.hostName, e.diagnostic.finalHost)
                assertEquals(0, e.diagnostic.redirectCount)
                assertTrue(e.diagnostic.cloudflareRayPresent)
                assertTrue(e.diagnostic.classification.contains("Cloudflare"))
                val all = e.message.orEmpty() + e.diagnostic.copyableDetails("1.2.66", "Streamora")
                assertFalse(all.contains("secret-user"))
                assertFalse(all.contains("secret-pass"))
                assertFalse(all.contains("player_api.php"))
                assertFalse(all.contains("password="))
                assertTrue(all.contains("App version: 1.2.66"))
                assertTrue(all.contains("User-agent preset: Streamora"))
            }
        }
    }

    @Test
    fun sameProtocolRedirectToHtmlReportsRedirectCount() = runBlocking {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/landing"))
            server.enqueue(html("Welcome to nginx"))
            server.start()
            try {
                XtreamApi("Streamora/test").authenticate(
                    profile(server.url("/").toString()),
                    "secret-pass",
                )
                fail("Expected LoginHtmlException")
            } catch (e: LoginHtmlException) {
                assertEquals(1, e.diagnostic.redirectCount)
                assertTrue(e.diagnostic.classification.contains("parked/default-host"))
                assertFalse(e.message.orEmpty().contains("/landing"))
            }
        }
    }

    @Test
    fun alternateUserAgentCanSucceedOnSameHost() = runBlocking {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    if (request.getHeader("User-Agent")?.startsWith("VLC/") == true) {
                        authJson()
                    } else {
                        html("Access denied", "blocked by provider filter")
                    }
            }
            server.start()
            val p = profile(server.url("/").toString())
            try {
                XtreamApi("Streamora/test").authenticate(p, "secret-pass")
                fail("Expected HTML failure for Streamora UA")
            } catch (e: LoginHtmlException) {
                assertTrue(e.diagnostic.classification.contains("ISP/network block"))
            }
            val account = XtreamApi("VLC/3.0.20 LibVLC/3.0.20")
                .authenticate(p, "secret-pass")
            assertEquals("Active", account.status)
            assertEquals("VLC", LoginDiagnostics.alternatePreset("Streamora"))
        }
    }

    @Test
    fun testBackupFailoverIsLabelled() = runBlocking {
        MockWebServer().use { primary ->
            MockWebServer().use { backup ->
                primary.enqueue(html("Client Area", "Xtream login panel"))
                backup.enqueue(authJson())
                primary.start()
                backup.start()
                val outcome = XtreamApi("Streamora/test").authenticateWithBackup(
                    profile(
                        server = primary.url("/").toString(),
                        backup = backup.url("/").toString(),
                    ),
                    password = "secret-pass",
                    allowBackup = true,
                )
                assertTrue(outcome.viaBackup)
                assertEquals("Active", outcome.account.status)
                assertNotNull(outcome.primaryErrorMessage)
                assertTrue(outcome.primaryErrorMessage!!.contains("provider panel"))
            }
        }
    }

    @Test
    fun alternateUaModeDoesNotUseBackup() = runBlocking {
        MockWebServer().use { primary ->
            MockWebServer().use { backup ->
                primary.enqueue(html("Just a moment"))
                backup.enqueue(authJson())
                primary.start()
                backup.start()
                try {
                    XtreamApi("VLC/test").authenticateWithBackup(
                        profile(
                            server = primary.url("/").toString(),
                            backup = backup.url("/").toString(),
                        ),
                        password = "secret-pass",
                        allowBackup = false,
                    )
                    fail("Expected primary HTML failure")
                } catch (e: LoginHtmlException) {
                    assertEquals(0, backup.requestCount)
                }
            }
        }
    }

    @Test
    fun classificationAndWhitespaceHelpers() {
        assertTrue(
            LoginDiagnostics.classify(200, "text/html", "", false, "WiFi Login", "")
                .first.contains("captive portal")
        )
        assertTrue(
            LoginDiagnostics.classify(200, "text/html", "", false, "Domain for sale", "")
                .first.contains("parked")
        )
        assertNotNull(LoginDiagnostics.passwordWhitespaceWarning(" secret"))
        assertNotNull(LoginDiagnostics.passwordWhitespaceWarning("secret "))
        assertNull(LoginDiagnostics.passwordWhitespaceWarning("secret"))
        assertEquals(
            "Safe title",
            LoginDiagnostics.sanitizeTitle(
                "<title>Safe title?password=secret</title>",
                listOf("secret"),
            ),
        )
    }
}
