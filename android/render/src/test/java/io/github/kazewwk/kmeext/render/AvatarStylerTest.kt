package io.github.kazewwk.kmeext.render

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import io.github.kazewwk.kmeext.render.asset.AssetRef
import io.github.kazewwk.kmeext.render.asset.DirectoryAssetSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AvatarStylerTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun magnifiedFrameInterpolatesAndRestoresTheAvatar() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val host = FrameLayout(activity).apply { setBackgroundColor(Color.WHITE) }
        val avatar = View(activity)
        host.addView(avatar, FrameLayout.LayoutParams(80, 80))
        activity.setContentView(host)
        val frameFile = temp.newFile("frame.png")
        val frame = Bitmap.createBitmap(intArrayOf(Color.BLACK, Color.TRANSPARENT, Color.BLACK, Color.TRANSPARENT),
            2, 2, Bitmap.Config.ARGB_8888)
        frameFile.outputStream().use { frame.compress(Bitmap.CompressFormat.PNG, 100, it) }
        frame.recycle()
        host.measure(View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(80, View.MeasureSpec.EXACTLY))
        host.layout(0, 0, 80, 80)

        val assets = RenderAssets(activity, DirectoryAssetSource(temp.root))
        val styler = AvatarStyler(assets)
        val output = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888)
        try {
            styler.apply(avatar, AvatarSpec(shape = AvatarShape.SQUARE, frame = AssetRef(path = frameFile.name)))
            host.draw(Canvas(output))
            assertEquals(Color.BLACK, output.getPixel(5, 40))
            assertTrue(Color.red(output.getPixel(40, 40)) in 1..254)
            assertEquals(Color.WHITE, output.getPixel(75, 40))

            styler.restore(avatar)
            host.draw(Canvas(output))
            assertEquals(Color.WHITE, output.getPixel(5, 40))
        } finally {
            styler.restore(avatar)
            output.recycle()
        }
    }
}
