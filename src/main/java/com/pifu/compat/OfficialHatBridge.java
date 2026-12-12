package com.pifu.compat;

import java.lang.reflect.Method;
import java.util.UUID;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.item.ItemStack;

/**
 * 软接入官方（star_rail_express）的"皮肤归属解析"：
 *
 * <pre>
 *   io.wifi.starrailexpress.hat.HatEquipmentApi#getDisplayedHatSkinName(Player)    → String（如 "back/xxx"）
 *   io.wifi.starrailexpress.hat.HatEquipmentApi#resolveDisplayedOwnerUuid(Player)  → UUID
 *   io.wifi.starrailexpress.client.hat.ClientHatEquipmentCache#getHatSkin(UUID)    → String（如 "back/xxx"）
 * </pre>
 *
 * <p>背景：作者皮肤包的 {@code HatAppearanceResolver} 走的是 <b>getDisplayedHatSkinName</b> ——
 * 那是官方唯一一条"完整显示链"：固定皮肤遮蔽 / 易容（DISGUISE）/ 变形 / <b>jeb 修饰符</b>
 * （{@code SEModifiers.JEB_} + {@code NoellesrolesClient.JEB_SHUFFLED_PLAYER_ENTRIES_CACHE}）
 * 都在它内部完成，最后才落到 {@code resolveDisplayedOwnerUuid → getHatSkin(owner)}。</p>
 *
 * <p>而 {@code resolveDisplayedOwnerUuid} 只触发 {@code OnResolveDisplayedSkinOwner} 事件
 * （外加变形 / 易容 / skincrawler / amon 分支），<b>不经过 jeb 分支</b>。所以只调它的背饰
 * 在 jeb（全体换脸）时不会跟随 —— 帽子跟着换人，背饰还是自己的。</p>
 *
 * <p>修法：背饰改用 {@code getDisplayedHatSkinName} 这条完整链；额外再读一次 jeb 修饰符，
 * 保证"被换成的人没有背饰"时也不画（显示名此时是 default，无法与"本人没背饰"区分）。</p>
 *
 * <p><b>返回值约定</b>：{@code null} = 无法判断（保持原样，走原逻辑）；
 * {@link ItemStack#EMPTY} = 目标玩家没有背饰 → 调用方应<b>不画</b>；
 * 非空 stack = 应改画这一件。</p>
 */
public final class OfficialHatBridge {

    private static Method ownerMethod;
    private static Method hatSkinMethod;
    private static Method displayedSkinMethod;
    private static boolean resolved;
    private static boolean available;

    /**
     * 每 tick 的结果缓存（2026-11-26 性能）：{@link #displayedHatSkin} / {@link #displayedOwner}
     * 会被 {@code HatRenderLayer} 每帧对每个实体调用，而它俩内部是反射调用官方方法。
     * 这些值最快也只按 tick 变化（jeb 打乱、换皮肤都发生在服务端 tick），所以按
     * {@code TickCache.now()} 缓存一 tick 是安全的。空字符串代表"这 tick 里是 null"。
     */
    private static long cachedTick = Long.MIN_VALUE;
    private static final java.util.Map<UUID, String> DISPLAYED_CACHE = new java.util.HashMap<>();
    private static final java.util.Map<UUID, UUID> OWNER_CACHE = new java.util.HashMap<>();

    private static void rollTick() {
        long now = com.pifu.client.TickCache.now();
        if (now != cachedTick) {
            cachedTick = now;
            DISPLAYED_CACHE.clear();
            OWNER_CACHE.clear();
        }
    }

    /** 断线时释放全部玩家级缓存，杜绝无界 UUID 泄漏。 */
    public static void clearCaches() {
        cachedTick = Long.MIN_VALUE;
        DISPLAYED_CACHE.clear();
        OWNER_CACHE.clear();
        FOLLOW_MEMO.clear();
        JEB_MEMO.clear();
        RAVEN_MEMO.clear();
    }

    private OfficialHatBridge() {
    }

    private static void init() {
        if (resolved) {
            return;
        }
        resolved = true;
        try {
            Class<?> api = Class.forName("io.wifi.starrailexpress.hat.HatEquipmentApi");
            try {
                ownerMethod = api.getMethod("resolveDisplayedOwnerUuid", AbstractClientPlayer.class);
            } catch (Throwable ignored) {
                ownerMethod = api.getMethod("resolveDisplayedOwnerUuid", net.minecraft.world.entity.player.Player.class);
            }
            try {
                Class<?> cache = Class.forName("io.wifi.starrailexpress.client.hat.ClientHatEquipmentCache");
                hatSkinMethod = cache.getMethod("getHatSkin", UUID.class);
            } catch (Throwable ignored) {
                hatSkinMethod = null;                // SRE 5.0.0 移除该类，改由 HostHatClientStack.entryOf 兜底
            }
            try {
                displayedSkinMethod = api.getMethod("getDisplayedHatSkinName", AbstractClientPlayer.class);
            } catch (Throwable ignored) {
                try {
                    displayedSkinMethod = api.getMethod("getDisplayedHatSkinName",
                            net.minecraft.world.entity.player.Player.class);
                } catch (Throwable ignored2) {
                    displayedSkinMethod = null;      // 旧版官方没有这个方法 → 退回旧链路
                }
            }
            available = ownerMethod != null;
        } catch (Throwable t) {
            available = false;
        }
    }

    /** 该玩家当前"显示中的皮肤归属者"UUID；拿不到返回 null。 */
    public static UUID displayedOwner(AbstractClientPlayer player) {
        init();
        if (!available || player == null) {
            return null;
        }
        rollTick();
        UUID id = player.getUUID();
        if (OWNER_CACHE.containsKey(id)) {
            return OWNER_CACHE.get(id);
        }
        try {
            Object v = ownerMethod.invoke(null, player);
            UUID owner = v instanceof UUID u ? u : null;
            OWNER_CACHE.put(id, owner);
            return owner;
        } catch (Throwable t) {
            available = false;
            return null;
        }
    }

    /**
     * 官方"显示中的皮肤名"（完整链，含 jeb / 易容 / 变形 / 固定皮肤遮蔽）；拿不到返回 null。
     *
     * <p>这是帽子实际使用的那条链 —— 见 {@code HatEquipmentApi#getDisplayedHatSkinName}。</p>
     */
    public static String displayedHatSkin(AbstractClientPlayer player) {
        init();
        if (player == null || displayedSkinMethod == null) {
            return null;
        }
        rollTick();
        UUID id = player.getUUID();
        String cached = DISPLAYED_CACHE.get(id);
        if (cached != null) {
            return cached.isEmpty() ? null : cached;
        }
        try {
            Object v = displayedSkinMethod.invoke(null, player);
            String skin = v instanceof String s && !s.isBlank() ? s : "";
            DISPLAYED_CACHE.put(id, skin);
            return skin.isEmpty() ? null : skin;
        } catch (Throwable t) {
            displayedSkinMethod = null;
            return null;
        }
    }

    /** 某个 UUID 当前装备的皮肤名（形如 {@code back/xxx} 或 {@code hat/xxx}）；拿不到返回 null。 */
    public static String hatSkinOf(UUID owner) {
        init();
        if (owner == null) {
            return null;
        }
        if (hatSkinMethod != null) {
            try {
                Object v = hatSkinMethod.invoke(null, owner);
                if (v instanceof String s && !s.isBlank()) {
                    return s;
                }
            } catch (Throwable t) {
                hatSkinMethod = null;
            }
        }
        return com.pifu.client.compat.HostHatClientStack.entryOf(owner);
    }

    /** 从官方皮肤名或宿主帽子条目串里取出"我们的背饰 id"；不是背饰 / 不是我们注册的 → null。 */
    private static String backIdOf(String skin) {
        if (skin == null || skin.isBlank()) {
            return null;
        }
        String s = skin.trim();
        int slash = s.lastIndexOf('/');
        if (slash < 0 || slash == s.length() - 1) {
            return null;
        }
        String head = s.substring(0, slash);
        int colon = head.lastIndexOf(':');
        if (colon >= 0) {
            head = head.substring(colon + 1);
        }
        if (!"back".equals(head) && !"hat".equals(head)) {
            return null;                 // 其他分类 → 与背饰无关
        }
        String id = s.substring(slash + 1);
        return PifuSkinRegistrar.BACK_SKIN_IDS.contains(id) ? id : null;
    }

    /** 这件物品对应的我们的背饰 id（不是我们的 → null）。 */
    private static String itemIdOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        // 性能：物品 → id 的结果只跟物品有关，按 Item 缓存（渲染热路径每帧都会问）。
        var item = stack.getItem();
        java.util.Map<net.minecraft.world.item.Item, String> cache = ITEM_ID_CACHE;
        if (cache.containsKey(item)) {
            return cache.get(item);
        }
        var key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item);
        String result = null;
        if (key != null && "hats".equals(key.getNamespace())
                && PifuSkinRegistrar.BACK_SKIN_IDS.contains(key.getPath())) {
            result = key.getPath();
        }
        cache.put(item, result);
        return result;
    }

    private static final java.util.Map<net.minecraft.world.item.Item, String> ITEM_ID_CACHE
            = new java.util.HashMap<>();

    /** 按 id 取得 {@code hats:<id>} 物品栈；取不到 → 空栈（= 不画）。 */
    private static ItemStack stackOf(String id) {
        // 性能：同一件背饰每帧都返回同一个 ItemStack 实例（渲染只读它，不会被改）。
        java.util.Map<String, ItemStack> cache = STACK_CACHE;
        ItemStack cached = cache.get(id);
        if (cached != null) {
            return cached;
        }
        var item = net.minecraft.core.registries.BuiltInRegistries.ITEM
                .get(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("hats", id));
        ItemStack stack = (item == null || item == net.minecraft.world.item.Items.AIR)
                ? ItemStack.EMPTY : new ItemStack(item);
        cache.put(id, stack);
        return stack;
    }

    private static final java.util.Map<String, ItemStack> STACK_CACHE = new java.util.HashMap<>();

    /**
     * 背饰跟随：若当前显示的不是本人（jeb / 换皮 / 易容 / 变形），返回"应改画的物品栈"。
     *
     * @param player  正在渲染的玩家
     * @param current 原本要画的（本人头部件）
     * @return {@code null} = 保持原样；空栈 = 不画；非空 = 改画
     */
    public static ItemStack followedBackItem(AbstractClientPlayer player, ItemStack current) {
        if (player == null) {
            return null;
        }
        // 性能：这一串判定（官方显示名 + 归属者 + jeb）每帧每个玩家都要走一遍反射，
        // 而它们只随 tick 变化 → 按 (玩家, tick, 手上这件) 记忆一次。
        long now = com.pifu.client.TickCache.now();
        String currentId = itemIdOf(current);
        FollowMemo memo = null;
        if (now != Long.MIN_VALUE) {
            memo = FOLLOW_MEMO.get(player.getUUID());
            if (memo != null && memo.tick == now && java.util.Objects.equals(memo.currentId, currentId)) {
                return memo.result;
            }
        }
        ItemStack result = followedBackItemRaw(player, current, currentId);
        if (now != Long.MIN_VALUE) {
            if (memo != null) {
                memo.tick = now;
                memo.currentId = currentId;
                memo.result = result;
            } else {
                if (FOLLOW_MEMO.size() >= 256) {
                    FOLLOW_MEMO.clear();
                }
                FollowMemo created = new FollowMemo();
                created.tick = now;
                created.currentId = currentId;
                created.result = result;
                FOLLOW_MEMO.put(player.getUUID(), created);
            }
        }
        return result;
    }

    private static final class FollowMemo {
        long tick;
        String currentId;
        ItemStack result;
    }

    private static final java.util.Map<UUID, FollowMemo> FOLLOW_MEMO = new java.util.HashMap<>();

    private static ItemStack followedBackItemRaw(AbstractClientPlayer player, ItemStack current, String currentId) {
        // 2026-12-01 服主定「和主 mod 一致」：显示谁的背饰，交给宿主的身份解析决定
        //（jeb 洗牌 / 伪装 / 疯魔 / 大厅 / 固定皮肤遮蔽都在那一个入口里算完）。
        com.pifu.compat.HostIdentityBridge.Identity identity =
                com.pifu.compat.HostIdentityBridge.of(player);
        if (identity != null) {
            if (identity.kind() == com.pifu.compat.HostIdentityBridge.Kind.HIDDEN) {
                return ItemStack.EMPTY;
            }
            UUID hostOwner = identity.owner(player.getUUID());
            if (hostOwner == null) {
                return ItemStack.EMPTY;
            }
            boolean otherOwner = !hostOwner.equals(player.getUUID());
            String hostTarget = backIdOf(hatSkinOf(hostOwner));
            if (hostTarget == null) {
                // 自己是"挂身体锚点的帽子"时保持原样；别人的身份没背饰就不画（与宿主一致）
                return otherOwner ? ItemStack.EMPTY : null;
            }
            if (hostTarget.equals(currentId)) {
                return null;
            }
            return stackOf(hostTarget);
        }
        // ① 官方完整显示链（jeb / 易容 / 变形 / 固定皮肤遮蔽都在里面）
        String target = backIdOf(displayedHatSkin(player));

        // ② 旧兜底：显示归属者不是本人时，读"那个人"装备的皮肤
        UUID owner = displayedOwner(player);
        boolean otherOwner = owner != null && !owner.equals(player.getUUID());
        if (target == null && otherOwner) {
            target = backIdOf(hatSkinOf(owner));
        }

        boolean jeb = isJeb(player);

        if (target == null) {
            // 显示的不是我们的背饰：被 jeb / 换皮 → 不画；本人 → 保持原样
            return (jeb || otherOwner) ? ItemStack.EMPTY : null;
        }
        if (target.equals(currentId)) {
            return null;                 // 与本人当前这件一样 → 不动
        }
        return stackOf(target);
    }

    // ── jeb 修饰符（全体玩家互相换脸）────────────────────────────────────────
    private static Object jebKey;
    private static Method jebKeyGet;
    private static Method jebIsModifier;
    private static Object jebModifier;
    private static boolean jebResolved;
    private static boolean jebAvailable;

    private static void initJeb() {
        if (jebResolved) {
            return;
        }
        jebResolved = true;
        try {
            Class<?> modClass = Class.forName("org.agmas.harpymodloader.modifiers.SREModifier");
            Class<?> sem = Class.forName("pro.fazeclan.river.stupid_express.constants.SEModifiers");
            jebModifier = sem.getField("JEB_").get(null);
            Class<?> comp = Class.forName("org.agmas.harpymodloader.component.WorldModifierComponent");
            jebKey = comp.getField("KEY").get(null);
            jebIsModifier = comp.getMethod("isModifier",
                    net.minecraft.world.entity.player.Player.class, modClass);
            for (Method m : jebKey.getClass().getMethods()) {
                if ("get".equals(m.getName()) && m.getParameterCount() == 1) {
                    jebKeyGet = m;
                    break;
                }
            }
            jebAvailable = jebKeyGet != null && jebIsModifier != null && jebModifier != null;
        } catch (Throwable t) {
            jebAvailable = false;
        }
    }

    /** 该玩家当前是否处在 jeb 修饰符效果下（官方判断方式：WorldModifierComponent）。 */
    public static boolean isJeb(AbstractClientPlayer player) {
        initJeb();
        if (!jebAvailable || player == null) {
            return false;
        }
        long now = com.pifu.client.TickCache.now();
        long[] memo = null;
        if (now != Long.MIN_VALUE) {
            memo = JEB_MEMO.get(player.getUUID());
            if (memo != null && memo[0] == now) {
                return memo[1] != 0L;
            }
        }
        boolean value = isJebRaw(player);
        if (now != Long.MIN_VALUE) {
            if (memo != null) {
                memo[0] = now;
                memo[1] = value ? 1L : 0L;
            } else {
                if (JEB_MEMO.size() >= 256) {
                    JEB_MEMO.clear();
                }
                JEB_MEMO.put(player.getUUID(), new long[] {now, value ? 1L : 0L});
            }
        }
        return value;
    }

    private static final java.util.Map<UUID, long[]> JEB_MEMO = new java.util.HashMap<>();

    private static boolean isJebRaw(AbstractClientPlayer player) {
        try {
            Object comp = jebKeyGet.invoke(jebKey, player.level());
            if (comp == null) {
                return false;
            }
            Object r = jebIsModifier.invoke(comp, player, jebModifier);
            return r instanceof Boolean b && b;
        } catch (Throwable t) {
            return false;
        }
    }

    // ── 渡鸦（Raven）狩猎状态 ────────────────────────────────────────────────
    private static Object ravenKey;
    private static Method ravenGet;
    private static Method ravenIsHunting;
    private static boolean ravenResolved;
    private static boolean ravenAvailable;

    private static void initRaven() {
        if (ravenResolved) {
            return;
        }
        ravenResolved = true;
        try {
            Class<?> comp = Class.forName(
                    "org.agmas.noellesroles.game.roles.neutral.raven.RavenPlayerComponent");
            ravenKey = comp.getField("KEY").get(null);
            ravenIsHunting = comp.getMethod("isHunting");
            for (Method m : ravenKey.getClass().getMethods()) {
                if ("get".equals(m.getName()) && m.getParameterCount() == 1) {
                    ravenGet = m;
                    break;
                }
            }
            ravenAvailable = ravenGet != null && ravenIsHunting != null;
        } catch (Throwable t) {
            ravenAvailable = false;
        }
    }

    /** 该玩家是否正在渡鸦狩猎（读官方 RavenPlayerComponent.isHunting）。 */
    public static boolean isRavenHunting(net.minecraft.client.player.AbstractClientPlayer player) {
        initRaven();
        if (!ravenAvailable || player == null) {
            return false;
        }
        long now = com.pifu.client.TickCache.now();
        long[] memo = null;
        if (now != Long.MIN_VALUE) {
            memo = RAVEN_MEMO.get(player.getUUID());
            if (memo != null && memo[0] == now) {
                return memo[1] != 0L;
            }
        }
        boolean value = isRavenHuntingRaw(player);
        if (now != Long.MIN_VALUE) {
            if (memo != null) {
                memo[0] = now;
                memo[1] = value ? 1L : 0L;
            } else {
                if (RAVEN_MEMO.size() >= 256) {
                    RAVEN_MEMO.clear();
                }
                RAVEN_MEMO.put(player.getUUID(), new long[] {now, value ? 1L : 0L});
            }
        }
        return value;
    }

    private static final java.util.Map<UUID, long[]> RAVEN_MEMO = new java.util.HashMap<>();

    private static boolean isRavenHuntingRaw(net.minecraft.client.player.AbstractClientPlayer player) {
        try {
            Object comp = ravenGet.invoke(ravenKey, player);
            if (comp == null) {
                return false;
            }
            Object r = ravenIsHunting.invoke(comp);
            return r instanceof Boolean b && b;
        } catch (Throwable t) {
            return false;
        }
    }
}
