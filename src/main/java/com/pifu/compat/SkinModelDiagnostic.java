package com.pifu.compat;

import com.habitrain.lottery.api.skin.HabiSkinApi;
import com.habitrain.lottery.api.skin.SkinDefinition;
import com.habitrain.lottery.api.skin.client.CustomSkinRenderPipeline;
import com.pifu.Hats;
import com.pifu.client.render.helper.HatAnchorHelper;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>客户端</b>皮肤模型自检：把衣柜判定"缺少资源"时用的那套结果（宿主
 * {@link SkinClient#hasModel(String, String)}）原样打印到日志里。
 *
 * <h2>为什么需要它</h2>
 * 宿主的 {@code CustomSkinRenderPipeline.client().warnAboutMissingModels()} 是在 {@code ModelLoadingPlugin} 内、紧跟着
 * {@code ctx.addModels(...)} 调用的 —— 那一刻模型<b>还没烘焙</b>，于是它对<b>每一条</b>皮肤都会打印
 * "no such model could be baked"（实测 380/380 全中，连宿主作者自己的皮肤包也一样）。所以那条日志
 * 既不能证明也不能证伪"某个皮肤真的缺资源"。而衣柜里显示的"缺失资源"只在 GUI 里算，不写日志。
 *
 * <h2>它做什么</h2>
 * 进世界之后每 15 秒遍历所有已注册皮肤，调用宿主<b>同一个</b>公开方法 {@code CustomSkinRenderPipeline.client().hasModel}，
 * 并把不可用的条目连同细分原因（基础模型 / 手持模型 / 模型 id）打进日志。结果不变时不重复打印。
 *
 * <p><b>为什么不立刻检查</b>：客户端启动完成（{@code CLIENT_STARTED}）时模型<b>还没有烘焙</b> ——
 * 宿主自己就是踩了这个时机才打印出 380/380 的误报；实测这个时机查出来的结果是 0/394。
 * 所以这里只在进入世界后检查（那时的结果与衣柜完全一致）。</p>
 *
 * <p>日志形状：</p>
 * <pre>
 * [pifu] 皮肤模型自检（定时复检）：可用 394/394；按提供者 {habitrain_skins=14/14, pifu=380/380}
 * [pifu] 皮肤模型自检（定时复检）：可用 380/394；按提供者 {...}；不可用 14 项：habitrain_skins:hat/spring_hat[base=true,hand=false,model=...]
 * </pre>
 *
 * <p>这个类只在客户端被加载（由 {@code HatsClient} 注册），服务端不会碰它。</p>
 */
public final class SkinModelDiagnostic {

    /**
     * 重检间隔（tick）：60 秒。也覆盖 F3+T 资源重载后的重新烘焙。
     *
     * <p>性能：这一轮要遍历 620+ 个皮肤逐个调宿主 {@code CustomSkinRenderPipeline.client().hasModel}（还带日志比对），
     * 原来 15 秒一次会周期性产生一次小卡顿；诊断日志本身不是玩法功能，拉长到 60 秒一次足够用。</p>
     */
    private static final int INTERVAL_TICKS = 1200;

    /**
     * 已发布的<b>背部饰品</b>（模型里 {@code "hats:anchor": "body"}，挂躯干、不随头转）。
     * 离线自检里钉着同一份名单（丢一个就构建失败）；这里再从<b>运行中的客户端</b>读一次，
     * 证明线上 jar 里的锚点确实被读到了，而不是只在源码树里。
     */
    private static final List<String> BACK_ACCESSORIES = List.of(
            "backpack", "crimson_moon_semblance", "staff_of_homa", "war_god_blade", "wolf_gravestone",
            "pifu_11_totem", "pifu_xiaohua_totem");

    /** 对照组：这几顶必须是 head，用来证明读取器不是"永远返回 body"。 */
    private static final List<String> HEAD_CONTROLS = List.of("crown", "apple");

    private static boolean registered;
    private static boolean failureLogged;
    private static String lastReport = "";
    private static String lastAnchorReport = "";
    private static Object lastCheckedMissingModel;
    private static int ticks;

    private SkinModelDiagnostic() {
    }

    /** 客户端入口点调用一次。幂等。 */
    public static synchronized void register() {
        if (registered) {
            return;
        }
        registered = true;
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (++ticks < INTERVAL_TICKS) {
                return;
            }
            ticks = 0;
            // 只在真的进过世界之后才检查：主菜单里模型烘焙还没结束（或又开始了），查出来的结果会是
            // 满屏"不可用"，与衣柜不一致，只会误导人。
            Minecraft mc = Minecraft.getInstance();
            if (mc.level != null && mc.getOverlay() == null && mc.getModelManager() != null) {
                Object currentMissing = mc.getModelManager().getMissingModel();
                if (currentMissing == lastCheckedMissingModel) {
                    return;
                }
                lastCheckedMissingModel = currentMissing;
                report("定时复检");
                reportAnchors();
            }
        });
    }

    /**
     * 锚点自检：从<b>当前客户端资源管理器</b>读这几顶帽子的 {@code hats:anchor}，把结果打进日志。
     * 只查 5 个背饰 + 2 个对照头饰（共 7 次读取），不会造成卡顿。
     */
    private static void reportAnchors() {
        try {
            List<String> body = new ArrayList<>();
            List<String> head = new ArrayList<>();
            List<String> odd = new ArrayList<>();
            for (String id : BACK_ACCESSORIES) {
                String anchor = anchorOf(id);
                if ("body".equals(anchor)) {
                    body.add(id);
                } else {
                    odd.add(id + "=" + anchor);
                }
            }
            for (String id : HEAD_CONTROLS) {
                String anchor = anchorOf(id);
                if ("head".equals(anchor)) {
                    head.add(id);
                } else {
                    odd.add(id + "=" + anchor);
                }
            }
            String summary = body.size() + "/" + BACK_ACCESSORIES.size() + "|" + head.size() + "|" + odd.size();
            if (summary.equals(lastAnchorReport)) {
                return;
            }
            lastAnchorReport = summary;
            if (odd.isEmpty()) {
                Hats.LOGGER.info("[pifu] 锚点自检：背部（躯干）{} / {} 顶 [{}]；对照头饰 {} / {} 顶 [{}]",
                        body.size(), BACK_ACCESSORIES.size(), String.join("、", body),
                        head.size(), HEAD_CONTROLS.size(), String.join("、", head));
            } else {
                Hats.LOGGER.warn("[pifu] 锚点自检：背部 {}/{} 顶 [{}]；头饰对照 {}/{} 顶 [{}]；异常 {} 项：{}",
                        body.size(), BACK_ACCESSORIES.size(), String.join("、", body),
                        head.size(), HEAD_CONTROLS.size(), String.join("、", head),
                        odd.size(), String.join(" | ", odd));
            }
        } catch (Throwable t) {
            if (!failureLogged) {
                failureLogged = true;
                Hats.LOGGER.error("[pifu] 锚点自检异常（不影响渲染本身）", t);
            }
        }
    }

    /** 取某顶帽子的锚点；物品不存在时返回 "missing"，读取失败也回 head（与 HatAnchorHelper 一致）。 */
    private static String anchorOf(String id) {
        Item item = BuiltInRegistries.ITEM
                .getOptional(ResourceLocation.fromNamespaceAndPath("hats", id))
                .orElse(null);
        if (item == null) {
            return "missing";
        }
        return HatAnchorHelper.anchorFor(new ItemStack(item));
    }

    private static void report(String when) {
        try {
            List<String> unavailable = new ArrayList<>();
            Map<String, int[]> perProvider = new LinkedHashMap<>();   // provider -> {ok, total}
            int total = 0;
            int ok = 0;
            for (SkinDefinition skin : HabiSkinApi.registrations()) {
                total++;
                String provider = HabiSkinApi.providerOf(skin.type(), skin.id()).orElse("?");
                int[] counts = perProvider.computeIfAbsent(provider, key -> new int[2]);
                counts[1]++;
                // 与衣柜完全一致的判定；公开 API，不依赖任何内部实现。
                if (CustomSkinRenderPipeline.client().hasModel(skin.type(), skin.id())) {
                    ok++;
                    counts[0]++;
                    continue;
                }
                boolean base = CustomSkinRenderPipeline.client().bakedModel(skin.model()) != null;
                boolean hand = CustomSkinRenderPipeline.client().bakedModel(skin.model(true)) != null;
                unavailable.add(provider + ":" + skin.type() + "/" + skin.id()
                        + "[base=" + base + ",hand=" + hand + ",model=" + skin.model() + "]");
            }

            StringBuilder providers = new StringBuilder();
            for (Map.Entry<String, int[]> entry : perProvider.entrySet()) {
                if (providers.length() > 0) {
                    providers.append(", ");
                }
                providers.append(entry.getKey()).append('=').append(entry.getValue()[0])
                        .append('/').append(entry.getValue()[1]);
            }

            String summary = ok + "/" + total + "|" + providers + "|" + unavailable.size();
            if (summary.equals(lastReport)) {
                return;   // 状态没变，不刷屏
            }
            lastReport = summary;

            if (unavailable.isEmpty()) {
                Hats.LOGGER.info("[pifu] 皮肤模型自检（{}）：可用 {}/{}；按提供者 {{{}}}", when, ok, total, providers);
            } else {
                Hats.LOGGER.warn("[pifu] 皮肤模型自检（{}）：可用 {}/{}；按提供者 {{{}}}；不可用 {} 项：{}",
                        when, ok, total, providers, unavailable.size(), String.join(" | ", unavailable));
            }
        } catch (Throwable t) {
            if (!failureLogged) {
                failureLogged = true;
                Hats.LOGGER.error("[pifu] 皮肤模型自检异常（不影响游戏与皮肤本身）", t);
            }
        }
    }
}
