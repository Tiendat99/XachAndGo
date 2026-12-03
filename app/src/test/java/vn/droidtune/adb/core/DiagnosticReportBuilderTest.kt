package vn.droidtune.adb.core

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.droidtune.adb.testutil.TestFixtures
import vn.droidtune.adb.ui.AppErrorInfo
import vn.droidtune.adb.ui.ApplyPhase
import vn.droidtune.adb.ui.FeatureId
import vn.droidtune.adb.ui.FeatureStatus
import vn.droidtune.adb.ui.LogEntry
import vn.droidtune.adb.ui.LogSeverity
import vn.droidtune.adb.ui.MainUiState

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class DiagnosticReportBuilderTest {

    @Test
    fun `sanitizeText masks 6-digit pairing codes`() {
        val raw = "PAIR:37123:654321 and mã ghép đôi: 123456 pairing=987654"
        val clean = DiagnosticReportBuilder.sanitizeText(raw)

        assertFalse(clean.contains("654321"))
        assertFalse(clean.contains("123456"))
        assertFalse(clean.contains("987654"))
        assertTrue(clean.contains("PAIR:37123:***"))
    }

    @Test
    fun `buildFullReport and buildGitHubIssueUrl include structured telemetry and target Tiendat99 repo`() {
        val state = MainUiState(
            device = TestFixtures.device(manufacturer = "Xiaomi", model = "23127PN0CC"),
            isAdbConnected = false,
            driver = TestFixtures.xiaomiCnDriver(),
            driverStatus = "Xiaomi / Redmi (HyperOS CN)",
            activeError = AppErrorInfo("Kết nối thất bại", "Timeout PAIR:40111:123456", "WirelessADB"),
            featureStatuses = mapOf(
                FeatureId.PRIVATE_DNS to FeatureStatus(ApplyPhase.APPLIED, "dns.adguard-dns.com", true),
                FeatureId.ANIMATION_SCALE to FeatureStatus(ApplyPhase.FAILED, "SecurityException", false)
            ),
            logEntries = listOf(
                LogEntry("08:00:01", LogSeverity.ERROR, "Timeout on PAIR:40111:123456")
            )
        )

        val fullReport = DiagnosticReportBuilder.buildFullReport(state, "Lỗi khi kết nối lại")
        assertTrue(fullReport.contains("23127PN0CC"))
        assertTrue(fullReport.contains("xiaomi_cn"))
        assertTrue(fullReport.contains("uninstalledU0="))
        assertTrue(fullReport.contains("PRIVATE_DNS: APPLIED"))
        assertTrue(fullReport.contains("ANIMATION_SCALE: FAILED"))
        assertFalse(fullReport.contains("123456"))

        val url = DiagnosticReportBuilder.buildGitHubIssueUrl(state, "Lỗi khi kết nối lại")
        val uri = Uri.parse(url)
        assertEquals("github.com", uri.host)
        assertEquals("/Tiendat99/XachAndGo/issues/new", uri.path)
        assertEquals("bug_report.yml", uri.getQueryParameter("template"))
        assertTrue(uri.getQueryParameter("title").orEmpty().startsWith("[Bug]:"))
        assertTrue(uri.getQueryParameter("driver").orEmpty().contains("xiaomi_cn"))
        assertFalse(uri.getQueryParameter("logs").orEmpty().contains("123456"))
    }

    @Test
    fun `buildGitHubIssueUrl clamps extremely long logs cleanly and writeReportFile persists file`() {
        val hugeLogs = (1..200).map { i ->
            LogEntry("08:00:0$i", LogSeverity.INFO, "Long log entry number $i with extra padding text abcdefghijklmnop")
        }
        val state = MainUiState(
            device = TestFixtures.device(),
            logEntries = hugeLogs
        )

        val url = DiagnosticReportBuilder.buildGitHubIssueUrl(state)
        val logsParam = Uri.parse(url).getQueryParameter("logs").orEmpty()
        assertTrue("Expected truncated logs param, length=${logsParam.length}", logsParam.length < 3000)

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val file = DiagnosticReportBuilder.writeReportFile(ctx, DiagnosticReportBuilder.buildFullReport(state))
        assertNotNull(file)
        assertTrue(file!!.exists())
        assertTrue(file.readText().contains("Diagnostic Report"))
    }
}
