package io.github.labushuya.emberlight.share.client

import android.annotation.SuppressLint
import java.security.MessageDigest
import java.security.cert.Certificate
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.X509TrustManager

private val FINGERPRINT = Regex("[0-9a-f]{64}")

/**
 * TLS, das genau einen öffentlichen Schlüssel annimmt: den, dessen SHA-256 (SubjectPublicKeyInfo) im QR-Code steht
 * (ADR 0023). Systemzertifikate spielen keine Rolle. Ablauf und Name im Zertifikat zählen nicht, der Schlüssel ist die
 * Identität. Dass die Gegenseite den privaten Schlüssel besitzt, prüft der Handshake selbst.
 */
internal class PinnedTls(
    fingerprint: String,
) {
    private val pin: ByteArray

    init {
        require(FINGERPRINT.matches(fingerprint)) { "Fingerabdruck muss SHA-256 in Hex sein." }
        pin = ByteArray(fingerprint.length / 2) { fingerprint.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    private fun matches(certificate: Certificate?): Boolean =
        certificate != null &&
            MessageDigest.isEqual(pin, MessageDigest.getInstance("SHA-256").digest(certificate.publicKey.encoded))

    @SuppressLint("CustomX509TrustManager")
    private val trust =
        object : X509TrustManager {
            override fun checkServerTrusted(
                chain: Array<out X509Certificate>?,
                authType: String?,
            ) {
                if (!matches(chain?.firstOrNull())) throw CertificateException("Fremder Schlüssel.")
            }

            override fun checkClientTrusted(
                chain: Array<out X509Certificate>?,
                authType: String?,
            ): Unit = throw CertificateException("Kein Server.")

            override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
        }

    val context: SSLContext = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }

    /** Der Name im Zertifikat passt nie zur Adresse. Geprüft wird stattdessen noch einmal der Schlüssel. */
    @SuppressLint("BadHostnameVerifier")
    val hostnames =
        HostnameVerifier { _, session ->
            try {
                matches(session.peerCertificates.firstOrNull())
            } catch (unverified: SSLPeerUnverifiedException) {
                false
            }
        }
}
