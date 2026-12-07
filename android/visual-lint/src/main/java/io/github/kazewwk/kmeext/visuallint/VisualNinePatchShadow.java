package io.github.kazewwk.kmeext.visuallint;

import android.graphics.Bitmap;
import android.graphics.NinePatch;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.RealObject;
import org.robolectric.shadow.api.Shadow;
import org.robolectric.shadows.ShadowNativeNinePatch;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

/** Retains the exact patch chunk while the SDK's native graphics path continues to draw it. */
@Implements(value = NinePatch.class, isInAndroidSdk = false, callNativeMethodsByDefault = true)
public class VisualNinePatchShadow extends ShadowNativeNinePatch {
    private static final Map<NinePatch, byte[]> CHUNKS = Collections.synchronizedMap(new WeakHashMap<>());

    @RealObject private NinePatch patch;

    @Implementation
    protected void __constructor__(Bitmap bitmap, byte[] chunk, String name) {
        Shadow.invokeConstructor(NinePatch.class, patch, ClassParameter.from(Bitmap.class, bitmap),
                ClassParameter.from(byte[].class, chunk), ClassParameter.from(String.class, name));
        CHUNKS.put(patch, chunk.clone());
    }

    static byte[] chunk(NinePatch patch) {
        return CHUNKS.get(patch);
    }
}
