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
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import com.carromguide.app.CarromAimGuideApp
import com.carromguide.app.R
import com.carromguide.app.rendering.AimGuideBuilder
import com.carromguide.app.rendering.GuideCanvasPainter
import com.carromguide.app.rendering.GuideInput
import com.carromguide.app.rendering.GuidePlan
import com.carromguide.engine.AimSettings
import com.carromguide.engine.BoardGeometry
import com.carromguide.engine.BoardQuad
import com.carromguide.engine.PieceKind
import com.carromguide.engine.Vec2
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Foreground service providing:
 * 1. One-tap MANUAL 4-POCKET LOCK (drag P1..P4 circles directly over the game's pockets, tap SAVE).
 *    Saved permanently in SettingsStore so the 4 pockets NEVER shift or wobble again!
 * 2. Floating touchable filter bar: `ALL | W | R | B | SET` (touches everywhere else pass through).
 * 3. Drag-only aiming trigger: trajectory lines activate ONLY when the user drags/aims the striker!
 */
class LiveOverlayService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var handlerThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private var windowManager: WindowManager? = null
    private var overlayView: OverlayCanvasView? = null
    private var calibrationView: PocketCalibrationOverlayView? = null
    private var controlBarView: LinearLayout? = null
    private val filterButtons = mutableMapOf<PieceKind?, TextView>()
    private var lockButton: TextView? = null

    @Volatile private var selectedFilter: PieceKind? = null
    @Volatile private var isCalibrating: Boolean = false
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
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((8 * density).toInt(), (4 * density).toInt(), (8 * density).toInt(), (4 * density).toInt())
            background = GradientDrawable().apply {
                setColor(0xE00A0C0B.toInt())
                cornerRadius = 20f * density
                setStroke((1.5f * density).toInt(), 0xAAC6FF3D.toInt())
            }
        }

        val options = listOf<Pair<PieceKind?, String>>(
            null to "ALL",
            PieceKind.WHITE to "W",
            PieceKind.QUEEN to "R",
            PieceKind.BLACK to "B"
        )

        filterButtons.clear()
        for ((kind, label) in options) {
            val tv = TextView(this).apply {
                text = label
                textSize = 11.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                gravity = Gravity.CENTER
                setPadding((9 * density).toInt(), (4 * density).toInt(), (9 * density).toInt(), (4 * density).toInt())
                setOnClickListener {
                    selectedFilter = kind
                    updateFilterChipStyles()
                }
            }
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = (2 * density).toInt()
                marginEnd = (2 * density).toInt()
            }
            bar.addView(tv, lp)
            filterButtons[kind] = tv
        }

        // Manual 4-Pocket Lock button: SET <-> SAVE
        val setBtn = TextView(this).apply {
            text = "SET"
            textSize = 11f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding((10 * density).toInt(), (4 * density).toInt(), (10 * density).toInt(), (4 * density).toInt())
            setOnClickListener { togglePocketCalibration() }
        }
        val setLp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            marginStart = (6 * density).toInt()
            marginEnd = (2 * density).toInt()
        }
        bar.addView(setBtn, setLp)
        lockButton = setBtn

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
            x = (10 * density).toInt()
            y = (42 * density).toInt()
        }
        windowManager?.addView(bar, barParams)
        controlBarView = bar
    }

    private fun togglePocketCalibration() {
        val app = application as CarromAimGuideApp
        if (!isCalibrating) {
            isCalibrating = true
            val initialQuad = app.settingsStore.lockedQuad.value
                ?: lastAnalysis?.quadNormalized
                ?: BoardQuad(
                    topLeft = Vec2(0.08, 0.22),
                    topRight = Vec2(0.92, 0.22),
                    bottomRight = Vec2(0.92, 0.76),
                    bottomLeft = Vec2(0.08, 0.76)
                )
            val calView = PocketCalibrationOverlayView(this, initialQuad)
            val calParams = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.START
            }
            windowManager?.addView(calView, calParams)
            calibrationView = calView
            // Bring control bar above calibration view so user can tap SAVE!
            controlBarView?.let { bar ->
                runCatching {
                    val lp = bar.layoutParams
                    windowManager?.removeView(bar)
                    windowManager?.addView(bar, lp)
                }
            }
        } else {
            isCalibrating = false
            calibrationView?.let { cal ->
                val quad = cal.getNormalizedQuad()
                if (quad.isConvex) {
                    app.settingsStore.setLockedQuad(quad)
                }
                runCatching { windowManager?.removeView(cal) }
            }
            calibrationView = null
        }
        updateFilterChipStyles()
    }

    private fun updateFilterChipStyles() {
        val density = resources.displayMetrics.density
        val app = application as CarromAimGuideApp
        val hasLock = app.settingsStore.lockedQuad.value != null

        for ((kind, tv) in filterButtons) {
            val active = kind == selectedFilter
            val activeColor = when (kind) {
                PieceKind.QUEEN -> 0xFFFF6BCE.toInt()
                PieceKind.WHITE -> 0xFFFFFFFF.toInt()
                PieceKind.BLACK -> 0xFF9DB9FF.toInt()
                else -> 0xFFC6FF3D.toInt()
            }
            tv.setTextColor(if (active) 0xFF0A0C0B.toInt() else 0xFFFFFFFF.toInt())
            tv.background = GradientDrawable().apply {
                setColor(if (active) activeColor else 0x33FFFFFF)
                cornerRadius = 12f * density
            }
        }

        lockButton?.let { btn ->
            btn.text = when {
                isCalibrating -> "SAVE"
                hasLock -> "LOCKED"
                else -> "SET"
            }
            val bgColor = when {
                isCalibrating -> 0xFFC6FF3D.toInt()
                hasLock -> 0xFF5CE1E6.toInt()
                else -> 0xFFFFC857.toInt()
            }
            btn.setTextColor(0xFF0A0C0B.toInt())
            btn.background = GradientDrawable().apply {
                setColor(bgColor)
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
                if (isCalibrating || isAnalyzing || now - lastAnalyzeMs < 75L) {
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
                    val lockedQuad = app.settingsStore.lockedQuad.value
                    val activeFilter = selectedFilter

                    val analysis = LiveFrameAnalyzer.analyze(
                        frame = cropped,
                        settings = settings,
                        previous = lastAnalysis,
                        targetFilter = activeFilter,
                        lockedQuadNorm = lockedQuad
                    )
                    cropped.recycle()
                    lastAnalysis = analysis
                    _latestResult.value = analysis

                    val visibleCoins = if (activeFilter != null) {
                        analysis.coins.filter { it.kind == activeFilter }
                    } else analysis.coins

                    val normQuad = lockedQuad ?: analysis.quadNormalized
                    val plan = if (normQuad != null) {
                        val quadPx = normQuad.scaled(Vec2(screenW.toDouble(), screenH.toDouble()))
                        val geom = BoardGeometry.create(quadPx)
                        if (geom != null) {
                            AimGuideBuilder.build(
                                GuideInput(
                                    geometry = geom,
                                    striker = analysis.striker,
                                    coins = visibleCoins,
                                    targetCoinId = analysis.activeSolution?.firstHitCoinId,
                                    selectedPocketIndex = analysis.activeSolution?.pottedPocketIndex,
                                    aimAngle = analysis.activeAimAngle ?: -Math.PI / 2.0,
                                    solution = analysis.activeSolution, // ONLY non-null when dragging/aiming striker!
                                    settings = settings,
                                    showHandle = false,
                                    pocketsOverride = analysis.pockets
                                ),
                                unit = metrics.density
                            )
                        } else GuidePlan()
                    } else GuidePlan()

                    val lockTag = if (lockedQuad != null) "FIXED" else "AUTO"
                    val badge = when {
                        analysis.striker != null && analysis.isLiveArrowDetected -> {
                            val w = analysis.coins.count { it.kind == PieceKind.WHITE }
                            val r = analysis.coins.count { it.kind == PieceKind.QUEEN }
                            val b = analysis.coins.count { it.kind == PieceKind.BLACK }
                            "AIM LIVE · W:$w R:$r B:$b"
                        }
                        analysis.striker != null -> "$lockTag · Striker OK (drag to aim)"
                        lockedQuad != null -> "$lockTag · Drag striker onto board"
                        else -> "Tap SET to lock 4 pockets"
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
        calibrationView?.let { runCatching { windowManager?.removeView(it) } }
        calibrationView = null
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

    /** Interactive full-screen overlay letting the user drag 4 corner circles onto the exact pockets. */
    private class PocketCalibrationOverlayView(
        context: Context,
        initialNorm: BoardQuad
    ) : View(context) {
        private var tl = initialNorm.topLeft
        private var tr = initialNorm.topRight
        private var br = initialNorm.bottomRight
        private var bl = initialNorm.bottomLeft
        private var activeIndex = -1
        private val density = context.resources.displayMetrics.density

        private val dimPaint = Paint().apply { color = 0x55000000 }
        private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFF5CE1E6.toInt()
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
            pathEffect = DashPathEffect(floatArrayOf(12f * density, 8f * density), 0f)
        }
        private val handleFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x885CE1E6.toInt()
            style = Paint.Style.FILL
        }
        private val handleStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
        }
        private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = 13f * density
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setShadowLayer(6f, 0f, 1f, 0xFF000000.toInt())
        }

        fun getNormalizedQuad(): BoardQuad = BoardQuad(tl, tr, br, bl)

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            canvas.drawRect(0f, 0f, w, h, dimPaint)

            val pts = listOf(tl, tr, br, bl).map { Vec2(it.x * w, it.y * h) }
            val path = Path().apply {
                moveTo(pts[0].x.toFloat(), pts[0].y.toFloat())
                lineTo(pts[1].x.toFloat(), pts[1].y.toFloat())
                lineTo(pts[2].x.toFloat(), pts[2].y.toFloat())
                lineTo(pts[3].x.toFloat(), pts[3].y.toFloat())
                close()
            }
            canvas.drawPath(path, edgePaint)

            val names = listOf("P1", "P2", "P4", "P3")
            val r = 24f * density
            for (i in pts.indices) {
                val p = pts[i]
                canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r, handleFill)
                canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), r, handleStroke)
                canvas.drawText(names[i], p.x.toFloat(), p.y.toFloat() + 5f * density, labelPaint)
            }

            canvas.drawText(
                "Drag P1–P4 onto the 4 pockets, then tap SAVE",
                w / 2f,
                h * 0.14f,
                labelPaint
            )
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            val w = width.toDouble().coerceAtLeast(1.0)
            val h = height.toDouble().coerceAtLeast(1.0)
            val nx = (event.x / w).coerceIn(0.01, 0.99)
            val ny = (event.y / h).coerceIn(0.01, 0.99)
            val pt = Vec2(nx, ny)

            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    val corners = listOf(tl, tr, br, bl)
                    val nearest = corners.indices.minByOrNull { corners[it].distance(pt) } ?: -1
                    activeIndex = if (nearest != -1 && corners[nearest].distance(pt) < 0.15) nearest else -1
                    return activeIndex != -1
                }
                MotionEvent.ACTION_MOVE -> {
                    when (activeIndex) {
                        0 -> tl = pt
                        1 -> tr = pt
                        2 -> br = pt
                        3 -> bl = pt
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    activeIndex = -1
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }

    private class OverlayCanvasView(context: Context) : View(context) {
        private var currentPlan: GuidePlan = GuidePlan()
        private var currentSettings: AimSettings = (context.applicationContext as CarromAimGuideApp).settingsStore.settings.value
        private var statusText: String = "Tap SET to lock 4 pockets"
        private var density: Float = 2.5f

        private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC0A0C0B.toInt() }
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

        fun updatePlan(plan: GuidePlan, settings: AimSettings, badge: String, screenDensity: Float) {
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
            val padX = 12f * density
            textPaint.textSize = 11f * density
            val textW = textPaint.measureText(statusText)
            val left = 12f * density
            val top = 98f * density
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
