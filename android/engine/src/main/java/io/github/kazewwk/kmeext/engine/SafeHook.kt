package io.github.kazewwk.kmeext.engine

import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

enum class Feature(val key: String) {
    BACKGROUND("background"), TRANSPARENCY("transparency"), VIDEO("video"), GLASS("glass"),
    PARTICLES("particles"), COLOR("color"), BUBBLE("bubble"), AVATAR("avatar"), BAR("bar"),
    FONT("font"), RULES("rules"), TOUCH("touch"), TRANSITION("transition"), ICONS("icons"),
    LAYOUT("layout"), DECORATIONS("decorations"), COMPONENTS("components"), ADAPTATION("adaptation");

    companion object {
        internal val reduced = setOf(VIDEO.key, GLASS.key, PARTICLES.key)
    }
}

class FeatureGate(initialSettings: EngineSettings = EngineSettings()) {
    @Volatile var settings = initialSettings
    @Volatile var mode = SafeMode.Level.NORMAL
    private val tripped = ConcurrentHashMap.newKeySet<String>()

    fun allows(feature: Feature) = allows(feature.key)
    fun allows(key: String): Boolean = key !in settings.disabled && aliases[key] !in settings.disabled && key !in tripped &&
        when (mode) {
            SafeMode.Level.NORMAL -> true
            SafeMode.Level.REDUCED -> key !in Feature.reduced
            SafeMode.Level.DISABLED -> false
        }

    fun trip(key: String): Boolean = tripped.add(key)
    fun isTripped(key: String): Boolean = key in tripped

    private companion object {
        val aliases = mapOf(Feature.ICONS.key to "icon", Feature.TRANSITION.key to "transitions")
    }
}

class SafeHook(
    private val backend: HookBackend,
    private val gate: FeatureGate,
    private val threshold: Int = 3,
    private val onTrip: (String) -> Unit = {},
) {
    private val failures = ConcurrentHashMap<String, Int>()

    fun install(member: Executable, feature: Feature, callbacks: HookCallbacks) =
        install(member, feature.key, callbacks)

    fun install(member: Executable, feature: String, callbacks: HookCallbacks): AutoCloseable {
        return try {
            backend.hook(member, protect(member, feature, callbacks))
        } catch (error: Throwable) {
            failed(feature, error)
            AutoCloseable {}
        }
    }

    internal fun infrastructure(member: Executable, callbacks: HookCallbacks): AutoCloseable {
        val feature = "${member.declaringClass.simpleName}.${member.name}"
        return try {
            backend.hook(member, protect(member, feature, callbacks, gated = false))
        } catch (error: Throwable) {
            failed(feature, error)
            AutoCloseable {}
        }
    }

    fun run(feature: Feature, action: () -> Unit) {
        if (gate.allows(feature)) isolate(feature.key, action)
    }

    internal fun isolate(key: String, action: () -> Unit) {
        try {
            action()
        } catch (error: Throwable) {
            failed(key, error)
        }
    }

    internal fun failed(key: String, error: Throwable) {
        val count = failures.merge(key, 1, Int::plus) ?: 1
        runCatching { backend.log("Kmeext hook $key failed ($count)", error) }
        if (count >= threshold && gate.trip(key)) runCatching { onTrip(key) }
    }

    private fun protect(member: Executable, key: String, callback: HookCallbacks, gated: Boolean = true): HookCallbacks {
        fun enabled() = if (gated) gate.allows(key) else !gate.isTripped(key)
        return HookCallbacks(
            before = callback.before?.let { before ->
                { call ->
                    if (enabled()) {
                        val original = call.args.copyOf()
                        try {
                            before(call)
                            if (call.returnsEarly) checkReturn(member, call.earlyResult)
                            require(member.parameterTypes.indices.all { accepts(member.parameterTypes[it], call.args[it]) })
                        } catch (error: Throwable) {
                            original.copyInto(call.args)
                            call.clearEarlyReturn()
                            failed(key, error)
                        }
                    }
                }
            },
            after = callback.after?.let { after ->
                { call, result ->
                    if (!enabled()) result else try {
                        after(call, result).also { checkReturn(member, it) }
                    } catch (error: Throwable) {
                        failed(key, error)
                        result
                    }
                }
            },
            replace = callback.replace?.let { replace ->
                { call, next ->
                    if (!enabled()) next() else {
                        val arguments = call.args.copyOf()
                        var original: Result<Any?>? = null
                        fun proceed(): Any? {
                            require(member.parameterTypes.indices.all { accepts(member.parameterTypes[it], call.args[it]) })
                            val result = original ?: runCatching(next).also { original = it }
                            return result.getOrThrow()
                        }
                        try {
                            replace(call, ::proceed).also {
                                original?.exceptionOrNull()?.let { error -> throw error }
                                checkReturn(member, it)
                            }
                        } catch (error: Throwable) {
                            if (original?.exceptionOrNull() !== error) failed(key, error)
                            arguments.copyInto(call.args)
                            proceed()
                        }
                    }
                }
            },
        )
    }

    private fun checkReturn(member: Executable, result: Any?) {
        val type = (member as? Method)?.returnType ?: Void.TYPE
        require(accepts(type, result)) { "Expected ${type.name} from ${member.name}" }
    }

    private fun accepts(type: Class<*>, value: Any?): Boolean = when (type) {
        Void.TYPE -> value == null
        Boolean::class.javaPrimitiveType -> value is Boolean
        Byte::class.javaPrimitiveType -> value is Byte
        Short::class.javaPrimitiveType -> value is Short
        Char::class.javaPrimitiveType -> value is Char
        Int::class.javaPrimitiveType -> value is Int
        Long::class.javaPrimitiveType -> value is Long
        Float::class.javaPrimitiveType -> value is Float
        Double::class.javaPrimitiveType -> value is Double
        else -> value == null || type.isInstance(value)
    }
}
