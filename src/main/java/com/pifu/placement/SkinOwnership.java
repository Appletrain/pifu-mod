package com.pifu.placement;

import java.lang.reflect.Method;
import java.util.List;

/**
 * 读取主 mod 的「已解锁皮肤」列表（客户端快照）。
 *
 * <p>全部走反射：主 mod 没装 / 版本对不上时返回 {@code null}，调用方按「不拦」处理，
 * 绝不因为一个可选依赖把客户端带崩（这是本项目踩过 SBM 的教训）。</p>
 */
final class SkinOwnership {

    private static final String CLIENT_CLASS = "com.habitrain.lottery.client.SkinClient";
    private static Method entriesMethod;
    private static Method typeMethod;
    private static Method idMethod;
    private static Method ownedMethod;
    private static boolean resolved;
    private static boolean broken;

    private SkinOwnership() {
    }

    private static synchronized boolean resolve() {
        if (resolved) {
            return !broken;
        }
        resolved = true;
        try {
            Class<?> client = Class.forName(CLIENT_CLASS);
            entriesMethod = client.getMethod("entries");
            Class<?> entryClass = Class.forName("com.habitrain.lottery.skin.SkinNetwork$Entry");
            typeMethod = entryClass.getMethod("type");
            idMethod = entryClass.getMethod("id");
            ownedMethod = entryClass.getMethod("owned");
        } catch (Throwable ex) {
            broken = true;
            entriesMethod = null;
            com.pifu.Hats.LOGGER.info("[pifu] 主 mod 皮肤 API 不可用（{}），自定义摆放不做解锁校验", ex.toString());
        }
        return !broken;
    }

    /**
     * @return TRUE/FALSE = 已/未解锁；null = 无法判断（没有主 mod 或快照还没到）
     */
    static Boolean owned(String kind, String skinId) {
        if (!resolve()) {
            return null;
        }
        try {
            Object raw = entriesMethod.invoke(null);
            if (!(raw instanceof List<?> entries)) {
                return null;
            }
            for (Object entry : entries) {
                if (entry == null) {
                    continue;
                }
                String type = String.valueOf(typeMethod.invoke(entry));
                String id = String.valueOf(idMethod.invoke(entry));
                if (type.equals(kind) && id.equals(skinId)) {
                    return Boolean.TRUE.equals(ownedMethod.invoke(entry));
                }
            }
            // 皮肤目录里没有这一条：说明这份皮肤在服务端没注册，按未解锁处理
            return null;
        } catch (Throwable ex) {
            return null;
        }
    }
}
