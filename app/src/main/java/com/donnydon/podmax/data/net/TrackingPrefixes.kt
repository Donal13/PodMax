package com.donnydon.podmax.data.net

/**
 * Many podcasts route every play and download through measurement redirects (Podtrac, Spotify,
 * Chartable, Podscribe, OP3, …) that log the listener's IP address before forwarding to the real
 * audio file. Those prefixes all embed the real address after their own path, so the file can be
 * requested directly instead.
 */
object TrackingPrefixes {
    private val patterns = listOf(
        // Podtrac
        Regex("""^https?://(?:dts|www|play)\.podtrac\.com/(?:pts/)?redirect\.(?:mp3|m4a|aac|ogg|mp4)/(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""^https?://play\.podtrac\.com/[^/]+/(.+)$""", RegexOption.IGNORE_CASE),
        // Spotify (formerly Megaphone/Chartable measurement)
        Regex("""^https?://prfx\.byspotify\.com/e/(.+)$""", RegexOption.IGNORE_CASE),
        // Chartable
        Regex("""^https?://(?:www\.)?chtbl\.com/track/[^/]+/(.+)$""", RegexOption.IGNORE_CASE),
        // Podsights
        Regex("""^https?://pdst\.fm/e/(.+)$""", RegexOption.IGNORE_CASE),
        // OP3
        Regex("""^https?://(?:[a-z0-9-]+\.)?op3\.dev/e(?:,[^/]*)?/(.+)$""", RegexOption.IGNORE_CASE),
        // Podscribe
        Regex("""^https?://(?:pscrb\.fm|verifi\.podscribe\.com)/rss/p/(.+)$""", RegexOption.IGNORE_CASE),
        // Magellan AI
        Regex("""^https?://mgln\.ai/e/[^/]+/(.+)$""", RegexOption.IGNORE_CASE),
        // ART19 / Claritas / Veritonic / Swap / Podcorn / Podkite
        Regex("""^https?://arttrk\.com/p/[^/]+/(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""^https?://(?:clrtpod\.com/m|claritaspod\.com/measure)/(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""^https?://pfx\.vpixl\.com/[^/]+/(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""^https?://tracking\.swap\.fm/track/[^/]+/(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""^https?://pdcn\.co/e/(.+)$""", RegexOption.IGNORE_CASE),
        Regex("""^https?://growx\.podkite\.com/[^/]+/(.+)$""", RegexOption.IGNORE_CASE),
    )

    /** Returns the address with every known measurement prefix removed (or [url] unchanged). */
    fun strip(url: String): String {
        var current = url.trim()
        repeat(8) {
            val rest = patterns.firstNotNullOfOrNull { it.find(current)?.groupValues?.get(1) } ?: return current
            current = when {
                rest.startsWith("http://", true) || rest.startsWith("https://", true) -> rest
                // The next segment must look like a host name, or this wasn't a prefix after all.
                rest.substringBefore('/').let { it.contains('.') && !it.contains(' ') && !it.contains('?') } ->
                    // http: the https-upgrade interceptor still tries https first.
                    "http://$rest"
                else -> return current
            }
        }
        return current
    }
}
