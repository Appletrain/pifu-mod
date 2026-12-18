package com.pifu.placement;

import com.habitrain.lottery.api.skin.client.CustomSkinRenderPipeline;
import java.util.ArrayList;
import java.util.List;

public final class SkinCatalog {
    private SkinCatalog() {}

    public static List<String> placeableEntries() {
        List<String> result = new ArrayList<>();
        for (var entry : CustomSkinRenderPipeline.client().entries()) {
            var type = entry.type();
            if (!PlacementSlot.KIND_HAT.equals(type) && !PlacementSlot.KIND_BACK.equals(type)) continue;
            if (entry.owned() && PlacementRules.mayPlace(type, entry.id())) result.add(type + "/" + entry.id());
        }
        result.sort(String::compareTo);
        return result;
    }
}
