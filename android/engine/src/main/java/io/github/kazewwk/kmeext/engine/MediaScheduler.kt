package io.github.kazewwk.kmeext.engine

import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager

/** One scheduler per host process. A visible player can stay silent while the host owns audio. */
class MediaScheduler(private val clock: () -> Long, private val focus: AudioFocus, private val idleMs: Long = 30_000) {
    enum class State { PLAYING, PAUSED, RELEASED }

    interface AudioFocus {
        val callActive: Boolean
        fun request(): Boolean
        fun abandon()
    }

    interface Layer {
        fun playback(state: State, muted: Boolean)
    }

    private data class Entry(
        val layer: Layer,
        val volume: Float,
        var area: Long,
        var eligible: Boolean,
        var audioEligible: Boolean,
        var hiddenSince: Long?,
        var state: State? = null,
        var muted: Boolean = true,
    )

    private val entries = linkedMapOf<Layer, Entry>()
    private var voiceActive = false
    private var foreground = true
    private var audioOwner: Layer? = null
    private var focused = false
    private var requestAccepted = false
    private var lastFocusAttempt: Long? = null

    val needsAudioMonitor: Boolean get() = foreground && entries.values.any { it.area > 0 && it.eligible && it.audioEligible && it.volume > 0f }

    fun register(layer: Layer, volume: Float) {
        entries[layer] = Entry(layer, volume.coerceIn(0f, 1f), 0, true, true, clock())
        update()
    }

    fun visibility(layer: Layer, area: Long, eligible: Boolean = true, audioEligible: Boolean = true) {
        val entry = entries[layer] ?: return
        entry.area = area.coerceAtLeast(0)
        entry.eligible = eligible
        entry.audioEligible = audioEligible
        update()
    }

    fun remove(layer: Layer) {
        entries.remove(layer)?.layer?.playback(State.RELEASED, true)
        update()
    }

    fun setVoiceActive(value: Boolean) { voiceActive = value; update() }
    fun setForeground(value: Boolean) { foreground = value; update() }
    fun onFocusChanged(gained: Boolean) { focused = gained && audioOwner != null; update() }
    fun tick() = update()

    fun nextReleaseDelay(): Long? = entries.values.mapNotNull {
        it.hiddenSince?.takeUnless { _ -> it.state == State.RELEASED }
    }.minOrNull()?.let { (idleMs - (clock() - it)).coerceAtLeast(0) }

    private fun update() {
        val now = clock()
        val winner = entries.values.filter { foreground && it.area > 0 && it.eligible }.maxByOrNull { it.area }
        val audible = winner?.takeIf { it.audioEligible && it.volume > 0f && !voiceActive && !focus.callActive }?.layer
        if (audioOwner !== audible) {
            if (audioOwner != null) {
                focused = false
                audioOwner = null
                if (requestAccepted) focus.abandon()
                requestAccepted = false
            }
            audioOwner = audible
            lastFocusAttempt = null
        }
        if (audioOwner != null && !requestAccepted && (lastFocusAttempt?.let { now - it >= 1_000 } != false)) {
            lastFocusAttempt = now
            requestAccepted = focus.request()
            focused = requestAccepted
        }

        for (entry in entries.values) {
            if (!foreground || entry.area == 0L) {
                if (entry.hiddenSince == null) entry.hiddenSince = now
            } else entry.hiddenSince = null
            val state = when {
                entry === winner -> State.PLAYING
                entry.hiddenSince?.let { now - it >= idleMs } == true -> State.RELEASED
                else -> State.PAUSED
            }
            val muted = state != State.PLAYING || entry.layer !== audioOwner || !focused
            if (entry.state != state || entry.muted != muted) {
                entry.state = state
                entry.muted = muted
                entry.layer.playback(state, muted)
            }
        }
    }
}

internal class HostAudioFocus(private val audio: AudioManager, listener: (Boolean) -> Unit) : MediaScheduler.AudioFocus {
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
        .setWillPauseWhenDucked(true)
        .setOnAudioFocusChangeListener { listener(it == AudioManager.AUDIOFOCUS_GAIN) }
        .build()
    override val callActive: Boolean get() = runCatching { audio.mode != AudioManager.MODE_NORMAL }.getOrDefault(true)
    override fun request(): Boolean = runCatching {
        !audio.isMusicActive && audio.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }.getOrDefault(false)
    override fun abandon() { runCatching { audio.abandonAudioFocusRequest(request) } }
}
