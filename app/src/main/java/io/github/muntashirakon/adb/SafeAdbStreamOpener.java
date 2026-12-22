package io.github.muntashirakon.adb;

import android.util.Log;

import java.io.IOException;
import java.lang.reflect.Field;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Replaces {@link AdbConnection#open(String)} for opening streams without libadb-android 3.1.1's
 * lost-wakeup deadlock.
 *
 * <p>In libadb-android 3.1.1, {@code AdbConnection.open(String)} sends {@code A_OPEN} and then calls
 * {@code stream.wait()} with neither a predicate check nor a timeout. On fast loopback sockets,
 * {@code A_OKAY} or {@code A_CLSE} can arrive and call {@code stream.notify()} before
 * {@code open()} enters {@code synchronized (stream)}, causing an indefinite hang.
 */
public final class SafeAdbStreamOpener {

    private static final String TAG = "SafeAdbStreamOpener";
    private static final Field LAST_LOCAL_ID_FIELD;
    private static final Field OPENED_STREAMS_FIELD;
    private static final Field WRITE_READY_FIELD;
    private static final boolean REFLECTION_READY;

    static {
        Field lastLocalId = null;
        Field openedStreams = null;
        Field writeReady = null;
        boolean ready = false;
        try {
            lastLocalId = AdbConnection.class.getDeclaredField("mLastLocalId");
            lastLocalId.setAccessible(true);
            openedStreams = AdbConnection.class.getDeclaredField("mOpenedStreams");
            openedStreams.setAccessible(true);
            writeReady = AdbStream.class.getDeclaredField("mWriteReady");
            writeReady.setAccessible(true);
            ready = true;
        } catch (Throwable t) {
            Log.w(TAG, "Reflection init failed; falling back to AdbConnection.open()", t);
            ready = false;
        }
        LAST_LOCAL_ID_FIELD = lastLocalId;
        OPENED_STREAMS_FIELD = openedStreams;
        WRITE_READY_FIELD = writeReady;
        REFLECTION_READY = ready;
    }

    private SafeAdbStreamOpener() {
    }

    @SuppressWarnings("unchecked")
    public static AdbStream open(
            AdbConnection connection,
            String destination,
            long timeoutMs
    ) throws IOException, InterruptedException, AdbPairingRequiredException {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(destination, "destination");

        if (!REFLECTION_READY) {
            return connection.open(destination);
        }

        connection.getMaxData();

        final int localId;
        final ConcurrentHashMap<Integer, AdbStream> openedStreams;
        try {
            synchronized (connection) {
                localId = LAST_LOCAL_ID_FIELD.getInt(connection) + 1;
                LAST_LOCAL_ID_FIELD.setInt(connection, localId);
            }
            openedStreams = (ConcurrentHashMap<Integer, AdbStream>) OPENED_STREAMS_FIELD.get(connection);
        } catch (IllegalAccessException e) {
            return connection.open(destination);
        }

        if (openedStreams == null) {
            return connection.open(destination);
        }

        final AdbStream stream = new AdbStream(connection, localId);
        final AtomicBoolean writeReady;
        try {
            writeReady = (AtomicBoolean) WRITE_READY_FIELD.get(stream);
        } catch (IllegalAccessException e) {
            return connection.open(destination);
        }

        if (writeReady == null) {
            return connection.open(destination);
        }

        openedStreams.put(localId, stream);
        try {
            connection.sendPacket(AdbProtocol.generateOpen(localId, destination));
        } catch (IOException e) {
            openedStreams.remove(localId);
            stream.notifyClose(false);
            throw e;
        }

        long timeoutNanos = Math.max(1000L, timeoutMs) * 1_000_000L;
        long deadlineNanos = System.nanoTime() + timeoutNanos;
        boolean timedOut = false;
        boolean interrupted = false;
        boolean ready = false;
        try {
            synchronized (stream) {
                while (!stream.isClosed() && !writeReady.get()) {
                    long remainingNanos = deadlineNanos - System.nanoTime();
                    if (remainingNanos <= 0L) {
                        timedOut = true;
                        break;
                    }
                    long waitMs = Math.max(1L, (remainingNanos + 999_999L) / 1_000_000L);
                    stream.wait(waitMs);
                }
                ready = !timedOut && !stream.isClosed() && writeReady.get();
            }
        } catch (InterruptedException e) {
            interrupted = true;
            Thread.currentThread().interrupt();
            throw e;
        } finally {
            if (!ready) {
                openedStreams.remove(localId);
                stream.notifyClose(false);
                if (timedOut || interrupted) {
                    sendBestEffortClose(connection, localId);
                }
            }
        }

        if (timedOut) {
            throw new SocketTimeoutException("Timed out waiting for ADB stream open: " + destination);
        }

        if (stream.isClosed()) {
            openedStreams.remove(localId);
            throw new ConnectException("Stream open actively rejected by remote peer.");
        }

        return stream;
    }

    private static void sendBestEffortClose(AdbConnection connection, int localId) {
        try {
            connection.sendPacket(AdbProtocol.generateClose(localId, 0));
        } catch (Throwable ignored) {
            // Best-effort cleanup only; socket may already be torn down.
        }
    }
}
