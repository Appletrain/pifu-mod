package com.pifu.compat;

import com.habitrain.lottery.api.skin.SkinEffects;
import com.pifu.common.entity.PifuEntityTypes;
import com.pifu.common.entity.SakuraBloomEntity;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 樱花手雷的皮肤特效接线（2026-12-13）。
 *
 * <p>走的是 habitrain_lottery 的 {@link SkinEffects} 服务端 API，和 Mike 的黑洞手雷同一个接入点：
 * 注册了 impact 的皮肤，原版爆炸粒子会被自动抑制，伤害/击杀/收益/冷却/音效都不动。
 * 这样就不需要 mixin 进 SRE 的手雷实体，也不依赖 SRE 的编译期类名。</p>
 *
 * <p>只绑定普通手雷：粘性/定时不列进 {@link SkinEffects#restrictToItems}，与源 Mod 的
 * 「普通手雷才带皮肤」规则一致（用户在 m02594 明确不要管粘性/定时）。</p>
 */
public final class SakuraBloomEffects {

    public static final String GRENADE_SKIN_ID = "pifu_sakura_bloom";
    private static final Logger LOGGER = LoggerFactory.getLogger("pifu/sakura");

    private static final String GRENADE = "grenade";
    private static final ResourceLocation[] PLAIN_GRENADES = {
            ResourceLocation.parse("trainmurdermystery:grenade"),
            ResourceLocation.parse("starrailexpress:grenade"),
            ResourceLocation.parse("wathe:grenade"),
    };

    private SakuraBloomEffects() {
    }

    public static void registerAll() {
        SkinEffects.restrictToItems(GRENADE, GRENADE_SKIN_ID, PLAIN_GRENADES);
        SkinEffects.registerImpact(GRENADE, GRENADE_SKIN_ID, context -> {
            SakuraBloomEntity bloom = new SakuraBloomEntity(PifuEntityTypes.SAKURA_BLOOM, context.level());
            // 稍微抬高一点，让花开在爆点上方而不是嵌进地里（对照黑洞粒子 y+0.35）。
            bloom.setPos(context.position().x, context.position().y + 0.2D, context.position().z);
            boolean spawned = context.level().addFreshEntity(bloom);
            // 留下服务端证据：实机「没画面」时先看这行有没有打，区分「没生成」与「客户端没渲染」。
            LOGGER.info("[pifu] 樱花绽放生成于 {} (spawned={})", context.position(), spawned);
        });
    }
}
