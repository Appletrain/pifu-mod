package com.pifu.client;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.pifu.Config;
import com.pifu.knife.client.McsKnifeAssets;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

/**
 * 手持皮肤的位置微调命令（只在本机生效，调完写进 config/pifu.json）。
 *
 * <p>用途：第三人称/第一人称"位置差一点"时不用改代码重进游戏，拿着武器直接调：</p>
 *
 * <pre>
 * /pifutweak                     显示当前皮肤的微调值
 * /pifutweak off &lt;x&gt; &lt;y&gt; &lt;z&gt;    平移（单位=格，正 x 朝身体、正 y 向上、正 z 向后）
 * /pifutweak rot &lt;x&gt; &lt;y&gt; &lt;z&gt;    旋转（角度）
 * /pifutweak scale &lt;s&gt;          整体缩放
 * /pifutweak add &lt;x&gt; &lt;y&gt; &lt;z&gt;    在当前平移上累加，方便一点点试
 * /pifutweak reset               清掉这只皮肤的微调
 * </pre>
 */
public final class TweakCommand {

    private static final String[] KEYS = {"off", "rot", "scale", "add", "reset", "show"};

    private TweakCommand() {
    }

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> {
            LiteralArgumentBuilder<FabricClientCommandSource> root = ClientCommandManager.literal("pifutweak");
            root.executes(ctx -> show(ctx.getSource()));

            root.then(ClientCommandManager.literal("show").executes(ctx -> show(ctx.getSource())));

            root.then(ClientCommandManager.literal("reset").executes(ctx -> {
                String id = heldSkin();
                if (id == null) {
                    ctx.getSource().sendError(Component.literal("[pifu] 手里没有骨骼驱动皮肤"));
                    return 0;
                }
                Config.knifeTweakPerSkin.remove(id);
                Config.save();
                ctx.getSource().sendFeedback(Component.literal("[pifu] " + id + " 微调已清空"));
                return 1;
            }));

            root.then(ClientCommandManager.literal("off")
                    .then(vec3("off", (src, id, v) -> {
                        float[] cur = current(id);
                        cur[0] = v[0];
                        cur[1] = v[1];
                        cur[2] = v[2];
                        Config.knifeTweakPerSkin.put(id, cur);
                        Config.save();
                        src.sendFeedback(Component.literal("[pifu] " + id + " offset=" + fmt(v)));
                        return 1;
                    })));

            root.then(ClientCommandManager.literal("add")
                    .then(vec3("add", (src, id, v) -> {
                        float[] cur = current(id);
                        cur[0] += v[0];
                        cur[1] += v[1];
                        cur[2] += v[2];
                        Config.knifeTweakPerSkin.put(id, cur);
                        Config.save();
                        src.sendFeedback(Component.literal("[pifu] " + id + " offset=" + fmt(new float[] {cur[0], cur[1], cur[2]})));
                        return 1;
                    })));

            root.then(ClientCommandManager.literal("rot")
                    .then(vec3("rot", (src, id, v) -> {
                        float[] cur = current(id);
                        cur[3] = v[0];
                        cur[4] = v[1];
                        cur[5] = v[2];
                        Config.knifeTweakPerSkin.put(id, cur);
                        Config.save();
                        src.sendFeedback(Component.literal("[pifu] " + id + " rotation=" + fmt(v)));
                        return 1;
                    })));

            root.then(ClientCommandManager.literal("scale")
                    .then(ClientCommandManager.argument("s", FloatArgumentType.floatArg(0.05f, 5.0f))
                            .executes(ctx -> {
                                String id = heldSkin();
                                if (id == null) {
                                    ctx.getSource().sendError(Component.literal("[pifu] 手里没有骨骼驱动皮肤"));
                                    return 0;
                                }
                                float s = FloatArgumentType.getFloat(ctx, "s");
                                float[] cur = current(id);
                                cur[6] = s;
                                Config.knifeTweakPerSkin.put(id, cur);
                                Config.save();
                                ctx.getSource().sendFeedback(Component.literal("[pifu] " + id + " scale=" + s));
                                return 1;
                            })));

            dispatcher.register(root);
        });
    }

    private interface Vec3Handler {
        int run(FabricClientCommandSource src, String id, float[] v);
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<FabricClientCommandSource, Float> vec3(
            String prefix, Vec3Handler handler) {
        return ClientCommandManager.argument("x", FloatArgumentType.floatArg(-6.0f, 6.0f))
                .then(ClientCommandManager.argument("y", FloatArgumentType.floatArg(-6.0f, 6.0f))
                        .then(ClientCommandManager.argument("z", FloatArgumentType.floatArg(-6.0f, 6.0f))
                                .executes(ctx -> {
                                    String id = heldSkin();
                                    if (id == null) {
                                        ctx.getSource().sendError(Component.literal("[pifu] 手里没有骨骼驱动皮肤"));
                                        return 0;
                                    }
                                    return handler.run(ctx.getSource(), id, new float[] {
                                            FloatArgumentType.getFloat(ctx, "x"),
                                            FloatArgumentType.getFloat(ctx, "y"),
                                            FloatArgumentType.getFloat(ctx, "z")});
                                })));
    }

    private static String heldSkin() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return null;
        }
        ItemStack main = mc.player.getMainHandItem();
        String id = McsKnifeAssets.skinIdOf(main);
        if (id != null) {
            return id;
        }
        return McsKnifeAssets.skinIdOf(mc.player.getOffhandItem());
    }

    private static float[] current(String id) {
        float[] cur = Config.knifeTweakPerSkin.get(id);
        if (cur == null || cur.length < 7) {
            return new float[] {0f, 0f, 0f, 0f, 0f, 0f, 1f};
        }
        return cur.clone();
    }

    private static String fmt(float[] v) {
        return String.format(java.util.Locale.ROOT, "%.3f, %.3f, %.3f", v[0], v[1], v[2]);
    }

    private static int show(FabricClientCommandSource src) {
        String id = heldSkin();
        if (id == null) {
            src.sendError(Component.literal("[pifu] 手里没有骨骼驱动皮肤"));
            return 0;
        }
        float[] cur = current(id);
        src.sendFeedback(Component.literal(String.format(java.util.Locale.ROOT,
                "[pifu] %s  offset=(%.3f, %.3f, %.3f)  rotation=(%.1f, %.1f, %.1f)  scale=%.3f",
                id, cur[0], cur[1], cur[2], cur[3], cur[4], cur[5], cur[6])));
        return 1;
    }
}
