package io.github.kazewwk.kmeext.engine

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HostFilesTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun launchRemovesLegacyFilesWithoutCreatingACacheForAnUnpublishedHost() {
        val files = temp.newFolder("files")
        val cache = temp.newFolder("cache")
        cache.resolve("velum").apply { mkdirs(); resolve("adaptation.json").writeText("old") }
        files.resolve(".velum").apply { mkdirs(); resolve("boot").writeText("0 2 1") }
        val host = HostFiles(cache, files)
        host.start(null, hasPointer = false)
        assertFalse(cache.resolve("velum").exists())
        assertFalse(files.resolve(".velum").exists())
        assertFalse(cache.resolve("kmeext").exists())
    }

    @Test fun cleanupRemovesOldAndCurrentCachesAndWaitsForATheme() {
        val files = temp.newFolder("files")
        val cache = temp.newFolder("cache")
        val host = HostFiles(cache, files)
        host.start(0, hasPointer = true)
        host.directory.mkdirs()
        host.adaptation.writeText("previous adaptation")
        host.directory.resolve("boot").writeText("boot")
        files.resolve(".velum").mkdirs()
        host.cleanup(1)
        assertFalse(cache.resolve("kmeext").exists())
        assertFalse(files.resolve(".velum").exists())
        host.start(1, hasPointer = false)
        assertFalse(cache.resolve("kmeext").exists())
    }

    @Test fun aColdHostProcessesMissedCleanupEvenIfANewThemeWasAlreadyPushed() {
        val cache = temp.newFolder("cache")
        val files = temp.newFolder("files")
        val running = HostFiles(cache, files)
        running.start(0, hasPointer = true)
        running.directory.mkdirs()
        running.adaptation.writeText("old")
        val restarted = HostFiles(cache, files)
        restarted.start(1, hasPointer = true)
        assertFalse(running.directory.exists())
        restarted.directory.mkdirs()
        restarted.adaptation.writeText("new")
        HostFiles(cache, files).start(1, hasPointer = true)
        assertEquals("new", restarted.adaptation.readText())
    }
}
