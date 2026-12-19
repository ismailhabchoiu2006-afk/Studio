package com.loingr.studio

import android.content.Context
import com.loingr.studio.engine.CertificateBuilder
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateCrtKey
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** One persistent RSA-2048 signing identity, generated on the phone on first use. */
class SigningKeyStore(ctx: Context) {
    private val dir = File(ctx.filesDir, "signing").also { it.mkdirs() }
    private val keyFile = File(dir, "key.pk8")
    private val certFile = File(dir, "cert.der")

    fun exists() = keyFile.exists() && certFile.exists()

    @Synchronized
    fun get(): Pair<PrivateKey, X509Certificate> {
        if (!exists()) generate()
        return parse(keyFile.readBytes(), certFile.readBytes())
    }

    private fun generate() {
        val kp = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val now = System.currentTimeMillis()
        val der = CertificateBuilder.selfSigned(kp, "STUDIO LOIN GR", "LOIN GR", now - 86_400_000L, now + 30L * 365 * 86_400_000L)
        parse(kp.private.encoded, der)          // sanity: must round-trip before we persist it
        keyFile.writeBytes(kp.private.encoded)
        certFile.writeBytes(der)
    }

    private fun parse(pk8: ByteArray, der: ByteArray): Pair<PrivateKey, X509Certificate> {
        val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(pk8))
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(der.inputStream()) as X509Certificate
        val pub = cert.publicKey as java.security.interfaces.RSAPublicKey
        require(key is RSAPrivateCrtKey && key.modulus == pub.modulus) { "Key does not match certificate" }
        return key to cert
    }

    /** SHA-256 of the certificate, or null before the first build. */
    fun fingerprint(): String? {
        if (!exists()) return null
        val d = MessageDigest.getInstance("SHA-256").digest(certFile.readBytes())
        return d.joinToString(":") { String.format(Locale.US, "%02X", it) }
    }

    fun export(out: OutputStream) {
        get()
        ZipOutputStream(out).use { z ->
            z.putNextEntry(ZipEntry("key.pk8")); z.write(keyFile.readBytes()); z.closeEntry()
            z.putNextEntry(ZipEntry("cert.der")); z.write(certFile.readBytes()); z.closeEntry()
        }
    }

    /** @return false when the file is not a valid key backup (nothing is changed in that case). */
    @Synchronized
    fun import(input: InputStream): Boolean = try {
        var key: ByteArray? = null
        var cert: ByteArray? = null
        ZipInputStream(input).use { z ->
            var e = z.nextEntry
            while (e != null) {
                when (e.name) {
                    "key.pk8" -> key = z.readBytes()
                    "cert.der" -> cert = z.readBytes()
                }
                e = z.nextEntry
            }
        }
        parse(key!!, cert!!)
        keyFile.writeBytes(key!!)
        certFile.writeBytes(cert!!)
        true
    } catch (e: Exception) {
        false
    }
}
