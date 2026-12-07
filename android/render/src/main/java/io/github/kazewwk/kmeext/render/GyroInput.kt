package io.github.kazewwk.kmeext.render

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager

internal class GyroInput(context: Context, private val changed: (Float, Float) -> Unit) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor = manager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private var enabled = false
    private var timestamp = 0L
    private var x = 0f
    private var y = 0f

    fun setEnabled(value: Boolean) {
        if (sensor == null || manager == null || enabled == value) return
        if (value) {
            enabled = manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        } else {
            manager.unregisterListener(this)
            enabled = false
            timestamp = 0
            x = 0f
            y = 0f
            changed(0f, 0f)
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val dt = if (timestamp == 0L) 0f else ((event.timestamp - timestamp) * 1e-9f).coerceIn(0f, .05f)
        timestamp = event.timestamp
        val nextX = (x * (1f - 3f * dt) + event.values[1] * dt * 2f).coerceIn(-1f, 1f)
        val nextY = (y * (1f - 3f * dt) + event.values[0] * dt * 2f).coerceIn(-1f, 1f)
        if (nextX == x && nextY == y) return
        x = nextX
        y = nextY
        changed(x, y)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
