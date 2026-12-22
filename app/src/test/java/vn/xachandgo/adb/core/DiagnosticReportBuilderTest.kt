package vn.xachandgo.adb.core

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
import vn.xachandgo.adb.testutil.TestFixtures
import vn.xachandgo.adb.ui.AppErrorInfo
import vn.xachandgo.adb.ui.ApplyPhase
import vn.xachandgo.adb.ui.FeatureId
import vn.xachandgo.adb.ui.FeatureStatus
import vn.xachandgo.adb.ui.LogEntry
import vn.xachandgo.adb.ui.LogSeverity
import vn.xachandgo.adb.ui.MainUiState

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

    @Test
    fun `sanitizeText redacts spaced codes, adb pair, local IPs, mDNS serials, respects word boundaries, and sanitizes title`() {
        val raw = buildString {
            append("code 123456 | code: 123 456 | passcode=654-321 | pin 998877 | ")
            append("adb pair 192.168.1.42:37123 456789 | ")
            append("connect 10.0.0.5:5555 or 127.0.0.1:5037 | ")
            append("mdns adb-R5CW12345AB-xyz._adb-tls-connect._tcp | ")
            append("barcode 123456")
        }
        val clean = DiagnosticReportBuilder.sanitizeText(raw)

        assertTrue("Expected 'code ***' in: $clean", clean.contains("code ***"))
        assertTrue("Expected 'code: ***' in: $clean", clean.contains("code: ***"))
        assertTrue("Expected 'passcode=***' in: $clean", clean.contains("passcode=***"))
        assertTrue("Expected 'pin ***' in: $clean", clean.contains("pin ***"))
        assertFalse(clean.contains("456789"))
        assertFalse(clean.contains("192.168.1.42"))
        assertFalse(clean.contains("10.0.0.5"))
        assertFalse(clean.contains("127.0.0.1"))
        assertFalse(clean.contains("R5CW12345AB"))
        assertTrue("Expected word-boundary to leave 'barcode 123456' untouched: $clean", clean.contains("barcode 123456"))

        val stateWithSecretTitle = MainUiState(
            device = TestFixtures.device(),
            activeError = AppErrorInfo(
                title = "Fail PAIR:37123:654321 at 192.168.1.9:40001",
                message = "mDNS adb-SERIAL99-abc._adb-tls-pairing._tcp",
                source = "WirelessADB"
            )
        )
        val report = DiagnosticReportBuilder.buildFullReport(stateWithSecretTitle)
        assertFalse(report.contains("654321"))
        assertFalse(report.contains("192.168.1.9"))
        assertFalse(report.contains("SERIAL99"))

        val encodedUrl = DiagnosticReportBuilder.buildGitHubIssueUrl(
            state = stateWithSecretTitle.copy(
                logEntries = (1..250).map { i ->
                    LogEntry("09:00:00", LogSeverity.ERROR, "Lỗi tiếng Việt dài dòng số $i với 192.168.1.9:5555 và code 123456")
                }
            ),
            userNote = "Không ghép nối được với 192.168.1.9:37123"
        )
        assertTrue("Expected GitHub URL <= 7500 chars, got ${encodedUrl.length}", encodedUrl.length <= 7500)
        assertFalse(encodedUrl.contains("654321"))
        assertFalse(encodedUrl.contains("192.168.1.9"))
    }
}
