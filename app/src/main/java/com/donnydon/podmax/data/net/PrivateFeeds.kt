package com.donnydon.podmax.data.net

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Paid and members-only podcasts (Patreon, Supercast, Supporting Cast, Memberful, …) hand every
 * listener a personal feed address. Anyone who has the address can listen on that account, so
 * PodMax recognises these addresses and never shares them.
 */
object PrivateFeeds {
    /** Services whose feed addresses are always personal. */
    private val hosts = listOf(
        "patreon.com",
        "supercast.com",
        "supercast.tech",
        "supportingcast.fm",
        "memberfulcontent.com",
        "subscribers.transistor.fm",
    )

    private val secretParameters = setOf(
        "auth", "auth_token", "authtoken", "authorization", "token", "access_token", "accesstoken",
        "user_token", "key", "api_key", "apikey", "secret", "password", "pass", "sig", "signature", "token-hash",
    )

    fun looksPrivate(url: String): Boolean {
        val u = url.trim().toHttpUrlOrNull() ?: return false
        return hosts.any { u.host == it || u.host.endsWith(".$it") } || carriesSecret(u)
    }

    /** True when the address itself holds a token or password. */
    fun carriesSecret(url: String): Boolean = url.trim().toHttpUrlOrNull()?.let { carriesSecret(it) } ?: false

    private fun carriesSecret(u: HttpUrl): Boolean =
        u.username.isNotEmpty() || u.password.isNotEmpty() ||
            u.queryParameterNames.any { it.lowercase() in secretParameters } ||
            u.pathSegments.any { it.equals("private", ignoreCase = true) }

    /** The address for display: private ones are cut down to the host so a screenshot gives nothing away. */
    fun display(url: String): String {
        if (!looksPrivate(url)) return url
        val u = url.trim().toHttpUrlOrNull() ?: return url
        return "${u.scheme}://${u.host}/…"
    }

    /**
     * What to share for something from a private podcast: the [page] if it's an ordinary web page,
     * never the [feedUrl] or an address with a token in it.
     */
    fun shareableLink(page: String?, feedUrl: String): String? =
        page?.trim()?.takeIf { it.toHttpUrlOrNull() != null && it != feedUrl && !carriesSecret(it) }
}
