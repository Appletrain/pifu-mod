package com.pifu.compat;

import com.habitrain.lottery.api.skin.HabiSkinApi;
import com.habitrain.lottery.api.skin.SkinDefinition;
import com.pifu.Hats;
import com.pifu.api.skin.PifuSkinPack;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * 收集并注册「皮肤包」（{@code pifu_skin_pack} 扩展点）。
 *
 * <h2>为什么要有这一层（2026-11-08）</h2>
 * 以前的私有内容（例如 DeltaForce 刀包，许可 All Rights Reserved，只能私下玩）是塞进 pifu 自己的
 * jar 里、靠 {@code -PprivateContent=true} 打一个「私有版」。问题是客户端装了 AutoModpack 之后，
 * <b>启动时会把 {@code pifu-*.jar} 整份换成服务器下发的官方版</b> —— 私有内容当场消失，
 * 衣柜显示「缺少资源」。
 *
 * <p>所以改成：私有内容自成一个小模组（不同 mod id、不同文件名，AutoModpack 不认识它，不会覆盖），
 * 只放资产 + 一个空类声明 {@code pifu_skin_pack} 入口；注册逻辑留在 pifu 里。这样：</p>
 * <ul>
 *   <li>官方 {@code pifu-*.jar} 照常跟随服务器更新；</li>
 *   <li>私有包永远在 {@code mods/} 里，和官方 jar 不冲突（mod id 不同）；</li>
 *   <li>以后再加私有包，<b>不用改 pifu</b>，也不用编译 Java —— 放资产 + 一行入口声明即可。</li>
 * </ul>
 *
 * <h2>扫描边界</h2>
 * <b>只扫声明了 {@code pifu_skin_pack} 的模组自己的 jar</b>，绝不 classpath 全扫 ——
 * 武器皮肤的目录名 {@code assets/starrailexpress/...} 与哈比列车本体的 320 条官方皮肤同命名同路径，
 * classpath 全扫会把官方皮肤当成本包内容重复注册（旧工程踩过这个坑，见 {@code PifuSkinRegistrar}）。
 */
public final class PifuSkinPacks {

    /** 自定义 entrypoint 的键。 */
    public static final String ENTRYPOINT_KEY = "pifu_skin_pack";

    /** 武器皮肤模型目录（相对资源根），与 {@link PifuSkinRegistrar#WEAPON_MODELS_DIR} 保持一致。 */
    private static final String SKIN_MODELS_ROOT =
            "assets/" + PifuSkinRegistrar.WEAPON_NAMESPACE + "/models/item/skins";

    private PifuSkinPacks() {
    }

    /**
     * 扫描并注册所有皮肤包。
     *
     * @return 注册明细，供汇总日志使用（形如 {@code "df 新增 11/幂等 0/失败 0"}）
     */
    public static List<String> registerAll() {
        List<String> notes = new ArrayList<>();
        List<EntrypointContainer<PifuSkinPack>> packs;
        try {
            packs = FabricLoader.getInstance().getEntrypointContainers(ENTRYPOINT_KEY, PifuSkinPack.class);
        } catch (Throwable unavailable) {
            // 老版本 Fabric / 入口点解析失败都不该影响主流程。
            Hats.LOGGER.warn("[pifu] 皮肤包入口点不可用：{}", unavailable.toString());
            return notes;
        }
        List<EntrypointContainer<PifuSkinPack>> sortedPacks = new ArrayList<>(packs);
        sortedPacks.sort(java.util.Comparator.comparing(c -> c.getProvider().getMetadata().getId()));
        for (EntrypointContainer<PifuSkinPack> entry : sortedPacks) {
            String modId = entry.getProvider().getMetadata().getId();
            PifuSkinPack pack;
            try {
                pack = entry.getEntrypoint();
            } catch (Throwable broken) {
                Hats.LOGGER.error("[pifu] 皮肤包 {} 的入口类加载失败：{}", modId, broken.toString());
                continue;
            }
            notes.add(registerPack(modId, pack));
        }
        return notes;
    }

    /** 注册单个皮肤包，返回一行明细。 */
    private static String registerPack(String modId, PifuSkinPack pack) {
        int created = 0;
        int skipped = 0;
        int failed = 0;
        List<String> failedNames = new ArrayList<>();
        ModContainer container = FabricLoader.getInstance().getModContainer(modId).orElse(null);
        if (container == null) {
            Hats.LOGGER.warn("[pifu] 皮肤包 {} 的容器不见了，跳过", modId);
            return modId + " 跳过（容器缺失）";
        }
        for (String type : pack.types()) {
            Set<String> ids = listIds(container, SKIN_MODELS_ROOT + "/" + type);
            for (String id : ids) {
                if (!pack.accept(type, id)) {
                    continue;
                }
                try {
                    SkinDefinition definition = SkinDefinition
                            .builder(type, id, pack.accentColor(type, id))
                            .quality(pack.quality(type, id))
                            .model(PifuSkinRegistrar.WEAPON_NAMESPACE, "item/skins/" + type + "/" + id)
                            .build();
                    if (HabiSkinApi.register(definition)) {
                        created++;
                    } else {
                        skipped++;
                    }
                } catch (IllegalArgumentException | IllegalStateException conflict) {
                    failed++;
                    failedNames.add(type + "/" + id);
                    Hats.LOGGER.error("[pifu] 皮肤包 {} 的 {}/{} 注册失败：{}", modId, type, id, conflict.getMessage());
                }
            }
        }
        Hats.LOGGER.info("[pifu] 皮肤包 {}（{}）：新增 {} / 幂等 {} / 失败 {}{}",
                pack.packName(), modId, created, skipped, failed,
                failedNames.isEmpty() ? "" : "（" + String.join("、", failedNames) + "）");
        return pack.packName() + " 新增 " + created + "/幂等 " + skipped + "/失败 " + failed;
    }

    /**
     * 列出某个模组 jar 内 {@code dir} 下的模型 id（去掉 {@code .json} 与 {@code _in_hand} 变体）。
     *
     * <p>只走 Fabric 的容器视图（{@code ModContainer.findPath}），不走 classloader ——
     * 见类注释里的「扫描边界」。</p>
     */
    private static Set<String> listIds(ModContainer container, String dir) {
        Set<String> ids = new LinkedHashSet<>();
        Path path;
        try {
            path = container.findPath(dir).orElse(null);
        } catch (Throwable unreadable) {
            Hats.LOGGER.warn("[pifu] 皮肤包 {} 读不到目录 {}：{}", container.getMetadata().getId(), dir, unreadable.toString());
            return ids;
        }
        if (path == null || !Files.isDirectory(path)) {
            return ids;
        }
        try (Stream<Path> stream = Files.list(path)) {
            stream.filter(entry -> entry.getFileName().toString().endsWith(".json"))
                    .sorted(java.util.Comparator.comparing(entry -> entry.getFileName().toString()))
                    .forEach(entry -> {
                String name = entry.getFileName().toString();
                name = name.substring(0, name.length() - ".json".length());
                if (!name.endsWith("_in_hand")) {
                    ids.add(name);
                }
            });
        } catch (Exception unreadable) {
            Hats.LOGGER.warn("[pifu] 枚举 {} 失败：{}", dir, unreadable.toString());
        }
        return ids;
    }
}
