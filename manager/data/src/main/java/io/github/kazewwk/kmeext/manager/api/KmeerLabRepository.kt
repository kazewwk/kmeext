package io.github.kazewwk.kmeext.manager.api

import io.github.kazewwk.kmeext.theme.KmeerLab
import kotlinx.coroutines.flow.StateFlow

interface KmeerLabRepository {
    /** Saved overrides. Null values inherit the theme or defaults. */
    val settings: StateFlow<KmeerLab>
    val defaults: KmeerLab get() = KmeerLab.DEFAULTS

    /** Whether the saved host settings differ from the last successful delivery. */
    val pendingPublish: StateFlow<Boolean>

    /** Reports local persistence. The scheme's publish state reports any live delivery failure. */
    suspend fun update(transform: (KmeerLab) -> KmeerLab): Result<KmeerLab>

    suspend fun reset(item: KmeerLabItem): Result<KmeerLab> = update { item.clear(it) }

    suspend fun resetAll(): Result<KmeerLab> = update { KmeerLab() }
}

enum class KmeerLabItem(internal val clear: KmeerLab.() -> KmeerLab) {
    BLUR_HOME({ copy(blur = blur?.copy(home = null)) }),
    BLUR_CHAT({ copy(blur = blur?.copy(chat = null)) }),
    BLUR_SIDE({ copy(blur = blur?.copy(side = null)) }),
    BLUR_OTHER({ copy(blur = blur?.copy(other = null)) }),
    FADE_HOME_TOP({ copy(fade = fade?.copy(homeTop = null)) }),
    FADE_HOME_BOTTOM({ copy(fade = fade?.copy(homeBottom = null)) }),
    FADE_CHAT_TOP({ copy(fade = fade?.copy(chatTop = null)) }),
    FADE_CHAT_BOTTOM({ copy(fade = fade?.copy(chatBottom = null)) }),
    BUBBLE_MARGIN_TOP({ copy(bubbleMargin = bubbleMargin?.copy(top = null)) }),
    BUBBLE_MARGIN_BOTTOM({ copy(bubbleMargin = bubbleMargin?.copy(bottom = null)) }),
    BUBBLE_MARGIN_LEFT({ copy(bubbleMargin = bubbleMargin?.copy(left = null)) }),
    BUBBLE_MARGIN_RIGHT({ copy(bubbleMargin = bubbleMargin?.copy(right = null)) }),
    TOP_SCALE({ copy(topScale = null) }),
    FOLD_CUT_SIZE({ copy(fold = fold?.copy(cutSize = null)) }),
    FOLD_INITIAL({ copy(fold = fold?.copy(initialFold = null)) }),
    FOLD_SECONDARY({ copy(fold = fold?.copy(secondaryFold = null)) }),
    CHAT_HIDE_PEER_AVATAR({ copy(chat = chat?.copy(hidePeerAvatar = null)) }),
    CHAT_HIDE_SELF_AVATAR({ copy(chat = chat?.copy(hideSelfAvatar = null)) }),
    CHAT_LONG_PRESS_SEND_VOICE({ copy(chat = chat?.copy(longPressSendVoice = null)) }),
    CHAT_INPUT_HINT({ copy(chat = chat?.copy(inputHint = null)) }),
    EGG_ENABLED({ copy(egg = egg?.copy(enabled = null)) }),
    EGG_REVERSE({ copy(egg = egg?.copy(reverse = null)) }),
    EGG_KEYWORDS({ copy(egg = egg?.copy(keywords = null)) }),
    DISPLAY_CHAT_BACKGROUND({ copy(display = display?.copy(chatBackground = null)) }),
    DISPLAY_CAMERA_ENTRY({ copy(display = display?.copy(cameraEntry = null)) }),
    DISPLAY_PULL_DOWN_MINI_APPS({ copy(display = display?.copy(pullDownMiniApps = null)) }),
    ROTATION_ENABLED({ copy(rotation = rotation?.copy(enabled = null)) }),
    ROTATION_INTERVAL_HOURS({ copy(rotation = rotation?.copy(intervalHours = null)) }),
    ROTATION_SCOPE({ copy(rotation = rotation?.copy(scope = null)) }),
    ANTI_REVOKE({ copy(experimental = experimental?.copy(antiRevoke = null)) }),
}
