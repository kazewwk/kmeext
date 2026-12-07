package io.github.kazewwk.kmeext.engine

import org.junit.Assert.*
import org.junit.Test

class AdaptationCacheTest {
    class Target(val number: Int) {
        fun call(value: Int) = value + number
    }

    private val className = Target::class.java.name.replace('.', '/')
    private val descriptor = "L$className;->call(I)I"
    private val identity = AdaptationIdentity("com.tencent.mobileqq", 30, 1000, 50, "patchA", 2, "0.1.0")
    private val found = finder("call")
    private val missing = finder("optional", optional = true)
    private val ambiguous = finder("ambiguous")
    private val specs = listOf(found, missing, ambiguous)
    private val matches = FinderMatches(mapOf("call" to descriptor),
        mapOf("optional" to FinderFailure.MISSING, "ambiguous" to FinderFailure.AMBIGUOUS))
    private val cache = AdaptationCache(identity, matches)
    private val loader = Target::class.java.classLoader!!

    @Test fun wireFormatRoundTrips() {
        val encoded = cache.encode()
        assertTrue(encoded.contains("\"patchFingerprint\":\"patchA\""))
        assertTrue(encoded.contains("\"optional\":\"missing\""))
        assertTrue(encoded.contains("\"ambiguous\":\"ambiguous\""))
        assertEquals(cache, AdaptationCache.decode(encoded))
    }

    @Test fun validIdentityAndCoverageAreAccepted() = assertTrue(cache.validFor(identity, specs))
    @Test fun changedPatchInvalidatesCache() = assertFalse(cache.validFor(identity.copy(patchFingerprint = "patchB"), specs))
    @Test fun changedApkSizeInvalidatesCache() = assertFalse(cache.validFor(identity.copy(apkSize = 1001), specs))
    @Test fun changedApkMtimeInvalidatesCache() = assertFalse(cache.validFor(identity.copy(apkMtime = 51), specs))
    @Test fun changedAppVersionInvalidatesCache() = assertFalse(cache.validFor(identity.copy(versionCode = 31), specs))
    @Test fun changedFinderSetInvalidatesCache() = assertFalse(cache.validFor(identity.copy(finderSetVersion = 3), specs))
    @Test fun unknownSchemaInvalidatesCache() = assertFalse(cache.copy(schema = 2).validFor(identity, specs))
    @Test fun incompletelyCoveredFinderSetInvalidatesCache() = assertFalse(cache.validFor(identity, specs + finder("another")))
    @Test fun restoredMethodCanRun() = assertEquals(7, cache.restore(specs, loader).method("call")?.invoke(Target(3), 4))

    @Test fun invalidDescriptorOnlyInvalidatesItsOwnKey() {
        val broken = cache.copy(matches = matches.copy(results = mapOf("call" to "L$className;->mismatch(I)I")))
        val result = broken.restore(specs, loader)
        assertEquals(setOf("call"), result.invalidDescriptors)
        assertNull(result.method("call"))
        assertEquals(setOf("call", "ambiguous"), result.requiredFailures)
    }

    @Test fun constructorDescriptorIsRestored() {
        val spec = finder("ctor", FinderType.CONSTRUCTOR)
        val cache = AdaptationCache(identity, FinderMatches(mapOf("ctor" to "L$className;-><init>(I)V"), emptyMap()))
        assertEquals(9, (cache.restore(listOf(spec), loader).constructor("ctor")?.newInstance(9) as Target).number)
    }

    @Test fun classAndFieldAreRestored() {
        val specs = listOf(finder("class", FinderType.CLASS), finder("field", FinderType.FIELD))
        val cache = AdaptationCache(identity, FinderMatches(mapOf("class" to "L$className;", "field" to "L$className;->number:I"), emptyMap()))
        val result = cache.restore(specs, loader)
        assertSame(Target::class.java, result.clazz("class"))
        assertEquals("number", result.field("field")?.name)
    }

    @Test fun resolverRecordsMissingAndAmbiguousSeparately() {
        val result = FinderRunner.collect(specs) {
            when (it.key) {
                "call" -> listOf(descriptor)
                "optional" -> emptyList()
                else -> listOf("one", "two")
            }
        }
        assertEquals(matches, result)
    }

    @Test fun repeatedIdenticalSplitDescriptorsAreOneHit() {
        assertEquals(mapOf("call" to descriptor), FinderRunner.collect(listOf(found)) { listOf(descriptor, descriptor) }.results)
    }

    @Test fun malformedCacheIsRejected() {
        assertThrows(IllegalArgumentException::class.java) { AdaptationCache.decode(cache.encode().replace("\"missing\"", "\"broken\"")) }
    }

    private fun finder(key: String, type: FinderType = FinderType.METHOD, optional: Boolean = false) =
        FinderSpec(key, type, optional) { emptyList() }
}
