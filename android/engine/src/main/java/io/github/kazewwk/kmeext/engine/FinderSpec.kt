package io.github.kazewwk.kmeext.engine

import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindClass
import org.luckypray.dexkit.query.FindField
import org.luckypray.dexkit.query.FindMethod

enum class FinderType { METHOD, CONSTRUCTOR, FIELD, CLASS }
enum class FinderFailure(val wire: String) { MISSING("missing"), AMBIGUOUS("ambiguous") }

class FinderSpec(
    val key: String,
    val type: FinderType,
    val allowFailure: Boolean = false,
    val title: String = key,
    val query: DexKitBridge.() -> List<String>,
) {
    companion object {
        fun method(key: String, allowFailure: Boolean = false, title: String = key, query: FindMethod.() -> Unit) =
            FinderSpec(key, FinderType.METHOD, allowFailure, title) { findMethod(query).map { it.descriptor } }

        fun constructor(key: String, allowFailure: Boolean = false, title: String = key, query: FindMethod.() -> Unit) =
            FinderSpec(key, FinderType.CONSTRUCTOR, allowFailure, title) { findMethod(query).map { it.descriptor } }

        fun field(key: String, allowFailure: Boolean = false, title: String = key, query: FindField.() -> Unit) =
            FinderSpec(key, FinderType.FIELD, allowFailure, title) { findField(query).map { it.descriptor } }

        fun clazz(key: String, allowFailure: Boolean = false, title: String = key, query: FindClass.() -> Unit) =
            FinderSpec(key, FinderType.CLASS, allowFailure, title) { findClass(query).map { it.descriptor } }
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
