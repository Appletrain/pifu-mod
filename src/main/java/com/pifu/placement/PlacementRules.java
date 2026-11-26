package com.pifu.placement;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

import java.io.BufferedReader;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * 「自定义摆放」的准入规则：
 * <ol>
 *   <li>只能放<b>已解锁</b>的皮肤（服主定稿）；</li>
 *   <li>面数 &gt; 1000 的帽子/背饰进黑名单，不允许放进栏位（服主定稿，防止高模叠在身上）；</li>
 *   <li>同一个皮肤不能同时出现在两个栏位（禁止同槽重复）。</li>
 * </ol>
 *
 * <p>黑名单来自资源 {@code assets/pifu/placement/heavy.json}（构建期由脚本生成，键形如
 * {@code hat/pifu_feibi_jiubi}），这样运行时不用去解析模型文件。</p>
 */
public final class PlacementRules {

    /** 面数阈值：严格大于它就不许放进栏位。 */
    public static final int FACE_LIMIT = 1000;

    private static final Set<String> HEAVY = new HashSet<>();
    private static boolean heavyLoaded;

    private PlacementRules() {
    }

    /** 读取体重黑名单（只读一次，资源重载时由 {@link #invalidate()} 清掉）。 */
    public static synchronized void ensureLoaded() {
        if (heavyLoaded) {
            return;
        }
        heavyLoaded = true;
        HEAVY.clear();
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("pifu", "placement/heavy.json");
        try {
            Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(id);
            if (resource.isEmpty()) {
                return;
            }
            try (BufferedReader reader = resource.get().openAsReader()) {
                JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
                JsonArray list = root.has("heavy") && root.get("heavy").isJsonArray()
                        ? root.getAsJsonArray("heavy") : new JsonArray();
                for (int i = 0; i < list.size(); i++) {
                    HEAVY.add(list.get(i).getAsString().toLowerCase(Locale.ROOT));
                }
            }
        } catch (Exception ex) {
            com.pifu.Hats.LOGGER.warn("[pifu] 读取 placement/heavy.json 失败，黑名单按空处理：{}", ex.toString());
        }
    }

    public static synchronized void invalidate() {
        heavyLoaded = false;
    }

    /** 该皮肤的面数是否超过阈值（在黑名单里）。 */
    public static boolean isHeavy(String kind, String skinId) {
        ensureLoaded();
        return HEAVY.contains((kind + "/" + skinId).toLowerCase(Locale.ROOT));
    }

    /** 玩家是否拥有这件皮肤。主 mod 的皮肤 API 不可用时按「允许」处理（单人调试场景）。 */
    public static boolean isOwned(String kind, String skinId) {
        Boolean result = SkinOwnership.owned(kind, skinId);
        return result == null || result;
    }

    /** 这件皮肤现在能不能放进某个栏位（不含「同槽重复」，那条要看具体栏位）。 */
    public static boolean mayPlace(String kind, String skinId) {
        if (skinId == null || skinId.isEmpty()) {
            return false;
        }
        if (!PlacementSlot.KIND_HAT.equals(kind) && !PlacementSlot.KIND_BACK.equals(kind)) {
            return false;
        }
        if (isHeavy(kind, skinId)) {
            return false;
        }
        return isOwned(kind, skinId);
    }

    /** 给 UI 用的拒绝原因（已本地化到 zh_cn 的话术，直接显示）。 */
    public static String rejectReason(String kind, String skinId) {
        if (isHeavy(kind, skinId)) {
            return "面数超过 " + FACE_LIMIT + "，不能放入栏位";
        }
        if (!isOwned(kind, skinId)) {
            return "尚未解锁";
        }
        return "";
    }
}
