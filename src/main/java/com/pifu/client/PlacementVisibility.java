package com.pifu.client;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.entity.player.Player;

/**
 * 自定义摆放的可见性：与「正常帽子 / 背饰」走同一套隐藏条件。
 *
 * <p>背景（2026-11-30 服主反馈）：jeb / 渡鸦技能 / 伪装这类"隐藏帽子"的角色或修饰符生效时，
 * 正常帽子与背饰会按官方规则消失，但<b>自定义摆放</b>那两个栏位仍然照画，看起来就像
 * 头上 / 背后多出一件不该出现的皮肤。这个类把官方那几条隐藏条件集中成一次判断，
 * {@code PlacementRenderer} 每帧每玩家只问一次。</p>
 *
 * <h2>判定口径（与官方一致的部分）</h2>
 * <ol>
 *   <li>隐身 / 旁观 —— 原版 {@code CustomHeadLayer}、主 mod {@code BackSkinLayer} 都先判这个；</li>
 *   <li>本能透视（官方 {@code SREClient#isInstinctEnabled()}）—— 本模组统一走
 *       {@link com.pifu.compat.OfficialInstinctBridge#shouldSkipCosmetics()}；</li>
 *   <li>渡鸦狩猎（官方 {@code RavenPlayerComponent.isHunting}）—— 官方背饰层此时不画；</li>
 *   <li>伪装（{@code noellesroles} 的 {@code ModEffects.DISGUISE}）—— 官方帽子的
 *       {@code getDisplayedHatSkinName} 在此时返回 {@code "default"}；</li>
 *   <li>官方客户端的全局开关 {@code hideAllHats} / {@code showOwnHatOnly}。</li>
 * </ol>
 *
 * <p><b>性能</b>：结果按 tick 缓存（{@link TickCache#now()}），每帧只做一次 map 查询；
 * 反射的 Method / Field 只解析一次，失败后永久短路，不会每帧抛异常。</p>
 */
public final class PlacementVisibility {

    private static final Map<UUID, Entry> CACHE = new HashMap<>();

    private PlacementVisibility() {
    }

    /** 断线时释放按玩家缓存的可见性判定。 */
    public static void clearCache() {
        CACHE.clear();
    }

    private static final class Entry {
        long tick;
        boolean hidden;
    }

    /** 本帧是否要隐藏这个玩家的自定义摆放（隐身 / 旁观 / 本能 / 渡鸦 / 伪装 / 官方开关）。 */
    public static boolean hidden(Player player) {
        if (!(player instanceof AbstractClientPlayer client)) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        // 在「自定义摆放」编辑界面内始终显示本机正在编辑的摆件，且不写入世界 tick 缓存。
        if (client == mc.player && mc.screen instanceof com.pifu.client.gui.PlacementScreen) {
            return false;
        }
        // 在主模组衣柜/仓库单件皮肤预览窗口内不叠加自定义摆件，避免遮挡正在预览的单件皮肤。
        if (com.pifu.client.compat.MainModPreview.isPreviewing(client)) {
            return true;
        }
        long now = TickCache.now();
        if (now != Long.MIN_VALUE) {
            Entry existing = CACHE.get(client.getUUID());
            if (existing != null && existing.tick == now) {
                return existing.hidden;
            }
        }
        boolean value = compute(client);
        if (now != Long.MIN_VALUE) {
            if (CACHE.size() >= 256) {
                CACHE.clear();
            }
            Entry entry = CACHE.computeIfAbsent(client.getUUID(), key -> new Entry());
            entry.tick = now;
            entry.hidden = value;
        }
        return value;
    }

    private static boolean compute(AbstractClientPlayer player) {
        if (player.isInvisible() || player.isSpectator()) {
            return true;
        }
        // 官方「隐藏帽子 / 仅显示自己」（服主 2026-12-01）：帽子、背饰、自定义摆件统一跟随。
        // 注意放在宿主身份判断之前 —— 身份解析（DisguiseIdentityBridge）里没有这两个开关的语义。
        if (com.pifu.compat.OfficialHatsConfig.hiddenFor(player)) {
            return true;
        }
        if (com.pifu.compat.OfficialInstinctBridge.shouldSkipCosmetics()) {
            return true;
        }
        // 2026-12-01 服主定「和主 mod 一致」：隐藏与否以宿主的身份解析为准
        //（大厅 / DISGUISE（渡鸦狩猎也挂这个）/ 疯魔 / 固定皮肤遮蔽 / jeb 全部在里面）。
        com.pifu.compat.HostIdentityBridge.Identity identity =
                com.pifu.compat.HostIdentityBridge.of(player);
        if (identity != null) {
            return identity.kind() == com.pifu.compat.HostIdentityBridge.Kind.HIDDEN;
        }
        // 老宿主（没有身份入口）才走下面的兼容判断
        if (com.pifu.compat.OfficialHatBridge.isRavenHunting(player)) {
            return true;
        }
        if (disguised(player)) {
            return true;
        }
        return false;
    }

    /** 官方隐藏条件：{@code hideAllHats}，或 {@code showOwnHatOnly} 且不是自己。 */
    private static boolean hostHidesHats(AbstractClientPlayer player) {
        Object config = sreConfig();
        if (config == null) {
            return false;
        }
        try {
            if (hideAllHats != null && hideAllHats.getBoolean(config)) {
                return true;
            }
            return showOwnHatOnly != null && showOwnHatOnly.getBoolean(config)
                    && player != Minecraft.getInstance().player;
        } catch (Throwable error) {
            hideAllHats = null;
            showOwnHatOnly = null;
            com.pifu.Hats.LOGGER.debug("[pifu] 读取官方帽子开关失败，之后不再尝试：{}", error.toString());
            return false;
        }
    }

    private static Object sreConfig() {
        if (configFailed) {
            return null;
        }
        try {
            if (configInstance == null) {
                Class<?> type = Class.forName("io.wifi.starrailexpress.SREClientConfig");
                configInstance = type.getMethod("instance").invoke(null);
                hideAllHats = field(type, "hideAllHats");
                showOwnHatOnly = field(type, "showOwnHatOnly");
            }
            return configInstance;
        } catch (Throwable error) {
            configFailed = true;
            com.pifu.Hats.LOGGER.debug("[pifu] 官方 SREClientConfig 不可用（正常：没装或改了名）：{}",
                    error.toString());
            return null;
        }
    }

    private static Field field(Class<?> owner, String name) {
        try {
            return owner.getField(name);
        } catch (NoSuchFieldException ignored) {
            return null;
        }
    }

    /** {@code noellesroles} 的伪装效果：命中时官方帽子不再显示。 */
    private static boolean disguised(AbstractClientPlayer player) {
        Object effect = disguiseEffect();
        return effect != null && player.hasEffect((net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect>) effect);
    }

    private static Object disguiseEffect() {
        if (disguiseFailed) {
            return null;
        }
        try {
            if (disguise == null) {
                Class<?> type = Class.forName("org.agmas.noellesroles.init.ModEffects");
                disguise = type.getField("DISGUISE").get(null);
            }
            return disguise;
        } catch (Throwable error) {
            disguiseFailed = true;
            com.pifu.Hats.LOGGER.debug("[pifu] noellesroles 伪装效果不可用（正常：没装）：{}", error.toString());
            return null;
        }
    }

    private static Object configInstance;
    private static Field hideAllHats;
    private static Field showOwnHatOnly;
    private static boolean configFailed;
    private static Object disguise;
    private static boolean disguiseFailed;
}
