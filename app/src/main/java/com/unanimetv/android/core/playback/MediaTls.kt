package com.unanimetv.android.core.playback

import android.content.Context
import com.notanime.es.util.UnAnimeLog
import com.unanimetv.android.R
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Date
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

object MediaTls {

    private val extraAnchors = mutableListOf<X509Certificate>()

    fun register(context: Context) {
        if (extraAnchors.isNotEmpty()) return
        val factory = CertificateFactory.getInstance("X.509")
        for (id in listOf(R.raw.isrg_root_x1, R.raw.cloudflare_origin_ca, R.raw.cloudflare_origin_ca_ecc)) {
            runCatching {
                context.resources.openRawResource(id).use { stream ->
                    extraAnchors.add(factory.generateCertificate(stream) as X509Certificate)
                }
            }
        }
        UnAnimeLog.d("tls", "extra anchors loaded: ${extraAnchors.size}")
    }

    fun sslContext(): Pair<SSLContext, X509TrustManager> {
        val delegate = defaultTrustManager()
        val manager = RelaxedTrustManager(delegate)
        val context = SSLContext.getInstance("TLS")
        context.init(null, arrayOf<TrustManager>(manager), SecureRandom())
        return context to manager
    }

    private fun defaultTrustManager(): X509TrustManager {
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(null as KeyStore?)
        return factory.trustManagers.filterIsInstance<X509TrustManager>().first()
    }

    private class RelaxedTrustManager(
        private val delegate: X509TrustManager
    ) : X509TrustManager {

        override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            delegate.checkClientTrusted(chain, authType)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            if (chain.isNullOrEmpty()) throw CertificateException("empty chain")
            try {
                delegate.checkServerTrusted(chain, authType)
                return
            } catch (e: CertificateException) {
                if (!relax(chain.toList())) {
                    UnAnimeLog.w("tls", "strict chain rejected: ${e.message}")
                    throw e
                }
                UnAnimeLog.w("tls", "chain accepted relaxed: ${chain.first().subjectDN}")
            }
        }

        private fun anchors(): List<X509Certificate> =
            delegate.acceptedIssuers.toList() + extraAnchors

        private fun relaxed(presented: List<X509Certificate>): Boolean {
            val anchorList = anchors()
            val anchorKeys = anchorList.map { it.publicKey }.toSet()
            var current = presented.first()
            val path = mutableListOf(current)
            val remaining = presented.drop(1).toMutableList()
            var guard = 0
            while (current.publicKey !in anchorKeys && guard++ < 10) {
                val issuerInChain = remaining.firstOrNull { certificate ->
                    certificate.basicConstraints >= 0 && signs(certificate, current)
                }
                if (issuerInChain != null) {
                    path.add(issuerInChain)
                    remaining.remove(issuerInChain)
                    current = issuerInChain
                    continue
                }
                val anchor = anchorList.firstOrNull { signs(it, current) } ?: return false
                UnAnimeLog.d("tls", "anchored at ${anchor.subjectDN}")
                break
            }
            val instant = commonInstant(path) ?: return false
            return path.all { certificate ->
                runCatching {
                    certificate.checkValidity(instant)
                    true
                }.getOrDefault(false)
            }
        }

        private fun relax(presented: List<X509Certificate>): Boolean =
            runCatching { relaxed(presented) }.getOrElse {
                UnAnimeLog.w("tls", "relaxed validation error: ${it.message}")
                false
            }

        private fun signs(issuer: X509Certificate, subject: X509Certificate): Boolean =
            runCatching { subject.verify(issuer.publicKey); true }.getOrDefault(false)

        private fun commonInstant(path: List<X509Certificate>): Date? {
            val start = path.maxOf { it.notBefore.time }
            val end = path.minOf { it.notAfter.time }
            if (start > end) return null
            val now = System.currentTimeMillis()
            return Date(now.coerceIn(start, end))
        }
    }
}
