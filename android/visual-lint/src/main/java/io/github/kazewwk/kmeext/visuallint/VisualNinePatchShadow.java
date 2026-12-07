package io.github.kazewwk.kmeext.visuallint;

import android.graphics.NinePatch;
import java.util.concurrent.ConcurrentHashMap;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowNativeNinePatch;

/** Records the engine's stretch guides while retaining Robolectric's native 9-patch drawing. */
@Implements(value = NinePatch.class, callNativeMethodsByDefault = true)
public class VisualNinePatchShadow extends ShadowNativeNinePatch {
    private static final ConcurrentHashMap<Long, byte[]> CHUNKS = new ConcurrentHashMap<>();

    @Implementation
    protected static long validateNinePatchChunk(byte[] chunk) {
        long nativeChunk = ShadowNativeNinePatch.validateNinePatchChunk(chunk);
        if (nativeChunk != 0) CHUNKS.put(nativeChunk, chunk.clone());
        return nativeChunk;
    }

    @Implementation
    protected static void nativeFinalize(long nativeChunk) {
        CHUNKS.remove(nativeChunk);
        ShadowNativeNinePatch.nativeFinalize(nativeChunk);
    }

    static byte[] chunk(long nativeChunk) {
        return CHUNKS.get(nativeChunk);
    }
}
