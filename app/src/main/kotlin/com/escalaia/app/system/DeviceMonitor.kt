package com.escalaia.app.system

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.Debug
import android.os.PowerManager
import android.os.Process
import android.os.SystemClock
import com.escalaia.core.DeviceState

data class Telemetry(
    val device: DeviceState = DeviceState(),
    /** Previsão de folga térmica (API 30+): 1.0 = limite de throttling severo. */
    val thermalHeadroom: Float? = null,
    val appMemoryMb: Int = 0,
    val freeMemoryMb: Int = 0,
    /** CPU usada por ESTE app, em % de todos os núcleos. */
    val appCpuPercent: Int = 0,
)

/** Só usa APIs públicas. Carga de GPU e FPS de outros apps não estão disponíveis. */
class DeviceMonitor(private val context: Context) {
    private val power = context.getSystemService(PowerManager::class.java)
    private val activity = context.getSystemService(ActivityManager::class.java)
    private var lastCpu = Process.getElapsedCpuTime()
    private var lastWall = SystemClock.elapsedRealtime()
    private var lastHeadroomAt = 0L
    private var headroom: Float? = null

    fun sample(): Telemetry {
        // Broadcast "sticky": registrar sem receiver devolve o último valor.
        val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val temp = battery?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
            ?.takeIf { it != Int.MIN_VALUE }?.div(10f)
        val plugged = (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0

        val now = SystemClock.elapsedRealtime()
        // getThermalHeadroom retorna NaN se chamado com muita frequência.
        if (Build.VERSION.SDK_INT >= 30 && now - lastHeadroomAt >= 10_000) {
            lastHeadroomAt = now
            headroom = power.getThermalHeadroom(10).takeUnless { it.isNaN() }
        }

        val cpu = Process.getElapsedCpuTime()
        val cores = Runtime.getRuntime().availableProcessors()
        val cpuPercent = ((cpu - lastCpu) * 100 / ((now - lastWall).coerceAtLeast(1) * cores)).toInt().coerceIn(0, 100)
        lastCpu = cpu
        lastWall = now

        val memory = ActivityManager.MemoryInfo().also { activity.getMemoryInfo(it) }
        return Telemetry(
            device = DeviceState(
                batteryTempC = temp,
                thermalStatus = power.currentThermalStatus,
                batteryPercent = if (level >= 0 && scale > 0) level * 100 / scale else 100,
                charging = plugged,
                systemPowerSave = power.isPowerSaveMode,
            ),
            thermalHeadroom = headroom,
            appMemoryMb = (Debug.getPss() / 1024).toInt(),
            freeMemoryMb = (memory.availMem / 1_048_576).toInt(),
            appCpuPercent = cpuPercent,
        )
    }
}
