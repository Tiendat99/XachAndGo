package vn.xachandgo.adb.adb

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.SocketTimeoutException
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ExecutorService
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Minimal stream abstraction over an ADB stream (e.g. libadb-android AdbStream)
 * so persistent shell handling and "Stream closed" recovery are 100% testable in JVM tests.
 */
interface AdbShellStream : Closeable {
    val inputStream: InputStream
    val outputStream: OutputStream
    val isClosed: Boolean
}

class AdbStreamClosedException(
    message: String,
    val commandAlreadySent: Boolean,
    cause: Throwable? = null
) : IOException(message, cause)

/**
 * Maintains a single persistent interactive `shell:` stream instead of spawning and closing
 * one-shot `shell:<cmd>` streams per command.
 *
 * Why: libadb-android 3.1.1's one-shot AdbStream.read() has a race where remote `CLSE` packets
 * cause `IOException("Stream closed.")` or `mPendingClose` deadlocks, and opening >=8 consecutive
 * short-lived streams leaks half-open sockets in `adbd`. Reusing one persistent shell stream with
 * unique per-command nonces eliminates stream exhaustion and recovers cleanly if the stream drops.
 */
class PersistentAdbShellSession(
    private val maxOutputBytes: Int = DEFAULT_MAX_OUTPUT_BYTES,
    private val streamFactory: () -> AdbShellStream
) : Closeable {

    private val mutex = Mutex()
    private val stateLock = Any()

    @Volatile
    private var activeStream: AdbShellStream? = null

    @Volatile
    private var initCompleted = false

    private var streamGeneration = 0L

    private class OutputAccumulator(private val maxBytes: Int) {
        val lines = mutableListOf<String>()
        var totalBytes = 0
        var truncated = false
        val lineCap: Int = minOf(MAX_SINGLE_LINE_BYTES, maxOf(256, maxBytes))

        fun appendLine(line: String, lineWasClipped: Boolean = false) {
            if (truncated) return
            val lineBytes = line.toByteArray(StandardCharsets.UTF_8).size + 1
            if (totalBytes + lineBytes <= maxBytes) {
                lines += line
                totalBytes += lineBytes
                if (lineWasClipped) truncated = true
            } else {
                val remaining = maxBytes - totalBytes
                if (remaining > 0) {
                    val clipped = truncateUtf8(line, remaining)
                    if (clipped.isNotEmpty()) {
                        lines += clipped
                    }
                    totalBytes = maxBytes
                }
                truncated = true
            }
        }

        fun buildOutput(): String {
            val body = if (lines.isEmpty()) "" else lines.joinToString("\n").trimEnd()
            return if (truncated) {
                if (body.isEmpty()) TRUNCATED_SUFFIX else "$body\n$TRUNCATED_SUFFIX"
            } else {
                body
            }
        }
    }

    val hasActiveStream: Boolean
        get() = synchronized(stateLock) {
            activeStream?.let { !it.isClosed } == true
        }

    suspend fun exec(
        command: String,
        timeoutMs: Long = DEFAULT_COMMAND_TIMEOUT_MS,
        onTimeout: (() -> Unit)? = null
    ): ShellResult = mutex.withLock {
        val deadlineNanos = if (timeoutMs > 0L) {
            System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        } else {
            Long.MAX_VALUE
        }
        val stream = ensureStreamLocked(deadlineNanos, onTimeout)
        val nonce = generateNonce()
        val payload = buildCommandLine(command, nonce)
        val timedOut = AtomicBoolean(false)
        val abortTimer = scheduleAbort(
            remainingMs = remainingTimeoutMs(deadlineNanos),
            timedOut = timedOut,
            target = stream,
            onTimeout = onTimeout
        )
        val cancelHandle = kotlin.coroutines.coroutineContext[kotlinx.coroutines.Job]?.invokeOnCompletion { cause ->
            if (cause is kotlinx.coroutines.CancellationException) {
                abortExecutor.execute {
                    resetIfSame(stream)
                    runCatching { stream.close() }
                }
            }
        }

        try {
            try {
                val out = stream.outputStream
                out.write(payload.toByteArray(StandardCharsets.UTF_8))
                out.flush()
            } catch (e: IOException) {
                resetIfSame(stream)
                if (timedOut.get()) {
                    throw SocketTimeoutException("ADB shell command timed out after ${timeoutMs}ms")
                }
                throw AdbStreamClosedException(
                    message = e.message ?: "ADB stream closed while writing command",
                    commandAlreadySent = false,
                    cause = e
                )
            }

            val markerRegex = Regex("^__XG_${Regex.escape(nonce)}_(-?\\d+)__$")
            val accumulator = OutputAccumulator(maxOutputBytes)
            val lineBuf = ByteArrayOutputStream(256)
            var lineOverflowed = false
            var exitCode: Int? = null

            try {
                val input = stream.inputStream
                val chunk = ByteArray(4096)
                while (exitCode == null) {
                    val readCount = input.read(chunk)
                    if (readCount == -1) {
                        exitCode = flushTail(lineBuf, markerRegex, nonce, accumulator, lineOverflowed)
                        break
                    }
                    for (i in 0 until readCount) {
                        val b = chunk[i]
                        if (b == '\n'.code.toByte()) {
                            val parsed = processLine(
                                flushLineBuffer(lineBuf),
                                markerRegex,
                                nonce,
                                accumulator,
                                lineOverflowed
                            )
                            lineOverflowed = false
                            if (parsed != null) {
                                exitCode = parsed
                                break
                            }
                        } else if (lineBuf.size() < accumulator.lineCap) {
                            lineBuf.write(b.toInt())
                        } else {
                            lineOverflowed = true
                        }
                    }
                }
            } catch (e: IOException) {
                // Drain any already-buffered bytes in case sentinel arrived right before "Stream closed."
                val tailExit = flushTail(lineBuf, markerRegex, nonce, accumulator, lineOverflowed)
                resetIfSame(stream)
                if (tailExit != null) {
                    return@withLock ShellResult(tailExit, accumulator.buildOutput())
                }
                if (timedOut.get()) {
                    throw SocketTimeoutException("ADB shell command timed out after ${timeoutMs}ms")
                }
                throw AdbStreamClosedException(
                    message = e.message ?: "Stream closed.",
                    commandAlreadySent = true,
                    cause = e
                )
            }

            val resolvedCode = exitCode
            if (resolvedCode == null) {
                resetIfSame(stream)
                if (timedOut.get()) {
                    throw SocketTimeoutException("ADB shell command timed out after ${timeoutMs}ms")
                }
                throw AdbStreamClosedException(
                    message = "ADB shell stream reached EOF before command completion",
                    commandAlreadySent = true
                )
            }

            return@withLock ShellResult(resolvedCode, accumulator.buildOutput())
        } finally {
            cancelHandle?.dispose()
            abortTimer?.cancel(false)
        }
    }

    suspend fun reset() {
        mutex.withLock {
            resetLocked()
        }
    }

    override fun close() {
        resetLocked()
    }

    private fun ensureStreamLocked(deadlineNanos: Long, onTimeout: (() -> Unit)?): AdbShellStream {
        var oldToClose: AdbShellStream? = null
        val gen: Long
        synchronized(stateLock) {
            val current = activeStream
            if (current != null && !current.isClosed && initCompleted) {
                return current
            }
            streamGeneration++
            gen = streamGeneration
            initCompleted = false
            oldToClose = activeStream
            activeStream = null
        }
        oldToClose?.let { runCatching { it.close() } }

        val fresh = streamFactory()
        val registered = synchronized(stateLock) {
            if (streamGeneration != gen) {
                false
            } else {
                activeStream = fresh
                initCompleted = false
                true
            }
        }
        if (!registered) {
            runCatching { fresh.close() }
            throw AdbStreamClosedException(
                message = "Persistent ADB shell was closed during initialization",
                commandAlreadySent = false
            )
        }

        val initRemainingMs = remainingTimeoutMs(deadlineNanos)?.let { minOf(it, INIT_TIMEOUT_MS) } ?: INIT_TIMEOUT_MS
        val initTimedOut = AtomicBoolean(false)
        val initTimer = scheduleAbort(
            remainingMs = initRemainingMs,
            timedOut = initTimedOut,
            target = fresh,
            onTimeout = onTimeout
        )

        try {
            val initNonce = generateNonce()
            val initCmd = "stty columns 32768 2>/dev/null; stty -echo 2>/dev/null; PS1=''; printf '\\n__XG_INIT_%s__\\n' '$initNonce'\n"
            fresh.outputStream.write(initCmd.toByteArray(StandardCharsets.UTF_8))
            fresh.outputStream.flush()

            val initRegex = Regex("^__XG_INIT_${Regex.escape(initNonce)}__$")
            val lineBuf = ByteArrayOutputStream(128)
            val chunk = ByteArray(1024)
            var ready = false
            while (!ready) {
                val n = fresh.inputStream.read(chunk)
                if (n == -1) {
                    val tail = flushLineBuffer(lineBuf)
                    if (tail.isNotEmpty() && initRegex.matches(tail.trim())) {
                        ready = true
                    }
                    break
                }
                for (i in 0 until n) {
                    val b = chunk[i]
                    if (b == '\n'.code.toByte()) {
                        val line = flushLineBuffer(lineBuf).trim()
                        if (initRegex.matches(line)) {
                            ready = true
                            break
                        }
                    } else if (lineBuf.size() < MAX_INIT_LINE_BYTES) {
                        lineBuf.write(b.toInt())
                    }
                }
            }
            if (!ready) {
                if (initTimedOut.get()) {
                    throw SocketTimeoutException("Timed out initializing persistent ADB shell stream")
                }
                throw AdbStreamClosedException(
                    message = "Failed to initialize persistent ADB shell stream",
                    commandAlreadySent = false
                )
            }

            val committed = synchronized(stateLock) {
                if (streamGeneration != gen || activeStream !== fresh || fresh.isClosed) {
                    false
                } else {
                    initCompleted = true
                    true
                }
            }
            if (!committed) {
                runCatching { fresh.close() }
                throw AdbStreamClosedException(
                    message = "Persistent ADB shell was closed before initialization completed",
                    commandAlreadySent = false
                )
            }
            return fresh
        } catch (e: Throwable) {
            resetIfSame(fresh)
            if (initTimedOut.get() && e !is SocketTimeoutException) {
                throw SocketTimeoutException("Timed out initializing persistent ADB shell stream")
            }
            if (e is SocketTimeoutException || e is AdbStreamClosedException) throw e
            throw AdbStreamClosedException(
                message = e.message ?: "Stream closed while initializing ADB shell",
                commandAlreadySent = false,
                cause = e
            )
        } finally {
            initTimer?.cancel(false)
        }
    }

    private fun resetLocked() {
        val old: AdbShellStream?
        synchronized(stateLock) {
            streamGeneration++
            initCompleted = false
            old = activeStream
            activeStream = null
        }
        old?.let { runCatching { it.close() } }
    }

    private fun resetIfSame(target: AdbShellStream) {
        val shouldClose: Boolean
        synchronized(stateLock) {
            if (activeStream !== target) {
                shouldClose = false
            } else {
                streamGeneration++
                initCompleted = false
                activeStream = null
                shouldClose = true
            }
        }
        if (shouldClose) {
            runCatching { target.close() }
        }
    }

    private fun scheduleAbort(
        remainingMs: Long?,
        timedOut: AtomicBoolean,
        target: AdbShellStream,
        onTimeout: (() -> Unit)?
    ): ScheduledFuture<*>? {
        if (remainingMs == null) return null
        val delayMs = maxOf(1L, remainingMs)
        return timeoutScheduler.schedule({
            timedOut.set(true)
            // Run blocking stream/socket teardown on a shared daemon executor so the shared timer never stalls.
            runCatching {
                abortExecutor.execute {
                    resetIfSame(target)
                    runCatching { target.close() }
                    if (onTimeout != null) {
                        runCatching { onTimeout() }
                    }
                }
            }
        }, delayMs, TimeUnit.MILLISECONDS)
    }

    private fun remainingTimeoutMs(deadlineNanos: Long): Long? {
        if (deadlineNanos == Long.MAX_VALUE) return null
        val remainingNanos = deadlineNanos - System.nanoTime()
        return maxOf(1L, (remainingNanos + 999_999L) / 1_000_000L)
    }

    private fun flushTail(
        lineBuf: ByteArrayOutputStream,
        markerRegex: Regex,
        nonce: String,
        accumulator: OutputAccumulator,
        lineOverflowed: Boolean
    ): Int? {
        if (lineBuf.size() == 0) return null
        val tail = flushLineBuffer(lineBuf)
        return processLine(tail, markerRegex, nonce, accumulator, lineOverflowed)
    }

    private fun processLine(
        line: String,
        markerRegex: Regex,
        nonce: String,
        accumulator: OutputAccumulator,
        lineOverflowed: Boolean
    ): Int? {
        val match = markerRegex.matchEntire(line.trim())
        if (match != null) {
            return match.groupValues[1].toIntOrNull() ?: 0
        }
        if (!isEchoedCommandLine(line, nonce)) {
            accumulator.appendLine(line, lineOverflowed)
        }
        return null
    }

    private fun flushLineBuffer(buf: ByteArrayOutputStream): String {
        if (buf.size() == 0) return ""
        val bytes = buf.toByteArray()
        buf.reset()
        return String(bytes, StandardCharsets.UTF_8).trimEnd('\r')
    }

    private fun isEchoedCommandLine(line: String, nonce: String): Boolean {
        return line.contains("__XG_%s_%d__") && line.contains(nonce)
    }

    companion object {
        const val DEFAULT_COMMAND_TIMEOUT_MS = 30_000L
        const val INIT_TIMEOUT_MS = 5_000L
        const val DEFAULT_MAX_OUTPUT_BYTES = 4 * 1024 * 1024
        private const val MAX_SINGLE_LINE_BYTES = 1024 * 1024
        private const val MAX_INIT_LINE_BYTES = 8 * 1024
        private const val TRUNCATED_SUFFIX = "[...truncated]"

        private val abortThreadId = AtomicInteger(0)

        private val abortExecutor: ExecutorService by lazy {
            ThreadPoolExecutor(
                4,
                16,
                60L,
                TimeUnit.SECONDS,
                LinkedBlockingQueue(32),
                { runnable ->
                    Thread(runnable, "xg-adb-abort-${abortThreadId.incrementAndGet()}").apply {
                        isDaemon = true
                    }
                },
                ThreadPoolExecutor.DiscardOldestPolicy()
            ).apply {
                allowCoreThreadTimeOut(true)
            }
        }

        private val timeoutScheduler: ScheduledThreadPoolExecutor by lazy {
            ScheduledThreadPoolExecutor(1) { runnable ->
                Thread(runnable, "xg-adb-timeout").apply { isDaemon = true }
            }.apply {
                removeOnCancelPolicy = true
            }
        }

        internal fun shellQuote(arg: String): String =
            "'${arg.replace("'", "'\"'\"'")}'"

        internal fun buildCommandLine(command: String, nonce: String): String =
            "sh -c ${shellQuote(command)} 2>&1; printf '\\n__XG_%s_%d__' '$nonce' \"\$?\"; printf '\\n'\n"

        private fun generateNonce(): String =
            UUID.randomUUID().toString().replace("-", "").take(10)

        private fun truncateUtf8(text: String, maxBytes: Int): String {
            if (maxBytes <= 0) return ""
            val bytes = text.toByteArray(StandardCharsets.UTF_8)
            if (bytes.size <= maxBytes) return text
            var end = maxBytes
            while (end > 0 && (bytes[end - 1].toInt() and 0xC0) == 0x80) {
                end--
            }
            if (end > 0 && (bytes[end - 1].toInt() and 0xC0) == 0xC0) {
                end--
            }
            return String(bytes, 0, end, StandardCharsets.UTF_8)
        }
    }
}
