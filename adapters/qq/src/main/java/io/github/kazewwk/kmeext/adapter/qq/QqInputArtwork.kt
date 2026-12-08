package io.github.kazewwk.kmeext.adapter.qq

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.app.Activity
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.InsetDrawable
import android.view.View
import android.view.ViewTreeObserver
import android.widget.ImageView
import android.widget.TextView
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.WindowStylers
import io.github.kazewwk.kmeext.render.StateDrawableFactory
import io.github.kazewwk.kmeext.render.VisualStates
import io.github.kazewwk.kmeext.theme.model.Background
import io.github.kazewwk.kmeext.theme.model.ColorContrast
import io.github.kazewwk.kmeext.theme.model.ThemeColor
import io.github.kazewwk.kmeext.theme.model.IconSpec
import io.github.kazewwk.kmeext.theme.model.StateValue
import io.github.kazewwk.kmeext.theme.model.Tint
import io.github.kazewwk.kmeext.theme.model.VisualState
import kotlin.math.roundToInt

/** QQ controls keep their original hit targets and drawable geometry. */
internal class QqInputArtwork(private val runtime: QqRuntime) {
    private val images = QqDrawableOverrides()
    private val defaults = mutableMapOf<Pair<String, String>, Bitmap?>()
    private val contrast = QqArtworkContrast()
    private val shortcuts = mapOf(
        "input.voice" to "yy", "input.album" to "xc", "input.camera" to "xj",
        "input.redPacket" to "hb", "input.emoji" to "bq", "input.more" to "gd",
    )

    fun apply(styler: WindowStylers, signals: QqViewSignals, icons: Map<String, IconSpec>) {
        val theme = runtime.theme((signals.inputIcons ?: signals.edit)?.context)
        val module = theme?.model?.layout?.get("chat")?.kmeerModule ?: theme?.model?.layout?.get("main")?.kmeerModule
        val strip = signals.inputIcons
        strip?.tree()?.filterIsInstance<ImageView>()?.forEach(images::restore)
        if (strip != null) {
            val native = strip.tree().filterIsInstance<ImageView>().filter {
                it.visibleOnScreen() && (it.drawable != null || it.contentDescription != null)
            }.toList()
            val targets = QqIcons.inputTargets(strip, emptyList()).associateBy { it.view }
            val candidates = native.mapNotNull { view ->
                val key = targets[view]?.key ?: return@mapNotNull null
                Triple(view, key, icons[key]?.let { drawable(view, it) })
            }
            // The old flower ZIP importer promoted its six grey loose files into the
            // runtime slots. C1950/m3914 reads the embedded media and falls back to the base.
            val legacyFlowerStrip = module == "hana" && shortcuts.keys.all { key ->
                val bitmap = (candidates.firstOrNull { it.second == key }?.third as? BitmapDrawable)?.bitmap
                bitmap != null && isLegacyFlowerGlyph(bitmap)
            }
            val replacements = candidates.mapNotNull { (view, key, themeIcon) ->
                val artwork = if (legacyFlowerStrip || themeIcon == null) {
                    module?.let { builtIn(view, it, key) } ?: themeIcon
                } else themeIcon
                if (artwork == null) return@mapNotNull null
                val bounds = nativeGlyphBounds(view)
                val size = minOf(bounds.width(), bounds.height()).takeIf { it > 0 } ?: minOf(view.width, view.height)
                val tintable = artwork === themeIcon &&
                    (icons[key]?.forState(VisualState.NORMAL) as? IconSpec.Image)?.tintable == true
                InputGlyph(view, artwork, size, tintable)
            }
            val glyphSize = replacements.minOfOrNull { it.size } ?: 0
            if (glyphSize > 0) {
                for ((view, artwork, _, tintable) in replacements) {
                    val originalTint = view.imageTintList
                    val originalFilter = view.colorFilter
                    view.imageTintList = null
                    view.clearColorFilter()
                    val correction = if (tintable) contrast.filter(view, artwork, styler) else null
                    images.override(view, QqGlyphDrawable(artwork, glyphSize, correction = correction), image = true)
                    styler.onVisualRestore(view, "qq:inputIcon") {
                        images.restore(it)
                        val icon = it as ImageView
                        icon.imageTintList = originalTint
                        icon.colorFilter = originalFilter
                    }
                }
            }
            if (theme?.dark == true && module == null) {
                val tint = theme.model.components.inputBar?.iconTint
                val colors = (tint as? Tint.Color)?.color ?: theme.model.tokens.colors["icon"]
                if (tint != Tint.None && colors != null) {
                    candidates.filter { (icon, _, _) -> replacements.none { it.view === icon } }
                        .forEach { (icon, _, _) ->
                            if (icon.drawable?.isMonochrome() != false) styler.readableIconTint(icon, colors)
                        }
                }
            }
        }

        val send = signals.send as? TextView ?: return
        if (module == null && send.hasQqSendIcon()) return
        val sendSpec = icons["input.send"]
        val artwork = sendSpec?.let { drawable(send, it, sendStates = true) }
        if (artwork == null) {
            if (theme != null && module != null) {
                val accent = theme.model.color("accent") ?: ThemeColor(0xfff57882.toInt())
                styler.bars.restore(send)
                styler.background(send, Background.Color(accent), 8f)
                val ink = ThemeColor(qqReadableColor(Color.WHITE, accent.argb))
                styler.text(send, StateValue(ink))
                if (send.hasQqSendIcon()) styler.tint(send, ColorStateList.valueOf(ink.argb))
            }
            return
        }
        // The bar's text binding can reapply its foreground on the next wallpaper frame.
        // Move both the label and background to artwork ownership only after decoding succeeds.
        styler.bars.restore(send)
        val colors = send.textColors
        val contentDescription = send.contentDescription
        val density = send.resources.displayMetrics.density
        val padding = if (module == "hana") 0 else (density * 3).roundToInt()
        val tintable = sendSpec != null && VisualState.entries.all { state ->
            when (val icon = sendSpec.forState(state)) {
                is IconSpec.Image -> icon.tintable && runtime.image(send, icon.src)?.isMonochrome() == true
                IconSpec.None, null -> true
                else -> false
            }
        }
        val correction = if (tintable) {
            contrast.filter(send, artwork, styler, excludeBackground = true)
        } else null
        val graphic = QqGlyphDrawable(artwork, 0, padding, square = module == "hana", correction = correction)
        val nativeTint = send.backgroundTintList
        send.backgroundTintList = null
        styler.onVisualRestore(send, "qq:sendBackgroundTint") { it.backgroundTintList = nativeTint }
        styler.backgroundDrawable(send, graphic)
        if (send.background !== graphic) return
        if (module != null) styler.tint(send, ColorStateList.valueOf(Color.TRANSPARENT))

        // QUIButton can refresh its native text color or switch to a compound icon.
        val observer = send.viewTreeObserver
        val onPreDraw = ViewTreeObserver.OnPreDrawListener {
            if (send.background !== graphic || module == null && send.hasQqSendIcon()) styler.bars.restore(send)
            else if (send.currentTextColor != Color.TRANSPARENT) send.setTextColor(Color.TRANSPARENT)
            true
        }
        observer.addOnPreDrawListener(onPreDraw)
        styler.onVisualRestore(send, "qq:sendLabel") {
            val button = it as TextView
            (if (observer.isAlive) observer else button.viewTreeObserver).removeOnPreDrawListener(onPreDraw)
            if (button.currentTextColor == Color.TRANSPARENT) button.setTextColor(colors)
            button.contentDescription = contentDescription
        }
        send.setTextColor(Color.TRANSPARENT)
        if (contentDescription.isNullOrBlank()) send.contentDescription = send.text
    }

    fun field(styler: WindowStylers, signals: QqViewSignals, fill: Background, radius: Float = 0f) {
        val row = signals.inputBar ?: return
        val editor = signals.edit ?: return
        val send = signals.send ?: return
        if (!editor.visibleOnScreen() || !send.visibleOnScreen()) return
        val artwork = if (fill is Background.Color && radius > 0f) {
            android.graphics.drawable.GradientDrawable().apply {
                setColor(fill.color.argb)
                cornerRadius = radius * row.resources.displayMetrics.density
            }
        } else styler.drawable(row, fill) ?: return
        val origin = IntArray(2)
        row.getLocationInWindow(origin)
        fun bounds(child: View): Rect {
            val xy = IntArray(2)
            child.getLocationInWindow(xy)
            val left = xy[0] - origin[0]
            val top = xy[1] - origin[1]
            return Rect(left, top, left + child.width, top + child.height)
        }
        val editorBounds = bounds(editor)
        val sendBounds = bounds(send)
        if (maxOf(editorBounds.top, sendBounds.top) >= minOf(editorBounds.bottom, sendBounds.bottom)) return
        val capsule = Rect(editorBounds).apply { union(sendBounds) }
        if (!Rect(0, 0, row.width, row.height).contains(capsule)) return
        styler.layerOnBackground(row, InsetDrawable(artwork, capsule.left, capsule.top,
            row.width - capsule.right, row.height - capsule.bottom))
        styler.background(editor, Background.None)
    }

    private data class InputGlyph(val view: ImageView, val artwork: Drawable, val size: Int, val tintable: Boolean)

    private fun builtIn(view: View, module: String, key: String): Drawable? {
        val slot = shortcuts[key] ?: return null
        val bitmap = defaults.getOrPut(module to slot) {
            javaClass.getResourceAsStream("/kmeext-qq-input/$module/chat_input_ico_menu$slot.qhd.png")
                ?.use { BitmapFactory.decodeStream(it) }
        } ?: return null
        return BitmapDrawable(view.resources, bitmap)
    }

    private fun drawable(view: View, spec: IconSpec, sendStates: Boolean = false): Drawable? {
        fun image(state: VisualState) = (spec.forState(state) as? IconSpec.Image)?.src?.let { runtime.image(view, it) }
        val normal = image(VisualState.NORMAL) ?: return null
        if (spec !is IconSpec.States && !sendStates) return normal
        val disabled = image(VisualState.DISABLED)
        return StateDrawableFactory.drawables(
            VisualStates(normal, image(VisualState.PRESSED), image(VisualState.SELECTED), disabled)
        )
    }
}

internal class QqArtworkContrast {
    private val iconTile by lazy { Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888) }

    fun filter(
        view: View, drawable: Drawable, styler: WindowStylers, excludeBackground: Boolean = false,
    ): LightingColorFilter? {
        if (!drawable.isMonochrome()) return null
        val background = styler.paintedColor(view, excluding = view.takeIf { excludeBackground })
        val originalBounds = drawable.copyBounds()
        val originalState = drawable.state
        iconTile.eraseColor(Color.TRANSPARENT)
        try {
            drawable.state = view.drawableState
            drawable.setBounds(0, 0, iconTile.width, iconTile.height)
            drawable.draw(Canvas(iconTile))
        } finally {
            drawable.bounds = originalBounds
            drawable.state = originalState
        }
        val pixels = buildList {
            for (y in 0 until iconTile.height) for (x in 0 until iconTile.width) {
                val ink = ThemeColor(iconTile.getPixel(x, y))
                if (ink.alpha >= 192) add(ink)
            }
        }
        if (pixels.isEmpty()) return null
        val target = if (ColorContrast.ratio(ThemeColor.BLACK, background) >=
            ColorContrast.ratio(ThemeColor.WHITE, background)) 0 else 255
        fun readable(amount: Int, ratio: Double): Boolean = pixels.count { ink ->
            fun adjust(channel: Int) = (channel * (255 - amount) + target * amount + 127) / 255
            val color = ThemeColor.argb(ink.alpha, adjust(ink.red), adjust(ink.green), adjust(ink.blue))
            ColorContrast.ratio(color, background) >= ratio
        } * 5 >= pixels.size * 4
        if (readable(0, 3.4)) return null
        // Blend toward the closer readable endpoint without tinting away the authored hue.
        var low = 0
        var high = 255
        while (high - low > 1) {
            val middle = (low + high) / 2
            if (readable(middle, 3.6)) high = middle else low = middle
        }
        val multiply = 255 - high
        val add = if (target == 255) high else 0
        return LightingColorFilter(Color.rgb(multiply, multiply, multiply), Color.rgb(add, add, add))
    }

}

/** An authored bitmap with multiple pigments keeps its entire palette. */
internal fun Drawable.isMonochrome(): Boolean {
    val bitmap = (current as? BitmapDrawable)?.bitmap ?: return true
    val row = IntArray(bitmap.width)
    var first: Int? = null
    var grey = true
    var uniform = true
    for (y in 0 until bitmap.height) {
        bitmap.getPixels(row, 0, bitmap.width, 0, y, bitmap.width, 1)
        for (pixel in row) {
            if (Color.alpha(pixel) < 128) continue
            val r = Color.red(pixel)
            val g = Color.green(pixel)
            val b = Color.blue(pixel)
            if (maxOf(r, g, b) - minOf(r, g, b) > 3) grey = false
            val base = first
            if (base == null) first = pixel
            else if (maxOf(kotlin.math.abs(r - Color.red(base)), kotlin.math.abs(g - Color.green(base)),
                    kotlin.math.abs(b - Color.blue(base))) > 5) uniform = false
            if (!grey && !uniform) return false
        }
    }
    return true
}

internal fun TextView.hasQqSendIcon(): Boolean =
    compoundDrawables.any { it != null } || compoundDrawablesRelative.any { it != null }

internal fun isLegacyFlowerGlyph(bitmap: Bitmap): Boolean {
    if (bitmap.width != 250 || bitmap.height != 250) return false
    var detectedGrey = false
    for (y in 25 until bitmap.height step 10) for (x in 25 until bitmap.width step 10) {
        val pixel = bitmap.getPixel(x, y)
        if (Color.alpha(pixel) < 248) continue
        val grey = Color.red(pixel)
        if (grey !in 116..118 || Color.green(pixel) != grey || Color.blue(pixel) != grey) return false
        detectedGrey = true
    }
    return detectedGrey
}

internal fun nativeGlyphBounds(view: ImageView): Rect {
    val bounds = view.drawable?.bounds ?: return Rect()
    val mapped = android.graphics.RectF(bounds)
    view.imageMatrix.mapRect(mapped)
    val result = Rect()
    mapped.round(result)
    val available = Rect(0, 0, view.width - view.paddingLeft - view.paddingRight,
        view.height - view.paddingTop - view.paddingBottom)
    return if (result.intersect(available)) result else Rect()
}

/** Ignores the replacement file's intrinsic dimensions when QQ uses CENTER or CENTER_INSIDE. */
internal class QqGlyphDrawable(private val artwork: Drawable, private val glyphSize: Int, private val inset: Int = 0,
                               private val square: Boolean = false, correction: LightingColorFilter? = null) :
    DrawableWrapper(artwork) {
    private val contrastPaint = correction?.let { filter -> Paint().apply { colorFilter = filter } }
    override fun getIntrinsicWidth() = glyphSize.takeIf { it > 0 } ?: -1
    override fun getIntrinsicHeight() = intrinsicWidth
    override fun getMinimumWidth() = glyphSize
    override fun getMinimumHeight() = glyphSize
    override fun getCurrent(): Drawable = artwork.current

    override fun draw(canvas: Canvas) {
        val current = artwork.current
        val width = current.intrinsicWidth
        val height = current.intrinsicHeight
        if (width <= 0 || height <= 0) return
        val availableHeight = bounds.height() - inset * 2
        val availableWidth = if (square) minOf(bounds.width() - inset * 2, availableHeight) else bounds.width() - inset * 2
        val scale = minOf(availableWidth / width.toFloat(), availableHeight / height.toFloat())
        if (scale <= 0f) return
        val left = bounds.exactCenterX() - width * scale / 2
        val top = bounds.exactCenterY() - height * scale / 2
        artwork.setBounds(left.roundToInt(), top.roundToInt(),
            (left + width * scale).roundToInt(), (top + height * scale).roundToInt())
        val paint = contrastPaint
        if (paint == null) super.draw(canvas) else {
            val saved = canvas.saveLayer(bounds.left.toFloat(), bounds.top.toFloat(),
                bounds.right.toFloat(), bounds.bottom.toFloat(), paint)
            super.draw(canvas)
            canvas.restoreToCount(saved)
        }
    }
}

/** Ported from Kmeer (red.lolita.aoba) with the author's permission. */
internal class QqChatLab(private val runtime: QqRuntime) {
    fun install() {
        installShortcutSlot()
        val callbacks = HookCallbacks(before = { call ->
            val send = call.receiver as? View ?: return@HookCallbacks
            if (!send.isEnabled || !send.isType("${QqFinders.AIO}.input.AIOInputSendBtn")) return@HookCallbacks
            val activity = send.context.activity() ?: return@HookCallbacks
            val ctx = runtime.ctx
            if (ctx.pages.page(activity).key != "chat" || ctx.theme(activity) == null) return@HookCallbacks
            val signals = QqViewSignals(activity)
            if (send !== signals.send) return@HookCallbacks
            if (qqOpenVoice(ctx.kmeerLab.resolve().chat?.longPressSendVoice == true, signals.inputIcons)) {
                call.returnEarly(true)
            }
        })
        for (params in listOf(emptyArray(), arrayOf(Float::class.javaPrimitiveType!!, Float::class.javaPrimitiveType!!))) {
            runtime.hook(View::class.java.getMethod("performLongClick", *params), Feature.ADAPTATION, callbacks)
        }
    }

    private fun installShortcutSlot() {
        val pack = "${QqFinders.NT}.aio.shortcutbar"
        val slot = runtime.named("$pack.c", "d", IntArray::class.java) ?: return
        if (slot.returnType.name != "$pack.a") return
        val fields = QqReflect.load(runtime.ctx.hostClassLoader, "$pack.b") ?: return
        runtime.hook(slot, Feature.ICONS, HookCallbacks(before = { call ->
            val model = runtime.ctx.themes.current?.view(false)?.model ?: return@HookCallbacks
            if ((model.layout["chat"]?.kmeerModule ?: model.layout["main"]?.kmeerModule) == null) return@HookCallbacks
            fun read(name: String) = fields.getDeclaredField(name).apply { isAccessible = true }.get(null) as? IntArray
            val video = read("k")
            val packet = read("d")
            if (video != null && packet != null && call.args.firstOrNull() === video) call.args[0] = packet
        }))
    }

    fun apply(activity: Activity, signals: QqViewSignals) {
        val ctx = runtime.ctx
        val theme = ctx.theme(activity) ?: return
        val lab = ctx.kmeerLab.resolve()
        val kmeer = (theme.model.layout["chat"]?.kmeerModule ?: theme.model.layout["main"]?.kmeerModule) != null
        ctx.style(activity, Feature.ADAPTATION) { styler ->
            val send = signals.send
            val voice = qqInputControl(signals.inputIcons, "input.voice")
            if (lab.chat?.longPressSendVoice != false && send != null && !send.isLongClickable && voice != null) {
                send.isLongClickable = true
                styler.onVisualRestore(send, "qq:sendLongClick") { it.isLongClickable = false }
            }
            val hint = lab.chat?.inputHint?.takeIf(String::isNotEmpty) ?: if (kmeer) {
                theme.model.components.inputField?.hintText?.get()?.takeIf(String::isNotEmpty) ?: "请输入消息内容…"
            } else null
            hint?.let { hint ->
                signals.edit?.let { editor ->
                    val original = editor.hint
                    styler.onVisualRestore(editor, "qq:inputHint") {
                        val input = it as TextView
                        if (input.hint?.toString() == hint) input.hint = original
                    }
                    editor.hint = hint
                }
            }
            if (kmeer) {
                signals.edit?.let { editor ->
                    val original = editor.highlightColor
                    editor.highlightColor = 0x66f57882
                    styler.onVisualRestore(editor, "qq:selectionColor") { (it as TextView).highlightColor = original }
                }
                val input = signals.inputBar
                signals.blurWrappers.filter { blur ->
                    input != null && blur.parents().any { it === input } &&
                        blur.tree().none { it === signals.edit || it === signals.send || it.isClickable }
                }.forEach { styler.hideChatPaint(it) }
                signals.notificationContainer?.tree()?.filter {
                    it.javaClass.simpleName == "AIONotificationBlurView"
                }?.forEach { styler.hideChatPaint(it) }
                signals.notificationList?.tree()?.filterIsInstance<TextView>()?.forEach { label ->
                    val dark = theme.dark
                    val base = if (dark) 0xff302932.toInt() else 0xfff8eff1.toInt()
                    val color = if (dark) 0xfff3f1f6.toInt() else 0xff444444.toInt()
                    val measured = label.layout?.getLineWidth(0)?.roundToInt() ?: return@forEach
                    val empty = (label.width - label.compoundPaddingLeft - measured - (8 * label.resources.displayMetrics.density).roundToInt())
                        .coerceAtLeast(0)
                    val capsule = android.graphics.drawable.GradientDrawable().apply {
                        setColor(base)
                        cornerRadius = 6 * label.resources.displayMetrics.density
                    }
                    styler.backgroundDrawable(label, InsetDrawable(capsule, 0, 0, empty, 0))
                    styler.kmeerText(label, StateValue(ThemeColor(color)), contrastHalo = true)
                }
            }
            if (lab.display?.cameraEntry == false) {
                qqInputControl(signals.inputIcons, "input.camera")?.takeIf { it.visibility == View.VISIBLE }
                    ?.let { styler.fadeOutCamera(it) }
            }
        }
    }
}

private fun WindowStylers.fadeOutCamera(camera: View) {
    val alpha = camera.alpha
    val enabled = camera.isEnabled
    var restored = false
    val fade = ObjectAnimator.ofFloat(camera, View.ALPHA, alpha, 0f).apply {
        duration = 200L
        addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (!restored && camera.visibility == View.VISIBLE) camera.visibility = View.INVISIBLE
            }
        })
    }
    onVisualRestore(camera, "qq:cameraEntry") {
        restored = true
        fade.cancel()
        if (it.visibility == View.INVISIBLE) it.visibility = View.VISIBLE
        it.alpha = alpha
        it.isEnabled = enabled
    }
    camera.isEnabled = false
    fade.start()
}

private fun WindowStylers.hideChatPaint(view: View) {
    val alpha = view.alpha
    onVisualRestore(view, "qq:hideChatPaint") { if (it.alpha == 0f) it.alpha = alpha }
    view.alpha = 0f
}

private fun qqInputControl(strip: android.view.ViewGroup?, key: String): View? =
    QqIcons.inputTargets(strip, emptyList()).filter { it.key == key }.mapNotNull { target ->
        target.view.parents().takeWhile { it !== strip }.firstOrNull(View::hasOnClickListeners)
    }.distinct().singleOrNull()

internal fun qqOpenVoice(enabled: Boolean, strip: android.view.ViewGroup?): Boolean =
    enabled && qqInputControl(strip, "input.voice")
        ?.takeIf { it.isEnabled && it.visibleOnScreen() }
        ?.performClick() == true
