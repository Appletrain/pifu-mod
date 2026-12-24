package com.pifu.client.render.helper;

import com.pifu.Hats;
import java.io.BufferedReader;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * 帽子锚点解析：决定一顶帽子"挂在哪个身体部件上"。
 *
 * <p><b>默认 head（头上）</b> —— 模型里什么都没写时行为和以前完全一致，现有帽子零回归。
 * 想让某顶帽子锚在身体上（例如书包、背包），只需在它的模型 json 里加一行：</p>
 *
 * <pre>"hats:anchor": "body"</pre>
 *
 * <p>MC 本身会忽略这个未知字段（模型加载不受影响），本模组自己读它。
 * 锚在身体上 ⇒ 不随头部转动，跟着躯干走。</p>
 *
 * <p>渲染路径每帧都会查询，所以结果按帽子 id 缓存；任何异常都静默回退 head。</p>
 */
public final class HatAnchorHelper {

   public static final String HEAD = "head";
   public static final String BODY = "body";

   private static final Pattern ANCHOR_PATTERN = Pattern.compile("\"hats:anchor\"\\s*:\\s*\"([A-Za-z_]+)\"");
   private static final Map<String, String> CACHE = new HashMap<>();
   private static boolean failureLogged;

   private HatAnchorHelper() {
   }

   /** 解析这顶帽子应挂在哪：{@link #HEAD} 或 {@link #BODY}；非本模组物品/未声明/读取出错都是 head。 */
   public static String anchorFor(ItemStack stack) {
      if (stack == null || stack.isEmpty()) {
         return HEAD;
      }
      // 性能：ItemRenderer 一帧要过几十上百件物品 → 先按 Item 实例查（命中就不用碰注册表），
      // 未命中才走注册表 + 模型 json。
      Item item = stack.getItem();
      String itemCached = ITEM_CACHE.get(item);
      if (itemCached != null) {
         return itemCached;
      }
      ResourceLocation id = BuiltInRegistries.ITEM.getKey(item);
      if (id == null || !"hats".equals(id.getNamespace())) {
         ITEM_CACHE.put(item, HEAD);
         return HEAD;
      }
      String key = id.getPath();
      String cached = CACHE.get(key);
      if (cached != null) {
         ITEM_CACHE.put(item, cached);
         return cached;
      }
      String anchor = HEAD;
      try {
         anchor = readAnchor(key);
      } catch (Throwable t) {
         if (!failureLogged) {
            failureLogged = true;
            Hats.LOGGER.warn("[hats] 读取帽子锚点失败，该顶按 head 处理", t);
         }
      }
      CACHE.put(key, anchor);
      ITEM_CACHE.put(item, anchor);
      return anchor;
   }

   private static final Map<Item, String> ITEM_CACHE = java.util.Collections.synchronizedMap(new java.util.IdentityHashMap<>());

   /** 资源重载（F3+T）时清空锚点缓存。 */
   public static void invalidate() {
      CACHE.clear();
      ITEM_CACHE.clear();
   }

   /** 真正读模型 json；读不到就 head。 */
   private static String readAnchor(String path) throws Exception {
      var manager = Minecraft.getInstance().getResourceManager();
      Optional<Resource> resource = manager.getResource(
              ResourceLocation.fromNamespaceAndPath("hats", "skin_models/" + path + ".json"));
      if (resource.isEmpty()) {
         resource = manager.getResource(
                 ResourceLocation.fromNamespaceAndPath("hats", "models/item/" + path + ".json"));
      }
      if (resource.isEmpty()) {
         return HEAD;
      }
      StringBuilder text = new StringBuilder();
      try (BufferedReader reader = resource.get().openAsReader()) {
         String line;
         while ((line = reader.readLine()) != null) {
            text.append(line);
         }
      }
      Matcher matcher = ANCHOR_PATTERN.matcher(text);
      if (matcher.find() && BODY.equals(matcher.group(1).toLowerCase(Locale.ROOT))) {
         return BODY;
      }
      return HEAD;
   }
}
