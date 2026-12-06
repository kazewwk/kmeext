package io.github.kazewwk.velum.adapter.wechat;

import android.content.Context;
import io.github.kazewwk.velum.engine.BubbleStyler;
import io.github.kazewwk.velum.engine.FinderResults;
import io.github.kazewwk.velum.engine.SpecMapper;
import io.github.kazewwk.velum.engine.VisualStyles;
import io.github.kazewwk.velum.render.GlassTier;
import io.github.kazewwk.velum.render.RenderAssets;
import io.github.kazewwk.velum.render.RenderBudget;
import io.github.kazewwk.velum.render.RenderQuality;
import io.github.kazewwk.velum.render.asset.DirectoryAssetSource;
import io.github.kazewwk.velum.render.bitmap.BitmapCache;
import io.github.kazewwk.velum.theme.model.ThemeModel;
import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class BubbleFixture {
    static BubbleStyler styler(Context context, File dir, ThemeModel model) {
        VisualStyles styles = new VisualStyles(new RenderAssets(context, new DirectoryAssetSource(dir), new BitmapCache(1024 * 1024)),
            new SpecMapper(), () -> null, error -> { throw new AssertionError(error); });
        styles.setBudget(new RenderBudget(RenderQuality.HIGH, GlassTier.L0, 60, true, true, true, true));
        return new BubbleStyler(styles, model);
    }

    static FinderResults found(Map<String, Object> members) {
        return new FinderResults(members, Map.of(), Set.of(), List.of());
    }
}
