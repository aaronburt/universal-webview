package dev.webshell

import dev.webshell.config.CustomHeaderEntry
import dev.webshell.network.ConnectionProbe
import dev.webshell.network.ProbeStatus
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ConnectionProbeTest {

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `probe sends custom headers and reports pass on 200`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

        val probe = ConnectionProbe()
        val report = probe.runProbe(
            url = server.url("/health").toString(),
            headers = listOf(CustomHeaderEntry("X-Test-Auth", "secret-123")),
            clientIdentity = null,
            customCaPem = null
        )

        val recorded = server.takeRequest()
        assertEquals("secret-123", recorded.getHeader("X-Test-Auth"))
        assertEquals(200, report.httpCode)
        assertTrue(report.overallSuccess)
    }

    @Test
    fun `probe warns on 401 so user checks auth headers`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401))

        val probe = ConnectionProbe()
        val report = probe.runProbe(
            url = server.url("/").toString(),
            headers = emptyList(),
            clientIdentity = null,
            customCaPem = null
        )

        assertEquals(401, report.httpCode)
        assertTrue(report.steps.any { it.status == ProbeStatus.WARN })
    }
}
