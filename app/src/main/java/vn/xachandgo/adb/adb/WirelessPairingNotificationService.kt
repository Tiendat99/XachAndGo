package vn.xachandgo.adb.adb

import android.Manifest
import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.IBinder
import androidx.annotation.StringRes
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.launch
import vn.xachandgo.adb.MainActivity
import vn.xachandgo.adb.R
import vn.xachandgo.adb.ui.AppLanguage
import java.util.Locale

/**
 * Shizuku-style Wireless ADB pairing service using mDNS (`_adb-tls-pairing._tcp`) auto-port
 * discovery and an inline `RemoteInput` notification so users only type the 6-digit code
 * directly from the notification shade without Overlay permission or leaving Settings.
 */
class WirelessPairingNotificationService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var discoveryObserverJob: Job? = null
    private var currentLanguage = AppLanguage.VI

    private var latestPairingEndpoint: DiscoveredAdbEndpoint? = null
    private var latestConnectEndpoint: DiscoveredAdbEndpoint? = null
    private var statusOverride: String? = null
    private var isBusy = false
    private var isConnected = false
    private var isError = false

    private val adbManager by lazy { LocalAdbManager.getInstance(applicationContext) }
    private val controller by lazy { WirelessPairingController(adbManager) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        currentLanguage = readSavedLanguage()
        ensureNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        currentLanguage = when (intent?.getStringExtra(EXTRA_LANGUAGE)) {
            AppLanguage.EN.code -> AppLanguage.EN
            AppLanguage.VI.code -> AppLanguage.VI
            else -> readSavedLanguage()
        }

        when (intent?.action) {
            ACTION_STOP -> {
                stopSelfCleanly()
                return START_NOT_STICKY
            }
            ACTION_REPLY_PAIRING -> {
                ensureNotificationChannel()
                if (!startForegroundCompat(buildNotification())) {
                    return START_NOT_STICKY
                }
                WirelessPairingBridge.setNotificationRunning(true)
                if (discoveryObserverJob == null) {
                    startMdnsObservation()
                }
                val replyText = RemoteInput.getResultsFromIntent(intent)
                    ?.getCharSequence(KEY_PAIRING_REPLY)
                    ?.toString()
                    .orEmpty()
                handleReplySubmission(replyText)
                return START_NOT_STICKY
            }
            else -> {
                ensureNotificationChannel()
                statusOverride = null
                isBusy = false
                isError = false
                isConnected = adbManager.isSessionConnected
                if (!startForegroundCompat(buildNotification())) {
                    return START_NOT_STICKY
                }
                WirelessPairingBridge.setNotificationRunning(true)
                startMdnsObservation()
                return START_NOT_STICKY
            }
        }
    }

    override fun onDestroy() {
        discoveryObserverJob?.cancel()
        runCatching { adbManager.discoveryGateway.release(DISCOVERY_OWNER) }
        WirelessPairingBridge.setNotificationRunning(false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startMdnsObservation() {
        val discovery = adbManager.discoveryGateway
        discovery.acquire(DISCOVERY_OWNER, includePairing = true, includeConnect = true)
        discoveryObserverJob?.cancel()
        discoveryObserverJob = serviceScope.launch {
            discovery.state
                .distinctUntilChangedBy { it.pairingEndpoint to it.connectEndpoint }
                .collectLatest { st ->
                    latestPairingEndpoint = st.pairingEndpoint
                    latestConnectEndpoint = st.connectEndpoint
                    WirelessPairingBridge.updateDiscoveredEndpoints(
                        pairingPort = st.pairingEndpoint?.port,
                        connectPort = st.connectEndpoint?.port
                    )
                    updateNotification()
                }
        }
    }

    private fun handleReplySubmission(replyText: String) {
        if (isBusy) return
        isBusy = true
        isError = false
        statusOverride = if (currentLanguage == AppLanguage.VI) {
            "Đang ghép đôi & kết nối ADB..."
        } else {
            "Pairing & connecting ADB..."
        }
        updateNotification()

        serviceScope.launch {
            val endpoint = latestPairingEndpoint ?: adbManager.discoveryGateway.state.value.pairingEndpoint
            val ok = controller.submitNotificationReply(
                replyText = replyText,
                discoveredPort = endpoint?.port,
                discoveredHost = endpoint?.host,
                language = currentLanguage
            )
            val bridgeState = WirelessPairingBridge.status.value
            isBusy = false
            isConnected = ok
            isError = !ok
            statusOverride = bridgeState.statusMessage.takeIf { it.isNotBlank() }
            updateNotification()
            if (ok) {
                discoveryObserverJob?.cancel()
                runCatching { adbManager.discoveryGateway.release(DISCOVERY_OWNER) }
                WirelessPairingBridge.setNotificationRunning(false)
                stopForeground(STOP_FOREGROUND_DETACH)
                stopSelf()
            }
        }
    }

    private fun stopSelfCleanly() {
        discoveryObserverJob?.cancel()
        runCatching { adbManager.discoveryGateway.release(DISCOVERY_OWNER) }
        WirelessPairingBridge.setNotificationRunning(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startForegroundCompat(notification: Notification): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
            true
        } catch (e: SecurityException) {
            handleForegroundStartFailure(e)
            false
        } catch (e: RuntimeException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                handleForegroundStartFailure(e)
                false
            } else {
                throw e
            }
        }
    }

    private fun handleForegroundStartFailure(e: Throwable) {
        val msg = if (currentLanguage == AppLanguage.VI) {
            "Không thể khởi chạy thông báo ghép đôi nền: ${e.message ?: "thiếu quyền"}"
        } else {
            "Unable to start pairing notification service: ${e.message ?: "permission denied"}"
        }
        WirelessPairingBridge.setNotificationRunning(false)
        WirelessPairingBridge.emitResult(connected = false, isError = true, message = msg)
        stopSelf()
    }

    private fun updateNotification() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            nm.notify(NOTIFICATION_ID, buildNotification())
        }
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelName = localizedString(R.string.notification_pairing_channel_name)
        val channelDesc = localizedString(R.string.notification_pairing_channel_desc)
        val channel = NotificationChannel(
            CHANNEL_ID,
            channelName,
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = channelDesc
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openAppPending = PendingIntent.getActivity(
            this,
            101,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopPending = PendingIntent.getService(
            this,
            102,
            stopIntent(this),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val pairingPort = latestPairingEndpoint?.port
        val (title, body) = when {
            isConnected -> {
                if (currentLanguage == AppLanguage.VI) {
                    "Đã kết nối ADB thành công!" to "Chạm vào thông báo để quay lại Xach & Go tối ưu 1 chạm."
                } else {
                    "Wireless ADB Connected!" to "Tap to return to Xach & Go for 1-tap optimization."
                }
            }
            isBusy -> {
                if (currentLanguage == AppLanguage.VI) {
                    "Đang xử lý ghép đôi..." to (statusOverride ?: "Vui lòng đợi giây lát...")
                } else {
                    "Pairing in progress..." to (statusOverride ?: "Please wait...")
                }
            }
            isError && !statusOverride.isNullOrBlank() -> {
                val safeStatus = vn.xachandgo.adb.core.DiagnosticReportBuilder.sanitizeText(statusOverride!!)
                if (currentLanguage == AppLanguage.VI) {
                    "Ghép đôi chưa thành công" to safeStatus
                } else {
                    "Pairing Failed" to safeStatus
                }
            }
            pairingPort != null -> {
                if (currentLanguage == AppLanguage.VI) {
                    "Đã thấy cổng ghép đôi: $pairingPort" to
                        "Bấm 'Nhập mã 6 số' bên dưới và gõ 6 chữ số (không cần gõ cổng)."
                } else {
                    "Pairing port found: $pairingPort" to
                        "Tap 'Enter 6-digit code' below and type the 6 digits (port auto-filled)."
                }
            }
            else -> {
                if (currentLanguage == AppLanguage.VI) {
                    "Đang tìm hộp thoại Ghép đôi ADB..." to
                        "Mở Gỡ lỗi không dây -> Ghép đôi bằng mã, rồi nhập mã ngay tại đây."
                } else {
                    "Searching for ADB pairing service..." to
                        "Open Wireless Debugging -> Pair with pairing code, then reply here."
                }
            }
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_app)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOngoing(!isConnected)
            .setAutoCancel(isConnected)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setContentIntent(openAppPending)

        if (!isConnected && !isBusy) {
            val replyHint = when {
                pairingPort != null && currentLanguage == AppLanguage.VI ->
                    "Nhập mã 6 số (cổng $pairingPort)"
                pairingPort != null ->
                    "6-digit code (port $pairingPort)"
                currentLanguage == AppLanguage.VI ->
                    "Mã 6 số (hoặc: Cổng Mã6Số)"
                else ->
                    "6-digit code (or: Port Code)"
            }
            val remoteInput = RemoteInput.Builder(KEY_PAIRING_REPLY)
                .setLabel(replyHint)
                .build()

            val replyIntent = Intent(this, WirelessPairingNotificationService::class.java).apply {
                action = ACTION_REPLY_PAIRING
                putExtra(EXTRA_LANGUAGE, currentLanguage.code)
            }
            val replyFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
            val replyPending = PendingIntent.getService(this, 103, replyIntent, replyFlags)

            val actionLabel = if (currentLanguage == AppLanguage.VI) {
                if (pairingPort != null) "Nhập mã 6 số ($pairingPort)" else "Nhập mã ghép đôi"
            } else {
                if (pairingPort != null) "Enter 6-digit code ($pairingPort)" else "Enter pairing code"
            }

            val replyAction = NotificationCompat.Action.Builder(
                R.drawable.ic_stat_app,
                actionLabel,
                replyPending
            )
                .addRemoteInput(remoteInput)
                .setAllowGeneratedReplies(false)
                .build()

            builder.addAction(replyAction)
        } else if (isConnected) {
            val openLabel = localizedString(R.string.notification_pairing_open_app)
            builder.addAction(0, openLabel, openAppPending)
        }

        val closeLabel = localizedString(R.string.notification_pairing_stop)
        builder.addAction(0, closeLabel, stopPending)
        return builder.build()
    }

    private fun localizedString(@StringRes resId: Int): String = runCatching {
        val locale = if (currentLanguage == AppLanguage.VI) Locale("vi") else Locale.ENGLISH
        val config = Configuration(resources.configuration).apply { setLocale(locale) }
        createConfigurationContext(config).getString(resId)
    }.getOrElse { getString(resId) }

    private fun readSavedLanguage(): AppLanguage {
        val prefs = getSharedPreferences("xach_and_go_prefs", Context.MODE_PRIVATE)
        return if (prefs.getString("app_language", "vi") == AppLanguage.EN.code) {
            AppLanguage.EN
        } else {
            AppLanguage.VI
        }
    }

    companion object {
        const val ACTION_START = "vn.xachandgo.adb.action.START_NOTIF_PAIRING"
        const val ACTION_REPLY_PAIRING = "vn.xachandgo.adb.action.REPLY_NOTIF_PAIRING"
        const val ACTION_STOP = "vn.xachandgo.adb.action.STOP_NOTIF_PAIRING"
        const val EXTRA_LANGUAGE = "extra_language"
        const val KEY_PAIRING_REPLY = "key_adb_pairing_code"

        private const val CHANNEL_ID = "xach_go_notif_pairing"
        private const val NOTIFICATION_ID = 4402
        private const val DISCOVERY_OWNER = "notif_pairing"

        fun startIntent(context: Context, language: AppLanguage): Intent =
            Intent(context, WirelessPairingNotificationService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_LANGUAGE, language.code)
            }

        fun stopIntent(context: Context): Intent =
            Intent(context, WirelessPairingNotificationService::class.java).apply {
                action = ACTION_STOP
            }
    }
}
