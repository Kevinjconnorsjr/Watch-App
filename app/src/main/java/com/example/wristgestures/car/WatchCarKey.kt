package com.example.wristgestures.car

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.spec.ECGenParameterSpec
import javax.crypto.KeyAgreement

private const val KEYSTORE = "AndroidKeyStore"
private const val ALIAS = "car"

/** The watch's key for the car, created on first use. Android keeps the private half and never hands it out. */
fun watchCarKey(): CarKey {
    val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
    if (!keyStore.containsAlias(ALIAS)) {
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, KEYSTORE).run {
            initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_AGREE_KEY)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .build()
            )
            generateKeyPair()
        }
    }
    return CarKey(keyStore.getCertificate(ALIAS).publicKey) {
        KeyAgreement.getInstance("ECDH", KEYSTORE).apply { init(keyStore.getKey(ALIAS, null)) }
    }
}
