package vn.xachandgo.adb.adb

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LocalAdbProtocolAndStreamTest {

    @get:Rule
    val testTimeout: Timeout = Timeout.seconds(30)

    private lateinit var app: Application

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        File(app.filesDir, "adb_private.pk8").delete()
        File(app.filesDir, "adb_cert.der").delete()
        app.getSharedPreferences("test_adb_prefs", 0).edit().clear().commit()
    }

    @After
    fun tearDown() {
        app.getSharedPreferences("test_adb_prefs", 0).edit().clear().commit()
    }

    // -------------------------------------------------------------------------
    // 1. PersistentAdbShellSession unit tests (PTY echo, UTF-8, "Stream closed.")
    // -------------------------------------------------------------------------

    @Test
    fun `PersistentAdbShellSession runs 25 sequential commands over a single persistent stream`() = runBlocking {
        val streamsOpened = AtomicInteger(0)
        val session = PersistentAdbShellSession {
            streamsOpened.incrementAndGet()
            FakePtyShellStream(echoInput = true, crlf = true) { cmd ->
                when {
                    cmd.startsWith("settings get ") -> 0 to "hostname\n"
                    cmd.startsWith("settings put ") -> 0 to ""
                    cmd == "false" -> 1 to "failed_cmd\n"
                    else -> 0 to "ok:$cmd\n"
                }
            }
        }

        for (i in 1..25) {
            val res = if (i % 5 == 0) {
                session.exec("false")
            } else if (i % 2 == 0) {
                session.exec("settings put global test_key_$i 1")
            } else {
                session.exec("settings get global private_dns_mode")
            }
            if (i % 5 == 0) {
                assertFalse(res.isSuccess)
                assertEquals(1, res.exitCode)
                assertEquals("failed_cmd", res.output)
            } else if (i % 2 == 0) {
                assertTrue(res.isSuccess)
                assertEquals("", res.output)
            } else {
                assertTrue(res.isSuccess)
                assertEquals("hostname", res.output)
            }
        }

        assertEquals(1, streamsOpened.get())
        assertTrue(session.hasActiveStream)
        session.close()
    }

    @Test
    fun `PersistentAdbShellSession strips PTY echo, CRLF, and preserves split multi-byte UTF-8`() = runBlocking {
        val stream = FakePtyShellStream(
            echoInput = true,
            crlf = true,
            chunkMaxBytes = 3 // Forces multi-byte Vietnamese UTF-8 characters to split across read() chunks
        ) {
            0 to "Tiếng Việt mượt mà\nDòng hai"
        }
        val session = PersistentAdbShellSession { stream }
        val res = session.exec("echo vn")

        assertTrue(res.isSuccess)
        assertEquals("Tiếng Việt mượt mà\nDòng hai", res.output)
        assertFalse(res.output.contains("\r"))
        assertFalse(res.output.contains("__XG_"))

        val longCmd = "echo " + "a".repeat(220)
        val longRes = session.exec(longCmd)
        assertTrue(longRes.isSuccess)
        assertFalse(longRes.output.contains("__XG_"))
    }

    @Test
    fun `PersistentAdbShellSession succeeds when Stream closed IOException fires after sentinel arrived`() = runBlocking {
        val stream = object : AdbShellStream {
            private val pipedIn = PipedInputStream(4096)
            private val pipedOut = PipedOutputStream(pipedIn)
            private var closed = false
            private var initDone = false
            private val outBuf = ByteArrayOutputStream()

            override val isClosed: Boolean get() = closed

            override val inputStream: InputStream = object : InputStream() {
                override fun read(): Int {
                    val b = ByteArray(1)
                    val n = read(b, 0, 1)
                    return if (n == -1) -1 else b[0].toInt() and 0xFF
                }

                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (closed && pipedIn.available() == 0) {
                        throw IOException("Stream closed.")
                    }
                    val n = pipedIn.read(b, off, len)
                    if (n == -1) throw IOException("Stream closed.")
                    return n
                }
            }

            override val outputStream: OutputStream = object : OutputStream() {
                override fun write(b: Int) {
                    outBuf.write(b)
                    if (b == '\n'.code) {
                        val line = outBuf.toString(StandardCharsets.UTF_8.name())
                        outBuf.reset()
                        handleLine(line)
                    }
                }
            }

            private fun handleLine(line: String) {
                if (!initDone) {
                    val nonce = Regex("'([a-f0-9]+)'").find(line)?.groupValues?.get(1) ?: return
                    initDone = true
                    pipedOut.write("__XG_INIT_${nonce}__\n".toByteArray(StandardCharsets.UTF_8))
                    pipedOut.flush()
                } else {
                    val nonce = Regex("'([a-f0-9]+)' \"\\$\\?\"").find(line)?.groupValues?.get(1) ?: return
                    // Write result + sentinel (no trailing newline!) then immediately mark closed to simulate AdbStream race!
                    pipedOut.write("dns.adguard-dns.com\n__XG_${nonce}_0__".toByteArray(StandardCharsets.UTF_8))
                    pipedOut.flush()
                    closed = true
                    pipedOut.close()
                }
            }

            override fun close() {
                closed = true
                runCatching { pipedOut.close() }
                runCatching { pipedIn.close() }
            }
        }

        val session = PersistentAdbShellSession { stream }
        val res = session.exec("settings get global private_dns_specifier")
        assertTrue(res.isSuccess)
        assertEquals("dns.adguard-dns.com", res.output)
        assertFalse(session.hasActiveStream)
    }

    // -------------------------------------------------------------------------
    // 2. Real LocalAdbManager + real libadb-android 3.1.1 wire protocol daemon
    // -------------------------------------------------------------------------

    @Test
    fun `LocalAdbManager executes 20 commands over 1 persistent stream without hitting 8-stream adbd exhaustion`() = runBlocking {
        val daemon = LoopbackAdbDaemonServer(rejectAfterOpens = 8) { cmd ->
            when {
                cmd == "pm list packages" -> 0 to "package:com.google.android.gms\npackage:com.zing.zalo\n"
                cmd == "pm list packages -e" -> 0 to "package:com.google.android.gms\n"
                cmd == "pm list packages -d" -> 0 to "package:com.miui.analytics\n"
                cmd.startsWith("settings get global private_dns_mode") -> 0 to "hostname\n"
                cmd.startsWith("settings get global private_dns_specifier") -> 0 to "dns.adguard-dns.com\n"
                cmd.startsWith("settings put ") -> 0 to ""
                cmd == "exit_err" -> 2 to "Permission denied\n"
                else -> 0 to "ok\n"
            }
        }
        daemon.start()
        try {
            val mgr = LocalAdbManager(app, prefsName = "test_adb_prefs")
            val connected = mgr.connectLocal(daemon.port, "127.0.0.1")
            assertTrue("Expected connectLocal to succeed: ${connected.exceptionOrNull()}", connected.isSuccess && connected.getOrThrow())
            assertTrue(mgr.isSessionConnected)

            for (i in 1..20) {
                val res = when (i) {
                    1 -> mgr.exec("pm list packages")
                    2 -> mgr.exec("pm list packages -e")
                    3 -> mgr.exec("pm list packages -d")
                    10 -> mgr.exec("exit_err")
                    else -> mgr.exec("settings get global private_dns_mode")
                }
                if (i == 10) {
                    assertFalse(res.isSuccess)
                    assertEquals(2, res.exitCode)
                } else {
                    assertTrue("Command #$i failed: ${res.error}", res.isSuccess)
                }
            }

            // CRITICAL: Only ONE `shell:` stream was opened for all 20 commands (avoiding adbd's 8-stream limit!)
            assertEquals(1, daemon.openedStreamsCount.get())
            mgr.disconnectSession()
        } finally {
            daemon.stop()
        }
    }

    @Test
    fun `LocalAdbManager recovers transparently when daemon closes stream mid-session (Stream closed bug)`() = runBlocking {
        val daemon = LoopbackAdbDaemonServer { cmd ->
            0 to "val:$cmd\n"
        }
        daemon.start()
        try {
            val mgr = LocalAdbManager(app, prefsName = "test_adb_prefs")
            assertTrue(mgr.connectLocal(daemon.port, "127.0.0.1").isSuccess)

            val r1 = mgr.exec("settings get global private_dns_mode")
            assertTrue(r1.isSuccess)
            assertEquals("val:settings get global private_dns_mode", r1.output)

            // Daemon abruptly sends A_CLSE on active shell stream -> libadb marks AdbStream closed ("Stream closed.")
            daemon.forceCloseActiveStreams()
            awaitCondition { !mgr.persistentShell.hasActiveStream }

            // Next read-only command transparently recovers on a fresh shell stream!
            val r2 = mgr.exec("settings get global private_dns_specifier")
            assertTrue("Expected transparent recovery after Stream closed, got: ${r2.error}", r2.isSuccess)
            assertEquals("val:settings get global private_dns_specifier", r2.output)
            assertEquals(2, daemon.openedStreamsCount.get())

            mgr.disconnectSession()
        } finally {
            daemon.stop()
        }
    }

    @Test
    fun `LocalAdbManager survives 25 rapid stream force-closes without lost-wakeup deadlock`() = runBlocking {
        val daemon = LoopbackAdbDaemonServer { cmd ->
            0 to "ok:$cmd\n"
        }
        daemon.start()
        try {
            val mgr = LocalAdbManager(app, prefsName = "test_adb_prefs")
            assertTrue(mgr.connectLocal(daemon.port, "127.0.0.1").isSuccess)

            repeat(25) { idx ->
                val res = mgr.exec("settings get global test_key_$idx")
                assertTrue("Command $idx failed: ${res.error}", res.isSuccess)
                assertEquals("ok:settings get global test_key_$idx", res.output)
                if (idx < 24) {
                    daemon.forceCloseActiveStreams()
                    awaitCondition { !mgr.persistentShell.hasActiveStream }
                }
            }

            assertEquals(25, daemon.openedStreamsCount.get())
            mgr.disconnectSession()
        } finally {
            daemon.stop()
        }
    }

    @Test
    fun `LocalAdbManager auto-reconnects when TCP socket drops and honors intentional disconnect`() = runBlocking {
        val daemon = LoopbackAdbDaemonServer { cmd ->
            if (cmd.contains("adb_enabled 0")) 0 to "" else 0 to "alive:$cmd\n"
        }
        daemon.start()
        try {
            val mgr = LocalAdbManager(app, prefsName = "test_adb_prefs")
            assertTrue(mgr.connectLocal(daemon.port, "127.0.0.1").isSuccess)
            assertTrue(mgr.exec("settings get global adb_enabled").isSuccess)

            // Simulate adbd dropping the entire TCP connection
            daemon.dropCurrentClientSockets()
            awaitCondition { !mgr.isSessionConnected }
            assertFalse(mgr.isSessionConnected)

            // Next command silently reconnects to saved endpoint!
            val afterDrop = mgr.exec("settings get global adb_enabled")
            assertTrue("Expected auto-reconnect after socket drop: ${afterDrop.error}", afterDrop.isSuccess)
            assertTrue(mgr.isSessionConnected)

            // Intentional disconnect (e.g. hideAdbForBanking) must NOT auto-reconnect
            mgr.disconnectSession()
            assertFalse(mgr.isSessionConnected)
            val blockedAfterDisconnect = mgr.exec("settings get global adb_enabled")
            assertFalse(blockedAfterDisconnect.isSuccess)
            assertFalse(mgr.isSessionConnected)

            // Explicit connectLocal re-enables session cleanly
            assertTrue(mgr.connectLocal(daemon.port, "127.0.0.1").isSuccess)
            assertTrue(mgr.isSessionConnected)
            mgr.disconnectSession()
        } finally {
            daemon.stop()
        }
    }

    @Test
    fun `LocalAdbManager connectLocal succeeds even if called repeatedly on alive or stale session`() = runBlocking {
        val daemon = LoopbackAdbDaemonServer { 0 to "ok\n" }
        daemon.start()
        try {
            val mgr = LocalAdbManager(app, prefsName = "test_adb_prefs")
            assertTrue(mgr.connectLocal(daemon.port, "127.0.0.1").getOrDefault(false))

            // Second connectLocal while alive MUST return true (fixes AbsAdbConnectionManager.connect() returning false!)
            val second = mgr.connectLocal(daemon.port, "127.0.0.1")
            assertTrue("Expected second connectLocal while alive to return true", second.getOrDefault(false))

            mgr.disconnectSession()
        } finally {
            daemon.stop()
        }
    }

    @Test
    fun `LocalAdbManager maps connection refused cleanly to AdbFailureException`() = runBlocking {
        val unusedPort = ServerSocket(0).use { it.localPort }
        val mgr = LocalAdbManager(app, prefsName = "test_adb_prefs")
        val res = mgr.connectLocal(unusedPort, "127.0.0.1")
        assertTrue(res.isFailure)
        val err = res.exceptionOrNull() as? AdbFailureException
        assertEquals(AdbErrorKind.CONNECTION_REFUSED, err?.kind)
    }

    @Test
    fun `LocalAdbManager isIdempotentReadCommand rejects shell chaining and metacharacters`() {
        assertTrue(LocalAdbManager.isIdempotentReadCommand("pm list packages"))
        assertTrue(LocalAdbManager.isIdempotentReadCommand("settings get global adb_enabled"))
        assertTrue(LocalAdbManager.isIdempotentReadCommand("dumpsys deviceidle whitelist"))
        assertTrue(LocalAdbManager.isIdempotentReadCommand("echo __XG_PING__"))
        assertTrue(LocalAdbManager.isIdempotentReadCommand("getprop ro.product.model"))

        assertFalse(LocalAdbManager.isIdempotentReadCommand("pm list packages; pm uninstall com.x"))
        assertFalse(LocalAdbManager.isIdempotentReadCommand("echo ok && rm -rf /tmp/x"))
        assertFalse(LocalAdbManager.isIdempotentReadCommand("getprop ro.build.type | sh"))
        assertFalse(LocalAdbManager.isIdempotentReadCommand("echo hi\nsettings put global a 1"))
        assertFalse(LocalAdbManager.isIdempotentReadCommand("echo hi\rsettings put global a 1"))
        assertFalse(LocalAdbManager.isIdempotentReadCommand("echo `id`"))
        assertFalse(LocalAdbManager.isIdempotentReadCommand("echo $(id)"))
        assertFalse(LocalAdbManager.isIdempotentReadCommand("echo ok > /sdcard/x"))
        assertFalse(LocalAdbManager.isIdempotentReadCommand("dumpsys deviceidle whitelist +com.x"))
        assertFalse(LocalAdbManager.isIdempotentReadCommand("settings put global adb_enabled 0"))
    }

    @Test
    fun `LocalAdbManager isStandaloneAdbDisableCommand only matches standalone write commands`() {
        assertTrue(LocalAdbManager.isStandaloneAdbDisableCommand("settings put global adb_enabled 0"))
        assertTrue(LocalAdbManager.isStandaloneAdbDisableCommand("  settings put global adb_wifi_enabled 0  "))

        assertFalse(LocalAdbManager.isStandaloneAdbDisableCommand("echo settings put global adb_enabled 0"))
        assertFalse(LocalAdbManager.isStandaloneAdbDisableCommand("settings put global foo 1 && settings put global adb_enabled 0"))
        assertFalse(LocalAdbManager.isStandaloneAdbDisableCommand("settings get global adb_enabled"))
        assertFalse(LocalAdbManager.isStandaloneAdbDisableCommand("settings put global adb_enabled 0; echo done"))
    }

    @Test
    fun `LocalAdbManager clears hasPairedPreviously when generating fresh credentials`() {
        val prefs = app.getSharedPreferences("test_adb_prefs", 0)
        prefs.edit().putBoolean("has_paired_once", true).commit()
        File(app.filesDir, "adb_private.pk8").delete()
        File(app.filesDir, "adb_cert.der").delete()

        val mgr = LocalAdbManager(app, prefsName = "test_adb_prefs")
        assertTrue(mgr.hasPairedPreviously) // Lazy: init did not generate keys on caller thread
        mgr.ensureCredentialsLoaded()
        assertFalse(mgr.hasPairedPreviously)
        assertTrue(File(app.filesDir, "adb_private.pk8").exists())
        assertTrue(File(app.filesDir, "adb_cert.der").exists())
    }

    @Test
    fun `PersistentAdbShellSession aborts hanging read on timeout and recovers mutex`() = runBlocking {
        val streamIndex = AtomicInteger(0)
        val onTimeoutCalled = AtomicBoolean(false)
        val session = PersistentAdbShellSession {
            if (streamIndex.incrementAndGet() == 1) {
                // First stream hangs forever on command output until closed by abort timer.
                object : AdbShellStream {
                    private val pipedIn = PipedInputStream(4096)
                    private val pipedOut = PipedOutputStream(pipedIn)
                    private val outBuf = ByteArrayOutputStream()
                    @Volatile private var closed = false
                    private var initDone = false

                    override val isClosed: Boolean get() = closed
                    override val inputStream: InputStream = pipedIn
                    override val outputStream: OutputStream = object : OutputStream() {
                        override fun write(b: Int) {
                            if (closed) throw IOException("Stream closed")
                            outBuf.write(b)
                            if (b == '\n'.code) {
                                val line = outBuf.toString(StandardCharsets.UTF_8.name())
                                outBuf.reset()
                                if (!initDone) {
                                    initDone = true
                                    val nonce = Regex("'([a-f0-9]+)'").find(line)?.groupValues?.get(1) ?: return
                                    pipedOut.write("__XG_INIT_${nonce}__\n".toByteArray(StandardCharsets.UTF_8))
                                    pipedOut.flush()
                                }
                                // Intentionally never respond to commands -> triggers abort timeout!
                            }
                        }
                    }

                    override fun close() {
                        closed = true
                        runCatching { pipedOut.close() }
                        runCatching { pipedIn.close() }
                    }
                }
            } else {
                FakePtyShellStream(echoInput = false, crlf = false) { 0 to "recovered\n" }
            }
        }

        val timedOut = try {
            session.exec(
                command = "echo hang",
                timeoutMs = 150L,
                onTimeout = { onTimeoutCalled.set(true) }
            )
            false
        } catch (_: SocketTimeoutException) {
            true
        }
        assertTrue("Expected SocketTimeoutException", timedOut)
        awaitCondition(timeoutMs = 1000L) { onTimeoutCalled.get() }
        assertFalse(session.hasActiveStream)

        // Mutex must be released and subsequent command must succeed on a fresh stream.
        val recovered = session.exec("echo ok", timeoutMs = 1000L)
        assertTrue(recovered.isSuccess)
        assertEquals("recovered", recovered.output)
        session.close()
    }

    @Test
    fun `PersistentAdbShellSession caps runaway output while preserving exit code`() = runBlocking {
        val session = PersistentAdbShellSession(maxOutputBytes = 512) {
            FakePtyShellStream(echoInput = false, crlf = false) {
                val big = buildString {
                    repeat(100) { append("line_${it}_" + "x".repeat(40) + "\n") }
                }
                7 to big
            }
        }

        val res = session.exec("spam")
        assertEquals(7, res.exitCode)
        assertTrue("Expected truncation marker, got length=${res.output.length}", res.output.contains("[...truncated]"))
        assertTrue("Expected output capped near 512B, got ${res.output.length}", res.output.length <= 560)
        session.close()
    }

    @Test
    fun `PersistentAdbShellSession reuses daemon abort executor threads across timeouts`() = runBlocking {
        val abortThreads = CopyOnWriteArrayList<String>()
        val allDaemon = AtomicBoolean(true)
        val session = PersistentAdbShellSession {
            object : AdbShellStream {
                private val pipedIn = PipedInputStream(4096)
                private val pipedOut = PipedOutputStream(pipedIn)
                private val outBuf = ByteArrayOutputStream()
                @Volatile private var closed = false
                private var initDone = false

                override val isClosed: Boolean get() = closed
                override val inputStream: InputStream = pipedIn
                override val outputStream: OutputStream = object : OutputStream() {
                    override fun write(b: Int) {
                        if (closed) throw IOException("Stream closed")
                        outBuf.write(b)
                        if (b == '\n'.code) {
                            val line = outBuf.toString(StandardCharsets.UTF_8.name())
                            outBuf.reset()
                            if (!initDone) {
                                initDone = true
                                val nonce = Regex("'([a-f0-9]+)'").find(line)?.groupValues?.get(1) ?: return
                                pipedOut.write("__XG_INIT_${nonce}__\n".toByteArray(StandardCharsets.UTF_8))
                                pipedOut.flush()
                            }
                        }
                    }
                }

                override fun close() {
                    closed = true
                    runCatching { pipedOut.close() }
                    runCatching { pipedIn.close() }
                }
            }
        }

        repeat(6) { idx ->
            val timedOut = try {
                session.exec(
                    command = "echo hang_$idx",
                    timeoutMs = 80L,
                    onTimeout = {
                        val t = Thread.currentThread()
                        if (!t.isDaemon) allDaemon.set(false)
                        abortThreads += t.name
                    }
                )
                false
            } catch (_: SocketTimeoutException) {
                true
            }
            assertTrue("Expected timeout on iteration $idx", timedOut)
            awaitCondition(timeoutMs = 1000L) { abortThreads.size == idx + 1 }
        }

        assertTrue("All abort executor threads must be daemon threads", allDaemon.get())
        assertTrue(
            "Expected xg-adb-abort-* thread naming, got: $abortThreads",
            abortThreads.all { it.startsWith("xg-adb-abort-") }
        )
        assertTrue(
            "Expected executor thread reuse (<= 4 distinct threads), got: ${abortThreads.toSet()}",
            abortThreads.toSet().size <= 4
        )
        session.close()
    }

    private fun awaitCondition(timeoutMs: Long = 5000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            Thread.sleep(15)
        }
        assertTrue("Condition timed out after ${timeoutMs}ms", predicate())
    }

    // -------------------------------------------------------------------------
    // Helpers: Fake PTY Stream & Real Wire-Protocol Loopback ADB Daemon Server
    // -------------------------------------------------------------------------

    private class FakePtyShellStream(
        private val echoInput: Boolean = true,
        private val crlf: Boolean = true,
        private val chunkMaxBytes: Int = 64,
        private val commandHandler: (String) -> Pair<Int, String>
    ) : AdbShellStream {
        private val pipedIn = PipedInputStream(16_384)
        private val pipedOut = PipedOutputStream(pipedIn)
        private val lineBuffer = ByteArrayOutputStream()
        @Volatile
        private var closed = false

        override val isClosed: Boolean get() = closed

        override val inputStream: InputStream = pipedIn

        override val outputStream: OutputStream = object : OutputStream() {
            override fun write(b: Int) {
                if (closed) throw IOException("Stream closed")
                lineBuffer.write(b)
                if (b == '\n'.code) {
                    val line = lineBuffer.toString(StandardCharsets.UTF_8.name()).trimEnd('\r', '\n')
                    lineBuffer.reset()
                    processShellLine(line)
                }
            }
        }

        private fun processShellLine(line: String) {
            if (echoInput) {
                emitBytes("$line\n")
            }
            if (line.contains("__XG_INIT_%s__")) {
                val nonce = Regex("'([a-f0-9]+)'").find(line)?.groupValues?.get(1) ?: "init"
                emitBytes("\n__XG_INIT_${nonce}__\n")
                return
            }
            val shMatch = Regex("^sh -c ('(?:[^']|'\"'\"')*') 2>&1; printf '\\\\n__XG_%s_%d__' '([a-f0-9]+)' \"\\$\\?\"; printf '\\\\n'$")
                .matchEntire(line)
            if (shMatch != null) {
                val quoted = shMatch.groupValues[1]
                val unquoted = quoted.removePrefix("'").removeSuffix("'").replace("'\"'\"'", "'")
                val nonce = shMatch.groupValues[2]
                val (code, out) = commandHandler(unquoted)
                emitBytes("$out\n__XG_${nonce}_${code}__\n")
            }
        }

        private fun emitBytes(text: String) {
            val normalized = if (crlf) text.replace("\n", "\r\n") else text
            val bytes = normalized.toByteArray(StandardCharsets.UTF_8)
            var idx = 0
            while (idx < bytes.size) {
                val len = minOf(chunkMaxBytes, bytes.size - idx)
                pipedOut.write(bytes, idx, len)
                pipedOut.flush()
                idx += len
            }
        }

        override fun close() {
            closed = true
            runCatching { pipedOut.close() }
            runCatching { pipedIn.close() }
        }
    }

    /**
     * Minimal wire-protocol ADB daemon on 127.0.0.1 supporting CNXN, AUTH, OPEN("shell:"), WRTE, OKAY, CLSE.
     */
    private class LoopbackAdbDaemonServer(
        private val rejectAfterOpens: Int = Int.MAX_VALUE,
        private val commandHandler: (String) -> Pair<Int, String>
    ) {
        private val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val port: Int get() = server.localPort
        val openedStreamsCount = AtomicInteger(0)

        private val running = AtomicBoolean(true)
        private val clientSockets = CopyOnWriteArrayList<Socket>()
        private val activeStreams = CopyOnWriteArrayList<StreamHandle>()
        private var acceptThread: Thread? = null

        private data class StreamHandle(
            val remoteId: Int,
            val localId: Int,
            val out: OutputStream,
            val outLock: Any,
            val lineBuf: ByteArrayOutputStream = ByteArrayOutputStream()
        )

        fun start() {
            acceptThread = thread(isDaemon = true) {
                while (running.get()) {
                    val sock = runCatching { server.accept() }.getOrNull() ?: break
                    clientSockets += sock
                    thread(isDaemon = true) { handleClient(sock) }
                }
            }
        }

        fun forceCloseActiveStreams() {
            for (s in activeStreams.toList()) {
                synchronized(s.outLock) {
                    runCatching {
                        s.out.write(buildPacket(A_CLSE, s.remoteId, s.localId, null))
                        s.out.flush()
                    }
                }
                activeStreams.remove(s)
            }
        }

        fun dropCurrentClientSockets() {
            for (s in clientSockets.toList()) {
                runCatching { s.close() }
                clientSockets.remove(s)
            }
            activeStreams.clear()
        }

        fun stop() {
            running.set(false)
            dropCurrentClientSockets()
            runCatching { server.close() }
            acceptThread?.interrupt()
        }

        private fun handleClient(socket: Socket) {
            val input = DataInputStream(socket.getInputStream())
            val out = socket.getOutputStream()
            val outLock = Any()
            var nextRemoteId = 100
            var authed = false

            try {
                while (running.get() && !socket.isClosed) {
                    val hdrBytes = ByteArray(24)
                    input.readFully(hdrBytes)
                    val hdr = ByteBuffer.wrap(hdrBytes).order(ByteOrder.LITTLE_ENDIAN)
                    val cmd = hdr.int
                    val arg0 = hdr.int
                    val arg1 = hdr.int
                    val len = hdr.int
                    /* dataCheck */ hdr.int
                    /* magic */ hdr.int
                    val payload = ByteArray(len)
                    if (len > 0) input.readFully(payload)

                    when (cmd) {
                        A_CNXN -> {
                            synchronized(outLock) {
                                out.write(buildPacket(A_AUTH, ADB_AUTH_TOKEN, 0, ByteArray(20) { 7 }))
                                out.flush()
                            }
                        }
                        A_AUTH -> {
                            if (!authed) {
                                authed = true
                                synchronized(outLock) {
                                    out.write(
                                        buildPacket(
                                            A_CNXN,
                                            0x01000001,
                                            1048576,
                                            "device::\u0000".toByteArray(StandardCharsets.UTF_8)
                                        )
                                    )
                                    out.flush()
                                }
                            }
                        }
                        A_OPEN -> {
                            val openIdx = openedStreamsCount.incrementAndGet()
                            if (openIdx > rejectAfterOpens) {
                                synchronized(outLock) {
                                    out.write(buildPacket(A_CLSE, 0, arg0, null))
                                    out.flush()
                                }
                            } else {
                                val remoteId = nextRemoteId++
                                val handle = StreamHandle(remoteId = remoteId, localId = arg0, out = out, outLock = outLock)
                                activeStreams += handle
                                synchronized(outLock) {
                                    out.write(buildPacket(A_OKAY, remoteId, arg0, null))
                                    out.flush()
                                }
                            }
                        }
                        A_WRTE -> {
                            val handle = activeStreams.firstOrNull { it.localId == arg0 && it.remoteId == arg1 }
                            if (handle != null) {
                                // Acknowledge write so AdbStream.write() unblocks mWriteReady
                                synchronized(outLock) {
                                    out.write(buildPacket(A_OKAY, handle.remoteId, handle.localId, null))
                                    out.flush()
                                }
                                for (b in payload) {
                                    if (b == '\n'.code.toByte()) {
                                        val line = handle.lineBuf.toString(StandardCharsets.UTF_8.name()).trimEnd('\r')
                                        handle.lineBuf.reset()
                                        dispatchShellCommand(handle, line)
                                    } else {
                                        handle.lineBuf.write(b.toInt())
                                    }
                                }
                            } else {
                                synchronized(outLock) {
                                    out.write(buildPacket(A_CLSE, arg1, arg0, null))
                                    out.flush()
                                }
                            }
                        }
                        A_CLSE -> {
                            activeStreams.removeAll { it.localId == arg0 }
                        }
                    }
                }
            } catch (_: Throwable) {
                // Socket closed cleanly
            }
        }

        private fun dispatchShellCommand(handle: StreamHandle, line: String) {
            if (line.contains("__XG_INIT_%s__")) {
                val nonce = Regex("'([a-f0-9]+)'").find(line)?.groupValues?.get(1) ?: "init"
                val reply = "\r\n__XG_INIT_${nonce}__\r\n"
                synchronized(handle.outLock) {
                    handle.out.write(buildPacket(A_WRTE, handle.remoteId, handle.localId, reply.toByteArray(StandardCharsets.UTF_8)))
                    handle.out.flush()
                }
                return
            }
            val shMatch = Regex("^sh -c ('(?:[^']|'\"'\"')*') 2>&1; printf '\\\\n__XG_%s_%d__' '([a-f0-9]+)' \"\\$\\?\"; printf '\\\\n'$")
                .matchEntire(line)
            if (shMatch != null) {
                val quoted = shMatch.groupValues[1]
                val unquoted = quoted.removePrefix("'").removeSuffix("'").replace("'\"'\"'", "'")
                val nonce = shMatch.groupValues[2]
                val (code, out) = commandHandler(unquoted)
                val reply = "$out\n__XG_${nonce}_${code}__\n".replace("\n", "\r\n")
                synchronized(handle.outLock) {
                    handle.out.write(buildPacket(A_WRTE, handle.remoteId, handle.localId, reply.toByteArray(StandardCharsets.UTF_8)))
                    handle.out.flush()
                }
            }
        }

        companion object {
            private const val A_CNXN = 0x4e584e43
            private const val A_AUTH = 0x48545541
            private const val A_OPEN = 0x4e45504f
            private const val A_OKAY = 0x59414b4f
            private const val A_CLSE = 0x45534c43
            private const val A_WRTE = 0x45545257
            private const val ADB_AUTH_TOKEN = 1

            private fun buildPacket(cmd: Int, arg0: Int, arg1: Int, payload: ByteArray?): ByteArray {
                val len = payload?.size ?: 0
                var sum = 0
                if (payload != null) {
                    for (b in payload) sum += (b.toInt() and 0xFF)
                }
                val buf = ByteBuffer.allocate(24 + len).order(ByteOrder.LITTLE_ENDIAN)
                buf.putInt(cmd)
                buf.putInt(arg0)
                buf.putInt(arg1)
                buf.putInt(len)
                buf.putInt(sum)
                buf.putInt(cmd xor -1)
                if (payload != null && len > 0) buf.put(payload)
                return buf.array()
            }
        }
    }
}
