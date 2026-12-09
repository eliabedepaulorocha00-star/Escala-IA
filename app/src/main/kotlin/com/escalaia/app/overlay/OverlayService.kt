package com.escalaia.app.overlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.ServiceCompat
import com.escalaia.app.R
import com.escalaia.app.data.SettingsRepository
import com.escalaia.app.system.DeviceMonitor
import com.escalaia.app.system.ForegroundApp
import com.escalaia.core.AppSettings
import com.escalaia.core.Preset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Bolha flutuante com métricas e presets. Usa Views simples: leve e sem LifecycleOwner artificial.
 * A janela ocupa só o próprio tamanho, então não bloqueia toques no resto da tela.
 */
class OverlayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var repository: SettingsRepository
    private lateinit var windows: WindowManager
    private var root: LinearLayout? = null
    private var status: TextView? = null
    private var menu: LinearLayout? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP || !Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 1, notification(), type)
        if (root == null) show()
        return START_NOT_STICKY
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("overlay", "Painel flutuante", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(
            this, 0, Intent(this, OverlayService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, "overlay")
            .setSmallIcon(R.drawable.ic_dashboard)
            .setContentTitle("Painel flutuante ativo")
            .addAction(Notification.Action.Builder(null, "Fechar", stop).build())
            .build()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun show() {
        windows = getSystemService(WindowManager::class.java)
        repository = SettingsRepository(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 24; y = 200 }

        val label = text("…")
        val options = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        Preset.entries.forEach { preset ->
            options.addView(text(preset.label).apply {
                setOnClickListener {
                    it.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                    scope.launch { repository.update { s -> s.copy(config = preset.config, presetId = preset.id) } }
                    options.visibility = View.GONE
                }
            })
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply { cornerRadius = 28f; setColor(Color.argb(220, 14, 17, 22)) }
            addView(label)
            addView(options)
        }

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        label.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX; downY = event.rawY; startX = params.x; startY = params.y; dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downX
                    val dy = event.rawY - downY
                    if (dragging || abs(dx) > slop || abs(dy) > slop) {
                        dragging = true
                        params.x = startX + dx.toInt()
                        params.y = startY + dy.toInt()
                        windows.updateViewLayout(box, params)
                    }
                }
                MotionEvent.ACTION_UP -> if (!dragging) {
                    view.performClick()
                    options.visibility = if (options.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                }
            }
            true
        }

        windows.addView(box, params)
        root = box
        status = label
        menu = options
        startUpdates()
    }

    private fun startUpdates() {
        val monitor = DeviceMonitor(this)
        val foreground = ForegroundApp(this)
        scope.launch {
            while (isActive) {
                val (telemetry, app) = withContext(Dispatchers.Default) { monitor.sample() to foreground.current() }
                val settings: AppSettings = repository.settings.first()
                val rule = settings.appRules.firstOrNull { it.packageName == app }
                val preset = Preset.byId(rule?.presetId ?: settings.presetId)?.label ?: "Manual"
                val temp = telemetry.device.batteryTempC?.let { "%.1f °C".format(it) } ?: "-- °C"
                status?.text = "$temp · ${telemetry.appMemoryMb} MB\n$preset${if (rule != null) " (regra)" else ""}"
                delay(2_000)
            }
        }
    }

    private fun text(value: String) = TextView(this).apply {
        text = value
        setTextColor(Color.WHITE)
        textSize = 13f
        fontFeatureSettings = "tnum"
        setPadding(28, 18, 28, 18)
        minHeight = (48 * resources.displayMetrics.density).toInt()
    }

    override fun onDestroy() {
        scope.cancel()
        root?.let { windows.removeView(it) }
        root = null
        status = null
        menu = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.escalaia.app.STOP_OVERLAY"
    }
}
