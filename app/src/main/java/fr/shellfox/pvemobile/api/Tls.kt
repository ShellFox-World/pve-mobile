package fr.shellfox.pvemobile.api

import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/** Levée quand le certificat n'est ni valide pour le système, ni épinglé. */
class UntrustedCertException(val sha256: String, val mismatch: Boolean, cause: Throwable? = null) :
    CertificateException(
        if (mismatch) "Le certificat du serveur a changé (SHA-256 $sha256)"
        else "Certificat non reconnu (SHA-256 $sha256)",
        cause,
    )

fun sha256Fingerprint(cert: X509Certificate): String =
    MessageDigest.getInstance("SHA-256").digest(cert.encoded)
        .joinToString(":") { "%02X".format(it) }

/**
 * Trust-on-first-use : si une empreinte est épinglée, seule elle est acceptée ;
 * sinon on délègue à la validation système et on remonte l'empreinte en cas d'échec.
 */
class PinningTrustManager(private val pinned: String?) : X509TrustManager {
    private val system: X509TrustManager = run {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) =
        system.checkClientTrusted(chain, authType)

    override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
        val fp = sha256Fingerprint(chain[0])
        if (pinned != null) {
            if (fp.equals(pinned, ignoreCase = true)) return
            throw UntrustedCertException(fp, mismatch = true)
        }
        try {
            system.checkServerTrusted(chain, authType)
        } catch (e: CertificateException) {
            throw UntrustedCertException(fp, mismatch = false, cause = e)
        }
    }

    override fun getAcceptedIssuers(): Array<X509Certificate> = system.acceptedIssuers

    fun socketFactory(): SSLSocketFactory =
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(this@PinningTrustManager), null) }
            .socketFactory
}

fun Throwable.findUntrustedCert(): UntrustedCertException? {
    var t: Throwable? = this
    while (t != null) {
        if (t is UntrustedCertException) return t
        t = t.cause
    }
    return null
}
