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
