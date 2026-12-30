package vn.xachandgo.adb.adb

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.security.GeneralSecurityException
import java.security.KeyPairGenerator
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalAdbCertificateTest {

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        File(app.filesDir, "adb_private.pk8").delete()
        File(app.filesDir, "adb_private.pk8.enc").delete()
        File(app.filesDir, "adb_cert.der").delete()
        app.getSharedPreferences("test_key_wrap_prefs", 0).edit().clear().commit()
    }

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
        assertTrue(cert.subjectX500Principal.name.contains("CN=XachAndGo"))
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

    @Test
    fun `AdbKeyEnvelope roundtrips versioned AES-GCM blob with fresh IV`() {
        val key = generateAes256Key()
        val sample = "rsa-pkcs8-sample-material".toByteArray()

        val blob1 = AdbKeyEnvelope.encryptWithKey(key, sample)
        val blob2 = AdbKeyEnvelope.encryptWithKey(key, sample)

        assertEquals(AdbKeyEnvelope.VERSION, blob1[0])
        assertEquals(AdbKeyEnvelope.VERSION, blob2[0])
        assertFalse(
            "Each encryption must generate a fresh random IV",
            blob1.copyOfRange(1, 13).contentEquals(blob2.copyOfRange(1, 13))
        )
        assertArrayEquals(sample, AdbKeyEnvelope.decryptWithKey(key, blob1))
        assertArrayEquals(sample, AdbKeyEnvelope.decryptWithKey(key, blob2))
    }

    @Test
    fun `AdbKeyEnvelope rejects tampered ciphertext, tampered IV, bad version, and truncated blob`() {
        val key = generateAes256Key()
        val blob = AdbKeyEnvelope.encryptWithKey(key, "secret-adb-key".toByteArray())

        // Flip a ciphertext/tag byte
        val badCipher = blob.copyOf().apply { this[lastIndex] = (this[lastIndex].toInt() xor 0xFF).toByte() }
        assertThrowsSecurity { AdbKeyEnvelope.decryptWithKey(key, badCipher) }

        // Flip an IV byte
        val badIv = blob.copyOf().apply { this[2] = (this[2].toInt() xor 0x55).toByte() }
        assertThrowsSecurity { AdbKeyEnvelope.decryptWithKey(key, badIv) }

        // Unsupported version byte
        val badVersion = blob.copyOf().apply { this[0] = 2 }
        assertThrowsSecurity { AdbKeyEnvelope.decryptWithKey(key, badVersion) }

        // Truncated blob
        assertThrowsSecurity { AdbKeyEnvelope.decryptWithKey(key, blob.copyOf(10)) }
    }

    @Test
    fun `LocalAdbManager migrates legacy plaintext adb_private_pk8 to encrypted adb_private_pk8_enc preserving key`() {
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val kp = kpg.generateKeyPair()
        val originalPk8 = kp.private.encoded
        val certDer = MinimalX509.generateSelfSigned(kp.public.encoded, kp.private)

        val plainFile = File(app.filesDir, "adb_private.pk8").apply { writeBytes(originalPk8) }
        val encFile = File(app.filesDir, "adb_private.pk8.enc")
        File(app.filesDir, "adb_cert.der").writeBytes(certDer)
        val prefs = app.getSharedPreferences("test_key_wrap_prefs", 0)
        prefs.edit().putBoolean("has_paired_once", true).commit()

        val testKey = generateAes256Key()
        val cipher = TestAdbKeyCipher(testKey)
        val mgr = LocalAdbManager(app, prefsName = "test_key_wrap_prefs", keyCipher = cipher)
        val loadedPriv = mgr.ensureCredentialsLoaded().first

        assertFalse("Legacy plaintext key file must be deleted after migration", plainFile.exists())
        assertTrue("Encrypted key file must be created during migration", encFile.exists())
        assertTrue("Existing pairing state must be preserved across migration", mgr.hasPairedPreviously)

        val encBytes = encFile.readBytes()
        assertEquals(AdbKeyEnvelope.VERSION, encBytes[0])
        assertArrayEquals(originalPk8, AdbKeyEnvelope.decryptWithKey(testKey, encBytes))
        assertArrayEquals(originalPk8, loadedPriv.encoded)
    }

    @Test
    fun `LocalAdbManager regenerates keypair and clears hasPairedPreviously on tampered encrypted key`() {
        val kpg = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }
        val kp = kpg.generateKeyPair()
        val originalPk8 = kp.private.encoded
        val certDer = MinimalX509.generateSelfSigned(kp.public.encoded, kp.private)

        val testKey = generateAes256Key()
        val cipher = TestAdbKeyCipher(testKey)
        val tampered = cipher.encrypt(originalPk8).apply {
            this[lastIndex] = (this[lastIndex].toInt() xor 0xFF).toByte()
        }
        val encFile = File(app.filesDir, "adb_private.pk8.enc").apply { writeBytes(tampered) }
        File(app.filesDir, "adb_cert.der").writeBytes(certDer)
        val prefs = app.getSharedPreferences("test_key_wrap_prefs", 0)
        prefs.edit().putBoolean("has_paired_once", true).commit()

        val mgr = LocalAdbManager(app, prefsName = "test_key_wrap_prefs", keyCipher = cipher)
        val loadedPriv = mgr.ensureCredentialsLoaded().first

        assertFalse("Pairing flag must be cleared when regenerating after tamper", mgr.hasPairedPreviously)
        assertTrue(encFile.exists())
        val decryptedNew = AdbKeyEnvelope.decryptWithKey(testKey, encFile.readBytes())
        assertFalse("Regenerated private key must differ from tampered key", decryptedNew.contentEquals(originalPk8))
        assertArrayEquals(decryptedNew, loadedPriv.encoded)
    }

    private fun generateAes256Key(): SecretKey =
        KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun assertThrowsSecurity(block: () -> Unit) {
        var threw = false
        try {
            block()
        } catch (_: GeneralSecurityException) {
            threw = true
        }
        assertTrue("Expected GeneralSecurityException", threw)
    }

    private class TestAdbKeyCipher(private val key: SecretKey) : AdbKeyCipher {
        override val supportsEncryption: Boolean = true
        override fun encrypt(plain: ByteArray): ByteArray = AdbKeyEnvelope.encryptWithKey(key, plain)
        override fun decrypt(blob: ByteArray): ByteArray = AdbKeyEnvelope.decryptWithKey(key, blob)
    }
}
