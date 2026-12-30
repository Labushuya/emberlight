package io.github.labushuya.emberlight.share.server

import io.github.labushuya.emberlight.share.space.invite.hostFingerprint
import kotlinx.coroutines.runBlocking
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyStore
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import kotlin.io.path.createTempDirectory

/**
 * P-256-Schlüssel mit selbst signiertem Zertifikat, wie ihn der AndroidKeyStore liefert. Erzeugt zur Laufzeit mit
 * `keytool` aus dem JDK der Tests: kein Schlüssel im Repo, keine Bibliothek nur für Zertifikate.
 */
internal object TlsTestIdentity {
    val default: TlsIdentity by lazy { create() }

    val TlsIdentity.fingerprint: String get() = hostFingerprint(certificate.publicKey)

    fun create(
        startDate: String? = null,
        validityDays: Int = 30,
    ): TlsIdentity {
        val store = File(createTempDirectory("tls").toFile().apply { deleteOnExit() }, "key.p12")
        store.deleteOnExit()
        val windows = System.getProperty("os.name").orEmpty().startsWith("Windows")
        val keytool = File(System.getProperty("java.home"), if (windows) "bin/keytool.exe" else "bin/keytool")
        val command =
            mutableListOf(
                keytool.path,
                "-genkeypair",
                "-keyalg",
                "EC",
                "-groupname",
                "secp256r1",
                "-sigalg",
                "SHA256withECDSA",
                "-dname",
                "CN=emberlight",
                "-validity",
                validityDays.toString(),
                "-alias",
                "k",
                "-storetype",
                "PKCS12",
                "-keystore",
                store.path,
                "-storepass",
                PASSWORD,
            )
        startDate?.let { command += listOf("-startdate", it) }
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        check(process.waitFor() == 0) { output }
        val keys = KeyStore.getInstance("PKCS12")
        store.inputStream().use { keys.load(it, PASSWORD.toCharArray()) }
        return TlsIdentity(
            keys.getKey("k", PASSWORD.toCharArray()) as PrivateKey,
            keys.getCertificate("k") as X509Certificate,
        )
    }

    private const val PASSWORD = "nur-im-test"
}

/** Der Schlüssel, mit dem sich Test-Server ausweisen. */
internal val testIdentity: () -> TlsIdentity = { TlsTestIdentity.default }

/**
 * Startet den Server und merkt sich seinen Port für [TlsWire]. Der innere Port bleibt Klartext, damit Tests zeigen können,
 * dass er Fremde abweist.
 */
internal suspend fun KtorLocalServer.startTls(config: ServerConfig): Int {
    val port = start(config)
    TlsWire.forget(checkNotNull(innerPort))
    TlsWire.register(port, TlsTestIdentity.default)
    return port
}

/** Wie [startTls] auf dem Loopback. */
internal fun KtorLocalServer.startForTest(): Int =
    runBlocking {
        startTls(ServerConfig(subnet = Ipv4Subnet("127.0.0.1", 8)))
    }

/** Rohe TLS-Verbindungen der Tests. Vertraut genau dem Zertifikat der Test-Identität. */
internal object TlsWire {
    private val ports = ConcurrentHashMap<Int, TlsIdentity>()

    /** Ab jetzt verbindet [connect] zu diesem Port per TLS. */
    fun register(
        port: Int,
        identity: TlsIdentity,
    ) {
        ports[port] = identity
    }

    fun forget(port: Int) {
        ports.remove(port)
    }

    /** Verbindung zum Test-Server: TLS, wenn der Port registriert ist, sonst Klartext. */
    fun connect(port: Int): Socket {
        val identity = ports[port] ?: return Socket("127.0.0.1", port)
        return tls(port, identity)
    }

    fun tls(
        port: Int,
        identity: TlsIdentity = TlsTestIdentity.default,
        from: String = "127.0.0.1",
    ): SSLSocket {
        val trusted = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null) }
        trusted.setCertificateEntry("host", identity.certificate)
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(trusted)
        val context = SSLContext.getInstance("TLS").apply { init(null, factory.trustManagers, null) }
        val raw = Socket()
        raw.bind(InetSocketAddress(InetAddress.getByName(from), 0))
        raw.connect(InetSocketAddress("127.0.0.1", port), CONNECT_MS)
        val socket = context.socketFactory.createSocket(raw, "127.0.0.1", port, true) as SSLSocket
        socket.soTimeout = READ_MS
        socket.startHandshake()
        socket.soTimeout = 0
        return socket
    }

    private const val CONNECT_MS = 5_000
    private const val READ_MS = 10_000
}
