package shiro.desktop.social

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * Receives the browser sign-in redirect on 127.0.0.1 (RFC 8252, loopback redirect for native
 * apps): Android comes back through its URL scheme, the desktop through this small server.
 */
class LoopbackOAuthReceiver {

    private var server: HttpServer? = null
    private var pending: CompletableDeferred<String>? = null

    /** Starts listening on a free port and returns the redirect URL to register. */
    @Synchronized
    fun start(): String {
        stop()
        val callback = CompletableDeferred<String>()
        val http = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0)
        val redirect = "http://127.0.0.1:${http.address.port}$PATH"
        http.createContext(PATH) { exchange ->
            val query = exchange.requestURI.rawQuery
            val page = DONE_PAGE.toByteArray(Charsets.UTF_8)
            exchange.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            exchange.sendResponseHeaders(200, page.size.toLong())
            exchange.responseBody.use { it.write(page) }
            callback.complete(if (query.isNullOrEmpty()) redirect else "$redirect?$query")
        }
        http.start()
        server = http
        pending = callback
        return redirect
    }

    /** The full callback URL, query included, once the browser has come back. */
    suspend fun awaitCallback(): String = synchronized(this) { pending ?: error("start() first") }.await()

    @Synchronized
    fun stop() {
        server?.stop(0)
        server = null
        pending?.cancel()
        pending = null
    }

    private companion object {
        const val PATH = "/oauth"
        val DONE_PAGE = """
            <!doctype html>
            <html lang="fr"><head><meta charset="utf-8"><title>Shiro</title>
            <style>
              body { margin: 0; height: 100vh; display: grid; place-items: center;
                     background: #0B0E12; color: #F0F4F8; font: 16px system-ui, sans-serif; }
              p { margin: 0; color: #98A4B3; }
              h1 { font-size: 20px; font-weight: 600; margin: 0 0 8px; }
            </style></head>
            <body><div><h1>Connexion terminée</h1><p>Tu peux fermer cet onglet et revenir dans Shiro.</p></div></body>
            </html>
        """.trimIndent()
    }
}
