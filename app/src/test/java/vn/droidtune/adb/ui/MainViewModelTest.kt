package vn.droidtune.adb.ui

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import vn.droidtune.adb.adb.ShellResult
import vn.droidtune.adb.core.DriverLoadResult
import vn.droidtune.adb.core.SnapshotManager
import vn.droidtune.adb.testutil.FakeAdbShellGateway
import vn.droidtune.adb.testutil.FakeDriverRepository
import vn.droidtune.adb.testutil.TestFixtures
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MainViewModelTest {

    private lateinit var app: Application
    private lateinit var adb: FakeAdbShellGateway
    private lateinit var snapshots: SnapshotManager

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        File(app.filesDir, "rollback_snapshots.json").delete()
        adb = FakeAdbShellGateway(isSessionConnected = false)
        snapshots = SnapshotManager(app)
    }

    private fun awaitCondition(timeoutMs: Long = 2000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(10)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Condition timed out", predicate())
    }

    @Test
    fun `pre-2020 device locks driver load and logs SafetyGate reason`() {
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(sdkInt = 30, firstApiLevel = 28),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.logs.isNotEmpty() }

        assertNull(vm.uiState.value.driver)
        assertTrue(vm.uiState.value.driverStatus.contains("2020"))
    }

    @Test
    fun `pair, connect, debloat, freeze, and rollback update UI state and package lists`() {
        val disabled = mutableSetOf<String>()
        adb.handler = { cmd ->
            when {
                cmd == "pm list packages" -> ShellResult(0, "package:com.miui.analytics\npackage:com.xiaomi.joyose")
                cmd == "pm list packages -e" -> {
                    val active = listOf("com.miui.analytics", "com.xiaomi.joyose").filter { it !in disabled }
                    ShellResult(0, active.joinToString("\n") { "package:$it" })
                }
                cmd == "pm list packages -d" -> ShellResult(0, disabled.joinToString("\n") { "package:$it" })
                cmd.startsWith("pm disable-user --user 0 ") -> {
                    disabled += cmd.removePrefix("pm disable-user --user 0 ").trim()
                    ShellResult(0, "Package disabled")
                }
                cmd.startsWith("pm enable ") -> {
                    disabled -= cmd.removePrefix("pm enable ").trim()
                    ShellResult(0, "Package enabled")
                }
                else -> ShellResult(0, "")
            }
        }

        val driver = TestFixtures.xiaomiCnDriver()
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(driver)),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }
        assertNotNull(vm.uiState.value.driver)

        vm.pairWirelessAdb("bad", "123")
        awaitCondition { vm.uiState.value.logs.firstOrNull()?.contains("Port") == true }
        assertFalse(vm.uiState.value.isAdbConnected)

        vm.pairWirelessAdb("37123", "123456")
        awaitCondition { vm.uiState.value.isAdbConnected }
        assertEquals(setOf("com.miui.analytics", "com.xiaomi.joyose"), vm.uiState.value.enabledPackages)

        val recommended = driver.bloatware.first { it.pkg == "com.miui.analytics" }
        vm.debloatItem(recommended)
        awaitCondition { "com.miui.analytics" in vm.uiState.value.disabledPackages }
        assertFalse("com.miui.analytics" in vm.uiState.value.enabledPackages)

        val joyose = driver.bloatware.first { it.pkg == "com.xiaomi.joyose" }
        vm.freezeItem(joyose)
        awaitCondition { "com.xiaomi.joyose" in vm.uiState.value.frozenPackages }

        val disableSnap = vm.uiState.value.snapshots.first { it.target == "com.miui.analytics" }
        vm.rollback(disableSnap)
        awaitCondition { "com.miui.analytics" !in vm.uiState.value.disabledPackages }
        assertTrue("com.miui.analytics" in vm.uiState.value.enabledPackages)
    }

    @Test
    fun `hideAdbForBanking updates isAdbConnected to false`() {
        adb.isSessionConnected = true
        val vm = MainViewModel(
            application = app,
            adb = adb,
            driverLoader = FakeDriverRepository(DriverLoadResult.Success(TestFixtures.xiaomiCnDriver())),
            snapshotManager = snapshots,
            initialDevice = TestFixtures.device(),
            autoLoadDriver = true
        )
        awaitCondition { vm.uiState.value.driver != null }
        assertTrue(vm.uiState.value.isAdbConnected)

        vm.hideAdbForBanking()
        awaitCondition { !vm.uiState.value.isAdbConnected }
        assertFalse(vm.uiState.value.isAdbConnected)
    }
}
