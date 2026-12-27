package com.neo.novastream.data

import okhttp3.Interceptor
import okhttp3.Response

/**
 * Audit2 #10: credential-aware redirect policy.
 *
 * Clients carrying Xtream credentials (query username/password or
 * /live|movie|series/user/pass/ path) must never:
 *  - downgrade https -> http (credentials in clear), or
 *  - follow a cross-host redirect when the ORIGINAL url carries
 *    query credentials (a hostile/compromised panel bouncing the
 *    login to a third party).
 * Normal playback behaviour is preserved: same-host http -> https
 * upgrade works (followSslRedirects(false) used to block it), and
 * path-credential stream redirects to a CDN still work when they
 * do not downgrade. Authorization is stripped cross-host.
 * [sameHostOnly] is for the Bridge vault client: the write token
 * header must never leave the vault host at all.
 */
object CredentialRedirect {

    private val QUERY_CREDENTIALS = setOf(
        "username", "password", "user", "pass", "token", "auth",
    )

    /** Pure policy, unit-tested. */
    fun allowed(
        fromScheme: String,
        fromHost: String,
        fromQueryNames: Set<String>,
        toScheme: String,
        toHost: String,
        sameHostOnly: Boolean = false,
    ): Boolean {
        if (fromScheme == "https" && toScheme == "http") {
            return false
        }
        if (!fromHost.equals(toHost, ignoreCase = true)) {
            if (sameHostOnly) return false
            if (fromQueryNames.any {
                    it.lowercase() in QUERY_CREDENTIALS
                }
            ) {
                return false
            }
        }
        return true
    }

    fun interceptor(sameHostOnly: Boolean = false): Interceptor =
        Interceptor { chain -> intercept(chain, sameHostOnly) }

    private fun intercept(
        chain: Interceptor.Chain,
        sameHostOnly: Boolean,
    ): Response {
            var request = chain.request()
            val original = request
            var redirects = 0
            while (true) {
                val response: Response = chain.proceed(request)
                val location = response.header("Location")
                if (response.code !in REDIRECT_CODES ||
                    location.isNullOrBlank() ||
                    redirects >= MAX_REDIRECTS
                ) {
                    return if (redirects > 0) {
                        response.newBuilder()
                            .header(REDIRECT_COUNT_HEADER, "$redirects")
                            .build()
                    } else {
                        response
                    }
                }
                val next = request.url.resolve(location)
                    ?: return response
                if (!allowed(
                        fromScheme = original.url.scheme,
                        fromHost = original.url.host,
                        fromQueryNames =
                            original.url.queryParameterNames,
                        toScheme = next.scheme,
                        toHost = next.host,
                        sameHostOnly = sameHostOnly,
                    ) || !allowed(
                        fromScheme = request.url.scheme,
                        fromHost = request.url.host,
                        fromQueryNames = emptySet(),
                        toScheme = next.scheme,
                        toHost = next.host,
                        sameHostOnly = sameHostOnly,
                    )
                ) {
                    // Refuse: hand the redirect response back;
                    // callers treat 3xx as an error, credentials
                    // never reach the target.
                    return response
                }
                redirects++
                val builder = request.newBuilder().url(next)
                if (!next.host.equals(
                        request.url.host, ignoreCase = true,
                    )
                ) {
                    builder.removeHeader("Authorization")
                    builder.removeHeader("Cookie")
                }
                if (response.code == 303 ||
                    ((response.code == 301 ||
                        response.code == 302) &&
                        request.method == "POST")
                ) {
                    builder.method("GET", null)
                    builder.removeHeader("Content-Type")
                    builder.removeHeader("Content-Length")
                }
                response.close()
                request = builder.build()
            }
        }

    const val REDIRECT_COUNT_HEADER = "X-Streamora-Redirects"
    private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    private const val MAX_REDIRECTS = 10
}
