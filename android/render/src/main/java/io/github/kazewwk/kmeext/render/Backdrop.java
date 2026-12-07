/*
 * Display-list capture adapted from WeChat-LiquidGlass Backdrop.java.
 *
 * MIT License
 *
 * Copyright (c) 2026 liuran001
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
 * SOFTWARE.
 */
package io.github.kazewwk.kmeext.render;

import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.RenderNode;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;

import androidx.annotation.RequiresApi;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Method;

/** A target's wallpaper, optionally composited with the earlier branches in its View hierarchy. */
@RequiresApi(31)
public final class Backdrop {
    public enum Result { CAPTURED, BACKGROUND_ONLY, MATERIAL_ONLY }
    private static boolean resolved;
    private static MethodHandle drawChild;

    private final View target;
    private final BackgroundLayerView wallpaper;
    private final boolean includeHost;
    private final Matrix targetToGlobal = new Matrix();
    private final Matrix globalToTarget = new Matrix();
    private final Matrix sourceToGlobal = new Matrix();
    private final Matrix sourceToTarget = new Matrix();
    private boolean materialOnly;

    public Backdrop(View target, BackgroundLayerView wallpaper, boolean includeHost) {
        this.target = target;
        this.wallpaper = wallpaper;
        this.includeHost = includeHost;
    }

    public void setMaterialOnly(boolean enabled) {
        materialOnly = enabled;
    }

    boolean requiresMaterialOnly() {
        return materialOnly || (includeHost && GlassDrawableKt.containsCaptureSurface(target.getRootView()));
    }

    void setTargetTransform() {
        targetToGlobal.reset();
        target.transformMatrixToGlobal(targetToGlobal);
        if (!targetToGlobal.invert(globalToTarget)) globalToTarget.reset();
    }

    Result draw(Canvas canvas, int fill) {
        if (requiresMaterialOnly()) return Result.MATERIAL_ONLY;
        canvas.drawColor(fill);
        setTargetTransform();
        boolean backgroundDrawn = drawWallpaper(canvas);
        MethodHandle method = includeHost ? resolveDrawChild() : null;
        if (method == null) return backgroundDrawn ? Result.BACKGROUND_ONLY : Result.MATERIAL_ONLY;

        int save = canvas.save();
        try {
            boolean hostDrawn = drawEarlierBranches(canvas, target, method, target.getDrawingTime());
            return hostDrawn ? Result.CAPTURED : backgroundDrawn ? Result.BACKGROUND_ONLY : Result.MATERIAL_ONLY;
        } catch (Throwable error) {
            drawChild = null;
            RenderLog.INSTANCE.w("Host display list unavailable; using the Kmeext background", error);
        } finally {
            canvas.restoreToCount(save);
        }
        // Discard any partial replay before returning a background-only capture.
        canvas.drawColor(fill, android.graphics.PorterDuff.Mode.SRC);
        return drawWallpaper(canvas) ? Result.BACKGROUND_ONLY : Result.MATERIAL_ONLY;
    }

    void drawShared(Canvas canvas, RenderNode node, float scale) {
        int save = canvas.save();
        try {
            concatSource(canvas, wallpaper);
            canvas.scale(1f / scale, 1f / scale);
            canvas.drawRenderNode(node);
        } finally {
            canvas.restoreToCount(save);
        }
    }

    private boolean drawWallpaper(Canvas canvas) {
        if (wallpaper == null || wallpaper.getVisibility() != View.VISIBLE) return false;
        RenderNode node = wallpaper.backdropNode();
        if (node == null) return false;
        int save = canvas.save();
        concatSource(canvas, wallpaper);
        canvas.drawRenderNode(node);
        canvas.restoreToCount(save);
        return true;
    }

    private boolean drawEarlierBranches(Canvas canvas, View branch, MethodHandle method, long time)
            throws Throwable {
        ViewParent parent = branch.getParent();
        if (!(parent instanceof ViewGroup group)) return false;
        boolean drew = drawEarlierBranches(canvas, group, method, time);
        int save = canvas.save();
        try {
            concatSource(canvas, group);
            if (group.getClipChildren()) canvas.clipRect(0, 0, group.getWidth(), group.getHeight());
            if (group.getClipToPadding()) {
                canvas.clipRect(group.getPaddingLeft(), group.getPaddingTop(),
                        group.getWidth() - group.getPaddingRight(), group.getHeight() - group.getPaddingBottom());
            }
            canvas.translate(-group.getScrollX(), -group.getScrollY());
            int limit = group.indexOfChild(branch);
            for (int i = 0; i < limit; i++) {
                View child = group.getChildAt(i);
                if (child == wallpaper || child.getVisibility() != View.VISIBLE || child.getAlpha() == 0f
                        || child.getAnimation() != null || child.getZ() > branch.getZ()) continue;
                if (child.getMatrix().isIdentity() && canvas.quickReject(child.getLeft(), child.getTop(),
                        child.getRight(), child.getBottom(), Canvas.EdgeType.AA)) continue;
                // The method handle uses the primitive timestamp directly.
                boolean ignored = (boolean) method.invokeExact(group, canvas, child, time);
                drew = true;
            }
        } finally {
            canvas.restoreToCount(save);
        }
        return drew;
    }

    private void concatSource(Canvas canvas, View source) {
        sourceToGlobal.reset();
        source.transformMatrixToGlobal(sourceToGlobal);
        sourceToTarget.setConcat(globalToTarget, sourceToGlobal);
        canvas.concat(sourceToTarget);
    }

    boolean hostDirty() {
        if (!includeHost) return false;
        View branch = target;
        while (branch.getParent() instanceof ViewGroup group) {
            int end = group.indexOfChild(branch);
            for (int i = 0; i < end; i++) {
                View child = group.getChildAt(i);
                if (child != wallpaper && child.getVisibility() == View.VISIBLE && child.isDirty()
                        && !(child.getBackground() instanceof GlassDrawable)) return true;
            }
            branch = group;
        }
        return false;
    }

    private static MethodHandle resolveDrawChild() {
        if (!resolved) {
            resolved = true;
            try {
                Method method = ViewGroup.class.getDeclaredMethod("drawChild", Canvas.class, View.class, long.class);
                method.setAccessible(true);
                drawChild = MethodHandles.lookup().unreflect(method);
            } catch (ReflectiveOperationException | RuntimeException error) {
                RenderLog.INSTANCE.w("ViewGroup.drawChild unavailable; using the Kmeext background", error);
            }
        }
        return drawChild;
    }
}
