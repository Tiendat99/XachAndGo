package vn.xachandgo.adb.adb

import android.app.Application
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.xachandgo.adb.testutil.FakeAdbShellGateway
import vn.xachandgo.adb.ui.AppLanguage

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FloatingPairingTest {

    @Before
    fun setUp() {
        WirelessPairingBridge.reset()
    }

    @After
    fun tearDown() {
        WirelessPairingBridge.reset()
    }

    @Test
    fun `PairingInputParser extracts port from plain digits or IP-port and normalizes 6-digit code`() {
        assertEquals(37123, PairingInputParser.parsePort("37123"))
        assertEquals(41234, PairingInputParser.parsePort("192.168.1.50:41234"))
        assertEquals(42000, PairingInputParser.parsePort("[fe80::1]:42000"))
        assertEquals(null, PairingInputParser.parsePort(""))
        assertEquals(null, PairingInputParser.parsePort("0"))
        assertEquals(null, PairingInputParser.parsePort("65536"))
        assertEquals(null, PairingInputParser.parsePort("192.168.1.1:"))
        assertEquals(null, PairingInputParser.parsePort("abc"))

        assertEquals("123456", PairingInputParser.parseCode("123456"))
        assertEquals("123456", PairingInputParser.parseCode("123 456"))
        assertEquals("123456", PairingInputParser.parseCode("123-456"))
        assertEquals(null, PairingInputParser.parseCode("12345"))
        assertEquals(null, PairingInputParser.parseCode("1234567"))
        assertEquals(null, PairingInputParser.parseCode("12a456"))

        val valid = PairingInputParser.parseAndValidate("192.168.0.10:39876", "654 321")
        assertTrue(valid is PairingParseResult.Valid)
        assertEquals(39876, (valid as PairingParseResult.Valid).port)
        assertEquals("654321", valid.code)
    }

    @Test
    fun `WirelessPairingController handles invalid input, pair failure, connect failure, and full success`() = runBlocking {
        val adb = FakeAdbShellGateway(isSessionConnected = false)
        val controller = WirelessPairingController(adb, postPairConnectDelayMs = 0L)

        assertFalse(controller.submitPairAndConnect("0", "12", AppLanguage.VI))
        assertTrue(adb.executedCommands.isEmpty())
        assertTrue(WirelessPairingBridge.status.value.isError)

        adb.pairShouldSucceed = false
        assertFalse(controller.submitPairAndConnect("37123", "123456", AppLanguage.VI))
        assertEquals(listOf("PAIR:37123:123456"), adb.executedCommands)
        assertTrue(WirelessPairingBridge.status.value.isError)
        assertFalse(WirelessPairingBridge.status.value.isConnected)

        adb.executedCommands.clear()
        adb.pairShouldSucceed = true
        adb.connectShouldSucceed = false
        assertFalse(controller.submitPairAndConnect("37123", "123456", AppLanguage.EN))
        assertTrue(WirelessPairingBridge.status.value.isError)
        assertFalse(WirelessPairingBridge.status.value.isConnected)

        adb.executedCommands.clear()
        adb.connectShouldSucceed = true
        assertTrue(controller.submitPairAndConnect("192.168.1.5:38000", "987654", AppLanguage.VI))
        assertEquals(listOf("PAIR:38000:987654@192.168.1.5", "CONNECT:auto"), adb.executedCommands)
        assertTrue(WirelessPairingBridge.status.value.isConnected)
        assertFalse(WirelessPairingBridge.status.value.isError)
    }

    @Test
    fun `PairingInputParser parseNotificationReply handles auto-detected port and manual port-code`() {
        val withPort = PairingInputParser.parseNotificationReply("123 456", discoveredPort = 38123, discoveredHost = "127.0.0.1")
        assertTrue(withPort is PairingParseResult.Valid)
        withPort as PairingParseResult.Valid
        assertEquals(38123, withPort.port)
        assertEquals("123456", withPort.code)
        assertEquals("127.0.0.1", withPort.host)

        val missingPort = PairingInputParser.parseNotificationReply("123456", discoveredPort = null)
        assertTrue(missingPort is PairingParseResult.Invalid)

        val manualBoth = PairingInputParser.parseNotificationReply("192.168.1.10:39999 654321", discoveredPort = null)
        assertTrue(manualBoth is PairingParseResult.Valid)
        manualBoth as PairingParseResult.Valid
        assertEquals(39999, manualBoth.port)
        assertEquals("654321", manualBoth.code)
        assertEquals("192.168.1.10", manualBoth.host)

        val colonPair = PairingInputParser.parseNotificationReply("37429:112233", discoveredPort = null)
        assertTrue(colonPair is PairingParseResult.Valid)
        assertEquals(37429, (colonPair as PairingParseResult.Valid).port)
    }

    @Test
    fun `PairingInputParser handles IPv6 bracketed endpoints, spaced codes, and rejects ambiguous IPv6`() {
        val ipv6WithSpaces = PairingInputParser.parseHostAndPort("[fe80::1] : 42000")
        assertEquals("fe80::1" to 42000, ipv6WithSpaces)

        val ipv4WithSpaces = PairingInputParser.parseHostAndPort("192.168.1.50 : 41234")
        assertEquals("192.168.1.50" to 41234, ipv4WithSpaces)

        assertEquals(null, PairingInputParser.parseHostAndPort("fe80::1:42000"))
        assertEquals(null, PairingInputParser.parseHostAndPort("fe80::1"))
        assertEquals(null, PairingInputParser.parseHostAndPort("[fe80::1]"))

        val portAndSpacedCode = PairingInputParser.parseNotificationReply("37123 123 456", discoveredPort = null)
        assertTrue(portAndSpacedCode is PairingParseResult.Valid)
        portAndSpacedCode as PairingParseResult.Valid
        assertEquals(37123, portAndSpacedCode.port)
        assertEquals("123456", portAndSpacedCode.code)

        val ipv6AndSpacedCode = PairingInputParser.parseNotificationReply("[fe80::1]:37123 654 321", discoveredPort = null)
        assertTrue(ipv6AndSpacedCode is PairingParseResult.Valid)
        ipv6AndSpacedCode as PairingParseResult.Valid
        assertEquals("fe80::1", ipv6AndSpacedCode.host)
        assertEquals(37123, ipv6AndSpacedCode.port)
        assertEquals("654321", ipv6AndSpacedCode.code)

        val ipv6ColonCode = PairingInputParser.parseNotificationReply("[fe80::1]:37429:112233", discoveredPort = null)
        assertTrue(ipv6ColonCode is PairingParseResult.Valid)
        ipv6ColonCode as PairingParseResult.Valid
        assertEquals("fe80::1", ipv6ColonCode.host)
        assertEquals(37429, ipv6ColonCode.port)
        assertEquals("112233", ipv6ColonCode.code)

        val spacedColonCode = PairingInputParser.parseNotificationReply("37429 : 112 233", discoveredPort = null)
        assertTrue(spacedColonCode is PairingParseResult.Valid)
        spacedColonCode as PairingParseResult.Valid
        assertEquals(37429, spacedColonCode.port)
        assertEquals("112233", spacedColonCode.code)
    }

    @Test
    fun `WirelessPairingController rejects concurrent double-tap submissions`() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        var pairCalls = 0
        val adb = object : FakeAdbShellGateway(isSessionConnected = false) {
            override suspend fun pairLocal(port: Int, pairingCode: String, host: String?): Result<Boolean> {
                pairCalls++
                started.complete(Unit)
                gate.await()
                return super.pairLocal(port, pairingCode, host)
            }
        }
        val controller = WirelessPairingController(adb, postPairConnectDelayMs = 0L)
        val first = async { controller.submitPairAndConnect("37123", "123456", AppLanguage.VI) }
        started.await()
        val second = controller.submitPairAndConnect("37123", "654321", AppLanguage.VI)
        assertFalse(second)
        assertTrue(WirelessPairingBridge.status.value.isBusy)
        gate.complete(Unit)
        assertTrue(first.await())
        assertEquals(1, pairCalls)
    }

    @Test
    fun `WirelessPairingController submitNotificationReply pairs with mDNS host and retries delayed adbd connect`() = runBlocking {
        var connectAttempts = 0
        val adb = object : FakeAdbShellGateway(isSessionConnected = false) {
            override suspend fun connectLocal(port: Int?, host: String?): Result<Boolean> {
                connectAttempts++
                return if (connectAttempts == 1) {
                    Result.failure(IllegalStateException("adbd still switching from pairing to connect"))
                } else {
                    super.connectLocal(port, host)
                }
            }
        }
        val controller = WirelessPairingController(adb, postPairConnectDelayMs = 0L)
        val ok = controller.submitNotificationReply(
            replyText = "445566",
            discoveredPort = 37429,
            discoveredHost = "192.168.1.88",
            language = AppLanguage.VI
        )
        assertTrue(ok)
        assertEquals(2, connectAttempts)
        assertTrue(adb.executedCommands.contains("PAIR:37429:445566@192.168.1.88"))
        assertTrue(WirelessPairingBridge.status.value.isConnected)
    }

    @Test
    fun `WirelessPairingNotificationService starts, accepts RemoteInput reply, and stops cleanly`() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val svcCtrl = Robolectric.buildService(
            WirelessPairingNotificationService::class.java,
            WirelessPairingNotificationService.startIntent(ctx, AppLanguage.VI)
        ).create().startCommand(0, 0)

        assertTrue(WirelessPairingBridge.status.value.isNotificationRunning)

        val replyIntent = Intent(ctx, WirelessPairingNotificationService::class.java).apply {
            action = WirelessPairingNotificationService.ACTION_REPLY_PAIRING
        }
        val bundle = Bundle().apply {
            putCharSequence(WirelessPairingNotificationService.KEY_PAIRING_REPLY, "123456")
        }
        RemoteInput.addResultsToIntent(
            arrayOf(RemoteInput.Builder(WirelessPairingNotificationService.KEY_PAIRING_REPLY).build()),
            replyIntent,
            bundle
        )
        svcCtrl.get().onStartCommand(replyIntent, 0, 1)

        assertTrue(WirelessPairingBridge.status.value.isError)

        svcCtrl.get().onStartCommand(WirelessPairingNotificationService.stopIntent(ctx), 0, 2)
        svcCtrl.destroy()
        assertFalse(WirelessPairingBridge.status.value.isNotificationRunning)
    }
}
