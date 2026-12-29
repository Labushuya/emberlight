package io.github.labushuya.emberlight.buildlogic

/**
 * Harte Grenze „nur lokal“ (CLAUDE.md): Die App ist Server im lokalen Netz und spricht selbst kein Ziel an. Diese Listen
 * halten das im Build fest. Die Links auf „Über & Lizenzen“ öffnet der Browser auf Tippen, sie fallen nicht darunter.
 *
 * Reine Daten und Funktionen ohne Gradle-Abhängigkeiten, damit sie unit-testbar bleiben.
 */
object NetworkIsolationGuard {
    /** Wege, im App-Code eine Verbindung zu öffnen oder auf allen Schnittstellen zu lauschen. */
    val FORBIDDEN_SOURCE_TOKENS: List<String> =
        listOf(
            "java.net.URL",
            "openConnection",
            "HttpURLConnection",
            "HttpsURLConnection",
            "Socket(",
            "SocketChannel",
            "NsdManager",
            "android.webkit",
            "DownloadManager",
            "io.ktor.client",
            "okhttp",
            "coil3.network",
            "\"0.0.0.0\"",
            "\"::\"",
        )

    /**
     * `share:client` ist das einzige Modul, das verbinden darf (ADR 0029): nur HTTPS, nur über das vorgegebene Netz.
     * Die erlaubten Formen in [CLIENT_ALLOWED_FORMS] werden aus jeder Zeile entfernt, dann gelten diese Tokens.
     */
    val FORBIDDEN_CLIENT_TOKENS: List<String> =
        FORBIDDEN_SOURCE_TOKENS +
            listOf(
                "openStream",
                "http://",
                "\"http\"",
                "bindProcessToNetwork",
                "ConnectivityManager",
                "getDefaultSSLSocketFactory",
                "getDefaultHostnameVerifier",
                "TrustManagerFactory",
                "FollowRedirects = true",
                "setFollowRedirects",
            )

    val CLIENT_ALLOWED_FORMS: List<String> =
        listOf("java.net.URL", "HttpsURLConnection", "network.openConnection(url, Proxy.NO_PROXY)")

    /**
     * Die TLS-Front nimmt Verbindungen an und reicht sie an den Loopback weiter, mehr nicht. Jedes andere Verbinden
     * in dieser Datei bleibt verboten.
     */
    val FORBIDDEN_FRONT_TOKENS: List<String> = FORBIDDEN_SOURCE_TOKENS + listOf("connect(", "getByName")

    val FRONT_ALLOWED_FORMS: List<String> =
        listOf(
            "ServerSocket()",
            "Socket()",
            "createSocket(raw, ",
            "inner.connect(InetSocketAddress(LOOPBACK, innerPort)",
        )

    /** Die Gäste-Seite lädt und sendet nur relativ zum Gastgeber. */
    val FORBIDDEN_ASSET_TOKENS: List<String> =
        listOf("http://", "https://", "ws://", "wss://", "sendBeacon", "src=\"//", "url(//")

    private val FORBIDDEN_MODULES: List<Pair<String, String>> =
        listOf(
            "com.squareup.okhttp3" to "",
            "com.squareup.retrofit2" to "",
            "com.android.volley" to "",
            "org.chromium.net" to "",
            "io.ktor" to "ktor-client",
            "io.coil-kt.coil3" to "coil-network",
            "io.sentry" to "",
            "ch.acra" to "",
        )

    /** Liefert alle Koordinaten `group:name:version`, die einen Netzwerk-Client oder Fehlerversand mitbringen. */
    fun findViolations(coordinates: Collection<String>): List<String> =
        coordinates.filter { coordinate ->
            val group = coordinate.substringBefore(':')
            val name = coordinate.substringAfter(':')
            FORBIDDEN_MODULES.any { (forbidden, prefix) -> group == forbidden && name.startsWith(prefix) }
        }
}
