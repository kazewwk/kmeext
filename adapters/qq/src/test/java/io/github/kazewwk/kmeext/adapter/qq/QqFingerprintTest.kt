package io.github.kazewwk.kmeext.adapter.qq

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class QqFingerprintTest {
    @get:Rule val directory = TemporaryFolder()

    private fun File.put(path: String, value: String) = resolve(path).apply {
        parentFile?.mkdirs()
        writeText(value)
    }

    @Test fun baseIdentityMatchesManagerWithoutPatches() {
        val base = directory.root.put("base.apk", "QQ")
        val patchFree = directory.newFolder("data")
        assertEquals("qq:16410:2:${base.lastModified()}", QqFingerprint.calculate(16410, base, patchFree))
        assertEquals(QqFingerprint.calculate(16410, base, patchFree), QqFingerprint.calculate(16410, base))
    }

    @Test fun versionCodeChangesIdentity() {
        val base = directory.root.put("base.apk", "")
        assertNotEquals(QqFingerprint.calculate(16410, base), QqFingerprint.calculate(17090, base))
    }

    @Test fun baseSizeChangesIdentityWithSameMtime() {
        val base = directory.root.put("base.apk", "a")
        val modified = base.lastModified()
        val before = QqFingerprint.calculate(16410, base)
        base.writeText("more")
        assertTrue(base.setLastModified(modified))
        assertNotEquals(before, QqFingerprint.calculate(16410, base))
    }

    @Test fun baseMtimeChangesIdentityWithSameSize() {
        val base = directory.root.put("base.apk", "a")
        val before = QqFingerprint.calculate(16410, base)
        assertTrue(base.setLastModified(base.lastModified() - 8_000))
        assertNotEquals(before, QqFingerprint.calculate(16410, base))
    }

    @Test fun tinkerContentChangesIdentityWithSameSizeAndMtime() {
        val base = directory.root.put("base.apk", "a")
        val data = directory.newFolder("data")
        val patch = data.put("tinker/patch-a/patch-a.apk", "before")
        val modified = patch.lastModified()
        val before = QqFingerprint.calculate(16410, base, data)
        patch.writeText("change")
        assertTrue(patch.setLastModified(modified))
        assertNotEquals(before, QqFingerprint.calculate(16410, base, data))
    }

    @Test fun qfixBelowFilesIsIncluded() {
        val base = directory.root.put("base.apk", "a")
        val data = directory.newFolder("data")
        data.put("files/qfix/patch.dex", "patch")
        assertNotEquals(QqFingerprint.calculate(16410, base), QqFingerprint.calculate(16410, base, data))
    }

    @Test fun physicalRfixPatchDirectoryIsIncluded() {
        val base = directory.root.put("base.apk", "a")
        val data = directory.newFolder("data")
        data.put("rfix/patch-112/tinker.apk", "rfix")
        assertNotEquals(QqFingerprint.calculate(16410, base), QqFingerprint.calculate(16410, base, data))
    }

    @Test fun patchOrderIsIndependentOfDirectoryEnumeration() {
        val left = directory.newFolder("left")
        val right = directory.newFolder("right")
        val base = directory.root.put("base.apk", "a")
        left.put("tinker/patch-b.apk", "b")
        left.put("tinker/patch-a.apk", "a")
        right.put("tinker/patch-a.apk", "a")
        right.put("tinker/patch-b.apk", "b")
        assertEquals(QqFingerprint.calculate(16410, base, left), QqFingerprint.calculate(16410, base, right))
    }

    @Test fun appCacheAndPatchMetadataDoNotEnterFingerprint() {
        val base = directory.root.put("base.apk", "a")
        val data = directory.newFolder("data")
        data.put("cache/irrelevant.apk", "apk")
        data.put("tinker/patch.info", "metadata")
        assertEquals(QqFingerprint.calculate(16410, base), QqFingerprint.calculate(16410, base, data))
    }

    @Test fun removingPatchRestoresManagerIdentity() {
        val base = directory.root.put("base.apk", "a")
        val data = directory.newFolder("data")
        val patch = data.put("app_qfix/code.jar", "a")
        assertNotEquals(QqFingerprint.calculate(16410, base), QqFingerprint.calculate(16410, base, data))
        assertTrue(patch.delete())
        assertEquals(QqFingerprint.calculate(16410, base), QqFingerprint.calculate(16410, base, data))
    }
}
