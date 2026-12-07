// Ported from Kmeer (red.lolita.aoba) with the author's permission.
package io.github.kazewwk.kmeext.adapter.qq.messages

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.widget.TextView
import io.github.kazewwk.kmeext.adapter.qq.QqReflect
import io.github.kazewwk.kmeext.adapter.qq.QqRuntime
import io.github.kazewwk.kmeext.adapter.qq.activity
import io.github.kazewwk.kmeext.engine.Feature
import io.github.kazewwk.kmeext.engine.HookCallbacks
import io.github.kazewwk.kmeext.engine.SafeMode
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.WeakHashMap

internal class QqAntiRevoke(private val runtime: QqRuntime) {
    private val main = Handler(Looper.getMainLooper())
    private val session = RevokeSession<Observation>()
    private val ctx get() = runtime.ctx
    private var supported = false
    private var finder: Binding? = null
    private var failed = false

    fun install() {
        session.close()
        supported = hostBuild() == 17090L
        finder = null
        failed = false
        refresh()
    }

    fun refresh() {
        val enabled = enabled()
        val binding = if (enabled && supported && !failed) finder ?: resolve()?.also { finder = it } else null
        val account = binding?.account()
        session.sync(enabled, binding != null, ctx.features.mode != SafeMode.Level.NORMAL, account) { uid ->
            checkNotNull(binding).open(uid)
        }
        session.current(account)?.expire()
    }

    private fun enabled() = ctx.kmeerLab.overrides.experimental?.antiRevoke == true &&
        ctx.features.mode == SafeMode.Level.NORMAL && ctx.features.allows(Feature.ADAPTATION) &&
        ctx.features.allows("qq.antiRevoke")

    private fun resolve(): Binding? {
        val capture = runtime.method("revoke.capture") ?: return null
        val bind = runtime.method("revoke.bind") ?: return null
        val label = runtime.method("revoke.label") ?: return null
        val item = runtime.method("revoke.item") ?: return null
        val callback = QqReflect.load(ctx.hostClassLoader, "mqq.app.IAccountCallback") ?: return null
        val add = runtime.named("mqq.app.MobileQQ", "registerAccountCallback", callback) ?: return null
        val remove = runtime.named("mqq.app.MobileQQ", "unregisterAccountCallback", callback) ?: return null
        if (!callback.isInterface || !add.declaringClass.isInstance(ctx.app)) return null
        return Binding(capture, bind, label, item, callback, add, remove)
    }

    @Suppress("DEPRECATION")
    private fun hostBuild(): Long? = runCatching {
        val info = ctx.app.packageManager.getPackageInfo(ctx.app.packageName, 0)
        if (info.versionName != "9.3.90") return null
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
    }.getOrNull()

    private inner class Binding(
        val capture: Method,
        val bind: Method,
        val label: Method,
        val item: Method,
        val callbackType: Class<*>,
        val register: Method,
        val unregister: Method,
    ) {
        fun account(): String? = (QqReflect.call(QqReflect.call(ctx.app, "peekAppRuntime"), "getCurrentUid") as? String)
            ?.takeIf { it.startsWith("u_") }

        fun open(account: String): Observation? {
            val next = Observation(this, account)
            return try {
                next.listen()
                next
            } catch (_: Exception) {
                next.close()
                failed = true
                ctx.backend.log("Kmeext QQ anti-revoke binding unavailable")
                null
            } catch (_: LinkageError) {
                next.close()
                failed = true
                ctx.backend.log("Kmeext QQ anti-revoke hook unavailable")
                null
            }
        }
    }

    private inner class Observation(private val binding: Binding, private val uid: String) : AutoCloseable {
        @Volatile private var open = true
        private val hooks = mutableListOf<AutoCloseable>()
        private val buffer = RevokeBuffer(SystemClock::elapsedRealtime)
        private val applied = WeakHashMap<TextView, Applied>()
        private val timer = Runnable { expire() }
        private var nextExpiry: Long? = null

        fun listen() {
            val changes = Proxy.newProxyInstance(ctx.hostClassLoader, arrayOf(binding.callbackType)) { proxy, method, args ->
                when (method.name) {
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.firstOrNull()
                    "toString" -> "Kmeext QQ account observer"
                    "onAccountChanged", "onLogout" -> {
                        main.post {
                            if (open) {
                                session.close()
                                if (method.name == "onAccountChanged") refresh()
                            }
                        }
                        null
                    }
                    else -> null
                }
            }
            hooks += AutoCloseable { binding.unregister.invoke(ctx.app, changes) }
            binding.register.invoke(ctx.app, changes)
            hooks += ctx.backend.hook(binding.capture, HookCallbacks(after = { call, result ->
                guarded { capture(call.args.getOrNull(1)) }
                result
            }))
            hooks += ctx.backend.hook(binding.bind, HookCallbacks(
                before = { call -> guarded { label(call.receiver)?.let(::restore) } },
                after = { call, result ->
                    guarded { render(call.receiver) }
                    result
                },
            ))
        }

        private fun guarded(action: () -> Unit) {
            if (!open) return
            try {
                val account = binding.account()
                if (enabled() && session.current(account) === this) action()
                else main.post { if (open) refresh() }
            } catch (_: Exception) {
                main.post {
                    if (open) {
                        failed = true
                        session.close()
                        ctx.backend.log("Kmeext QQ anti-revoke returned to the native message view")
                    }
                }
            }
        }

        private fun capture(record: Any?) {
            if (record == null) return
            val sender = QqReflect.call(record, "getSenderUid") as? String ?: return
            if (sender == uid || QqReflect.call(record, "getRecallTime") != 0L) return
            val key = key(record, sender) ?: return
            val sentAt = if (key.time < 1_000_000_000_000L) key.time * 1000 else key.time
            if (System.currentTimeMillis() - sentAt !in 0..RevokeBuffer.KEEP_MS) return
            val elements = QqReflect.call(record, "getElements") as? List<*> ?: return
            if (elements.isEmpty() || elements.size > 24) return
            val text = buildString {
                for (element in elements) {
                    if (QqReflect.call(element, "getElementType") != 1) return
                    val value = QqReflect.call(element, "getTextElement") ?: return
                    append(QqReflect.call(value, "getContent") as? String ?: return)
                }
            }
            synchronized(this) {
                if (!open) return
                buffer.remember(key, text)
                scheduleExpiry(buffer.nextExpiry())
            }
        }

        private fun render(component: Any?) {
            val label = label(component) ?: return
            val activity = label.context.activity() ?: return
            if (ctx.pages.page(activity).key != "chat") return
            val item = binding.item.invoke(component) ?: return
            val record = QqReflect.call(item, "getMsgRecord") ?: return
            val elements = QqReflect.call(record, "getElements") as? List<*> ?: return
            val revoked = elements.firstNotNullOfOrNull {
                QqReflect.call(QqReflect.call(it, "getGrayTipElement"), "getRevokeElement")
            } ?: return
            val sender = (QqReflect.call(revoked, "getOrigMsgSenderUid") as? String)?.takeIf(String::isNotBlank)
                ?: QqReflect.call(record, "getSenderUid") as? String ?: return
            val operator = QqReflect.call(revoked, "getOperatorUid") as? String ?: return
            val ownAction = QqReflect.call(revoked, "getIsSelfOperate") as? Boolean ?: return
            val key = key(record, sender) ?: return
            val cached = buffer.findPeerRevoke(key, uid, operator, ownAction) ?: return
            val marker = Any()
            val display = retainedRevokeText(cached.text).apply {
                setSpan(marker, 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            applied[label] = Applied(label.text, marker, cached.expires)
            label.text = display
            scheduleExpiry(cached.expires)
        }

        private fun label(component: Any?) =
            if (Looper.myLooper() == Looper.getMainLooper() && component != null) binding.label.invoke(component) as? TextView
            else null

        private fun restore(label: TextView) {
            val previous = applied.remove(label) ?: return
            val text = label.text
            if (text is Spanned && text.getSpanStart(previous.marker) >= 0) label.text = previous.original
        }

        @Synchronized
        private fun scheduleExpiry(whenDue: Long?) {
            if (!open || whenDue == null || nextExpiry?.let { it <= whenDue } == true) return
            main.removeCallbacks(timer)
            nextExpiry = whenDue
            main.postDelayed(timer, (whenDue - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        }

        fun expire() {
            synchronized(this) {
                main.removeCallbacks(timer)
                nextExpiry = null
            }
            if (!enabled() || session.current(binding.account()) !== this) return
            val now = SystemClock.elapsedRealtime()
            applied.keys.toList().filter { (applied[it]?.expires ?: 0L) <= now }.forEach(::restore)
            scheduleExpiry(listOfNotNull(buffer.nextExpiry(), applied.values.minOfOrNull(Applied::expires)).minOrNull())
        }

        override fun close() {
            synchronized(this) {
                open = false
                main.removeCallbacks(timer)
                buffer.clear()
            }
            for (hook in hooks.asReversed()) runCatching(hook::close)
            hooks.clear()
            applied.keys.toList().forEach(::restore)
        }
    }

    private data class Applied(val original: CharSequence, val marker: Any, val expires: Long)

    private fun key(record: Any, sender: String): RevokeKey? {
        return RevokeKey(
            QqReflect.call(record, "getChatType") as? Int ?: return null,
            QqReflect.call(record, "getPeerUid") as? String ?: return null,
            sender,
            QqReflect.call(record, "getMsgId") as? Long ?: return null,
            QqReflect.call(record, "getMsgSeq") as? Long ?: return null,
            QqReflect.call(record, "getMsgTime") as? Long ?: return null,
        ).takeIf(RevokeKey::isValid)
    }
}

internal fun retainedRevokeText(text: String) = SpannableStringBuilder(text).append('\n').append("对方尝试撤回了一条消息")
