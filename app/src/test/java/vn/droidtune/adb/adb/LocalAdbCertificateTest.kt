package vn.droidtune.adb.adb

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.KeyPairGenerator
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

class LocalAdbCertificateTest {

    @Test
    fun `MinimalX509 generates valid self-signed RSA-2048 X509v3 certificate`() {
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val keyPair = kpg.generateKeyPair()

        val der = MinimalX509.generateSelfSigned(keyPair.public.encoded, keyPair.private)
        val cert = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(der)) as X509Certificate

        cert.checkValidity()
        cert.verify(keyPair.public)
        assertEquals(3, cert.version)
        assertTrue(cert.subjectX500Principal.name.contains("CN=DroidTuneVN"))
        assertEquals(cert.subjectX500Principal, cert.issuerX500Principal)
        assertEquals(keyPair.public, cert.publicKey)
    }

    @Test
    fun `parseWrappedOutput extracts body and non-zero exit code`() {
        val raw = "Package com.example disabled\n__EXIT__:0\n"
        val res = LocalAdbManager.parseWrappedOutput(raw)
        assertTrue(res.isSuccess)
        assertEquals(0, res.exitCode)
        assertEquals("Package com.example disabled", res.output)

        val failRaw = "SecurityException: denied\n__EXIT__:1\n"
        val failRes = LocalAdbManager.parseWrappedOutput(failRaw)
        assertFalse(failRes.isSuccess)
        assertEquals(1, failRes.exitCode)
        assertEquals("SecurityException: denied", failRes.output)
    }
}
