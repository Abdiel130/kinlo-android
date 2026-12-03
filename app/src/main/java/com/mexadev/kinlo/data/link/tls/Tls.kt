// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Abdiel Chávez
package com.mexadev.kinlo.data.link.tls

import com.mexadev.kinlo.domain.link.Fingerprints
import java.net.Socket
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

private const val ALIAS = "kinlo"

// Certificado y llave con los que el celular se presenta en TLS.
interface TlsIdentity {
    val certificate: X509Certificate
    val privateKey: PrivateKey
    val fingerprint: String
        get() = Fingerprints.of(certificate.encoded)
}

// Siempre la misma llave: el celular tiene una sola identidad.
private class SingleKeyManager(private val identity: TlsIdentity) : X509ExtendedKeyManager() {
    override fun chooseServerAlias(type: String?, issuers: Array<Principal>?, socket: Socket?) =
        ALIAS

    override fun chooseEngineServerAlias(
        type: String?,
        issuers: Array<Principal>?,
        engine: SSLEngine?,
    ) = ALIAS

    override fun getServerAliases(type: String?, issuers: Array<Principal>?) = arrayOf(ALIAS)

    override fun getCertificateChain(alias: String?) = arrayOf(identity.certificate)

    override fun getPrivateKey(alias: String?) = identity.privateKey

    // El celular nunca es cliente TLS.
    override fun getClientAliases(type: String?, issuers: Array<Principal>?) = emptyArray<String>()

    override fun chooseClientAlias(
        types: Array<out String>?,
        issuers: Array<out Principal>?,
        socket: Socket?,
    ): String? = null
}

// Acepta el certificado de una PC solo si su huella está admitida: vinculada o la del QR en
// curso. La firma del saludo TLS la verifica la propia biblioteca: prueba que la PC tiene la llave.
private class AdmissionTrustManager(
    private val admits: (String) -> Boolean,
) : X509ExtendedTrustManager() {
    override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
        val leaf = chain?.firstOrNull() ?: throw CertificateException("la PC no mandó certificado")
        if (!admits(Fingerprints.of(leaf.encoded))) {
            throw CertificateException("PC no vinculada")
        }
    }

    override fun checkClientTrusted(
        chain: Array<out X509Certificate>?,
        authType: String?,
        socket: Socket?,
    ) = checkClientTrusted(chain, authType)

    override fun checkClientTrusted(
        chain: Array<out X509Certificate>?,
        authType: String?,
        engine: SSLEngine?,
    ) = checkClientTrusted(chain, authType)

    override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) =
        throw CertificateException("el celular no se conecta a servidores")

    override fun checkServerTrusted(
        chain: Array<out X509Certificate>?,
        authType: String?,
        socket: Socket?,
    ) = checkServerTrusted(chain, authType)

    override fun checkServerTrusted(
        chain: Array<out X509Certificate>?,
        authType: String?,
        engine: SSLEngine?,
    ) = checkServerTrusted(chain, authType)

    // Sin autoridades: la PC manda su certificado autofirmado de todos modos.
    override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
}

object TlsContexts {
    const val PROTOCOL = "TLSv1.3"

    fun server(identity: TlsIdentity, admits: (String) -> Boolean): SSLContext =
        SSLContext.getInstance("TLS").apply {
            init(
                arrayOf(SingleKeyManager(identity)),
                arrayOf(AdmissionTrustManager(admits)),
                SecureRandom(),
            )
        }
}
