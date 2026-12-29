package com.carromguide.app.live

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.carromguide.app.CarromAimGuideApp
import com.carromguide.app.R
import com.carromguide.app.rendering.AimGuideBuilder
import com.carromguide.app.rendering.GuideCanvasPainter
import com.carromguide.app.rendering.GuideInput
import com.carromguide.app.rendering.GuidePlan
import com.carromguide.engine.BoardGeometry
import com.carromguide.engine.Vec2
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Foreground service that captures the screen via [MediaProjection], detects the carrom
 * board/coins/striker (largest disc) and live aim arrow direction at ~13 FPS, and renders
 * a smooth, touch-through transparent overlay right over gameplay via [WindowManager].
 */
class LiveOverlayService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var handlerThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private var windowManager: WindowManager? = null
    private var overlayView: OverlayCanvasView? = null
    private var controlBarView: android.widget.LinearLayout? = null
    private val filterButtons = mutableMapOf<com.carromguide.engine.PieceKind?, android.widget.TextView>()
    @Volatile private var selectedFilter: com.carromguide.engine.PieceKind? = null
    private var lastAnalysis: LiveAnalysisResult? = null
    private var isAnalyzing = false
    private var lastAnalyzeMs = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_DATA)
                }
                if (resultCode != Activity.RESULT_OK || data == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                startForeground(NOTIFICATION_ID, buildNotification())
                startOverlay()
                startProjection(resultCode, data)
                _isRunning.value = true
            }
        }
        return START_NOT_STICKY
    }

    private fun startOverlay() {
        if (overlayView != null) return
        val view = OverlayCanvasView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        windowManager?.addView(view, params)
        overlayView = view
        startControlBar()
    }

    private fun startControlBar() {
        if (controlBarView != null) return
        val density = resources.displayMetrics.density
        val bar = android.widget.LinearLayout(this).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * density).toInt(), (4 * density).toInt(), (8 * density).toInt(), (4 * density).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xD80A0C0B.toInt())
                cornerRadius = 20f * density
                setStroke((1.5f * density).toInt(), 0xAAC6FF3D.toInt())
            }
        }

        val options = listOf<Pair<com.carromguide.engine.PieceKind?, String>>(
            null to "ALL",
            com.carromguide.engine.PieceKind.WHITE to "W",
            com.carromguide.engine.PieceKind.QUEEN to "R",
            com.carromguide.engine.PieceKind.BLACK to "B"
        )

        filterButtons.clear()
        for ((kind, label) in options) {
            val tv = android.widget.TextView(this).apply {
                text = label
                textSize = 12f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding((10 * density).toInt(), (4 * density).toInt(), (10 * density).toInt(), (4 * density).toInt())
                setOnClickListener {
                    selectedFilter = kind
                    updateFilterChipStyles()
                }
            }
            val lp = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = (3 * density).toInt()
                marginEnd = (3 * density).toInt()
            }
            bar.addView(tv, lp)
            filterButtons[kind] = tv
        }
        updateFilterChipStyles()

        val barParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (12 * density).toInt()
            y = (42 * density).toInt()
        }
        windowManager?.addView(bar, barParams)
        controlBarView = bar
    }

    private fun updateFilterChipStyles() {
        val density = resources.displayMetrics.density
        for ((kind, tv) in filterButtons) {
            val active = kind == selectedFilter
            val activeColor = when (kind) {
                com.carromguide.engine.PieceKind.QUEEN -> 0xFFFF6BCE.toInt()
                com.carromguide.engine.PieceKind.WHITE -> 0xFFFFFFFF.toInt()
                com.carromguide.engine.PieceKind.BLACK -> 0xFF9DB9FF.toInt()
                else -> 0xFFC6FF3D.toInt()
            }
            tv.setTextColor(if (active) 0xFF0A0C0B.toInt() else 0xFFFFFFFF.toInt())
            tv.background = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (active) activeColor else 0x33FFFFFF)
                cornerRadius = 12f * density
            }
        }
    }

    private fun startProjection(resultCode: Int, data: Intent) {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val projection = mpm.getMediaProjection(resultCode, data) ?: run {
            stopSelf()
            return
        }
        mediaProjection = projection
        projection.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                stopSelf()
            }
        }, null)

        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        windowManager?.defaultDisplay?.getRealMetrics(metrics)
        val screenW = metrics.widthPixels.coerceAtLeast(360)
        val screenH = metrics.heightPixels.coerceAtLeast(640)
        val density = metrics.densityDpi

        val captureW = (screenW / 2).coerceAtLeast(360)
        val captureH = (screenH / 2).coerceAtLeast(640)

        handlerThread = HandlerThread("CarromLiveAnalyzer").apply { start() }
        bgHandler = Handler(handlerThread!!.looper)

        imageReader = ImageReader.newInstance(captureW, captureH, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ reader ->
                val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                val now = System.currentTimeMillis()
                // Fast ~75ms throttle (~13 FPS) for smooth live striker/arrow tracking.
                if (isAnalyzing || now - lastAnalyzeMs < 75L) {
                    image.close()
                    return@setOnImageAvailableListener
                }
                isAnalyzing = true
                lastAnalyzeMs = now
                try {
                    val plane = image.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * image.width
                    val padded = Bitmap.createBitmap(
                        image.width + rowPadding / pixelStride,
                        image.height,
                        Bitmap.Config.ARGB_8888
                    )
                    padded.copyPixelsFromBuffer(buffer)
                    val cropped = if (padded.width != image.width) {
                        Bitmap.createBitmap(padded, 0, 0, image.width, image.height).also { padded.recycle() }
                    } else padded

                    val app = application as CarromAimGuideApp
                    val settings = app.settingsStore.settings.value
                    val activeFilter = selectedFilter
                    val analysis = LiveFrameAnalyzer.analyze(cropped, settings, lastAnalysis, activeFilter)
                    cropped.recycle()
                    lastAnalysis = analysis
                    _latestResult.value = analysis

                    val visibleCoins = if (activeFilter != null) {
                        analysis.coins.filter { it.kind == activeFilter }
                    } else analysis.coins

                    val normQuad = analysis.quadNormalized
                    val plan = if (normQuad != null) {
                        val quadPx = normQuad.scaled(Vec2(screenW.toDouble(), screenH.toDouble()))
                        val geom = BoardGeometry.create(quadPx)
                        if (geom != null) {
                            AimGuideBuilder.build(
                                GuideInput(
                                    geometry = geom,
                                    striker = analysis.striker,
                                    coins = visibleCoins,
                                    targetCoinId = analysis.activeSolution?.firstHitCoinId ?: analysis.primary?.coinId,
                                    selectedPocketIndex = analysis.activeSolution?.pottedPocketIndex ?: analysis.primary?.pocketIndex,
                                    aimAngle = analysis.activeAimAngle ?: -Math.PI / 2.0,
                                    solution = analysis.activeSolution,
                                    settings = settings,
                                    showHandle = false,
                                    pocketsOverride = analysis.pockets
                                ),
                                unit = metrics.density
                            )
                        } else GuidePlan()
                    } else GuidePlan()

                    val badge = if (analysis.striker != null) {
                        val mode = if (analysis.isLiveArrowDetected) "AIM LIVE" else "LOCKED"
                        val wCount = analysis.coins.count { it.kind == com.carromguide.engine.PieceKind.WHITE }
                        val qCount = analysis.coins.count { it.kind == com.carromguide.engine.PieceKind.QUEEN }
                        val bCount = analysis.coins.count { it.kind == com.carromguide.engine.PieceKind.BLACK }
                        "$mode · W:$wCount R:$qCount B:$bCount"
                    } else {
                        "Scanning round coins…"
                    }

                    overlayView?.post { overlayView?.updatePlan(plan, settings, badge, metrics.density) }
                } catch (_: Exception) {
                    // Ignore transient frame errors.
                } finally {
                    image.close()
                    isAnalyzing = false
                }
            }, bgHandler)
        }

        virtualDisplay = projection.createVirtualDisplay(
            "CarromAimGuideCapture",
            captureW,
            captureH,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            bgHandler
        )
    }

    override fun onDestroy() {
        _isRunning.value = false
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
        handlerThread?.quitSafely()
        overlayView?.let { runCatching { windowManager?.removeView(it) } }
        overlayView = null
        controlBarView?.let { runCatching { windowManager?.removeView(it) } }
        controlBarView = null
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.live_notification_channel),
            NotificationManager.IMPORTANCE_LOW
        )
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.live_notification_title))
            .setContentText(getString(R.string.live_notification_text))
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()

    private class OverlayCanvasView(context: Context) : View(context) {
        private var currentPlan: GuidePlan = GuidePlan()
        private var currentSettings = (context.applicationContext as CarromAimGuideApp).settingsStore.settings.value
        private var statusText: String = "Scanning board…"
        private var density: Float = 2.5f

        private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xB80A0C0B.toInt()
        }
        private val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = 0xAAC6FF3D.toInt()
            strokeWidth = 2.5f
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.LEFT
        }

        fun updatePlan(
            plan: GuidePlan,
            settings: com.carromguide.engine.AimSettings,
            badge: String,
            screenDensity: Float
        ) {
            currentPlan = plan
            currentSettings = settings
            statusText = badge
            density = screenDensity
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!currentPlan.isEmpty) {
                GuideCanvasPainter.drawOnAndroidCanvas(canvas, currentPlan, currentSettings)
            }
            // Subtle floating live status pill
            val padX = 12f * density
            val padY = 6f * density
            textPaint.textSize = 11.5f * density
            val textW = textPaint.measureText(statusText)
            val left = 14f * density
            val top = 44f * density
            val rect = RectF(left, top, left + textW + padX * 2f, top + 24f * density)
            canvas.drawRoundRect(rect, 12f * density, 12f * density, pillPaint)
            canvas.drawRoundRect(rect, 12f * density, 12f * density, pillStroke)
            canvas.drawText(statusText, left + padX, top + 16f * density, textPaint)
        }
    }

    companion object {
        const val ACTION_START = "com.carromguide.app.START_LIVE"
        const val ACTION_STOP = "com.carromguide.app.STOP_LIVE"
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_DATA = "data"
        private const val CHANNEL_ID = "carrom_live_overlay"
        private const val NOTIFICATION_ID = 1001

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        private val _latestResult = MutableStateFlow(LiveAnalysisResult())
        val latestResult: StateFlow<LiveAnalysisResult> = _latestResult.asStateFlow()

        fun start(context: Context, resultCode: Int, data: Intent) {
            val intent = Intent(context, LiveOverlayService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_CODE, resultCode)
                putExtra(EXTRA_DATA, data)
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, LiveOverlayService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
