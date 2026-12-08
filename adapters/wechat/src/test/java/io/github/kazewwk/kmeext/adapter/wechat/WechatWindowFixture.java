package io.github.kazewwk.kmeext.adapter.wechat;

import android.graphics.Typeface;
import android.widget.TextView;
import io.github.kazewwk.kmeext.engine.FontController;
import io.github.kazewwk.kmeext.render.RenderAssets;
import io.github.kazewwk.kmeext.render.bitmap.BitmapCache;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.widget.TextView;
import com.tencent.mm.ui.FrostedContentView;
import com.tencent.mm.ui.TabIconView;
import com.tencent.mm.ui.conversation.ConversationListView;
import com.tencent.mm.ui.widget.pulldown.WeUIBounceViewV2;
import com.tencent.mm.ui.chatting.view.MMChattingListView;
import com.tencent.mm.ui.widget.MMNeat7extView;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import io.github.kazewwk.kmeext.engine.BundleAssets;
import io.github.kazewwk.kmeext.engine.ColorMapper;
import io.github.kazewwk.kmeext.engine.ConfigSource;
import io.github.kazewwk.kmeext.engine.EngineContext;
import io.github.kazewwk.kmeext.engine.EngineSettings;
import io.github.kazewwk.kmeext.engine.FeatureGate;
import io.github.kazewwk.kmeext.engine.FontController;
import io.github.kazewwk.kmeext.engine.HookBackend;
import io.github.kazewwk.kmeext.engine.HookCall;
import io.github.kazewwk.kmeext.engine.HookCallbacks;
import io.github.kazewwk.kmeext.engine.HostProvider;
import io.github.kazewwk.kmeext.engine.HostRenderGovernor;
import io.github.kazewwk.kmeext.engine.MediaScheduler;
import io.github.kazewwk.kmeext.engine.PageTracker;
import io.github.kazewwk.kmeext.engine.SafeHook;
import io.github.kazewwk.kmeext.engine.StatusReporter;
import io.github.kazewwk.kmeext.engine.ThemeRuntime;
import io.github.kazewwk.kmeext.engine.WindowDecorator;
import io.github.kazewwk.kmeext.render.RenderQuality;
import io.github.kazewwk.kmeext.render.RenderSettings;
import io.github.kazewwk.kmeext.render.RenderAssets;
import io.github.kazewwk.kmeext.render.bitmap.BitmapCache;
import io.github.kazewwk.kmeext.theme.HostTarget;
import io.github.kazewwk.kmeext.theme.ThemeView;
import java.io.File;
import java.io.IOException;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kotlin.Unit;
import kotlin.jvm.functions.Function0;

final class WechatWindowFixture implements AutoCloseable {
    private final Activity activity;
    private final File directory;
    private final PageTracker pages;
    private final WindowDecorator window;
    private final HostRenderGovernor governor;
    private final ThemeRuntime runtime;
    private final List<BundleAssets> bundles = new ArrayList<>();
    private final Backend backend = new Backend();
    private final List<String> messages = new ArrayList<>();
    private File publishedBundle;
    private final Method messageBind = member(ChatRows.class, "bind", Holder.class, Message.class);
    private final Method chatListDraw = method(MMChattingListView.class, "dispatchDraw");
    private final Method listDraw = method(ConversationListView.class, "onDraw");
    private final Method tabSelected = member(Wechat3220Scene.PagerAdapter.class, "selected", int.class);
    private final Method tabDraw = method(TabIconView.class, "onDraw");
    private final Method frostedDraw = method(FrostedContentView.class, "dispatchDraw");

    WechatWindowFixture(Activity activity, File directory) {
        this(activity, directory, true);
    }

    WechatWindowFixture(Activity activity, File directory, boolean hasRecycle) {
        this(activity, directory, hasRecycle, true);
    }

    WechatWindowFixture(Activity activity, File directory, boolean hasRecycle, boolean hasBounceBackdrop) {
        this(activity, directory, hasRecycle, hasBounceBackdrop, false);
    }

    WechatWindowFixture(Activity activity, File directory, boolean hasRecycle, boolean hasBounceBackdrop, boolean stillFrames) {
        this.activity = activity;
        this.directory = directory;
        WechatAdapter adapter = new WechatAdapter();
        pages = new PageTracker(adapter.getPages());
        pages.visible(activity, true);
        var gate = new FeatureGate(TestBundleSettings.settings(null));
        var fonts = new FontController(activity);
        var safe = new SafeHook(backend, gate, 3, key -> Unit.INSTANCE);
        governor = new HostRenderGovernor(activity, new RenderSettings(RenderQuality.HIGH, 60, true, stillFrames));
        var media = new MediaScheduler(() -> 0L, new MediaScheduler.AudioFocus() {
            @Override public boolean getCallActive() { return false; }
            @Override public boolean request() { return false; }
            @Override public void abandon() {}
        }, 30_000);
        window = new WindowDecorator(activity, adapter, gate, safe, governor, fonts, media, () -> Unit.INSTANCE,
            new Handler(Looper.getMainLooper()), view -> null, message -> { messages.add(message); return Unit.INSTANCE; });
        runtime = new ThemeRuntime(backend.getConfig(), HostTarget.WECHAT, Runnable::run, Runnable::run,
            (message, error) -> { backend.log(message, error); return Unit.INSTANCE; });
        var app = activity.getApplication();
        var context = new EngineContext(app, activity.getClassLoader(), backend, safe, gate, runtime, pages,
            new ColorMapper(adapter.getColors()), fonts, new StatusReporter(new HostProvider(app),
            adapter.getPackageName(), Runnable::run), owner -> window, owner -> {
                window.update(runtime.getCurrent(), pages.page(owner), true);
                return Unit.INSTANCE;
            },
            active -> Unit.INSTANCE, () -> activity);
        try {
            var members = new HashMap<String, Object>(Map.ofEntries(
                Map.entry("tabs.iconDraw", tabDraw), Map.entry("frosted.draw", frostedDraw),
                Map.entry("frosted.bottomHeight", FrostedContentView.class.getDeclaredField("bottomHeight")),
                Map.entry("tabs.selected", tabSelected),
                Map.entry("chat.bind", messageBind),
                Map.entry("chat.recycle", member(ChatRows.class, "recycle", Holder.class)),
                Map.entry("chat.direction", Message.class.getDeclaredField("field_isSend")),
                Map.entry("panel.bounceBackdrop", WeUIBounceViewV2.class.getDeclaredField("backdrop")),
                Map.entry("chat.renderedText", member(MMNeat7extView.class, "renderedText")),
                Map.entry("list.backgroundPaint.draw", listDraw),
                Map.entry("list.backgroundPaint", ConversationListView.class.getDeclaredField("surfacePaint"))));
            if (!hasRecycle) members.remove("chat.recycle");
            if (!hasBounceBackdrop) members.remove("panel.bounceBackdrop");
            adapter.installHostHooks(context, BubbleFixture.found(members));
            runtime.subscribe(snapshot -> {
                window.update(snapshot, pages.page(activity), false);
                return Unit.INSTANCE;
            });
            pages.subscribe((owner, page) -> {
                window.update(runtime.getCurrent(), page, false);
                return Unit.INSTANCE;
            });
        } catch (NoSuchFieldException error) {
            throw new AssertionError(error);
        }
    }

    void update(long version, ThemeView theme) throws IOException {
        File file = File.createTempFile("fixture", ".bundle", directory);
        var assets = new BundleAssets(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY), Map.of());
        bundles.add(assets);
        window.update(new ThemeRuntime.Snapshot(version, theme, theme, assets), pages.page(activity), false);
    }

    void publish(File bundle) {
        publishedBundle = bundle;
        runtime.loadInitial(backend.getConfig().settings());
        if (runtime.getCurrent() == null) throw new AssertionError(messages.toString());
    }

    void refresh() { window.update(runtime.getCurrent(), pages.page(activity), true); }

    Typeface pressureTypeface() {
        // The window fixture has no Engine lifecycle and the WeChat adapter has no scoped font targets.
        // Load the installed pressure font through the same controller before feeding it to the host widgets.
        var controller = new FontController(activity);
        var assets = new RenderAssets(activity, runtime.getCurrent().getAssets(), BitmapCache.Companion.shared(activity));
        controller.update(selected().getModel().getTokens().getFont(), assets);
        var label = new TextView(activity);
        var original = label.getTypeface();
        controller.apply(label, "chat");
        var face = label.getTypeface();
        if (face == null || face == original) throw new AssertionError("Pressure theme font was not loaded");
        return face;
    }

    void rebind(android.view.View row, boolean self) {
        backend.after(member(ChatRows.class, "recycle", Holder.class), new ChatRows(), new Object[]{new Holder(row)});
        bind(row, self);
    }

    ThemeView selected() { return window.themeView$engine(); }
    PageTracker.Page page() { return pages.page(activity); }
    android.view.View wallpaper() { return window.wallpaper(); }
    List<String> diagnostics() { return List.copyOf(messages); }

    void showChat() {
        pages.identify(activity, "com.tencent.mm.ui.chatting.ChattingUIFragment", "0", "wechat:fixture");
    }

    void tab(Wechat3220Scene.PagerAdapter pager, int index) {
        backend.after(tabSelected, pager, new Object[]{index});
    }

    void bind(android.view.View row, boolean self) { bindDirection(row, self ? 1 : 0); }

    void bindDirection(android.view.View row, int direction) {
        var args = new Object[]{new Holder(row), new Message(direction)};
        backend.after(messageBind, new ChatRows(), args);
    }

    void drawTab(TabIconView icon, Canvas canvas, Runnable original) {
        backend.draw(tabDraw, icon, canvas, () -> { original.run(); return null; });
    }

    void drawFrosted(FrostedContentView view, Canvas canvas, Runnable original) {
        backend.draw(frostedDraw, view, canvas, () -> { original.run(); return null; });
    }

    void drawChatList(MMChattingListView view, Canvas canvas, Runnable original) {
        backend.draw(chatListDraw, view, canvas, () -> { original.run(); return null; });
    }

    void drawList(ConversationListView view, Canvas canvas, Runnable original) {
        backend.draw(listDraw, view, canvas, () -> { original.run(); return null; });
    }

    boolean usesThemedIconTint(TabIconView icon) {
        boolean[] tinted = {false};
        backend.draw(tabDraw, icon, new Canvas(), () -> { tinted[0] = icon.paint.getColorFilter() != null; return null; });
        return tinted[0];
    }

    int nativeFrostedHeight(FrostedContentView view) {
        int[] height = {-1};
        backend.draw(frostedDraw, view, new Canvas(), () -> { height[0] = view.bottomHeight; return null; });
        return height[0];
    }

    private static Method method(Class<?> type, String name) { return member(type, name, Canvas.class); }

    private static Method member(Class<?> type, String name, Class<?>... args) {
        try {
            return type.getDeclaredMethod(name, args);
        } catch (NoSuchMethodException error) {
            throw new AssertionError(error);
        }
    }

    @Override public void close() {
        window.close();
        governor.close();
        runtime.close();
        bundles.forEach(BundleAssets::close);
    }

    public record Holder(android.view.View itemView) {
        public android.view.View getMainContainerView() { return itemView; }
    }

    public static final class Message {
        public final int field_isSend;
        Message(int direction) { field_isSend = direction; }
    }

    static final class ChatRows {
        void bind(Holder holder, Message message) {}
        void recycle(Holder holder) {}
    }

    private final class Backend implements HookBackend {
        private final Map<Executable, HookCallbacks> hooks = new HashMap<>();

        void draw(Method method, Object view, Canvas canvas, Function0<Object> nativeDraw) {
            var callbacks = hooks.get(method);
            var call = new HookCall(view, new Object[]{canvas});
            if (callbacks == null) {
                nativeDraw.invoke();
                return;
            }
            if (callbacks.getBefore() != null) callbacks.getBefore().invoke(call);
            if (call.getReturnsEarly()) return;
            var replace = callbacks.getReplace();
            if (replace != null) replace.invoke(call, nativeDraw);
            else nativeDraw.invoke();
        }

        void after(Method method, Object receiver, Object[] args) {
            var callbacks = hooks.get(method);
            var call = new HookCall(receiver, args);
            if (callbacks.getBefore() != null) callbacks.getBefore().invoke(call);
            if (callbacks.getAfter() != null) callbacks.getAfter().invoke(call, null);
        }

        @Override public ConfigSource getConfig() {
            return new ConfigSource() {
                @Override public EngineSettings settings() {
                    return publishedBundle == null ? new EngineSettings() : TestBundleSettings.settings(publishedBundle.getName());
                }
                @Override public ParcelFileDescriptor openBundle(String name) {
                    if (publishedBundle == null || !publishedBundle.getName().equals(name)) return null;
                    try {
                        return ParcelFileDescriptor.open(publishedBundle, ParcelFileDescriptor.MODE_READ_ONLY);
                    } catch (IOException error) { throw new AssertionError(error); }
                }
                @Override public ParcelFileDescriptor openAdaptation(String name) { return null; }
                @Override public AutoCloseable listen(Function0<Unit> onChanged) { return () -> {}; }
            };
        }

        @Override public AutoCloseable hook(Executable member, HookCallbacks callbacks) {
            hooks.put(member, callbacks);
            return () -> hooks.remove(member);
        }
        @Override public Object invokeOriginal(Executable member, Object receiver, Object[] args) {
            throw new AssertionError("Unexpected original invocation");
        }
        @Override public void log(String message, Throwable error) {
            messages.add(message);
            if (error != null) {
                messages.add(android.util.Log.getStackTraceString(error));
                throw new AssertionError(message, error);
            }
        }
    }
}
