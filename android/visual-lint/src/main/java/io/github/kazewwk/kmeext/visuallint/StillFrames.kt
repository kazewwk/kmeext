package io.github.kazewwk.kmeext.visuallint

import android.animation.ValueAnimator
import android.content.Context
import android.provider.Settings

/** Let the benchmark's normal draw and asset barriers capture only terminal framework animation states. */
fun <T> withoutFrameworkAnimations(context: Context, render: () -> T): T {
    val resolver = context.contentResolver
    val keys = listOf(Settings.Global.ANIMATOR_DURATION_SCALE, Settings.Global.TRANSITION_ANIMATION_SCALE,
        Settings.Global.WINDOW_ANIMATION_SCALE)
    val before = keys.associateWith { Settings.Global.getString(resolver, it) }
    val setter = ValueAnimator::class.java.getDeclaredMethod("setDurationScale", Float::class.javaPrimitiveType)
    val scale = ValueAnimator.getDurationScale()
    return try {
        keys.forEach { Settings.Global.putString(resolver, it, "0") }
        // A Robolectric process does not get the window manager's animator-scale callback.
        setter.invoke(null, 0f)
        render()
    } finally {
        before.forEach { (key, value) -> Settings.Global.putString(resolver, key, value) }
        setter.invoke(null, scale)
    }
}
