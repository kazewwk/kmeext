package io.github.kazewwk.kmeext.theme.model

import io.github.kazewwk.kmeext.theme.AssetRefs

internal fun effects(n: ModelNode) = Effects(
    particles = n["particles"].items().orEmpty().mapNotNull { it.obj(::particle) },
    touch = n["touch"].obj(::touch),
    transition = n["transition"].obj {
        TransitionEffect(
            this["enter"].choice(TransitionEnter.entries, TransitionEnter::key) ?: TransitionEnter.NONE,
            this["duration"].int(0..Int.MAX_VALUE) ?: 280,
            this["interpolator"].text() ?: "emphasized",
        )
    },
    listAnimation = n["listAnimation"].obj {
        ListAnimation(
            this["type"].choice(ListAnimationType.entries, ListAnimationType::key) ?: ListAnimationType.NONE,
            this["duration"].int(0..Int.MAX_VALUE) ?: 220,
            this["stagger"].int(0..Int.MAX_VALUE) ?: 24,
        )
    },
    liveWallpaper = n["liveWallpaper"].obj {
        LiveWallpaper(
            layers = this["layers"].items().orEmpty().mapNotNull { node ->
                node.obj {
                    val src = this["src"].required().assets() ?: return@obj null
                    val depth = this["depth"].required().float() ?: return@obj null
                    LiveWallpaperLayer(src, depth)
                }
            },
            sensor = this["sensor"].choice(WallpaperSensor.entries, WallpaperSensor::key) ?: WallpaperSensor.GYRO,
        )
    },
    audio = n["audio"].entries().mapNotNull { (key, node) ->
        val event = AudioEvent.entries.firstOrNull { it.key == key }
        val asset = node.asset()
        when {
            event == null -> { node.warn("未知的音频事件 $key"); null }
            asset == null -> null
            // Bundle asset names keep the original extension.
            asset.paths.any { AssetRefs.extension(it) !in AUDIO_EXTENSIONS } -> {
                node.warn("应为支持的音频文件")
                null
            }
            else -> event to asset
        }
    }.toMap(),
)

private val AUDIO_EXTENSIONS = setOf("mp3", "ogg", "wav", "m4a", "aac", "flac", "mp4")

private fun particle(n: ModelNode): ParticleEffect {
    val preset = n["preset"].choice(ParticlePreset.entries, ParticlePreset::key) ?: ParticlePreset.CUSTOM
    return ParticleEffect(
        preset = preset,
        surfaces = n["surfaces"].strings().orEmpty(),
        layer = n["layer"].choice(ParticleLayer.entries, ParticleLayer::key) ?: ParticleLayer.BACK,
        count = n["count"].int(ParticleEffect.MIN_COUNT..ParticleEffect.MAX_COUNT) ?: if (preset == ParticlePreset.FLOAT) 16 else 24,
        sprites = n["sprites"].items().orEmpty().mapNotNull { it.assets() },
        size = n["size"].floatRange() ?: FloatRange(8f, 16f),
        speed = n["speed"].floatRange() ?: FloatRange(20f, 60f),
        direction = n["direction"].float() ?: 90f,
        spread = n["spread"].float() ?: 30f,
        rotation = n["rotation"].bool() ?: false,
        wind = n["wind"].float() ?: 0f,
        alpha = n["alpha"].floatRange { it.bounded(0f..1f) }
            ?: if (preset == ParticlePreset.FLOAT) FloatRange(0.2f, 1f) else FloatRange(1f, 1f),
        fps = n["fps"].int(ParticleEffect.MIN_FPS..ParticleEffect.MAX_FPS) ?: 30,
        sensor = n["sensor"].choice(ParticleSensor.entries, ParticleSensor::key) ?: ParticleSensor.NONE,
    )
}

private fun touch(n: ModelNode) = TouchEffects(
    ripple = n["ripple"].colors(),
    press = n["press"].obj {
        PressEffect(this["scale"].float() ?: 0.97f, this["duration"].int(0..Int.MAX_VALUE) ?: 120)
    },
    burst = n["burst"].obj {
        BurstEffect(
            sprites = this["sprites"].items().orEmpty().mapNotNull { it.assets() },
            count = this["count"].int(ParticleEffect.MIN_COUNT..ParticleEffect.MAX_COUNT) ?: 8,
            surfaces = this["surfaces"].strings().orEmpty(),
            trigger = this["trigger"].choice(BurstTrigger.entries, BurstTrigger::key) ?: BurstTrigger.TAP,
        )
    },
)
