package com.donnydon.podmax.data.net

import com.donnydon.podmax.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The single HTTP client. No cookies are stored, no identifiers are sent: every request
 * carries only a generic user agent, plus the listener's own login for a feed that needs one.
 */
object Http {
    val USER_AGENT = "PodMax/${BuildConfig.VERSION_NAME} (Android)"

    /** Signs in to password-protected feeds. */
    val logins = FeedLoginInterceptor()

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor(HttpsUpgradeInterceptor())
            .addNetworkInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
            }
            .addNetworkInterceptor(logins)
            .build()
    }

    /** A client for large file downloads: no overall read timeout beyond stalled sockets. */
    val downloadClient: OkHttpClient by lazy {
        client.newBuilder().readTimeout(90, TimeUnit.SECONDS).build()
    }
}

/** Runs a request without blocking a thread, cancelling it with the coroutine. */
suspend fun OkHttpClient.await(request: Request): Response = suspendCancellableCoroutine { cont ->
    val call = newCall(request)
    cont.invokeOnCancellation { call.cancel() }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (cont.isActive) cont.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isActive) cont.resume(response) else response.close()
        }
    })
}

/**
 * Many feeds still link artwork and audio over plain http://. Try the https:// address first and
 * only fall back to http:// for hosts that can't do encrypted connections (remembered per host).
 */
class HttpsUpgradeInterceptor : Interceptor {
    private val httpOnlyHosts = ConcurrentHashMap.newKeySet<String>()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        if (url.scheme != "http" || url.port != 80 || url.host in httpOnlyHosts) return chain.proceed(request)
        val secure = url.newBuilder().scheme("https").port(443).build()
        try {
            val response = chain.proceed(request.newBuilder().url(secure).build())
            // 401 means https works and the login is wrong, so there's no reason to try without it.
            if (response.code < 400 || response.code == 401) return response
            response.close()
        } catch (e: IOException) {
            if (chain.call().isCanceled()) throw e
        }
        httpOnlyHosts += url.host
        return chain.proceed(request)
    }
}
