package io.github.kazewwk.velum.adapter.qq

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.widget.EditText
import android.widget.ImageView
import android.widget.ScrollView
import android.widget.TabHost
import android.widget.TextView
import io.github.kazewwk.velum.engine.CompoundIcon
import io.github.kazewwk.velum.engine.IconTarget
import io.github.kazewwk.velum.engine.OverlayLayer
import io.github.kazewwk.velum.engine.PageBindings
import io.github.kazewwk.velum.engine.ScrollSource
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

internal object QqReflect {
    private val methods = ConcurrentHashMap<Pair<Class<*>, String>, List<Method>>()
    private val fields = ConcurrentHashMap<Pair<Class<*>, String>, List<Field>>()

    fun methods(type: Class<*>, name: String): List<Method> = methods.getOrPut(type to name) {
        generateSequence(type) { it.superclass }.flatMap { it.declaredMethods.asSequence() }
            .filter { it.name == name }.onEach { it.isAccessible = true }.toList()
    }

    fun call(instance: Any?, name: String, vararg args: Any?): Any? {
        instance ?: return null
        return runCatching {
            methods(instance.javaClass, name).firstOrNull { method ->
                method.parameterCount == args.size && method.parameterTypes.zip(args).all { (type, value) ->
                    value == null && !type.isPrimitive || value != null && (type.isInstance(value) ||
                        type == Int::class.javaPrimitiveType && value is Int ||
                        type == Boolean::class.javaPrimitiveType && value is Boolean)
                }
            }?.invoke(instance, *args)
        }.getOrNull()
    }

    fun field(instance: Any?, name: String): Field? {
        instance ?: return null
        return fields.getOrPut(instance.javaClass to name) {
            generateSequence(instance.javaClass) { it.superclass }
                .mapNotNull { runCatching { it.getDeclaredField(name).apply { isAccessible = true } }.getOrNull() }
                .take(1).toList()
        }.firstOrNull()
    }

    fun read(instance: Any?, name: String): Any? = runCatching { field(instance, name)?.get(instance) }.getOrNull()

    fun load(loader: ClassLoader, name: String): Class<*>? = runCatching { Class.forName(name, false, loader) }.getOrNull()

    fun static(loader: ClassLoader, owner: String, name: String): Any? =
        runCatching { load(loader, owner)?.getMethod(name)?.invoke(null) }.getOrNull()
}

internal fun Context.activity(): Activity? =
    generateSequence(this) { current -> (current as? ContextWrapper)?.baseContext?.takeUnless { it === current } }
        .filterIsInstance<Activity>().firstOrNull()

internal fun View.isType(name: String): Boolean =
    generateSequence(javaClass as Class<*>) { it.superclass }.any { it.name == name }

internal fun View.idName(): String? = if (id == View.NO_ID || id == 0) null
    else runCatching { resources.getResourceEntryName(id) }.getOrNull()

internal fun View.parents(): Sequence<View> = generateSequence(this) { it.parent as? View }
internal fun View.hasParent(type: String) = parents().any { it.isType(type) }

internal fun View.tree(skip: (View) -> Boolean = { false }): Sequence<View> = sequence {
    val pending = ArrayDeque<View>()
    pending.add(this@tree)
    while (pending.isNotEmpty()) {
        val view = pending.removeLast()
        if (view is OverlayLayer) continue
        yield(view)
        if (view is ViewGroup && !skip(view)) for (i in view.childCount - 1 downTo 0) pending.add(view.getChildAt(i))
    }
}

internal fun View.visibleOnScreen() = isShown && width > 0 && height > 0 && getGlobalVisibleRect(Rect())

internal fun View.label(): String = contentDescription?.toString()?.trim()?.takeIf(String::isNotEmpty)
    ?: (this as? TextView)?.text?.toString()?.trim().orEmpty()

internal fun View.icon(key: String, slot: CompoundIcon? = null): IconTarget? {
    if (this is ImageView) return IconTarget(key, this)
    if (this is TextView) {
        val compound = slot ?: compoundDrawablesRelative.indexOfFirst { it != null }
            .takeIf { it >= 0 }?.let { CompoundIcon.entries[it] }
        return compound?.let { IconTarget(key, this, it) }
    }
    return null
}

internal class QqViewSignals(activity: Activity) {
    val content = activity.window.decorView.findViewById<ViewGroup>(android.R.id.content)
    val views = content?.tree { it.isType(QqFinders.SWIPE) ||
        it.javaClass.name.endsWith(".GuildBlockContainer") || it.javaClass.name.endsWith(".AppShortcutBarScrollView")
    }?.toList().orEmpty()

    private fun type(name: String) = views.firstOrNull { it.isType(name) }
    val drawer = views.firstOrNull {
        (it.isType(QqPages.DRAWER) || it.isType(QqPages.DRAWER_LEGACY)) && it.visibleOnScreen()
    } as? ViewGroup
    val tab = (views.firstOrNull { it.isType(QqPages.TAB_LAYOUT) && it.isShown } ?: type(QqPages.TAB_HOST)) as? ViewGroup
    val edit = views.firstOrNull { it is EditText && it.isType(QqPages.CHAT_EDIT) && it.isShown } as? EditText
    val chatRoot = views.firstOrNull { it.javaClass.name.startsWith(QqPages.CHAT_ROOT) && it.isShown } as? ViewGroup
    val chatList = type(QqPages.CHAT_LIST) as? ViewGroup
    val chatTitle = type(QqPages.CHAT_TITLE) as? ViewGroup
    val homeList = type(QqPages.HOME_LIST) as? ViewGroup
    val homeTitle = type(QqPages.TOP_TITLE) as? ViewGroup
    val widget = type(QqFinders.SPLASH_WIDGET) as? ViewGroup
    val inputIcons = views.firstOrNull {
        (it.isType(QqPages.INPUT_ICONS) || it.isType("${QqFinders.MOBILE}.activity.aio.panel.PanelIconLinearLayout")) && it.isShown
    } as? ViewGroup
    val panel = type(QqPages.MORE_PANEL) as? ViewGroup
    val secondaryNav = type(QqPages.SECONDARY_NAV)
    val isGroupAssistant = secondaryNav?.tree()?.any { it.label().contains("群助手设置") } == true

    fun tabKey(fragment: String?): String? {
        val tag = (tab as? TabHost)?.currentTabTag ?: QqReflect.call(tab, "getCurrentTabTag") as? String
        return QqPages.tab(tag, fragment) ?: tab?.tree()?.filter { it.isSelected }?.firstNotNullOfOrNull {
            QqPages.tab(it.label()) ?: (it as? ViewGroup)?.tree()?.firstNotNullOfOrNull { child -> QqPages.tab(child.label()) }
        }
    }

    fun bindings(page: String, configuredIcons: Set<String> = emptySet()): PageBindings {
        val list = when (page) {
            "main" -> homeList
            "chat" -> chatList?.tree()?.firstOrNull { it.isType("androidx.recyclerview.widget.RecyclerView") } as? ViewGroup
                ?: chatList
            "drawer" -> drawer?.tree()?.firstOrNull { it is ScrollView || it.isType("androidx.recyclerview.widget.RecyclerView") } as? ViewGroup
            "contacts", "settings", "secondary" -> views.firstOrNull {
                it.isShown && (it is android.widget.AbsListView || it.isType("androidx.recyclerview.widget.RecyclerView"))
            } as? ViewGroup
            else -> null
        }
        val root = when (page) {
            "main", "contacts", "discover" -> (type("${QqFinders.MOBILE}.activity.recent.cur.DragFrameLayout")
                ?: type(QqPages.TAB_FRAME) ?: type(QqPages.TAB_HOST)) as? ViewGroup
            "chat" -> chatRoot?.parent as? ViewGroup ?: chatRoot
            "drawer" -> drawer
            "splash" -> widget
            else -> null
        }
        return PageBindings(
            icons = QqIcons.page(this, page, configuredIcons),
            listContainer = list,
            headerContainer = when (page) {
                "main" -> homeList
                "chat" -> chatTitle
                "drawer" -> drawer?.tree()?.firstOrNull { it.isType(QqPages.DRAWER_STATUS) }?.parent as? ViewGroup
                else -> null
            },
            scroll = list?.let(::qqScrollSource),
            chatInput = edit.takeIf { page == "chat" },
            backgroundContainer = root?.takeIf { it.isAttachedToWindow },
            transparentViews = when (page) {
                "chat" -> inputIcons?.parents()?.drop(1)?.take(4)?.toList().orEmpty()
                "drawer" -> drawer?.tree()?.filter { it is android.widget.FrameLayout && it !== drawer &&
                    it.layoutParams?.width == ViewGroup.LayoutParams.MATCH_PARENT &&
                    it.layoutParams?.height == ViewGroup.LayoutParams.MATCH_PARENT }?.take(2)?.toList().orEmpty()
                else -> emptyList()
            },
        )
    }
}

private fun qqScrollSource(view: View): ScrollSource = ScrollSource { emit ->
    val range = QqReflect.methods(view.javaClass, "computeVerticalScrollRange").firstOrNull { it.parameterCount == 0 }
    val extent = QqReflect.methods(view.javaClass, "computeVerticalScrollExtent").firstOrNull { it.parameterCount == 0 }
    val offset = QqReflect.methods(view.javaClass, "computeVerticalScrollOffset").firstOrNull { it.parameterCount == 0 }
    fun position() {
        val available = (range?.invoke(view) as? Int ?: 0) - (extent?.invoke(view) as? Int ?: 0)
        emit(if (available <= 0) 0f else ((offset?.invoke(view) as? Int ?: view.scrollY).toFloat() / available).coerceIn(0f, 1f))
    }
    val scroll = ViewTreeObserver.OnScrollChangedListener(::position)
    val layout = ViewTreeObserver.OnGlobalLayoutListener(::position)
    val observer = view.viewTreeObserver
    observer.addOnScrollChangedListener(scroll)
    observer.addOnGlobalLayoutListener(layout)
    position()
    AutoCloseable {
        val current = if (observer.isAlive) observer else view.viewTreeObserver
        current.removeOnScrollChangedListener(scroll)
        current.removeOnGlobalLayoutListener(layout)
    }
}
