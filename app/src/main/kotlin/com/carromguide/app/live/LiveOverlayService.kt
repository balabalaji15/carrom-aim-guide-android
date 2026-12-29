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
import android.graphics.PixelFormat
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
 * board/coins/striker on a background thread, and renders a hardware-accelerated,
 * touch-through transparent overlay right over gameplay via [WindowManager].
 */
class LiveOverlayService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var handlerThread: HandlerThread? = null
    private var bgHandler: Handler? = null

    private var windowManager: WindowManager? = null
    private var overlayView: OverlayCanvasView? = null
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

        // Capture at half resolution for ultra-smooth low-latency analysis.
        val captureW = (screenW / 2).coerceAtLeast(360)
        val captureH = (screenH / 2).coerceAtLeast(640)

        handlerThread = HandlerThread("CarromLiveAnalyzer").apply { start() }
        bgHandler = Handler(handlerThread!!.looper)

        imageReader = ImageReader.newInstance(captureW, captureH, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ reader ->
                val image = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
                val now = System.currentTimeMillis()
                if (isAnalyzing || now - lastAnalyzeMs < 140L) {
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
                    val analysis = LiveFrameAnalyzer.analyze(cropped, settings, lastAnalysis)
                    cropped.recycle()
                    lastAnalysis = analysis
                    _latestResult.value = analysis

                    val normQuad = analysis.quadNormalized
                    val plan = if (normQuad != null) {
                        val quadPx = normQuad.scaled(Vec2(screenW.toDouble(), screenH.toDouble()))
                        val geom = BoardGeometry.create(quadPx)
                        if (geom != null) {
                            AimGuideBuilder.build(
                                GuideInput(
                                    geometry = geom,
                                    striker = analysis.striker,
                                    coins = analysis.coins,
                                    targetCoinId = analysis.primary?.coinId,
                                    selectedPocketIndex = analysis.primary?.pocketIndex,
                                    aimAngle = analysis.primary?.aimAngle ?: -Math.PI / 2.0,
                                    solution = analysis.primary?.autoAim?.solution,
                                    settings = settings,
                                    showHandle = false
                                ),
                                unit = metrics.density
                            )
                        } else GuidePlan()
                    } else GuidePlan()

                    overlayView?.post { overlayView?.updatePlan(plan, settings) }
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

        fun updatePlan(plan: GuidePlan, settings: com.carromguide.engine.AimSettings) {
            currentPlan = plan
            currentSettings = settings
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            if (!currentPlan.isEmpty) {
                GuideCanvasPainter.drawOnAndroidCanvas(canvas, currentPlan, currentSettings)
            }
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
