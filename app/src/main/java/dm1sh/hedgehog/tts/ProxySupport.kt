package dm1sh.hedgehog.tts

import okhttp3.Authenticator
import okhttp3.Credentials
import okhttp3.OkHttpClient
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.Socket
import java.net.SocketAddress
import java.net.URI
import java.util.Locale

/**
 * Proxy support for both frontends.
 *
 * On a desktop the endpoint usually stays behind a corporate/VPN proxy, and a CLI that ignores
 * `HTTPS_PROXY` looks exactly like "the server is down": every stream dies with a connect
 * error, the reachability probe fails and parts silently fall back to the offline voice.
 *
 * The variables are read the way curl reads them, so an existing shell setup just works:
 * `HTTPS_PROXY` / `https_proxy`, `ALL_PROXY` / `all_proxy`, `HTTP_PROXY` / `http_proxy`
 * (as a last resort for https, which many setups rely on) and `NO_PROXY` / `no_proxy`.
 * Accepted schemes: `http://`, `https://` (both mean an HTTP CONNECT proxy),
 * `socks5://`, `socks5h://` and `socks4://`; a bare `host:port` means an HTTP proxy.
 *
 * On Android there are no environment variables, so [fromEnvironment] returns null and the
 * app keeps using the system network exactly as before.
 */
object ProxySupport {

    /** One resolved proxy plus what to print about it. */
    class Settings(
        val proxy: Proxy,
        val description: String,
        val noProxy: List<String>,
        private val username: String? = null,
        private val password: String? = null
    ) {
        fun authenticator(): Authenticator? {
            if (username == null) return null
            return Authenticator { _, response ->
                if (response.request.url.isHttps || response.code == 407) {
                    val credential = Credentials.basic(username, password ?: "", Charsets.UTF_8)
                    if (response.request.header("Proxy-Authorization") == credential) {
                        null
                    } else {
                        response.request.newBuilder()
                            .header("Proxy-Authorization", credential)
                            .build()
                    }
                } else {
                    null
                }
            }
        }

        fun bypasses(host: String): Boolean {
            if (noProxy.isEmpty()) return false
            val h = host.lowercase(Locale.ROOT)
            return noProxy.any { pattern ->
                when {
                    pattern == "*" -> true
                    pattern.isEmpty() -> false
                    // ".example.com" and "example.com" both match the host and its subdomains.
                    pattern.all { it == '.' } -> false
                    h == pattern.trimStart('.') || h.endsWith(".${pattern.trimStart('.')}") -> true
                    else -> false
                }
            }
        }

        fun withNoProxy(patterns: List<String>): Settings =
            Settings(proxy, description, patterns, username, password)

        /**
         * Opens a plain TCP connection to [host]:[port] through this proxy, exactly like a request
         * would, including `Proxy-Authorization` for an HTTP proxy. Used by the reachability probe;
         * a bare CONNECT without credentials would make a working authenticated proxy look dead.
         */
        @Throws(IOException::class)
        fun openTcp(host: String, port: Int, timeoutMs: Int) {
            if (bypasses(host)) {
                Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
                return
            }
            when (proxy.type()) {
                Proxy.Type.SOCKS -> Socket(proxy).use {
                    it.connect(InetSocketAddress(host, port), timeoutMs)
                }
                else -> {
                    val address = proxy.address() as InetSocketAddress
                    Socket().use { socket ->
                        socket.connect(InetSocketAddress(address.hostString, address.port), timeoutMs)
                        socket.soTimeout = timeoutMs
                        val out = socket.getOutputStream()
                        val auth = if (username != null) {
                            "Proxy-Authorization: " +
                                Credentials.basic(username, password ?: "", Charsets.UTF_8) + "\r\n"
                        } else {
                            ""
                        }
                        out.write(
                            ("CONNECT $host:$port HTTP/1.1\r\nHost: $host:$port\r\n$auth\r\n")
                                .toByteArray(Charsets.US_ASCII)
                        )
                        out.flush()
                        val reader = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                        val status = reader.readLine() ?: throw IOException("proxy closed the connection")
                        val code = status.split(' ').getOrNull(1)?.toIntOrNull() ?: 0
                        if (code !in 200..299) {
                            throw IOException("proxy refused CONNECT to $host:$port: $status")
                        }
                        while (true) {
                            val line = reader.readLine() ?: break
                            if (line.isEmpty()) break
                        }
                    }
                }
            }
        }

        /** Proxy for [url], or [Proxy.NO_PROXY] when the host is excluded by NO_PROXY. */
        fun proxyFor(url: String): Proxy {
            val host = runCatching { URI(url).host }.getOrNull()
            if (host != null && bypasses(host)) return Proxy.NO_PROXY
            return proxy
        }
    }

    /** Parses a proxy URL such as `http://user:pass@host:3128` or `socks5://host:1080`. */
    fun parse(raw: String): Settings? {
        val value = raw.trim()
        if (value.isEmpty()) return null
        val withScheme = if (value.contains("://")) value else "http://$value"
        val uri = try {
            URI(withScheme)
        } catch (_: Throwable) {
            return null
        }
        val host = uri.host
        if (host.isNullOrBlank()) return null
        val scheme = (uri.scheme ?: "http").lowercase(Locale.ROOT)
        val type = when (scheme) {
            "http", "https" -> Proxy.Type.HTTP
            "socks", "socks4", "socks5", "socks5h" -> Proxy.Type.SOCKS
            else -> return null
        }
        val defaultPort = when (scheme) {
            "http" -> 80
            "https" -> 443
            "socks4" -> 1080
            else -> 1080
        }
        val port = if (uri.port > 0) uri.port else defaultPort
        val address = InetSocketAddress.createUnresolved(host, port)
        val userInfo = uri.userInfo
        val base = when (scheme) {
            "socks5h" -> "socks5h://$host:$port"
            "socks5", "socks" -> "socks5://$host:$port"
            "socks4" -> "socks4://$host:$port"
            else -> "http://$host:$port"
        }
        /* Never echo credentials, but say that they are there. */
        val description = if (!userInfo.isNullOrEmpty()) base.replace("://", "://<user>@") else base
        val user = userInfo?.substringBefore(':')?.takeIf { it.isNotEmpty() }
        val pass = if (userInfo != null && userInfo.contains(':')) {
            userInfo.substringAfter(':')
        } else {
            null
        }
        return Settings(
            proxy = Proxy(type, address),
            description = description,
            noProxy = emptyList(),
            username = user,
            password = pass
        )
    }

    /** The proxy described by the environment, or null when none is configured. */
    fun fromEnvironment(env: Map<String, String> = System.getenv()): Settings? {
        fun value(vararg names: String): String? = names.firstNotNullOfOrNull { name ->
            env[name]?.takeIf { it.isNotBlank() }
        }

        val raw = value("HTTPS_PROXY", "https_proxy")
            ?: value("ALL_PROXY", "all_proxy")
            // Many setups only export a lowercase http_proxy and expect it to cover https too.
            ?: value("HTTP_PROXY", "http_proxy")
            ?: return null
        val parsed = parse(raw) ?: return null
        val noProxy = value("NO_PROXY", "no_proxy")
            ?.split(',')
            ?.map { it.trim().lowercase(Locale.ROOT) }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        return parsed.withNoProxy(noProxy)
    }

    /** Applies [settings] to an OkHttp client builder. */
    fun apply(builder: OkHttpClient.Builder, settings: Settings?): OkHttpClient.Builder {
        if (settings == null) return builder
        builder.proxySelector(object : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> {
                if (uri == null) return listOf(Proxy.NO_PROXY)
                return listOf(settings.proxyFor(uri.toString()))
            }

            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) {
                // Nothing to do: OkHttp reports the failure to the caller.
            }
        })
        settings.authenticator()?.let { builder.proxyAuthenticator(it) }
        return builder
    }

    /** [Settings.openTcp] that also works when no proxy is configured. */
    @Throws(IOException::class)
    fun openTcp(host: String, port: Int, timeoutMs: Int, settings: Settings?) {
        if (settings == null) {
            Socket().use { it.connect(InetSocketAddress(host, port), timeoutMs) }
        } else {
            settings.openTcp(host, port, timeoutMs)
        }
    }
}
