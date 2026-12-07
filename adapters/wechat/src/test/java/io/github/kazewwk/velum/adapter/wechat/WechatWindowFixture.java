package io.github.kazewwk.velum.adapter.wechat;

import android.app.Activity;
import android.graphics.Canvas;
import com.tencent.mm.ui.FrostedContentView;
import com.tencent.mm.ui.TabIconView;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import io.github.kazewwk.velum.engine.BundleAssets;
import io.github.kazewwk.velum.engine.ColorMapper;
import io.github.kazewwk.velum.engine.ConfigSource;
import io.github.kazewwk.velum.engine.EngineContext;
import io.github.kazewwk.velum.engine.EngineSettings;
import io.github.kazewwk.velum.engine.FeatureGate;
import io.github.kazewwk.velum.engine.FontController;
import io.github.kazewwk.velum.engine.HookBackend;
import io.github.kazewwk.velum.engine.HookCall;
import io.github.kazewwk.velum.engine.HookCallbacks;
import io.github.kazewwk.velum.engine.HostProvider;
import io.github.kazewwk.velum.engine.HostRenderGovernor;
import io.github.kazewwk.velum.engine.MediaScheduler;
import io.github.kazewwk.velum.engine.PageTracker;
import io.github.kazewwk.velum.engine.SafeHook;
import io.github.kazewwk.velum.engine.StatusReporter;
import io.github.kazewwk.velum.engine.ThemeRuntime;
import io.github.kazewwk.velum.engine.WindowDecorator;
import io.github.kazewwk.velum.render.RenderSettings;
import io.github.kazewwk.velum.theme.HostTarget;
import io.github.kazewwk.velum.theme.ThemeView;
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
    private final Method tabDraw = method(TabIconView.class, "onDraw");
    private final Method frostedDraw = method(FrostedContentView.class, "dispatchDraw");

    WechatWindowFixture(Activity activity, File directory) {
        this.activity = activity;
        this.directory = directory;
        WechatAdapter adapter = new WechatAdapter();
        pages = new PageTracker(adapter.getPages());
        pages.visible(activity, true);
        var gate = new FeatureGate();
        var fonts = new FontController(activity);
        var safe = new SafeHook(backend, gate, 3, key -> Unit.INSTANCE);
        governor = new HostRenderGovernor(activity, new RenderSettings());
        var media = new MediaScheduler(() -> 0L, new MediaScheduler.AudioFocus() {
            @Override public boolean getCallActive() { return false; }
            @Override public boolean request() { return false; }
            @Override public void abandon() {}
        }, 30_000);
        window = new WindowDecorator(activity, adapter, gate, safe, governor, fonts, media, () -> Unit.INSTANCE,
            new Handler(Looper.getMainLooper()), view -> null, message -> Unit.INSTANCE);
        runtime = new ThemeRuntime(backend.getConfig(), HostTarget.WECHAT, Runnable::run, Runnable::run,
            (message, error) -> Unit.INSTANCE);
        var app = activity.getApplication();
        var context = new EngineContext(app, activity.getClassLoader(), backend, safe, gate, runtime, pages,
            new ColorMapper(adapter.getColors()), fonts, new StatusReporter(new HostProvider(app),
            adapter.getPackageName(), Runnable::run), owner -> window, owner -> Unit.INSTANCE,
            active -> Unit.INSTANCE, () -> activity);
        try {
            adapter.installHostHooks(context, BubbleFixture.found(Map.of(
                "tabs.iconDraw", tabDraw, "frosted.draw", frostedDraw,
                "frosted.bottomHeight", FrostedContentView.class.getDeclaredField("bottomHeight"))));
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

    private static Method method(Class<?> type, String name) {
        try {
            return type.getDeclaredMethod(name, Canvas.class);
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

    private static final class Backend implements HookBackend {
        private final Map<Executable, HookCallbacks> hooks = new HashMap<>();

        void draw(Method method, Object view, Canvas canvas, Function0<Object> nativeDraw) {
            hooks.get(method).getReplace().invoke(new HookCall(view, new Object[]{canvas}), nativeDraw);
        }

        @Override public ConfigSource getConfig() {
            return new ConfigSource() {
                @Override public EngineSettings settings() { return new EngineSettings(); }
                @Override public ParcelFileDescriptor openBundle(String name) { return null; }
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
            if (error != null) throw new AssertionError(message, error);
        }
    }
}
