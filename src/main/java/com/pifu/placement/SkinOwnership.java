package com.pifu.placement;

import com.habitrain.lottery.api.skin.client.CustomSkinRenderPipeline;

final class SkinOwnership {
    private SkinOwnership() {}

    /** Null when the server has not supplied a matching catalogue row. */
    static Boolean owned(String kind, String skinId) {
        for (var entry : CustomSkinRenderPipeline.client().entries()) {
            if (entry.type().equals(kind) && entry.id().equals(skinId)) return entry.owned();
        }
        return null;
    }
}
