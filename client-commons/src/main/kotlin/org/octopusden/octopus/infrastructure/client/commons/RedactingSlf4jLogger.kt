package org.octopusden.octopus.infrastructure.client.commons

import feign.Logger
import feign.Request
import feign.Response
import feign.slf4j.Slf4jLogger
import org.slf4j.LoggerFactory

/**
 * [Slf4jLogger] that masks credential-bearing headers in the log.
 *
 * At `Logger.Level.FULL` Feign logs request headers after the request interceptors have run, so the
 * `Authorization` header (bearer token or basic credentials) would otherwise end up in the log.
 *
 * Masking rules (header names are matched case-insensitively, names and all other headers are kept):
 * - `Authorization` and `Proxy-Authorization`: a known scheme (Basic, Bearer, Token, Digest,
 *   Negotiate, NTLM, AWS4-HMAC-SHA256) is kept as written and the credentials are replaced,
 *   e.g. `Bearer abc` becomes `Bearer ***`. Any other value becomes `***`.
 * - `Cookie` (request) and `Set-Cookie` (response): the whole value becomes `***`.
 *
 * Only the copy handed to Feign's logging is masked. The request that is sent and the response that is
 * returned to the caller keep their original headers.
 *
 * The SLF4J logger name is derived from the given class exactly as in [Slf4jLogger], so existing
 * logging configuration keeps matching.
 */
class RedactingSlf4jLogger(
    clazz: Class<*>,
) : Slf4jLogger(clazz) {
    private val slf4jLogger = LoggerFactory.getLogger(clazz)

    override fun logRequest(
        configKey: String,
        logLevel: Logger.Level,
        request: Request,
    ) {
        if (!slf4jLogger.isDebugEnabled) {
            return
        }
        val masked =
            Request.create(
                request.httpMethod(),
                request.url(),
                maskHeaders(request.headers(), MASKED_REQUEST_HEADERS),
                request.body(),
                request.charset(),
                request.requestTemplate(),
            )
        super.logRequest(configKey, logLevel, masked)
    }

    override fun logAndRebufferResponse(
        configKey: String,
        logLevel: Logger.Level,
        response: Response,
        elapsedTime: Long,
    ): Response {
        if (!slf4jLogger.isDebugEnabled) {
            return super.logAndRebufferResponse(configKey, logLevel, response, elapsedTime)
        }
        val masked =
            response
                .toBuilder()
                .headers(maskHeaders(response.headers(), MASKED_RESPONSE_HEADERS))
                .build()
        // The body is shared with the original response and read once by Feign, which returns it rebuffered.
        return super
            .logAndRebufferResponse(configKey, logLevel, masked, elapsedTime)
            .toBuilder()
            .headers(response.headers())
            .build()
    }

    private fun maskHeaders(
        headers: Map<String, Collection<String>>,
        sensitive: Set<String>,
    ): Map<String, Collection<String>> =
        headers.mapValues { (name, values) ->
            if (sensitive.any { it.equals(name, ignoreCase = true) }) {
                values.map { mask(name, it) }
            } else {
                values
            }
        }

    private fun mask(
        name: String,
        value: String,
    ): String {
        if (name.endsWith("Authorization", ignoreCase = true)) {
            val scheme = value.substringBefore(' ', missingDelimiterValue = "")
            if (KNOWN_SCHEMES.any { it.equals(scheme, ignoreCase = true) }) {
                return "$scheme $MASK"
            }
        }
        return MASK
    }

    companion object {
        private const val MASK = "***"
        private val KNOWN_SCHEMES = setOf("Basic", "Bearer", "Token", "Digest", "Negotiate", "NTLM", "AWS4-HMAC-SHA256")
        private val MASKED_REQUEST_HEADERS = setOf("Authorization", "Proxy-Authorization", "Cookie")
        private val MASKED_RESPONSE_HEADERS = setOf("Set-Cookie")
    }
}
