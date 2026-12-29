package com.donnydon.podmax.data.net

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException

/** User name and password for a feed behind HTTP Basic authentication. */
class FeedLogin(val username: String, val password: String) {
    val header: String get() = Credentials.basic(username, password, Charsets.UTF_8)

    override fun equals(other: Any?) = other is FeedLogin && other.username == username && other.password == password
    override fun hashCode() = 31 * username.hashCode() + password.hashCode()

    // Never print the password.
    override fun toString() = "FeedLogin"

    companion object {
        /** Splits https://user:password@host/feed into the plain address and its login. */
        fun split(url: String): Pair<String, FeedLogin?> {
            val u = url.toHttpUrlOrNull() ?: return url to null
            if (u.username.isEmpty() && u.password.isEmpty()) return url to null
            val plain = u.newBuilder().username("").password("").build().toString()
            return plain to FeedLogin(u.username, u.password)
        }

        /** The opposite of [split], for exporting. */
        fun join(url: String, login: FeedLogin?): String {
            if (login == null) return url
            val u = url.toHttpUrlOrNull() ?: return url
            return u.newBuilder().username(login.username).password(login.password).build().toString()
        }
    }
}

/** A login and the host it belongs to. */
data class HostLogin(val host: String, val login: FeedLogin) {
    fun matches(url: HttpUrl): Boolean = url.isHttps && bare(url.host) == bare(host)

    private fun bare(host: String) = host.removePrefix("www.")

    companion object {
        fun forFeed(feedUrl: String, login: FeedLogin): HostLogin? =
            feedUrl.toHttpUrlOrNull()?.let { HostLogin(it.host, login) }
    }
}

/**
 * Signs in to password-protected feeds. A login only ever goes to the feed's own host, and only
 * over https. It runs as a network interceptor so the check covers every redirect.
 */
class FeedLoginInterceptor : Interceptor {
    /** Logins of the podcasts in the library, for audio, artwork and chapters on the same host. */
    @Volatile
    var known: List<HostLogin> = emptyList()

    fun headerFor(url: HttpUrl, requested: HostLogin?): String? {
        if (requested != null) return requested.takeIf { it.matches(url) }?.login?.header
        return known.firstOrNull { it.matches(url) }?.login?.header
    }

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val header = headerFor(request.url, request.tag(HostLogin::class.java)) ?: return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("Authorization", header).build())
    }
}

/** A server answered, but not with what was asked for. */
class HttpStatusException(val code: Int, message: String) : IOException(message) {
    /** The address was refused or is gone, as happens when a private link expires. */
    val isDeadLink: Boolean get() = isDeadLink(code)

    companion object {
        fun isDeadLink(code: Int) = code == 401 || code == 403 || code == 404 || code == 410
    }
}
