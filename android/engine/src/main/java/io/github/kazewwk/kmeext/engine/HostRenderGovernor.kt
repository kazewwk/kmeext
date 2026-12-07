package io.github.kazewwk.kmeext.engine

import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.Display
import io.github.kazewwk.kmeext.render.RenderBudget
import io.github.kazewwk.kmeext.render.RenderConditions
import io.github.kazewwk.kmeext.render.RenderGovernor
import io.github.kazewwk.kmeext.render.RenderSettings
import io.github.kazewwk.kmeext.render.decideRenderBudget

internal class HostRenderGovernor(private val context: Context, initial: RenderSettings = RenderSettings()) : AutoCloseable {
    // On API 27–32 ContextCompat's non-exported receiver requires a manifest permission in the
    // running host APK. Use Android's protected system broadcasts directly in those processes.
    private val delegate = if (Build.VERSION.SDK_INT >= 33) runCatching { RenderGovernor(context, initial) }.getOrNull() else null
    private val fallback = if (delegate == null) PlatformBudget(context, initial) else null

    val budget: RenderBudget get() = delegate?.budget ?: checkNotNull(fallback).budget
    fun subscribe(listener: (RenderBudget) -> Unit): AutoCloseable =
        delegate?.subscribe(listener) ?: checkNotNull(fallback).subscribe(listener)

    fun updateSettings(settings: RenderSettings) {
        delegate?.updateSettings(settings)
        fallback?.updateSettings(settings)
    }

    fun setForeground(value: Boolean) {
        delegate?.setForeground(value)
        fallback?.foreground(value)
    }

    fun setSafeMode(value: Boolean) {
        delegate?.setSafeMode(value)
        fallback?.safeMode(value)
    }

    override fun close() {
        delegate?.close()
        fallback?.close()
    }

    private class PlatformBudget(private val context: Context, private var settings: RenderSettings) : AutoCloseable {
        private val main = Handler(Looper.getMainLooper())
        private val power = context.getSystemService(PowerManager::class.java)
        private val display = context.getSystemService(DisplayManager::class.java)
        private val memory = context.getSystemService(ActivityManager::class.java)
        private var foreground = true
        private var safeMode = false
        private val listeners = linkedSetOf<(RenderBudget) -> Unit>()
        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) = refresh()
        }
        private val displays = object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) = onDisplayChanged(id)
            override fun onDisplayRemoved(id: Int) = onDisplayChanged(id)
            override fun onDisplayChanged(id: Int) { if (id == Display.DEFAULT_DISPLAY) refresh() }
        }
        private val thermal = if (Build.VERSION.SDK_INT >= 29 && power != null) {
            ThermalObserver(power, main, ::refresh)
        } else null

        var budget = calculate()
            private set

        init {
            val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
            }
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else context.registerReceiver(receiver, filter)
            display?.registerDisplayListener(displays, main)
        }

        fun subscribe(listener: (RenderBudget) -> Unit): AutoCloseable {
            listeners += listener
            listener(budget)
            return AutoCloseable { listeners -= listener }
        }

        fun updateSettings(value: RenderSettings) { settings = value; refresh() }
        fun foreground(value: Boolean) { foreground = value; refresh() }
        fun safeMode(value: Boolean) { safeMode = value; refresh() }

        private fun refresh() {
            val next = calculate()
            if (budget == next) return
            budget = next
            listeners.toList().forEach { it(next) }
        }

        private fun calculate() = decideRenderBudget(RenderConditions(
            Build.VERSION.SDK_INT, memory?.isLowRamDevice ?: false, memory?.memoryClass ?: 256,
            display?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate ?: 60f, power?.isPowerSaveMode ?: false,
            thermal?.status ?: 0, power?.isInteractive ?: true, foreground, safeMode,
        ), settings)

        override fun close() {
            context.unregisterReceiver(receiver)
            display?.unregisterDisplayListener(displays)
            thermal?.close()
            listeners.clear()
        }
    }

    @android.annotation.TargetApi(29)
    private class ThermalObserver(private val power: PowerManager, main: Handler, onChange: () -> Unit) : AutoCloseable {
        private val listener = PowerManager.OnThermalStatusChangedListener { onChange() }
        private val registered = runCatching { power.addThermalStatusListener({ main.post(it) }, listener) }.isSuccess
        val status: Int get() = runCatching { power.currentThermalStatus }.getOrDefault(0)
        override fun close() { if (registered) power.removeThermalStatusListener(listener) }
    }
}
