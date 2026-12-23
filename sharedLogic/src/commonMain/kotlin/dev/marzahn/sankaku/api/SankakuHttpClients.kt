package dev.marzahn.sankaku.api

import dev.marzahn.sankaku.auth.AuthSession
import dev.marzahn.sankaku.log.RequestLog
import dev.marzahn.sankaku.net.ConnectivityState
import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.call.replaceResponse
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.ClientPlugin
import io.ktor.client.plugins.api.Send
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.plugins.auth.Auth
import io.ktor.client.plugins.auth.AuthCircuitBreaker
import io.ktor.client.plugins.auth.authProvider
import io.ktor.client.plugins.auth.providers.BearerAuthProvider
import io.ktor.client.plugins.auth.providers.bearer
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.timeout
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.statement.readRawBytes
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Url
import io.ktor.http.encodedPath
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import io.ktor.utils.io.ByteReadChannel
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.json.Json

internal val SankakuJson = Json {
  ignoreUnknownKeys = true
  explicitNulls = false
}

internal const val CONNECT_TIMEOUT_MS = 10_000L
private const val SOCKET_TIMEOUT_MS = 30_000L

internal const val IMAGE_CONNECT_TIMEOUT_MS = 2_500L

internal const val IMAGE_CONNECT_RETRIES = 4

internal const val IMAGE_RETRIES = 2

private fun HttpClientConfig<*>.installOncePerCall(connectivity: ConnectivityState, fingerprint: BrowserFingerprint) {
  expectSuccess = false
  install(ContentNegotiation) { json(SankakuJson) }
  install(fingerprintPlugin(fingerprint))
  install(connectivityPlugin(connectivity))
}

private fun HttpClientConfig<*>.installTimeoutAndLog(log: RequestLog) {
  install(HttpTimeout) {
    connectTimeoutMillis = CONNECT_TIMEOUT_MS
    socketTimeoutMillis = SOCKET_TIMEOUT_MS
  }
  install(requestLogPlugin(log))
}

private fun fingerprintPlugin(fingerprint: BrowserFingerprint): ClientPlugin<Unit> = createClientPlugin("Fingerprint") {
  onRequest { request, _ ->
    val about = request.attributes.getOrNull(AboutId)
    val claimed = fingerprint.forNumericIds?.takeIf { aboutNumericId(request.url.build(), about) } ?: fingerprint
    request.headers[HttpHeaders.UserAgent] = claimed.userAgent
    claimed.clientHints.forEach { (name, value) -> request.headers[name] = value }
  }
}

private fun connectivityPlugin(connectivity: ConnectivityState): ClientPlugin<Unit> =
  createClientPlugin("Connectivity") {
    on(Send) { request ->
      val call = try {
        proceed(request)
      } catch (e: IOException) {
        connectivity.setOffline(true)
        throw e
      }
      connectivity.setOffline(false)
      if (request.url.host == API_HOST) {
        val status = call.response.status
        val isJson = call.response.isJson()
        when {
          status == HttpStatusCode.Forbidden || (!isJson && status != HttpStatusCode.NoContent) ->
            connectivity.setRejected(true)
          isJson && status.isSuccess() -> connectivity.setRejected(false)
        }
      }
      call
    }
  }

private fun requestLogPlugin(log: RequestLog): ClientPlugin<Unit> =
  createClientPlugin("RequestLog") {
    on(Send) { request ->
      val host = request.url.host
      val method = request.method.value
      val path = request.url.encodedPath
      val start = log.timeSource.markNow()
      fun record(status: Int?, errorClass: String?) =
        log.record(method, host, path, status, start.elapsedNow().inWholeMilliseconds, errorClass)
      try {
        proceed(request).also { record(it.response.status.value, errorClass = null) }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Throwable) {
        record(status = null, e::class.simpleName)
        throw e
      }
    }
  }

private val CurrentToken: ClientPlugin<Unit> = createClientPlugin("CurrentToken") {
  on(Send) { request ->
    if (request.url.host == API_HOST) {
      val authorized = HttpRequestBuilder().also { client.authProvider<BearerAuthProvider>()?.addRequestHeaders(it) }
      request.headers.remove(HttpHeaders.Authorization)
      request.headers.appendAll(authorized.headers.build())
    }
    proceed(request)
  }
}

private val ImageRefusal: ClientPlugin<Unit> = createClientPlugin("ImageRefusal") {
  on(Send) { request ->
    val host = request.url.host
    val call = proceed(request)
    if (host in IMAGE_HOSTS) {
      val location = call.response.headers[HttpHeaders.Location]
      val target = if (call.response.status.value in 300..399 && location != null) {
        runCatching { Url(location) }.getOrNull()
      } else {
        call.request.url
      }
      if (target == null || target.parameters["e"] == null) throw ImageRefusedException(host)
    }
    call
  }
}

private val ImageConnectTimeout: ClientPlugin<Unit> = createClientPlugin("ImageConnectTimeout") {
  onRequest { request, _ ->
    if (request.url.host in IMAGE_HOSTS) request.timeout { connectTimeoutMillis = IMAGE_CONNECT_TIMEOUT_MS }
  }
}

private val ApiHostOnlyAuth: ClientPlugin<Unit> = createClientPlugin("ApiHostOnlyAuth") {
  onRequest { request, _ ->
    if (request.url.host != API_HOST) request.attributes.put(AuthCircuitBreaker, Unit)
  }
}

private val ApiUnauthorizedHeader: ClientPlugin<Unit> = createClientPlugin("ApiUnauthorizedHeader") {
  on(Send) { request ->
    val call = proceed(request)
    val headers = call.response.headers
    if (request.url.host != API_HOST || call.response.status != HttpStatusCode.Unauthorized ||
      HttpHeaders.WWWAuthenticate !in headers
    ) {
      return@on call
    }
    val body = call.response.readRawBytes()
    call.replaceResponse(
      headers = Headers.build {
        headers.forEach { name, values ->
          if (!name.equals(HttpHeaders.WWWAuthenticate, ignoreCase = true)) appendAll(name, values)
        }
      },
      content = { ByteReadChannel(body) },
    )
  }
}

fun createAuthClient(
  engine: HttpClientEngine,
  log: RequestLog,
  limiter: RateLimiter,
  connectivity: ConnectivityState,
  fingerprint: BrowserFingerprint = BrowserFingerprint.Current,
): HttpClient = HttpClient(engine) {
  installOncePerCall(connectivity, fingerprint)
  install(rateLimiterPlugin(limiter))
  installTimeoutAndLog(log)
}

fun createMainClient(
  engine: HttpClientEngine,
  log: RequestLog,
  limiter: RateLimiter,
  connectivity: ConnectivityState,
  authSession: AuthSession,
  fingerprint: BrowserFingerprint = BrowserFingerprint.Current,
): HttpClient {
  val client = HttpClient(engine) {
    installOncePerCall(connectivity, fingerprint)
    install(ImageConnectTimeout)
    install(ApiHostOnlyAuth)
    install(Auth) {
      bearer {
        loadTokens { authSession.currentBearerTokens() }
        refreshTokens {
          if (response.call.request.url.host != API_HOST) null else authSession.refresh(oldTokens)
        }
        sendWithoutRequest { it.url.host == API_HOST }
      }
    }
    install(ApiUnauthorizedHeader)
    install(HttpRequestRetry) {
      noRetry()
      retryOnExceptionIf(maxRetries = IMAGE_CONNECT_RETRIES) { request, cause ->
        request.url.host in IMAGE_HOSTS && cause is IOException &&
          (cause is ConnectTimeoutException || retryCount <= IMAGE_RETRIES)
      }
      exponentialDelay(baseDelayMs = 250, maxDelayMs = 2_000, randomizationMs = 250)
    }
    install(rateLimiterPlugin(limiter))
    install(CurrentToken)
    installTimeoutAndLog(log)
    install(ImageRefusal)
  }
  authSession.onTokensChanged = { client.authProvider<BearerAuthProvider>()?.clearToken() }
  return client
}
