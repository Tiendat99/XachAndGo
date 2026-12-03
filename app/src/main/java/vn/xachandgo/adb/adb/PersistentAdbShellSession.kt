package vn.xachandgo.adb.adb

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID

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
    private val streamFactory: () -> AdbShellStream
) : Closeable {

    private val mutex = Mutex()
    @Volatile
    private var activeStream: AdbShellStream? = null
    private var initCompleted = false

    val hasActiveStream: Boolean
        get() = activeStream?.let { !it.isClosed } == true

    suspend fun exec(command: String): ShellResult = mutex.withLock {
        val stream = ensureStreamLocked()
        val nonce = generateNonce()
        val payload = buildCommandLine(command, nonce)
        try {
            val out = stream.outputStream
            out.write(payload.toByteArray(StandardCharsets.UTF_8))
            out.flush()
        } catch (e: IOException) {
            resetLocked()
            throw AdbStreamClosedException(
                message = e.message ?: "ADB stream closed while writing command",
                commandAlreadySent = false,
                cause = e
            )
        }

        val markerRegex = Regex("^__XG_${Regex.escape(nonce)}_(-?\\d+)__$")
        val lines = mutableListOf<String>()
        val lineBuf = ByteArrayOutputStream(256)
        var exitCode: Int? = null

        try {
            val input = stream.inputStream
            val chunk = ByteArray(4096)
            while (exitCode == null) {
                val readCount = input.read(chunk)
                if (readCount == -1) {
                    val tail = flushLineBuffer(lineBuf)
                    if (tail != null) {
                        val match = markerRegex.matchEntire(tail.trim())
                        if (match != null) {
                            exitCode = match.groupValues[1].toIntOrNull() ?: 0
                        } else if (!isEchoedCommandLine(tail, nonce)) {
                            lines += tail
                        }
                    }
                    break
                }
                for (i in 0 until readCount) {
                    val b = chunk[i]
                    if (b == '\n'.code.toByte()) {
                        val line = flushLineBuffer(lineBuf).orEmpty()
                        val match = markerRegex.matchEntire(line.trim())
                        if (match != null) {
                            exitCode = match.groupValues[1].toIntOrNull() ?: 0
                            break
                        }
                        if (!isEchoedCommandLine(line, nonce)) {
                            lines += line
                        }
                    } else {
                        lineBuf.write(b.toInt())
                    }
                }
            }
        } catch (e: IOException) {
            // Drain any already-buffered bytes in case sentinel arrived right before "Stream closed."
            val tail = flushLineBuffer(lineBuf)
            if (tail != null) {
                val match = markerRegex.matchEntire(tail.trim())
                if (match != null) {
                    exitCode = match.groupValues[1].toIntOrNull() ?: 0
                } else if (!isEchoedCommandLine(tail, nonce)) {
                    lines += tail
                }
            }
            resetLocked()
            if (exitCode != null) {
                return@withLock ShellResult(exitCode, cleanLines(lines))
            }
            throw AdbStreamClosedException(
                message = e.message ?: "Stream closed.",
                commandAlreadySent = true,
                cause = e
            )
        }

        val resolvedCode = exitCode
        if (resolvedCode == null) {
            resetLocked()
            throw AdbStreamClosedException(
                message = "ADB shell stream reached EOF before command completion",
                commandAlreadySent = true
            )
        }

        return@withLock ShellResult(resolvedCode, cleanLines(lines))
    }

    suspend fun reset() {
        mutex.withLock {
            resetLocked()
        }
    }

    override fun close() {
        resetLocked()
    }

    private fun ensureStreamLocked(): AdbShellStream {
        val current = activeStream
        if (current != null && !current.isClosed && initCompleted) {
            return current
        }
        resetLocked()

        val fresh = streamFactory()
        activeStream = fresh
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
                    if (tail != null && initRegex.matches(tail.trim())) {
                        ready = true
                    }
                    break
                }
                for (i in 0 until n) {
                    val b = chunk[i]
                    if (b == '\n'.code.toByte()) {
                        val line = flushLineBuffer(lineBuf).orEmpty().trim()
                        if (initRegex.matches(line)) {
                            ready = true
                            break
                        }
                    } else {
                        lineBuf.write(b.toInt())
                    }
                }
            }
            if (!ready) {
                throw AdbStreamClosedException(
                    message = "Failed to initialize persistent ADB shell stream",
                    commandAlreadySent = false
                )
            }
            initCompleted = true
            return fresh
        } catch (e: Throwable) {
            resetLocked()
            if (e is AdbStreamClosedException) throw e
            throw AdbStreamClosedException(
                message = e.message ?: "Stream closed while initializing ADB shell",
                commandAlreadySent = false,
                cause = e
            )
        }
    }

    private fun resetLocked() {
        initCompleted = false
        val old = activeStream
        activeStream = null
        if (old != null) {
            runCatching { old.close() }
        }
    }

    private fun flushLineBuffer(buf: ByteArrayOutputStream): String? {
        if (buf.size() == 0) return ""
        val bytes = buf.toByteArray()
        buf.reset()
        return String(bytes, StandardCharsets.UTF_8).trimEnd('\r')
    }

    private fun cleanLines(lines: List<String>): String {
        if (lines.isEmpty()) return ""
        return lines.joinToString("\n").trimEnd()
    }

    private fun isEchoedCommandLine(line: String, nonce: String): Boolean {
        return line.contains("__XG_%s_%d__") && line.contains(nonce)
    }

    companion object {
        internal fun shellQuote(arg: String): String =
            "'${arg.replace("'", "'\"'\"'")}'"

        internal fun buildCommandLine(command: String, nonce: String): String =
            "sh -c ${shellQuote(command)} 2>&1; printf '\\n__XG_%s_%d__' '$nonce' \"\$?\"; printf '\\n'\n"

        private fun generateNonce(): String =
            UUID.randomUUID().toString().replace("-", "").take(10)
    }
}
