package vn.droidtune.adb.adb

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.text.method.DigitsKeyListener
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import vn.droidtune.adb.MainActivity
import vn.droidtune.adb.R
import vn.droidtune.adb.ui.AppLanguage
import kotlin.math.abs

/**
 * Floating chat-head style overlay bubble & compact input panel so users can enter
 * Android Wireless Debugging Port & 6-digit Pairing Code directly over the Settings dialog
 * without leaving Settings (which would reset Android's pairing code).
 */
class FloatingPairingService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var bridgeObserverJob: Job? = null
    private var discoveryObserverJob: Job? = null
    private var latestDiscoveredHost: String? = null

    private var windowManager: WindowManager? = null
    private var rootFrame: FrameLayout? = null
    private var bubbleView: FrameLayout? = null
    private var bubbleStatusDot: View? = null
    private var panelView: LinearLayout? = null
    private var statusLabel: TextView? = null
    private var portInput: EditText? = null
    private var codeInput: EditText? = null
    private var submitBtn: Button? = null
    private var returnAppBtn: Button? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    private var isExpanded = false
    private var currentLanguage = AppLanguage.VI

    private val controller by lazy {
        FloatingPairingController(LocalAdbManager.getInstance(applicationContext))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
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
            ACTION_EXPAND -> {
                startForegroundCompat()
                if (ensureOverlayAttached()) {
                    setExpandedState(true)
                }
                return START_STICKY
            }
            ACTION_COLLAPSE -> {
                if (rootFrame != null) {
                    setExpandedState(false)
                }
                return START_STICKY
            }
            else -> {
                startForegroundCompat()
                if (!Settings.canDrawOverlays(this)) {
                    val msg = if (currentLanguage == AppLanguage.VI) {
                        "Chưa có quyền Hiển thị trên ứng dụng khác để mở bong bóng nổi."
                    } else {
                        "Overlay permission is required to show the floating pairing bubble."
                    }
                    FloatingPairingBridge.emitResult(connected = false, isError = true, message = msg)
                    stopSelfCleanly()
                    return START_NOT_STICKY
                }
                val startExpanded = intent?.getBooleanExtra(EXTRA_START_EXPANDED, false) == true
                if (ensureOverlayAttached()) {
                    setExpandedState(startExpanded)
                }
                return START_STICKY
            }
        }
    }

    override fun onDestroy() {
        bridgeObserverJob?.cancel()
        discoveryObserverJob?.cancel()
        runCatching { LocalAdbManager.getInstance(applicationContext).discoveryGateway.stopDiscovery() }
        detachOverlay()
        FloatingPairingBridge.setRunning(running = false, expanded = false)
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun stopSelfCleanly() {
        discoveryObserverJob?.cancel()
        runCatching { LocalAdbManager.getInstance(applicationContext).discoveryGateway.stopDiscovery() }
        detachOverlay()
        FloatingPairingBridge.setRunning(running = false, expanded = false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
        stopSelf()
    }

    private fun startForegroundCompat() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun ensureNotificationChannel() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Bong bóng ghép đôi ADB",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Hiển thị khung nhập Port và mã ghép đôi ADB nổi trên màn hình Cài đặt."
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            1,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, FloatingPairingService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val title = if (currentLanguage == AppLanguage.VI) {
            "Xach & Go • Bong bóng ghép đôi ADB"
        } else {
            "Xach & Go • Floating ADB Pairing"
        }
        val text = if (currentLanguage == AppLanguage.VI) {
            "Chạm bong bóng nổi để nhập Cổng & Mã 6 số ngay trên Cài đặt."
        } else {
            "Tap the floating bubble to enter Port & 6-digit code over Settings."
        }
        val stopTitle = if (currentLanguage == AppLanguage.VI) "Tắt bong bóng" else "Close Bubble"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_hand)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent)
            .addAction(0, stopTitle, stopIntent)
            .build()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ensureOverlayAttached(): Boolean {
        val wm = windowManager ?: return false
        if (rootFrame != null) return true
        if (!Settings.canDrawOverlays(this)) return false

        val metrics = resources.displayMetrics
        val initialX = (metrics.widthPixels - dp(68)).coerceAtLeast(0)
        val initialY = dp(160)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialX
            y = initialY
            @Suppress("DEPRECATION")
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        }
        layoutParams = params

        val root = FrameLayout(this)
        val bubble = buildCollapsedBubble(params)
        val panel = buildExpandedPanel(params)
        panel.visibility = View.GONE

        root.addView(bubble)
        root.addView(panel)

        return runCatching {
            wm.addView(root, params)
            rootFrame = root
            bubbleView = bubble
            panelView = panel
            FloatingPairingBridge.setRunning(running = true, expanded = false)
            observeBridgeStatus()
            observeMdnsDiscovery()
            true
        }.getOrElse { e ->
            FloatingPairingBridge.emitResult(
                connected = false,
                isError = true,
                message = e.message ?: "Không thể hiển thị cửa sổ bong bóng nổi."
            )
            false
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildCollapsedBubble(params: WindowManager.LayoutParams): FrameLayout {
        val size = dp(56)
        val container = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(size, size)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#131922"))
                setStroke(dp(2), Color.parseColor("#33B5E5"))
            }
            elevation = dp(8).toFloat()
            contentDescription = "ADB Pairing Bubble"
        }

        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_hand_brand)
            val iconSize = dp(28)
            layoutParams = FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
        }
        container.addView(icon)

        val dot = View(this).apply {
            val dotSize = dp(11)
            layoutParams = FrameLayout.LayoutParams(dotSize, dotSize, Gravity.TOP or Gravity.END).apply {
                topMargin = dp(4)
                marginEnd = dp(4)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#FBBF24"))
                setStroke(dp(1), Color.parseColor("#131922"))
            }
        }
        bubbleStatusDot = dot
        container.addView(dot)

        container.setOnTouchListener(createDragOrClickTouchListener(params) {
            setExpandedState(true)
        })
        return container
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildExpandedPanel(params: WindowManager.LayoutParams): LinearLayout {
        val screenW = resources.displayMetrics.widthPixels
        val panelWidth = minOf(dp(316), (screenW - dp(24)).coerceAtLeast(dp(240)))

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(panelWidth, FrameLayout.LayoutParams.WRAP_CONTENT)
            setPadding(dp(14), dp(12), dp(14), dp(14))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(14).toFloat()
                setColor(Color.parseColor("#131922"))
                setStroke(dp(2), Color.parseColor("#33B5E5"))
            }
            elevation = dp(12).toFloat()
        }

        // Draggable Header
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setPadding(0, 0, 0, dp(8))
        }

        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_hand_brand)
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply {
                marginEnd = dp(8)
            }
        }
        header.addView(logo)

        val titleView = TextView(this).apply {
            text = if (currentLanguage == AppLanguage.VI) "Ghép đôi ADB nhanh" else "Quick ADB Pairing"
            setTextColor(Color.parseColor("#F8FAFC"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(null, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(titleView)

        val minimizeBtn = createHeaderActionButton("−", "#1E293B", "#33B5E5") {
            setExpandedState(false)
        }
        header.addView(minimizeBtn)

        val closeBtn = createHeaderActionButton("✕", "#3B1519", "#F87171") {
            stopSelfCleanly()
        }.apply {
            (layoutParams as LinearLayout.LayoutParams).marginStart = dp(6)
        }
        header.addView(closeBtn)

        header.setOnTouchListener(createDragOrClickTouchListener(params, onClick = null))
        panel.addView(header)

        // KitKat Holo Cyan 2dp divider
        val divider = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(2)
            ).apply {
                bottomMargin = dp(10)
            }
            setBackgroundColor(Color.parseColor("#33B5E5"))
        }
        panel.addView(divider)

        // Port & 6-digit Code row
        val inputRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val portField = createStyledEditText(
            hint = if (currentLanguage == AppLanguage.VI) "Cổng (Port)" else "Pairing Port",
            maxLength = 24,
            allowIpColon = true
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }
        portInput = portField
        inputRow.addView(portField)

        val codeField = createStyledEditText(
            hint = if (currentLanguage == AppLanguage.VI) "Mã 6 số" else "6-Digit Code",
            maxLength = 6,
            allowIpColon = false
        ).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        codeInput = codeField
        inputRow.addView(codeField)
        panel.addView(inputRow)

        // Status text
        val statusText = TextView(this).apply {
            text = if (currentLanguage == AppLanguage.VI) {
                "Giữ nguyên hộp thoại Cài đặt phía sau rồi bấm Ghép đôi."
            } else {
                "Keep the Settings dialog visible behind and tap Pair."
            }
            setTextColor(Color.parseColor("#94A3B8"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
                bottomMargin = dp(10)
            }
        }
        statusLabel = statusText
        panel.addView(statusText)

        // Action Buttons row
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val pairBtn = Button(this).apply {
            text = if (currentLanguage == AppLanguage.VI) "Ghép đôi & Kết nối" else "Pair & Connect"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#0088BB"))
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
            setOnClickListener {
                val p = portInput?.text?.toString().orEmpty()
                val c = codeInput?.text?.toString().orEmpty()
                serviceScope.launch {
                    controller.submitPairAndConnect(p, c, currentLanguage, hostOverride = latestDiscoveredHost)
                }
            }
        }
        submitBtn = pairBtn
        btnRow.addView(pairBtn)

        val openAppBtn = Button(this).apply {
            text = if (currentLanguage == AppLanguage.VI) "Về app" else "Open App"
            isAllCaps = false
            setTextColor(Color.parseColor("#33B5E5"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(8).toFloat()
                setColor(Color.parseColor("#1E293B"))
                setStroke(dp(1), Color.parseColor("#33B5E5"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                dp(42)
            ).apply {
                marginStart = dp(8)
            }
            setPadding(dp(12), 0, dp(12), 0)
            visibility = View.GONE
            setOnClickListener {
                startActivity(
                    Intent(this@FloatingPairingService, MainActivity::class.java).apply {
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                    }
                )
                stopSelfCleanly()
            }
        }
        returnAppBtn = openAppBtn
        btnRow.addView(openAppBtn)

        panel.addView(btnRow)
        return panel
    }

    private fun createHeaderActionButton(
        label: String,
        bgHex: String,
        fgHex: String,
        onClick: () -> Unit
    ): TextView = TextView(this).apply {
        text = label
        gravity = Gravity.CENTER
        setTextColor(Color.parseColor(fgHex))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTypeface(null, Typeface.BOLD)
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            setColor(Color.parseColor(bgHex))
        }
        layoutParams = LinearLayout.LayoutParams(dp(30), dp(30))
        setOnClickListener { onClick() }
    }

    private fun createStyledEditText(
        hint: String,
        maxLength: Int,
        allowIpColon: Boolean
    ): EditText = EditText(this).apply {
        this.hint = hint
        setHintTextColor(Color.parseColor("#94A3B8"))
        setTextColor(Color.parseColor("#F8FAFC"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.MONOSPACE
        isSingleLine = true
        filters = arrayOf(InputFilter.LengthFilter(maxLength))
        inputType = InputType.TYPE_CLASS_NUMBER
        if (allowIpColon) {
            keyListener = DigitsKeyListener.getInstance("0123456789.:")
        }
        setPadding(dp(10), dp(10), dp(10), dp(10))
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            setColor(Color.parseColor("#1B2533"))
            setStroke(dp(1), Color.parseColor("#475569"))
        }
    }

    private fun setExpandedState(expanded: Boolean) {
        val wm = windowManager ?: return
        val root = rootFrame ?: return
        val params = layoutParams ?: return
        val bubble = bubbleView ?: return
        val panel = panelView ?: return

        isExpanded = expanded
        FloatingPairingBridge.setExpanded(expanded)

        if (expanded) {
            bubble.visibility = View.GONE
            panel.visibility = View.VISIBLE
            params.flags = WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            val metrics = resources.displayMetrics
            params.x = ((metrics.widthPixels - dp(316)) / 2).coerceAtLeast(dp(12))
            params.y = params.y.coerceIn(dp(40), (metrics.heightPixels / 2).coerceAtLeast(dp(80)))
            runCatching { wm.updateViewLayout(root, params) }
            portInput?.requestFocus()
            portInput?.post {
                val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(portInput, InputMethodManager.SHOW_IMPLICIT)
            }
        } else {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(root.windowToken, 0)
            panel.visibility = View.GONE
            bubble.visibility = View.VISIBLE
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            val metrics = resources.displayMetrics
            params.x = (metrics.widthPixels - dp(68)).coerceAtLeast(0)
            runCatching { wm.updateViewLayout(root, params) }
        }
    }

    private fun observeMdnsDiscovery() {
        val discovery = LocalAdbManager.getInstance(applicationContext).discoveryGateway
        discovery.startDiscovery(includePairing = true, includeConnect = true)
        discoveryObserverJob?.cancel()
        discoveryObserverJob = serviceScope.launch {
            discovery.state.collectLatest { st ->
                FloatingPairingBridge.updateDiscoveredEndpoints(
                    pairingPort = st.pairingEndpoint?.port,
                    connectPort = st.connectEndpoint?.port
                )
                val endpoint = st.pairingEndpoint
                if (endpoint != null) {
                    latestDiscoveredHost = endpoint.host
                    val currentPortText = portInput?.text?.toString().orEmpty().trim()
                    if (currentPortText.isEmpty()) {
                        portInput?.setText(endpoint.port.toString())
                        codeInput?.requestFocus()
                    }
                    if (!FloatingPairingBridge.status.value.isBusy && !FloatingPairingBridge.status.value.isConnected) {
                        statusLabel?.text = if (currentLanguage == AppLanguage.VI) {
                            "Đã tự nhận cổng ${endpoint.port}! Chỉ cần nhập mã 6 số."
                        } else {
                            "Auto-detected port ${endpoint.port}! Just enter the 6-digit code."
                        }
                        statusLabel?.setTextColor(Color.parseColor("#33B5E5"))
                    }
                }
            }
        }
    }

    private fun observeBridgeStatus() {
        bridgeObserverJob?.cancel()
        bridgeObserverJob = serviceScope.launch {
            FloatingPairingBridge.status.collectLatest { st ->
                submitBtn?.isEnabled = !st.isBusy
                if (st.statusMessage.isNotBlank()) {
                    statusLabel?.text = st.statusMessage
                    val color = when {
                        st.isConnected -> "#4ADE80"
                        st.isError -> "#F87171"
                        st.isBusy -> "#33B5E5"
                        else -> "#94A3B8"
                    }
                    statusLabel?.setTextColor(Color.parseColor(color))
                }
                returnAppBtn?.visibility = if (st.isConnected) View.VISIBLE else View.GONE

                val dotColor = when {
                    st.isConnected -> "#4ADE80"
                    st.isError -> "#F87171"
                    st.isBusy -> "#33B5E5"
                    else -> "#FBBF24"
                }
                (bubbleStatusDot?.background as? GradientDrawable)?.setColor(Color.parseColor(dotColor))
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createDragOrClickTouchListener(
        params: WindowManager.LayoutParams,
        onClick: (() -> Unit)?
    ): View.OnTouchListener {
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var startX = 0
        var startY = 0
        var downRawX = 0f
        var downRawY = 0f
        var moved = false

        return View.OnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    downRawX = event.rawX
                    downRawY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        moved = true
                    }
                    if (moved) {
                        params.x = (startX + dx).coerceAtLeast(0)
                        params.y = (startY + dy).coerceAtLeast(0)
                        val wm = windowManager
                        val root = rootFrame
                        if (wm != null && root != null) {
                            runCatching { wm.updateViewLayout(root, params) }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        onClick?.invoke()
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun detachOverlay() {
        val wm = windowManager
        val root = rootFrame
        if (wm != null && root != null) {
            runCatching { wm.removeViewImmediate(root) }
        }
        rootFrame = null
        bubbleView = null
        panelView = null
        bubbleStatusDot = null
        statusLabel = null
        portInput = null
        codeInput = null
        submitBtn = null
        returnAppBtn = null
    }

    private fun readSavedLanguage(): AppLanguage {
        val prefs = getSharedPreferences("xach_and_go_prefs", Context.MODE_PRIVATE)
        return if (prefs.getString("app_language", "vi") == AppLanguage.EN.code) {
            AppLanguage.EN
        } else {
            AppLanguage.VI
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    companion object {
        const val ACTION_START = "vn.droidtune.adb.action.START_PAIR_BUBBLE"
        const val ACTION_EXPAND = "vn.droidtune.adb.action.EXPAND_PAIR_BUBBLE"
        const val ACTION_COLLAPSE = "vn.droidtune.adb.action.COLLAPSE_PAIR_BUBBLE"
        const val ACTION_STOP = "vn.droidtune.adb.action.STOP_PAIR_BUBBLE"

        const val EXTRA_START_EXPANDED = "extra_start_expanded"
        const val EXTRA_LANGUAGE = "extra_language"

        private const val CHANNEL_ID = "xach_go_pairing_bubble"
        private const val NOTIFICATION_ID = 4401

        fun startIntent(
            context: Context,
            language: AppLanguage,
            startExpanded: Boolean = false
        ): Intent = Intent(context, FloatingPairingService::class.java).apply {
            action = ACTION_START
            putExtra(EXTRA_LANGUAGE, language.code)
            putExtra(EXTRA_START_EXPANDED, startExpanded)
        }

        fun stopIntent(context: Context): Intent =
            Intent(context, FloatingPairingService::class.java).apply {
                action = ACTION_STOP
            }
    }
}
