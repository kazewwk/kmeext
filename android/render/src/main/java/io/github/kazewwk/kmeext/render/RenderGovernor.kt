package io.github.kazewwk.kmeext.render

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.view.Display
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

enum class RenderQuality { MINIMAL, LOW, MEDIUM, HIGH }

enum class GlassTier {
    L0, L1, L2, L3;

    companion object {
        fun select(api: Int, quality: RenderQuality, powerSave: Boolean = false, safeMode: Boolean = false): GlassTier =
            when {
                powerSave || safeMode || quality == RenderQuality.MINIMAL -> L0
                api < 31 || quality == RenderQuality.LOW -> L1
                api < 33 || quality == RenderQuality.MEDIUM -> L2
                else -> L3
            }
    }
}

data class RenderSettings(
    val quality: RenderQuality = RenderQuality.HIGH,
    val fpsCap: Int = 60,
    val pauseOnPowerSave: Boolean = true,
    val stillFrames: Boolean = false,
)

data class RenderConditions(
    val api: Int,
    val lowRam: Boolean = false,
    val memoryClassMb: Int = 256,
    val refreshHz: Float = 60f,
    val powerSave: Boolean = false,
    val thermalStatus: Int = 0,
    val screenOn: Boolean = true,
    val foreground: Boolean = true,
    val safeMode: Boolean = false,
)

data class RenderBudget @JvmOverloads constructor(
    val quality: RenderQuality,
    val glassTier: GlassTier,
    val fps: Int,
    val video: Boolean,
    val animated: Boolean,
    val particles: Boolean,
    val parallax: Boolean,
    val stillFrames: Boolean = false,
)

fun decideRenderBudget(conditions: RenderConditions, settings: RenderSettings): RenderBudget {
    val running = conditions.screenOn && conditions.foreground
    val deviceLimit = when {
        !running || conditions.safeMode || conditions.thermalStatus >= 4 -> RenderQuality.MINIMAL
        conditions.lowRam || conditions.memoryClassMb <= 128 || conditions.thermalStatus >= 3 ||
            conditions.powerSave -> RenderQuality.LOW
        conditions.memoryClassMb < 256 || conditions.thermalStatus >= 2 -> RenderQuality.MEDIUM
        else -> RenderQuality.HIGH
    }
    val quality = minOf(settings.quality, deviceLimit)
    val fpsLimit = when (quality) {
        RenderQuality.HIGH -> 120
        RenderQuality.MEDIUM -> 30
        RenderQuality.LOW -> 20
        RenderQuality.MINIMAL -> 0
    }
    val refresh = if (conditions.refreshHz.isFinite() && conditions.refreshHz > 0) conditions.refreshHz.roundToInt() else 60
    val fps = if (settings.stillFrames) 0
        else minOf(fpsLimit, settings.fpsCap.coerceAtLeast(1), refresh.coerceAtLeast(1))
    val moving = fps > 0 && !(conditions.powerSave && settings.pauseOnPowerSave)
    return RenderBudget(
        quality, GlassTier.select(conditions.api, quality, conditions.powerSave, conditions.safeMode), fps,
        video = moving && quality >= RenderQuality.MEDIUM,
        animated = moving && !conditions.lowRam,
        particles = moving && !conditions.lowRam,
        parallax = moving && quality >= RenderQuality.MEDIUM,
        stillFrames = settings.stillFrames,
    )
}

/** Create, update and close on the main thread. Each subscriber immediately receives the current budget. */
class RenderGovernor(
    context: Context,
    initialSettings: RenderSettings = RenderSettings(),
    private val displayId: Int = Display.DEFAULT_DISPLAY,
) : AutoCloseable {
    private val app = context.applicationContext ?: context
    private val power = app.getSystemService(PowerManager::class.java)
    private val displays = app.getSystemService(DisplayManager::class.java)
    private val memory = app.getSystemService(ActivityManager::class.java)
    private val listeners = LinkedHashSet<(RenderBudget) -> Unit>()
    private var settings = initialSettings
    private var foreground = true
    private var safeMode = false
    private var closed = false
    private val thermal = if (Build.VERSION.SDK_INT >= 29 && power != null) ThermalMonitor(power, ::refresh) else null
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(id: Int) = onDisplayChanged(id)
        override fun onDisplayRemoved(id: Int) = onDisplayChanged(id)
        override fun onDisplayChanged(id: Int) { if (id == displayId) refresh() }
    }
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = refresh()
    }

    var budget = calculate()
        private set

    init {
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        ContextCompat.registerReceiver(app, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        displays?.registerDisplayListener(displayListener, RenderThreads.main)
    }

    fun subscribe(listener: (RenderBudget) -> Unit): AutoCloseable {
        check(!closed)
        listeners.add(listener)
        listener(budget)
        return AutoCloseable { listeners.remove(listener) }
    }

    fun updateSettings(value: RenderSettings) { settings = value; refresh() }
    fun setForeground(value: Boolean) { foreground = value; refresh() }
    fun setSafeMode(value: Boolean) { safeMode = value; refresh() }

    private fun calculate() = decideRenderBudget(
        RenderConditions(
            Build.VERSION.SDK_INT, memory?.isLowRamDevice ?: false, memory?.memoryClass ?: 256,
            displays?.getDisplay(displayId)?.refreshRate ?: 60f, power?.isPowerSaveMode ?: false,
            thermal?.status ?: 0, power?.isInteractive ?: true, foreground, safeMode,
        ),
        settings,
    )

    private fun refresh() {
        if (closed) return
        val next = calculate()
        if (next == budget) return
        budget = next
        for (listener in listeners.toList()) listener(next)
    }

    override fun close() {
        if (closed) return
        closed = true
        app.unregisterReceiver(receiver)
        displays?.unregisterDisplayListener(displayListener)
        thermal?.close()
        listeners.clear()
    }

    @RequiresApi(29)
    private class ThermalMonitor(private val power: PowerManager, private val changed: () -> Unit) : AutoCloseable {
        val status: Int get() = power.currentThermalStatus
        private val listener = PowerManager.OnThermalStatusChangedListener { changed() }

        init { power.addThermalStatusListener({ RenderThreads.main.post(it) }, listener) }
        override fun close() = power.removeThermalStatusListener(listener)
    }
}
