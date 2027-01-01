package io.github.labushuya.emberlight.feature.space.run

import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

/** Ein P-256-Schlüssel im Arbeitsspeicher, Robolectric hat keinen AndroidKeyStore. */
internal val testHostKeyPair: KeyPair by lazy {
    KeyPairGenerator
        .getInstance("EC")
        .apply { initialize(ECGenParameterSpec("secp256r1")) }
        .generateKeyPair()
}

internal val TestHostKeys = HostKeySource { testHostKeyPair }
