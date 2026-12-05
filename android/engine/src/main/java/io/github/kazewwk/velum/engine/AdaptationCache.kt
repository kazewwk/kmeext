package io.github.kazewwk.velum.engine

import android.app.Application
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.AtomicFile
import io.github.kazewwk.velum.theme.ThemeJson
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindClass
import org.luckypray.dexkit.query.FindField
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.wrap.DexClass
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method

enum class FinderType { METHOD, CONSTRUCTOR, FIELD, CLASS }
enum class FinderFailure(val wire: String) { MISSING("missing"), AMBIGUOUS("ambiguous") }

class FinderSpec(
    val key: String,
    val type: FinderType,
    val allowFailure: Boolean = false,
    val query: DexKitBridge.() -> List<String>,
) {
    companion object {
        fun method(key: String, allowFailure: Boolean = false, query: FindMethod.() -> Unit) =
            FinderSpec(key, FinderType.METHOD, allowFailure) { findMethod(query).map { it.descriptor } }

        fun constructor(key: String, allowFailure: Boolean = false, query: FindMethod.() -> Unit) =
            FinderSpec(key, FinderType.CONSTRUCTOR, allowFailure) { findMethod(query).map { it.descriptor } }

        fun field(key: String, allowFailure: Boolean = false, query: FindField.() -> Unit) =
            FinderSpec(key, FinderType.FIELD, allowFailure) { findField(query).map { it.descriptor } }

        fun clazz(key: String, allowFailure: Boolean = false, query: FindClass.() -> Unit) =
            FinderSpec(key, FinderType.CLASS, allowFailure) { findClass(query).map { it.descriptor } }
    }
}

data class FinderMatches(val results: Map<String, String>, val failures: Map<String, FinderFailure>)

object FinderRunner {
    fun run(bridge: DexKitBridge, specs: List<FinderSpec>, onError: (String, Throwable) -> Unit = { _, _ -> }) =
        collect(specs) { spec -> runCatching { spec.query(bridge) }.getOrElse { onError(spec.key, it); emptyList() } }

    /** A single logical query can span base and split APKs. Deduplicate identical descriptors across dex files. */
    fun run(bridges: List<DexKitBridge>, specs: List<FinderSpec>) =
        collect(specs) { spec -> bridges.flatMap { spec.query(it) } }

    fun collect(specs: List<FinderSpec>, search: (FinderSpec) -> List<String>): FinderMatches {
        require(specs.map(FinderSpec::key).distinct().size == specs.size) { "Duplicate finder key" }
        val results = linkedMapOf<String, String>()
        val failures = linkedMapOf<String, FinderFailure>()
        for (spec in specs) {
            val matches = search(spec).distinct()
            when (matches.size) {
                0 -> failures[spec.key] = FinderFailure.MISSING
                1 -> results[spec.key] = matches.single()
                else -> failures[spec.key] = FinderFailure.AMBIGUOUS
            }
        }
        return FinderMatches(results, failures)
    }
}

data class AdaptationIdentity(
    val pkg: String,
    val versionCode: Long,
    val apkSize: Long,
    val apkMtime: Long,
    val patchFingerprint: String,
    val finderSetVersion: Int,
    val velumVersion: String,
) {
    companion object {
        @Suppress("DEPRECATION")
        fun of(app: Application, adapter: HostAdapter, velumVersion: String): AdaptationIdentity {
            val info = app.packageManager.getPackageInfo(app.packageName, 0)
            val paths = listOf(app.applicationInfo.sourceDir) + app.applicationInfo.splitSourceDirs.orEmpty()
            val apks = paths.map(::File)
            return AdaptationIdentity(
                app.packageName, if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong(),
                apks.sumOf(File::length), apks.maxOf(File::lastModified), adapter.patchFingerprint(app),
                adapter.finderSetVersion, velumVersion,
            )
        }
    }
}

data class AdaptationCache(
    val identity: AdaptationIdentity,
    val matches: FinderMatches,
    val schema: Int = SCHEMA,
) {
    fun validFor(expected: AdaptationIdentity, specs: List<FinderSpec>): Boolean =
        schema == SCHEMA && identity == expected &&
            matches.results.keys.intersect(matches.failures.keys).isEmpty() &&
            matches.results.keys + matches.failures.keys == specs.map { it.key }.toSet()

    fun restore(specs: List<FinderSpec>, loader: ClassLoader): FinderResults {
        val found = linkedMapOf<String, Any>()
        val invalid = linkedSetOf<String>()
        for (spec in specs) {
            val descriptor = matches.results[spec.key] ?: continue
            try {
                found[spec.key] = when (spec.type) {
                    FinderType.METHOD -> DexMethod(descriptor).getMethodInstance(loader)
                    FinderType.CONSTRUCTOR -> DexMethod(descriptor).getConstructorInstance(loader)
                    FinderType.FIELD -> DexField(descriptor).getFieldInstance(loader)
                    FinderType.CLASS -> DexClass(descriptor).getInstance(loader)
                }
            } catch (_: Exception) {
                invalid += spec.key
            } catch (_: LinkageError) {
                invalid += spec.key
            }
        }
        return FinderResults(found, matches.failures, invalid, specs)
    }

    fun encode(): String = with(identity) {
        ThemeJson.compact(JsonObject(mapOf(
            "schema" to JsonPrimitive(schema),
            "pkg" to JsonPrimitive(pkg),
            "versionCode" to JsonPrimitive(versionCode),
            "apkSize" to JsonPrimitive(apkSize),
            "apkMtime" to JsonPrimitive(apkMtime),
            "patchFingerprint" to JsonPrimitive(patchFingerprint),
            "finderSetVersion" to JsonPrimitive(finderSetVersion),
            "velumVersion" to JsonPrimitive(velumVersion),
            "results" to JsonObject(matches.results.mapValues { JsonPrimitive(it.value) }),
            "failures" to JsonObject(matches.failures.mapValues { JsonPrimitive(it.value.wire) }),
        )))
    }

    fun write(file: File) {
        file.parentFile?.mkdirs()
        val atomic = AtomicFile(file)
        val stream = atomic.startWrite()
        try {
            stream.write(encode().encodeToByteArray())
            atomic.finishWrite(stream)
        } catch (error: Throwable) {
            atomic.failWrite(stream)
            throw error
        }
    }

    companion object {
        const val SCHEMA = 1

        fun decode(json: String): AdaptationCache {
            val root = ThemeJson.parse(json, "adaptation.json") as JsonObject
            fun primitive(value: Any?) = value as? JsonPrimitive ?: error("Invalid cache value")
            fun string(value: Any?) = primitive(value).takeIf { it.isString }?.contentOrNull ?: error("Expected string")
            fun long(key: String) = primitive(root[key]).takeUnless { it.isString }?.longOrNull ?: error("Expected $key")
            fun int(key: String) = long(key).also { require(it in 0..Int.MAX_VALUE) }.toInt()
            fun map(key: String) = (root[key] as JsonObject).mapValues { string(it.value) }
            val identity = AdaptationIdentity(
                string(root["pkg"]), long("versionCode"), long("apkSize"), long("apkMtime"),
                string(root["patchFingerprint"]), int("finderSetVersion"), string(root["velumVersion"]),
            )
            val failures = map("failures").mapValues { (_, wire) -> requireNotNull(FinderFailure.entries.firstOrNull { it.wire == wire }) }
            val results = map("results")
            require(results.keys.intersect(failures.keys).isEmpty())
            return AdaptationCache(identity, FinderMatches(results, failures), int("schema"))
        }

        fun read(fd: ParcelFileDescriptor): AdaptationCache =
            ParcelFileDescriptor.AutoCloseInputStream(fd).bufferedReader().use { decode(it.readText()) }
    }
}

class FinderResults internal constructor(
    private val found: Map<String, Any>,
    val failures: Map<String, FinderFailure>,
    val invalidDescriptors: Set<String>,
    specs: List<FinderSpec>,
) {
    val requiredFailures = specs.filter { !it.allowFailure && (it.key in failures || it.key in invalidDescriptors) }
        .mapTo(linkedSetOf(), FinderSpec::key)
    val keys: Set<String> get() = found.keys
    fun method(key: String) = found[key] as? Method
    fun constructor(key: String) = found[key] as? Constructor<*>
    fun field(key: String) = found[key] as? Field
    fun clazz(key: String) = found[key] as? Class<*>
}
