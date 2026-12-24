package `in`.caffeinelabs.cassettecat.data.streaming

import android.os.Looper
import `in`.caffeinelabs.cassettecat.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

// Null until the setting is read.
@Volatile
private var savedBlackout: Boolean? = null
private val blackoutRead = CountDownLatch(1)
private const val BLACKOUT_WAIT_S = 5L

/**
 * While on, nothing leaves the home network, even from code that forgets to check.
 * Requests wait at startup until it's read. The main thread makes none, so it never waits.
 */
var blackoutActive: Boolean
    get() = savedBlackout ?: if (Looper.myLooper() == Looper.getMainLooper()) false else {
        blackoutRead.await(BLACKOUT_WAIT_S, TimeUnit.SECONDS)
        savedBlackout ?: true
    }
    set(value) {
        savedBlackout = value
        blackoutRead.countDown()
    }

fun checkBlackout(host: String) {
    if (blackoutActive && !isHomeNetworkHost(host)) throw IOException("Blackout mode is on")
}

// Lookups go out too, and a local-looking name can resolve to the internet.
private object BlackoutDns : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        checkBlackout(hostname)
        val addresses = Dns.SYSTEM.lookup(hostname)
        if (!blackoutActive) return addresses
        return addresses.filter { isHomeNetworkHost(it.hostAddress.orEmpty()) }
            .ifEmpty { throw UnknownHostException("Blackout mode is on") }
    }
}

class ServerBusyException(code: Int) : IOException("Server unavailable ($code)")

fun serverBusy(code: Int) = code >= 500 || code == 408 || code == 429

val sharedHttpClient: OkHttpClient = OkHttpClient.Builder()
    .sslSocketFactory(tofuSslSocketFactory, tofuTrustManager)
    .hostnameVerifier(pinnedHostnameVerifier)
    .connectionPool(ConnectionPool(5, 1, TimeUnit.MINUTES))
    // Per-read timeouts reset when servers trickle bytes.
    .callTimeout(45, TimeUnit.SECONDS)
    .dns(BlackoutDns)
    // Runs per connection, so redirects are checked too.
    .addNetworkInterceptor { chain ->
        checkBlackout(chain.request().url.host)
        chain.proceed(chain.request())
    }
    .addInterceptor(ServerAddresses.Rewriter)
    .addInterceptor { chain ->
        val request = chain.request().newBuilder()
            .header("User-Agent", "CassetteCat/${BuildConfig.VERSION_NAME} (https://github.com/samyyy2311/CassetteCat)")
            .build()
        chain.proceed(request)
    }
    .build()

val sharedJson: Json = Json { ignoreUnknownKeys = true }

suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        // A late response must be closed, or its connection is never freed.
        override fun onResponse(call: Call, response: Response) = cont.resume(response) { _, _, _ -> response.close() }
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }
    })
    cont.invokeOnCancellation { cancel() }
}
