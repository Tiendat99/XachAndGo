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

    @Test
    fun `sanitizeText redacts IPv6, public IPv4, and pairing-context codes while keeping versions and timestamps intact`() {
        val raw = buildString {
            append("App v3.0.0 at 2026-12-28 08:15:42 | ")
            append("pub=203.0.113.42:5555 dns=8.8.8.8 | ")
            append("v6=fe80::1ff:fe23:4567:890a%wlan0 | ")
            append("br=[2001:db8::1]:37123 | ")
            append("full=2001:0db8:0000:0000:0000:ff00:0042:8329 | ")
            append("mapped=::ffff:198.51.100.7 | ")
            append("Pairing failed: 456789 | ")
            append("Ghép đôi lỗi 654 321 | ")
            append("Ghép nối 112-233 | ")
            append("pairing port 37123 | ")
            append("MyClass::method | ")
            append("barcode 123456")
        }
        val clean = DiagnosticReportBuilder.sanitizeText(raw)

        assertTrue("Expected version v3.0.0 preserved: $clean", clean.contains("v3.0.0"))
        assertTrue("Expected timestamp 08:15:42 preserved: $clean", clean.contains("08:15:42"))
        assertTrue("Expected pairing port 37123 preserved: $clean", clean.contains("pairing port 37123"))
        assertTrue("Expected MyClass::method preserved: $clean", clean.contains("MyClass::method"))
        assertTrue("Expected barcode 123456 preserved: $clean", clean.contains("barcode 123456"))

        assertFalse("Public IPv4 leaked: $clean", clean.contains("203.0.113.42"))
        assertFalse("DNS IPv4 leaked: $clean", clean.contains("8.8.8.8"))
        assertFalse("Link-local IPv6 leaked: $clean", clean.contains("fe80::1ff"))
        assertFalse("Bracketed IPv6 leaked: $clean", clean.contains("2001:db8::1"))
        assertFalse("Full IPv6 leaked: $clean", clean.contains("ff00:0042:8329"))
        assertFalse("Mapped IPv6 leaked: $clean", clean.contains("198.51.100.7"))
        assertFalse("Pairing code leaked: $clean", clean.contains("456789"))
        assertFalse("Spaced VN pairing code leaked: $clean", clean.contains("654 321"))
        assertFalse("Dashed VN pairing code leaked: $clean", clean.contains("112-233"))
    }

    @Test
    fun `sanitizeText preserves 4-part version labels while still redacting public IPv4 and ip port`() {
        val raw = buildString {
            append("v1.2.3.4 | version 2.3.4.5 | version: 3.4.5.6 | build 4.5.6.7 | code 5.6.7.8 | ")
            append("ver=6.7.8.9 | mybuild 203.0.113.10 | host 198.51.100.20 | code 203.0.113.42:8080")
        }
        val clean = DiagnosticReportBuilder.sanitizeText(raw)

        listOf("v1.2.3.4", "version 2.3.4.5", "version: 3.4.5.6", "build 4.5.6.7", "code 5.6.7.8", "ver=6.7.8.9")
            .forEach { expected ->
                assertTrue("Expected version label '$expected' preserved in: $clean", clean.contains(expected))
            }
        assertFalse("IP after non-label word leaked: $clean", clean.contains("203.0.113.10"))
        assertFalse("Bare public IPv4 leaked: $clean", clean.contains("198.51.100.20"))
        assertFalse("Public IPv4:port leaked even after 'code': $clean", clean.contains("203.0.113.42"))
    }

    @Test
    fun `sanitizeText redacts sensitive banking, wallet, VNeID, and auth packages while keeping OEM packages and versions`() {
        val raw = buildString {
            append("Blocked com.VCB | vn.com.techcombank.bb.app | com.vnid | ")
            append("com.mservice.momotransfer | vnptpay.vnptmedia.vnpt.com.vnptpay | ")
            append("com.vnpay.EximBankOmni | com.google.android.apps.authenticator2 | ")
            append("OEM com.miui.analytics | com.facebook.system | v1.2.3.4 | ")
            append("subpkg com.vnid.helper | Failed on com.vnid.")
        }
        val clean = DiagnosticReportBuilder.sanitizeText(raw)

        listOf(
            "com.VCB",
            "vn.com.techcombank.bb.app",
            "com.mservice.momotransfer",
            "vnptpay.vnptmedia.vnpt.com.vnptpay",
            "com.vnpay.EximBankOmni",
            "com.google.android.apps.authenticator2"
        ).forEach { sensitive ->
            assertFalse("Sensitive package '$sensitive' leaked in: $clean", clean.contains(sensitive))
        }
        assertTrue("Expected <sensitive-app> marker in: $clean", clean.contains("<sensitive-app>"))
        assertTrue("Expected trailing sentence period preserved after redaction in: $clean", clean.contains("Failed on <sensitive-app>."))
        assertTrue("Expected sub-package com.vnid.helper preserved in: $clean", clean.contains("com.vnid.helper"))
        assertTrue("Expected OEM package preserved in: $clean", clean.contains("com.miui.analytics"))
        assertTrue("Expected universal bloat preserved in: $clean", clean.contains("com.facebook.system"))
        assertTrue("Expected version label preserved in: $clean", clean.contains("v1.2.3.4"))
    }
}
