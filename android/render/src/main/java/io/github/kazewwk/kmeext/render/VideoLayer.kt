package io.github.kazewwk.kmeext.render

import android.content.Context
import android.graphics.Matrix
import android.graphics.RectF
import android.graphics.SurfaceTexture
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import android.widget.FrameLayout
import io.github.kazewwk.kmeext.render.asset.AssetSource

internal class VideoLayer(
    context: Context,
    private val source: AssetSource,
    private val spec: BackgroundSpec.Video,
    private val paths: List<String>,
    private val timing: LayerTiming,
) : TextureView(context), TextureView.SurfaceTextureListener {
    private var player: MediaPlayer? = null
    private var prepared = false
    private var running = false
    private var firstFrame = false
    private var pathIndex = 0
    private val entrance = LayerMotion(this)
    private var entered = false
    private var completed = false
    private var scroll = 0f
    private var videoWidth = 0
    private var videoHeight = 0
    private val dest = RectF()
    private val matrix = Matrix()
    private var tile: TileEffect? = null
    private var tileFailed = false

    var volume = spec.volume.coerceIn(0f, 1f)
        set(value) {
            field = value.coerceIn(0f, 1f)
            updateVolume()
        }
    var mutedByHost = false
        set(value) {
            field = value
            updateVolume()
        }

    init {
        layoutParams = FrameLayout.LayoutParams(-1, -1)
        surfaceTextureListener = this
        isOpaque = false
        // A visible TextureView is needed to consume the first frame even when transparent.
        alpha = 0f
    }

    fun setRunning(value: Boolean) {
        if (running == value) return
        running = value
        if (value && player == null) surfaceTexture?.let(::prepare)
        updatePlayback()
        if (!value) {
            entrance.stop()
            animate().cancel()
            alpha = 0f
        } else if (firstFrame) {
            alpha = 1f
        }
    }

    fun setScrollProgress(value: Float) {
        scroll = value
        transform()
    }

    private fun prepare(texture: SurfaceTexture) {
        if (!running || player != null) return
        val path = paths.getOrNull(pathIndex) ?: return
        try {
            val media = MediaPlayer()
            player = media
            val fd = source.openFd(path) ?: throw java.io.FileNotFoundException(path)
            fd.use { media.setDataSource(it.fileDescriptor, it.offset, it.length) }
            Surface(texture).useSurface { media.setSurface(it) }
            media.isLooping = spec.loop
            media.setOnVideoSizeChangedListener { current, w, h ->
                if (current === player) {
                    videoWidth = w
                    videoHeight = h
                    transform()
                }
            }
            media.setOnPreparedListener { current ->
                if (current === player) {
                    prepared = true
                    updatePlayback()
                }
            }
            media.setOnInfoListener { current, what, _ ->
                if (current === player && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) reveal()
                false
            }
            media.setOnCompletionListener { if (it === player) completed = true }
            media.setOnErrorListener { current, what, extra ->
                if (current === player) fail(IllegalStateException("MediaPlayer: $what/$extra"))
                true
            }
            media.prepareAsync()
        } catch (e: Exception) {
            fail(e, texture)
        }
    }

    private fun updatePlayback() {
        val media = player ?: return
        if (!prepared) return
        try {
            updateVolume()
            if (player !== media) return
            if (running && !completed) {
                media.start()
                val speed = spec.speed.coerceIn(.25f, 4f)
                if (speed != 1f) {
                    try {
                        media.playbackParams = media.playbackParams.setSpeed(speed)
                    } catch (e: IllegalArgumentException) {
                        RenderLog.w("Video speed unsupported; keeping normal speed", e)
                    }
                }
            } else if (media.isPlaying) {
                media.pause()
            }
        } catch (e: IllegalStateException) {
            fail(e)
        }
    }

    private fun updateVolume() {
        if (!prepared) return
        val level = if (running && !mutedByHost) volume else 0f
        try {
            player?.setVolume(level, level)
        } catch (e: IllegalStateException) {
            fail(e)
        }
    }

    private fun transform() {
        if (width <= 0 || height <= 0 || videoWidth <= 0 || videoHeight <= 0) return
        ImagePlacement.bounds(dest, videoWidth.toFloat(), videoHeight.toFloat(), width.toFloat(), height.toFloat(),
            spec.placement, scroll, videoGeometry = spec.geometry)
        ImagePlacement.matrix(matrix, dest, width, height)
        setTransform(matrix)
        if (spec.placement.scale == ScaleMode.TILE && Build.VERSION.SDK_INT >= 33 && !tileFailed) {
            try {
                val effect = tile ?: TileEffect().also { tile = it }
                effect.update(this, dest, width, height)
            } catch (e: Exception) {
                tileFailed = true
                setRenderEffect(null)
                RenderLog.w("Video tile shader unavailable; using the original tile", e)
            }
        }
    }

    private fun fail(error: Exception, retryTexture: SurfaceTexture? = surfaceTexture) {
        RenderLog.w("Video unavailable at ${paths.getOrNull(pathIndex)}", error)
        releasePlayer()
        pathIndex++
        retryTexture?.let(::prepare)
    }

    fun releasePlayer() {
        val old = player
        player = null
        prepared = false
        firstFrame = false
        completed = false
        videoWidth = 0
        videoHeight = 0
        entrance.stop()
        animate().cancel()
        alpha = 0f
        old?.release()
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) = prepare(texture)
    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = transform()
    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        releasePlayer()
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = reveal()

    private fun reveal() {
        if (running && prepared && !firstFrame) {
            firstFrame = true
            when {
                timing.enter == LayerEnter.NONE -> animate().alpha(1f).setDuration(250).start()
                entered -> alpha = 1f
                else -> {
                    entered = true
                    entrance.show(timing)
                }
            }
        }
    }

    @RequiresApi(33)
    private class TileEffect {
        private val shader = RuntimeShader(VIDEO_TILE)
        private val last = RectF()
        private var applied = false

        fun update(view: TextureView, dest: RectF, width: Int, height: Int) {
            if (dest.width() >= width && dest.height() >= height) {
                if (applied) view.setRenderEffect(null)
                applied = false
                return
            }
            if (applied && last == dest) return
            last.set(dest)
            shader.setFloatUniform("origin", dest.left, dest.top)
            shader.setFloatUniform("period", dest.width(), dest.height())
            view.setRenderEffect(RenderEffect.createRuntimeShaderEffect(shader, "video"))
            applied = true
        }
    }

    private inline fun Surface.useSurface(block: (Surface) -> Unit) {
        try {
            block(this)
        } finally {
            release()
        }
    }
}

internal const val VIDEO_TILE = """
uniform shader video;
uniform float2 origin;
uniform float2 period;
half4 main(float2 xy) {
    return video.eval(origin + mod(xy - origin, period));
}
"""
