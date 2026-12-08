package io.github.kazewwk.kmeext.adapter.wechat

import android.view.View
import android.widget.FrameLayout
import com.tencent.mm.ui.LauncherUI
import com.tencent.mm.ui.widget.AvatarImageView
import io.github.kazewwk.kmeext.theme.HostTarget
import io.github.kazewwk.kmeext.theme.ThemeView
import io.github.kazewwk.kmeext.theme.model.ThemeModel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WechatAvatarBindingTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun absentRecycleHookStillRestoresOnUnknownDirectionReuseDetachAndHotSwitch() {
        Robolectric.buildActivity(LauncherUI::class.java).setup().use { controller ->
            val activity = controller.get()
            val root = FrameLayout(activity)
            val row = FrameLayout(activity)
            val avatar = AvatarImageView(activity)
            row.addView(avatar, FrameLayout.LayoutParams(48, 48))
            root.addView(row)
            activity.setContentView(root)
            WechatWindowFixture(activity, temporary.root, false).use { window ->
                window.showChat()
                window.update(1, theme(false))
                window.bindDirection(row, 1)
                assertEquals(View.INVISIBLE, avatar.visibility)
                window.bindDirection(row, 2)
                assertEquals(View.VISIBLE, avatar.visibility)
                window.bindDirection(row, 1)
                window.bindDirection(row, 0)
                assertEquals(View.VISIBLE, avatar.visibility)
                window.bindDirection(row, 1)
                root.removeView(row)
                assertEquals(View.VISIBLE, avatar.visibility)
                root.addView(row)
                window.bindDirection(row, 1)
                assertEquals(View.INVISIBLE, avatar.visibility)
                window.update(2, theme(true))
                assertEquals(View.VISIBLE, avatar.visibility)
            }
        }
    }

    @Test fun aToolbarPortraitIsRejectedButTheWholeTransparentFrameIsAccepted() {
        val image = android.graphics.Bitmap.createBitmap(20, 20, android.graphics.Bitmap.Config.ARGB_8888)
        try {
            for (i in 0 until 20) {
                image.setPixel(i, 0, android.graphics.Color.CYAN)
                image.setPixel(i, 19, android.graphics.Color.CYAN)
                image.setPixel(0, i, android.graphics.Color.CYAN)
                image.setPixel(19, i, android.graphics.Color.CYAN)
            }
            val portrait = image.copy(android.graphics.Bitmap.Config.ARGB_8888, true)
            try {
                portrait.setPixel(10, 10, android.graphics.Color.CYAN)
                assertFalse(isCompleteWechatAvatarFrame(portrait))
                assertTrue(isCompleteWechatAvatarFrame(image))
            } finally {
                portrait.recycle()
            }
        } finally {
            image.recycle()
        }
    }

    private fun theme(visible: Boolean): ThemeView {
        val json = Json.parseToJsonElement("""{"layout":{"chat":{"selfAvatarVisible":$visible}}}""").jsonObject
        return ThemeView(HostTarget.WECHAT, false, json, ThemeModel.parse(json), emptyList(), emptyList())
    }
}
