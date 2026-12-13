package com.pifu.client.entity;

import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandManager;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;

/**
 * 樱花绽放特效的实时微调指令（只改本机渲染，不影响服务端与其它玩家）。
 *
 * <pre>
 * /pifusakura                  显示当前值
 * /pifusakura lift &lt;y&gt;        花的底部相对爆点的抬升（格，绝对值）
 * /pifusakura add &lt;dy&gt;        在现有抬升上加减（格，可正可负）
 * /pifusakura scale &lt;s&gt;       整体缩放（默认 0.83）
 * /pifusakura reset           恢复默认值
 * </pre>
 *
 * <p>调到满意后把数值告诉我，我写成默认常量，玩家端就不需要指令了。</p>
 */
public final class SakuraTuningCommand {

    private SakuraTuningCommand() {
    }

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> {
            LiteralArgumentBuilder<FabricClientCommandSource> root =
                    ClientCommandManager.literal("pifusakura");
            root.executes(ctx -> show(ctx.getSource(), "当前"));
            root.then(ClientCommandManager.literal("show")
                    .executes(ctx -> show(ctx.getSource(), "当前")));
            root.then(ClientCommandManager.literal("reset").executes(ctx -> {
                SakuraBloomRenderer.resetTuning();
                return show(ctx.getSource(), "已恢复默认");
            }));
            root.then(ClientCommandManager.literal("lift")
                    .then(ClientCommandManager.argument("y", FloatArgumentType.floatArg(-8.0F, 8.0F))
                            .executes(ctx -> {
                                SakuraBloomRenderer.setExtraLift(FloatArgumentType.getFloat(ctx, "y"));
                                return show(ctx.getSource(), "抬升已设置");
                            })));
            root.then(ClientCommandManager.literal("add")
                    .then(ClientCommandManager.argument("dy", FloatArgumentType.floatArg(-8.0F, 8.0F))
                            .executes(ctx -> {
                                float next = SakuraBloomRenderer.extraLift()
                                        + FloatArgumentType.getFloat(ctx, "dy");
                                SakuraBloomRenderer.setExtraLift(next);
                                return show(ctx.getSource(), "抬升已累加");
                            })));
            root.then(ClientCommandManager.literal("scale")
                    .then(ClientCommandManager.argument("s", FloatArgumentType.floatArg(0.1F, 8.0F))
                            .executes(ctx -> {
                                SakuraBloomRenderer.setScale(FloatArgumentType.getFloat(ctx, "s"));
                                return show(ctx.getSource(), "缩放已设置");
                            })));
            dispatcher.register(root);
        });
    }

    private static int show(FabricClientCommandSource source, String prefix) {
        source.sendFeedback(Component.literal(String.format("[pifu] %s: 抬升=%.2f 格, 缩放=%.2f",
                prefix, SakuraBloomRenderer.extraLift(), SakuraBloomRenderer.scale())));
        return 1;
    }
}
