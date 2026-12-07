package io.github.kazewwk.kmeext.ui.studio

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.kazewwk.kmeext.manager.api.SchemeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A dotted path into theme.json, for example `components.bubble.self.textColor`. */
typealias JsonPath = List<String>

fun path(dotted: String): JsonPath = dotted.split('.').filter { it.isNotEmpty() }

/**
 * Editing session over the active scheme's user overrides.
 *
 * Edits apply to a local copy immediately (so the preview reacts on the next frame), are pushed to
 * the scheme repository after a short debounce, and are recorded for undo/redo. Continuous gestures
 * such as slider drags pass the same [gestureKey] so one drag becomes one undo step.
 */
@Stable
class StudioState(
    initial: JsonObject,
    private val repository: SchemeRepository,
    private val scope: CoroutineScope,
) {
    var overrides by mutableStateOf(initial)
        private set

    private val undoStack = ArrayDeque<JsonObject>()
    private val redoStack = ArrayDeque<JsonObject>()
    private var lastGesture: String? = null
    private var pushJob: Job? = null

    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    /** Bumps whenever [overrides] changes; used as a key to re-resolve the preview. */
    var revision by mutableStateOf(0)
        private set

    fun set(path: JsonPath, value: JsonElement?, gestureKey: String? = null) {
        val next = overrides.withPath(path, value ?: JsonNull)
        commit(next, gestureKey)
    }

    internal fun setAll(values: Map<JsonPath, JsonElement?>, gestureKey: String? = null) {
        val next = values.entries.fold(overrides) { current, (path, value) ->
            current.withPath(path, value ?: JsonNull)
        }
        commit(next, gestureKey)
    }

    /** Removes a user override so the value falls back to the theme's own. */
    fun reset(path: JsonPath) {
        val next = overrides.withoutPath(path)
        commit(next, null)
    }

    fun resetAll() = commit(JsonObject(emptyMap()), null)

    fun isOverridden(path: JsonPath): Boolean = overrides.at(path) != null

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(overrides)
        apply(prev)
        lastGesture = null
    }

    fun redo() {
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(overrides)
        apply(next)
        lastGesture = null
    }

    /** Called when an external change (another screen, import) replaced the overrides. */
    fun syncFromRepository(external: JsonObject) {
        if (external == overrides || pushJob?.isActive == true) return
        overrides = external
        revision++
    }

    private fun commit(next: JsonObject, gestureKey: String?) {
        if (next == overrides) return
        val sameGesture = gestureKey != null && gestureKey == lastGesture
        if (!sameGesture) {
            undoStack.addLast(overrides)
            if (undoStack.size > MAX_HISTORY) undoStack.removeFirst()
        }
        redoStack.clear()
        lastGesture = gestureKey
        apply(next)
    }

    private fun apply(next: JsonObject) {
        overrides = next
        revision++
        canUndo = undoStack.isNotEmpty()
        canRedo = redoStack.isNotEmpty()
        pushJob?.cancel()
        pushJob = scope.launch {
            delay(PUSH_DEBOUNCE_MS)
            repository.update { it.copy(overrides = next, updatedAtMillis = System.currentTimeMillis()) }
        }
    }

    companion object {
        private const val MAX_HISTORY = 100
        private const val PUSH_DEBOUNCE_MS = 300L
    }
}

@Composable
fun rememberStudioState(initial: JsonObject, repository: SchemeRepository, scope: CoroutineScope): StudioState =
    remember(repository) { StudioState(initial, repository, scope) }

// ---------------------------------------------------------------------------------------------
// JSON path helpers

fun JsonObject.at(path: JsonPath): JsonElement? {
    var cur: JsonElement = this
    for (key in path) {
        cur = (cur as? JsonObject)?.get(key) ?: return null
    }
    return cur
}

fun JsonObject.withPath(path: JsonPath, value: JsonElement): JsonObject {
    if (path.isEmpty()) return (value as? JsonObject) ?: this
    val head = path.first()
    val child = (this[head] as? JsonObject) ?: JsonObject(emptyMap())
    val newChild = if (path.size == 1) value else child.withPath(path.drop(1), value)
    return JsonObject(this + (head to newChild))
}

fun JsonObject.withoutPath(path: JsonPath): JsonObject {
    if (path.isEmpty()) return this
    val head = path.first()
    if (path.size == 1) return JsonObject(this - head)
    val child = this[head] as? JsonObject ?: return this
    val newChild = child.withoutPath(path.drop(1))
    return if (newChild.isEmpty()) JsonObject(this - head) else JsonObject(this + (head to newChild))
}

fun JsonElement?.asFloat(): Float? = (this as? JsonPrimitive)?.content?.toFloatOrNull()
fun JsonElement?.asString(): String? = (this as? JsonPrimitive)?.takeIf { it.isString }?.content
fun JsonElement?.asBool(): Boolean? = (this as? JsonPrimitive)?.content?.toBooleanStrictOrNull()
fun JsonElement?.asStringList(): List<String> = (this as? JsonArray)?.mapNotNull { it.asString() }.orEmpty()

fun json(value: String) = JsonPrimitive(value)
fun json(value: Number) = JsonPrimitive(value)
fun json(value: Boolean) = JsonPrimitive(value)
fun jsonArray(values: List<String>) = JsonArray(values.map { JsonPrimitive(it) })
fun jsonObject(vararg pairs: Pair<String, JsonElement>) = JsonObject(mapOf(*pairs))
