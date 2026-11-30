package vn.droidtune.adb.adb

import android.app.Application
import android.app.RemoteInput
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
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
import org.robolectric.shadows.ShadowSettings
import vn.droidtune.adb.testutil.FakeAdbShellGateway
import vn.droidtune.adb.ui.AppLanguage

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class FloatingPairingTest {

    @Before
    fun setUp() {
        FloatingPairingBridge.reset()
        ShadowSettings.setCanDrawOverlays(false)
    }

    @After
    fun tearDown() {
        FloatingPairingBridge.reset()
        ShadowSettings.setCanDrawOverlays(false)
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
    fun `FloatingPairingController handles invalid input, pair failure, connect failure, and full success`() = runBlocking {
        val adb = FakeAdbShellGateway(isSessionConnected = false)
        val controller = FloatingPairingController(adb)

        // Invalid input blocks before ADB call
        assertFalse(controller.submitPairAndConnect("0", "12", AppLanguage.VI))
        assertTrue(adb.executedCommands.isEmpty())
        assertTrue(FloatingPairingBridge.status.value.isError)

        // Pair failure
        adb.pairShouldSucceed = false
        assertFalse(controller.submitPairAndConnect("37123", "123456", AppLanguage.VI))
        assertEquals(listOf("PAIR:37123:123456"), adb.executedCommands)
        assertTrue(FloatingPairingBridge.status.value.isError)
        assertFalse(FloatingPairingBridge.status.value.isConnected)

        // Pair succeeds, connect fails
        adb.executedCommands.clear()
        adb.pairShouldSucceed = true
        adb.connectShouldSucceed = false
        assertFalse(controller.submitPairAndConnect("37123", "123456", AppLanguage.EN))
        assertTrue(FloatingPairingBridge.status.value.isError)
        assertFalse(FloatingPairingBridge.status.value.isConnected)

        // Pair + connect succeed (preserving pasted Wi-Fi IP host)
        adb.executedCommands.clear()
        adb.connectShouldSucceed = true
        assertTrue(controller.submitPairAndConnect("192.168.1.5:38000", "987654", AppLanguage.VI))
        assertEquals(listOf("PAIR:38000:987654@192.168.1.5", "CONNECT:auto"), adb.executedCommands)
        assertTrue(FloatingPairingBridge.status.value.isConnected)
        assertFalse(FloatingPairingBridge.status.value.isError)
    }

    @Test
    fun `FloatingPairingService rejects missing overlay permission safely without crashing`() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        ShadowSettings.setCanDrawOverlays(false)

        val controller = Robolectric.buildService(
            FloatingPairingService::class.java,
            FloatingPairingService.startIntent(ctx, AppLanguage.VI)
        ).create().startCommand(0, 0)

        assertFalse(FloatingPairingBridge.status.value.isRunning)
        assertTrue(FloatingPairingBridge.status.value.isError)
        controller.destroy()
    }

    @Test
    fun `FloatingPairingService attaches bubble, expands, collapses, and stops cleanly when overlay allowed`() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        ShadowSettings.setCanDrawOverlays(true)

        val serviceCtrl = Robolectric.buildService(
            FloatingPairingService::class.java,
            FloatingPairingService.startIntent(ctx, AppLanguage.VI, startExpanded = false)
        ).create().startCommand(0, 0)

        assertTrue(FloatingPairingBridge.status.value.isRunning)
        assertFalse(FloatingPairingBridge.status.value.isExpanded)

        // Inspect attached overlay root
        val service = serviceCtrl.get()
        val rootField = FloatingPairingService::class.java.getDeclaredField("rootFrame").apply { isAccessible = true }
        val root = rootField.get(service) as FrameLayout
        assertEquals(View.VISIBLE, root.getChildAt(0).visibility) // bubble
        assertEquals(View.GONE, root.getChildAt(1).visibility)    // panel

        // Expand floating input panel
        service.onStartCommand(
            android.content.Intent(ctx, FloatingPairingService::class.java).apply {
                action = FloatingPairingService.ACTION_EXPAND
            },
            0,
            1
        )
        assertTrue(FloatingPairingBridge.status.value.isExpanded)
        assertEquals(View.GONE, root.getChildAt(0).visibility)
        assertEquals(View.VISIBLE, root.getChildAt(1).visibility)

        // Collapse back to draggable bubble
        service.onStartCommand(
            android.content.Intent(ctx, FloatingPairingService::class.java).apply {
                action = FloatingPairingService.ACTION_COLLAPSE
            },
            0,
            2
        )
        assertFalse(FloatingPairingBridge.status.value.isExpanded)
        assertEquals(View.VISIBLE, root.getChildAt(0).visibility)
        assertEquals(View.GONE, root.getChildAt(1).visibility)

        // Stop cleanly
        service.onStartCommand(FloatingPairingService.stopIntent(ctx), 0, 3)
        serviceCtrl.destroy()
        assertFalse(FloatingPairingBridge.status.value.isRunning)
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
    fun `FloatingPairingController submitNotificationReply pairs with mDNS host and retries delayed adbd connect`() = runBlocking {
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
        val controller = FloatingPairingController(adb, postPairConnectDelayMs = 0L)
        val ok = controller.submitNotificationReply(
            replyText = "445566",
            discoveredPort = 37429,
            discoveredHost = "192.168.1.88",
            language = AppLanguage.VI
        )
        assertTrue(ok)
        assertEquals(2, connectAttempts)
        assertTrue(adb.executedCommands.contains("PAIR:37429:445566@192.168.1.88"))
        assertTrue(FloatingPairingBridge.status.value.isConnected)
    }

    @Test
    fun `WirelessPairingNotificationService starts, accepts RemoteInput reply, and stops cleanly`() {
        val ctx = ApplicationProvider.getApplicationContext<Application>()
        val svcCtrl = Robolectric.buildService(
            WirelessPairingNotificationService::class.java,
            WirelessPairingNotificationService.startIntent(ctx, AppLanguage.VI)
        ).create().startCommand(0, 0)

        assertTrue(FloatingPairingBridge.status.value.isNotificationRunning)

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

        // With no live mDNS port in Robolectric, reply safely produces actionable error without crash
        assertTrue(FloatingPairingBridge.status.value.isError)

        svcCtrl.get().onStartCommand(WirelessPairingNotificationService.stopIntent(ctx), 0, 2)
        svcCtrl.destroy()
        assertFalse(FloatingPairingBridge.status.value.isNotificationRunning)
    }
}
