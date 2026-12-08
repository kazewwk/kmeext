package io.github.kazewwk.kmeext.manager.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import io.github.kazewwk.kmeext.manager.api.ImageRef
import io.github.kazewwk.kmeext.manager.api.UserAssetImport
import io.github.kazewwk.kmeext.manager.api.UserAssetKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowContentResolver
import java.io.File
import java.io.RandomAccessFile
import kotlin.coroutines.CoroutineContext

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class UserAssetsTest : ManagerTest() {
    @Test fun pngCopiesIntoPrivateStorageAndLibraryOpensIt() = runTest {
        val f = fixture(backgroundScope)
        val path = f.scheme.importUserAsset(input("valid.png", pngBytes), UserAssetKind.IMAGE).getOrThrow()
        assertTrue(path.startsWith("user-assets/"))
        assertArrayEquals(pngBytes, f.library.openImage(ImageRef.UserAsset(path))!!.use { it.readBytes() })
        assertNull(f.library.openImage(ImageRef.UserAsset("user-assets/../scheme.json")))
    }

    @Test fun webpAnimationFlagIsRequiredForAnimatedWebp() = runTest {
        val f = fixture(backgroundScope)
        val header = "RIFF0000WEBPVP8X0000".toByteArray()
        val animated = input("animated.webp", header + byteArrayOf(2))
        val static = input("static.webp", header + byteArrayOf(0))
        assertTrue(f.scheme.importUserAsset(animated, UserAssetKind.ANIMATED).getOrThrow().endsWith(".webp"))
        assertTrue(f.scheme.importUserAsset(static, UserAssetKind.ANIMATED).isFailure)
    }

    @Test fun ninePatchUsesPngAndKeepsNinePatchSuffix() = runTest {
        val f = fixture(backgroundScope)
        assertTrue(f.scheme.importUserAsset(input("bubble.png", pngBytes), UserAssetKind.NINE_PATCH)
            .getOrThrow().endsWith(".9.png"))
        assertTrue(f.scheme.importUserAsset(input("bubble.jpg", byteArrayOf(-1, -40, -1, -32)),
            UserAssetKind.NINE_PATCH).isFailure)
    }

    @Test fun imageMagicCannotBeImportedAsVideo() = runTest {
        val f = fixture(backgroundScope)
        assertTrue(f.scheme.importUserAsset(input("looks-like.mp4", pngBytes), UserAssetKind.VIDEO).isFailure)
    }

    @Test fun genericMimeStillRequiresRealMagic() = runTest {
        val f = fixture(backgroundScope)
        assertTrue(f.scheme.importUserAsset(input("empty.bin", byteArrayOf()), UserAssetKind.IMAGE).isFailure)
        assertTrue(File(f.root, "user-assets").listFiles()!!.isEmpty())
    }

    @Test fun declaredMimeMustMatchContent() = runTest {
        val f = fixture(backgroundScope)
        val file = temp.newFile().apply { writeBytes(pngBytes) }
        val uri = mimeUri(file, "image/jpeg")
        assertTrue(f.scheme.importUserAsset(uri, UserAssetKind.IMAGE).isFailure)
    }

    @Test fun supportedFontAndVideoAreIdentifiedByHeader() = runTest {
        val f = fixture(backgroundScope)
        val font = input("body.ttf", byteArrayOf(0, 1, 0, 0, 0, 0))
        assertTrue(f.scheme.importUserAsset(font, UserAssetKind.FONT).getOrThrow().endsWith(".ttf"))
        val video = input("demo.mp4", mp4Header)
        assertTrue(f.scheme.importUserAsset(video, UserAssetKind.VIDEO).getOrThrow().endsWith(".mp4"))
    }

    @Test fun imageOverTwentyMiBIsRejected() = runTest {
        val f = fixture(backgroundScope)
        val uri = overLimit("image.png", pngBytes, 20)
        assertTrue(f.scheme.importUserAsset(uri, UserAssetKind.IMAGE).exceptionOrNull()!!.message!!.contains("20 MiB"))
    }

    @Test fun videoOverTwoHundredMiBIsRejected() = runTest {
        val f = fixture(backgroundScope)
        val uri = overLimit("long.mp4", mp4Header, 200)
        assertTrue(f.scheme.importUserAsset(uri, UserAssetKind.VIDEO).exceptionOrNull()!!.message!!.contains("200 MiB"))
    }

    @Test fun fontOverThirtyMiBIsRejected() = runTest {
        val f = fixture(backgroundScope)
        val uri = overLimit("font.ttf", byteArrayOf(0, 1, 0, 0), 30)
        assertTrue(f.scheme.importUserAsset(uri, UserAssetKind.FONT).exceptionOrNull()!!.message!!.contains("30 MiB"))
    }

    @Test fun streamingLimitAlsoRejectsFilesWithoutKnownLength() {
        val output = java.io.ByteArrayOutputStream()
        assertThrows(IllegalArgumentException::class.java) { ByteArray(32).inputStream().copyBounded(output, 31) }
        assertEquals(0, output.size())
    }

    @Test fun batchValidatesEverySourceAndReusesSuccessfulImports() = runTest {
        val f = fixture(backgroundScope)
        val png = UserAssetImport(input("batch.png", pngBytes), UserAssetKind.IMAGE)
        val wrong = UserAssetImport(input("wrong.mp4", pngBytes), UserAssetKind.VIDEO)
        val directory = File(f.root, "user-assets")
        var builderCalled = false
        val failure = f.scheme.importUserAssets(listOf(png, wrong)) {
            builderCalled = true
            it
        }
        assertTrue(failure.isFailure)
        assertFalse(builderCalled)
        assertTrue(directory.listFiles().orEmpty().isEmpty())

        val first = f.scheme.importUserAssets(listOf(png, png)) { it }.getOrThrow()
        assertEquals(first[0], first[1])
        val second = f.scheme.importUserAssets(listOf(png)) { it.single() }.getOrThrow()
        assertEquals(first[0], second)
        assertEquals(1, directory.listFiles().orEmpty().size)
    }

    @Test fun batchRollsBackFilesPublishedBeforeACommitFailure() = runTest {
        val f = fixture(backgroundScope)
        val png = UserAssetImport(input("batch.png", pngBytes), UserAssetKind.IMAGE)
        val video = UserAssetImport(input("blocked.mp4", mp4Header), UserAssetKind.VIDEO)
        val previous = f.scheme.importUserAssets(listOf(png)) { it.single() }.getOrThrow()
        val variant = UserAssetImport(input("frame.9.png", pngBytes), UserAssetKind.NINE_PATCH)
        val directory = File(f.root, "user-assets")
        val blocked = File(directory, File(requireNotNull(video.source.path)).sha256() + ".mp4")
        assertTrue(blocked.mkdir())

        val failed = f.scheme.importUserAssets(listOf(png, variant, video)) { it }
        assertTrue(failed.isFailure)
        assertEquals(setOf(previous.substringAfterLast('/'), blocked.name), directory.list()!!.toSet())
        assertTrue(blocked.delete())
        val paths = f.scheme.importUserAssets(listOf(png, variant, video)) { it }.getOrThrow()
        assertEquals(previous, paths.first())
        assertEquals(3, directory.list()!!.size)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test fun cancellationBeforeDeliveryRollsBackPublishedFiles() = runTest {
        val f = fixture(backgroundScope)
        val pending = ArrayDeque<Runnable>()
        val io = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) {
                pending.addLast(block)
            }
        }
        val store = UserAssets(context, f.root)
        val request = UserAssetImport(input("cancel.png", pngBytes), UserAssetKind.IMAGE)
        val job = launch(StandardTestDispatcher(testScheduler)) {
            store.importBatch(listOf(request), io) {}
        }
        runCurrent()
        pending.removeFirst().run()
        val directory = File(f.root, "user-assets")
        assertEquals(1, directory.listFiles().orEmpty().size)

        job.cancel()
        runCurrent()
        pending.removeFirst().run()
        runCurrent()
        assertTrue(job.isCancelled)
        assertTrue(directory.listFiles().orEmpty().isEmpty())
    }

    private fun overLimit(name: String, bytes: ByteArray, mib: Int): Uri {
        val file = temp.newFile(name)
        RandomAccessFile(file, "rw").use { it.write(bytes); it.setLength(mib * 1024L * 1024 + 1) }
        return Uri.fromFile(file)
    }

    private fun mimeUri(file: File, mime: String): Uri {
        val authority = "test.assets"
        ShadowContentResolver.registerProviderInternal(authority, object : ContentProvider() {
            override fun onCreate() = true
            override fun getType(uri: Uri) = mime
            override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            override fun insert(uri: Uri, values: ContentValues?): Uri? = null
            override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
            override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?,
                sortOrder: String?): Cursor? = null
        })
        return Uri.parse("content://$authority/asset")
    }
}
