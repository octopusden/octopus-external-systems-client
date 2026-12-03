package org.octopusden.octopus.infrastructure.client.commons

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import feign.Client
import feign.Feign
import feign.Request
import feign.RequestLine
import feign.Response
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.slf4j.LoggerFactory
import java.nio.charset.StandardCharsets

class RedactingSlf4jLoggerTest {
    private lateinit var appender: ListAppender<ILoggingEvent>
    private lateinit var logbackLogger: Logger
    private val logger = RedactingSlf4jLogger(RedactingSlf4jLoggerTest::class.java)
    private var sentRequest: Request? = null

    @BeforeEach
    fun setUp() {
        logbackLogger = LoggerFactory.getLogger(RedactingSlf4jLoggerTest::class.java) as Logger
        logbackLogger.level = Level.DEBUG
        appender = ListAppender<ILoggingEvent>().also { it.start() }
        logbackLogger.addAppender(appender)
    }

    @AfterEach
    fun tearDown() {
        logbackLogger.detachAppender(appender)
    }

    private fun output() = appender.list.joinToString("\n") { it.formattedMessage }

    interface Api {
        @RequestLine("GET /api")
        fun call(): Response
    }

    private fun call(
        requestHeaders: Map<String, String>,
        responseHeaders: Map<String, Collection<String>>,
        level: feign.Logger.Level = feign.Logger.Level.FULL,
    ): Response {
        val stub =
            Client { request, _ ->
                sentRequest = request
                Response
                    .builder()
                    .status(200)
                    .reason("OK")
                    .request(request)
                    .headers(responseHeaders)
                    .body("{\"ok\":true}", StandardCharsets.UTF_8)
                    .build()
            }
        return Feign
            .builder()
            .client(stub)
            .requestInterceptor { template -> requestHeaders.forEach { (k, v) -> template.header(k, v) } }
            .logger(logger)
            .logLevel(level)
            .target(Api::class.java, "http://localhost")
            .call()
    }

    @Test
    fun `request credential headers are masked in the log and untouched on the wire`() {
        val headers =
            mapOf(
                "Authorization" to "Bearer secret-token",
                "Proxy-Authorization" to "Basic secret-proxy",
                "Cookie" to "session=secret-cookie",
                "X-Plain" to "token-without-space",
                "Content-Type" to "application/json",
            )

        call(headers, emptyMap())

        val out = output()
        assertTrue(out.contains("Authorization: Bearer ***"), out)
        assertTrue(out.contains("Proxy-Authorization: Basic ***"), out)
        assertTrue(out.contains("Cookie: ***"), out)
        assertTrue(out.contains("Content-Type: application/json"), out)
        assertTrue(out.contains("X-Plain: token-without-space"), out)
        listOf("secret-token", "secret-proxy", "secret-cookie").forEach {
            assertFalse(out.contains(it), out)
        }

        val sent = sentRequest!!.headers()
        assertTrue(sent["Authorization"]!!.contains("Bearer secret-token"))
        assertTrue(sent["Cookie"]!!.contains("session=secret-cookie"))
    }

    @Test
    fun `header names are matched case-insensitively`() {
        call(mapOf("authorization" to "Basic secret-basic", "COOKIE" to "secret-cookie"), emptyMap())

        val out = output()
        assertTrue(out.contains("authorization: Basic ***"), out)
        assertTrue(out.contains("COOKIE: ***"), out)
        assertFalse(out.contains("secret-basic"), out)
        assertFalse(out.contains("secret-cookie"), out)
    }

    @Test
    fun `authorization value without a scheme is fully masked`() {
        call(mapOf("Authorization" to "opaque-secret"), emptyMap())

        val out = output()
        assertTrue(out.contains("Authorization: ***"), out)
        assertFalse(out.contains("opaque-secret"), out)
    }

    @Test
    fun `unknown scheme is fully masked and known scheme is kept as written`() {
        call(mapOf("Authorization" to "my secret"), emptyMap())
        val out = output()
        assertTrue(out.contains("Authorization: ***"), out)
        assertFalse(out.contains("my"), out)
        assertFalse(out.contains("secret"), out)

        appender.list.clear()
        call(mapOf("Authorization" to "token abc"), emptyMap())
        val out2 = output()
        assertTrue(out2.contains("Authorization: token ***"), out2)
        assertFalse(out2.contains("abc"), out2)
    }

    @Test
    fun `response Set-Cookie is masked in the log but kept for the caller`() {
        val response =
            call(
                emptyMap(),
                mapOf(
                    "Set-Cookie" to listOf("JSESSIONID=secret-session"),
                    "Content-Type" to listOf("application/json"),
                ),
            )

        val out = output()
        assertTrue(out.contains("set-cookie: ***", ignoreCase = true), out)
        assertTrue(out.contains("content-type: application/json", ignoreCase = true), out)
        assertFalse(out.contains("secret-session"), out)

        assertEquals(listOf("JSESSIONID=secret-session"), response.headers()["Set-Cookie"]?.toList())
        assertEquals("{\"ok\":true}", response.body().asReader(StandardCharsets.UTF_8).use { it.readText() })
    }

    @Test
    fun `authorization headers in a response are masked in the log but kept for the caller`() {
        val response =
            call(
                emptyMap(),
                mapOf(
                    "Authorization" to listOf("Bearer secret-resp"),
                    "Proxy-Authorization" to listOf("Basic secret-proxy-resp"),
                ),
            )

        val out = output()
        assertTrue(out.contains("authorization: Bearer ***", ignoreCase = true), out)
        assertTrue(out.contains("proxy-authorization: Basic ***", ignoreCase = true), out)
        assertFalse(out.contains("secret-resp"), out)
        assertFalse(out.contains("secret-proxy-resp"), out)

        assertEquals(listOf("Bearer secret-resp"), response.headers()["Authorization"]?.toList())
        assertEquals(listOf("Basic secret-proxy-resp"), response.headers()["Proxy-Authorization"]?.toList())
    }

    @Test
    fun `response is returned as is and nothing is logged when debug is off`() {
        logbackLogger.level = Level.INFO
        val request = Request.create(Request.HttpMethod.GET, "http://localhost/api", emptyMap(), null, null, null)
        val response =
            Response
                .builder()
                .status(200)
                .request(request)
                .headers(mapOf("Set-Cookie" to listOf("secret-session")))
                .body("{}", StandardCharsets.UTF_8)
                .build()

        val method =
            feign.Logger::class.java.getDeclaredMethod(
                "logAndRebufferResponse",
                String::class.java,
                feign.Logger.Level::class.java,
                Response::class.java,
                Long::class.javaPrimitiveType,
            )
        method.isAccessible = true
        val result = method.invoke(logger, "Api#call", feign.Logger.Level.FULL, response, 1L)

        assertSame(response, result)
        assertTrue(appender.list.isEmpty())
    }

    @Test
    fun `logger name is derived from the given class`() {
        call(emptyMap(), emptyMap(), feign.Logger.Level.BASIC)

        assertEquals(RedactingSlf4jLoggerTest::class.java.name, appender.list.first().loggerName)
    }
}
