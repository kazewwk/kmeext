package io.github.kazewwk.kmeext.manager.interop

import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import dalvik.system.DexClassLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class OriginalKmeerProbeTest {
    @Test
    fun recordsWhetherOriginalReaderCanInitializeForAllSixExports() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val arguments = InstrumentationRegistry.getArguments()
        val dexDirectory = arguments.getString("kmeerOriginalDexDir")
        val exportDirectory = arguments.getString("interopCopyExports")
        assumeTrue("Pass original DEX/Realm files and the six exported CMO files",
            dexDirectory != null && exportDirectory != null)
        val input = File(requireNotNull(dexDirectory))
        val dex = input.listFiles { file -> file.extension == "dex" }.orEmpty().sortedBy { it.name }
        val exports = File(requireNotNull(exportDirectory)).listFiles { file -> file.name.endsWith(".cmo.png") }
            .orEmpty().sortedBy { it.name }
        assertTrue(dex.isNotEmpty())
        assertEquals(6, exports.size)
        val loader = DexClassLoader(dex.joinToString(File.pathSeparator) { it.path },
            instrumentation.targetContext.codeCacheDir.path, input.path, ClassLoader.getSystemClassLoader().parent)
        // The isolated loader must resolve Kmeer's classes, without the SDK bundled in this test APK.
        val reader = Class.forName("ຠ.ԩ", false, loader)
        assertSame(loader, reader.classLoader)
        val failure = runCatching { Class.forName(reader.name, true, loader) }.exceptionOrNull()
        val causes = generateSequence(failure) { it.cause }.joinToString(" -> ") { "${it.javaClass.name}: ${it.message}" }
        val nativeFailure = runCatching { System.load(File(input, "librealm-jni.so").path) }.exceptionOrNull()
        println("P12 Kmeer DEX: ${exports.joinToString { it.name }}")
        println("P12 Kmeer DEX initialization: $causes")
        println("P12 Kmeer Realm JNI on ${Build.SUPPORTED_ABIS.joinToString()}: $nativeFailure")
        assertTrue("The probe must record an initialization or native dependency preventing the open",
            failure is LinkageError || failure is ClassNotFoundException || nativeFailure is UnsatisfiedLinkError)
    }
}
