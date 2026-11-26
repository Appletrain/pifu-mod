package com.pifu.placement;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * 客户端可用的「帽子 / 背饰」清单（只列已解锁的），给摆放界面选皮用。
 *
 * <p>主 mod 的 {@code SkinClient.entries()} 返回 {@code SkinNetwork.Entry(type, id, owned, equipped, quality)}，
 * 这里再按 {@link PlacementRules} 过滤掉面数超标的。全程反射，主 mod 缺失时返回空表。</p>
 */
public final class SkinCatalog {

    private static Method entriesMethod;
    private static Method typeMethod;
    private static Method idMethod;
    private static Method ownedMethod;
    private static boolean resolved;
    private static boolean broken;

    private SkinCatalog() {
    }

    private static synchronized boolean resolve() {
        if (resolved) {
            return !broken;
        }
        resolved = true;
        try {
            Class<?> client = Class.forName("com.habitrain.lottery.client.SkinClient");
            entriesMethod = client.getMethod("entries");
            Class<?> entryClass = Class.forName("com.habitrain.lottery.skin.SkinNetwork$Entry");
            typeMethod = entryClass.getMethod("type");
            idMethod = entryClass.getMethod("id");
            ownedMethod = entryClass.getMethod("owned");
        } catch (Throwable ex) {
            broken = true;
            com.pifu.Hats.LOGGER.info("[pifu] 主 mod 皮肤清单不可用（{}），摆放界面列表为空", ex.toString());
        }
        return !broken;
    }

    /** 全部「已解锁且允许摆放」的帽子/背饰，元素形如 {@code hat/pifu_fzyj}、{@code back/ring_of_the_end}。 */
    public static List<String> placeableEntries() {
        List<String> result = new ArrayList<>();
        if (!resolve()) {
            return result;
        }
        try {
            Object raw = entriesMethod.invoke(null);
            if (!(raw instanceof List<?> entries)) {
                return result;
            }
            for (Object entry : entries) {
                if (entry == null) {
                    continue;
                }
                String type = String.valueOf(typeMethod.invoke(entry));
                if (!PlacementSlot.KIND_HAT.equals(type) && !PlacementSlot.KIND_BACK.equals(type)) {
                    continue;
                }
                String id = String.valueOf(idMethod.invoke(entry));
                if (!Boolean.TRUE.equals(ownedMethod.invoke(entry))) {
                    continue;
                }
                if (!PlacementRules.mayPlace(type, id)) {
                    continue;
                }
                result.add(type + "/" + id);
            }
        } catch (Throwable ex) {
            return result;
        }
        result.sort(String::compareTo);
        return result;
    }
}
