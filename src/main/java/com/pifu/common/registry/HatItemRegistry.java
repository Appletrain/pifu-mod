package com.pifu.common.registry;

import com.pifu.Hats;
import com.pifu.common.hat.HatItem;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;

public final class HatItemRegistry {
   private static final Set<String> BLACKLIST = Set.of("hatparent", "hatparent2", "simplehats_icon", "haticon", "skin_stub");
   /** 帽子模型目录（物品 id 取自这里的文件名）。 */
   public static final String MODELS_DIR = "assets/hats/models/item";
   private static final List<Item> ALL_HATS_REGISTRY = new ArrayList<>();
   private static final List<Item> ALL_HATS_LIST = new ArrayList<>();

   public static List<Item> getAllHats() {
      if (ALL_HATS_LIST.isEmpty() && !ALL_HATS_REGISTRY.isEmpty()) {
         ALL_HATS_LIST.addAll(ALL_HATS_REGISTRY);
      }

      return new ArrayList<>(ALL_HATS_LIST);
   }

   public static List<Item> getRawAllHatsList() {
      getAllHats();
      return ALL_HATS_LIST;
   }

   private HatItemRegistry() {
   }

   public static void register() {
      autoRegisterHats();
   }

   private static void autoRegisterHats() {
      try {
         // 目录解析一律走 ModResources：那里是唯一碰 zipfs 的地方，也是那个
         // FileSystemAlreadyExistsException 崩溃的唯一修法（见 ModResources 类注释）。
         Path modelsPath = ModResources.resolveDir(Hats.MODID, MODELS_DIR, HatItemRegistry.class);
         if (modelsPath != null && Files.exists(modelsPath)) {
            try (Stream<Path> stream = Files.list(modelsPath)) {
               stream.filter(p -> p.toString().endsWith(".json"))
                     .sorted(java.util.Comparator.comparing(p -> p.getFileName().toString()))
                     .forEach(path -> {
                  String name = path.getFileName().toString().replace(".json", "");
                  if (!BLACKLIST.contains(name) && !name.endsWith("_in_hand")) {
                     Item item = new HatItem(name);
                     Registry.register(BuiltInRegistries.ITEM, ResourceLocation.fromNamespaceAndPath("hats", name), item);
                     // 2026-10-07 架构收敛：逐帧动画帽（<id>__f1/__f2 …）与 HatFrames 一并退役，
                     // 动态效果改由主模组的 SkinAnimation API 表达，这里不再有任何帧模型分支。
                     ALL_HATS_REGISTRY.add(item);
                  }
               });
            }
            Hats.LOGGER.info("Auto-registered {} hats", ALL_HATS_REGISTRY.size());
         } else {
            Hats.LOGGER.error("Hat models folder not found!");
         }
      } catch (Exception e) {
         throw new RuntimeException("Failed to auto register hats", e);
      }
   }
}
