package io.github.labushuya.emberlight.share.space.invite

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.ECGenParameterSpec

/**
 * Schlüsselpaar des Gastgebers (ADR 0023): P-256 im AndroidKeyStore, nicht exportierbar, je Installation eines. Es
 * signiert die Einladung und soll ab Paket 4.3 das TLS-Zertifikat tragen. Die Parameter gelten ab dem Erzeugen
 * unveränderlich, deshalb sind die Digests für TLS schon erlaubt (`NONE` für den Handshake).
 */
class AndroidKeyStoreHostKey(
    private val alias: String = DEFAULT_ALIAS,
) {
    /** Lädt das Schlüsselpaar und erzeugt es beim ersten Mal. */
    @Synchronized
    fun keyPair(): KeyPair {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val privateKey = store.getKey(alias, null) as? PrivateKey
        val certificate = store.getCertificate(alias)
        if (privateKey != null && certificate != null) return KeyPair(certificate.publicKey, privateKey)
        val generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        generator.initialize(
            KeyGenParameterSpec
                .Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(
                    KeyProperties.DIGEST_NONE,
                    KeyProperties.DIGEST_SHA256,
                    KeyProperties.DIGEST_SHA384,
                    KeyProperties.DIGEST_SHA512,
                ).setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKeyPair()
    }

    companion object {
        const val DEFAULT_ALIAS = "emberlight.space.host.v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
