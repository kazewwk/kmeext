package io.github.kazewwk.kmeext.adapter.wechat;

import android.content.Context;
import io.github.kazewwk.kmeext.engine.BubbleStyler;
import io.github.kazewwk.kmeext.engine.FinderResults;
import io.github.kazewwk.kmeext.engine.SpecMapper;
import io.github.kazewwk.kmeext.engine.VisualStyles;
import io.github.kazewwk.kmeext.render.GlassTier;
import io.github.kazewwk.kmeext.render.RenderAssets;
import io.github.kazewwk.kmeext.render.RenderBudget;
import io.github.kazewwk.kmeext.render.RenderQuality;
import io.github.kazewwk.kmeext.render.asset.DirectoryAssetSource;
import io.github.kazewwk.kmeext.render.bitmap.BitmapCache;
import io.github.kazewwk.kmeext.theme.model.ThemeModel;
import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class BubbleFixture {
    static BubbleStyler styler(Context context, File dir, ThemeModel model) {
        VisualStyles styles = new VisualStyles(new RenderAssets(context, new DirectoryAssetSource(dir), new BitmapCache(1024 * 1024)),
            new SpecMapper(), () -> null, error -> { throw new AssertionError(error); });
        styles.setBudget(new RenderBudget(RenderQuality.HIGH, GlassTier.L0, 60, true, true, true, true));
        return new BubbleStyler(styles, model, false);
    }

    static FinderResults found(Map<String, Object> members) {
        return new FinderResults(members, Map.of(), Set.of(), List.of());
    }
}
