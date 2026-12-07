package com.pifu.common.hat;

import com.pifu.Hats;
import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Type;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;

public final class HatRarityLoader {
   private static final Map<String, HatRarity> RARITIES = new HashMap<>();

   public static void load() {
      ResourceLocation loc = ResourceLocation.fromNamespaceAndPath("hats", "rarity/hat_rarity.json");
      try (InputStream resource = Hats.class.getClassLoader().getResourceAsStream("data/" + loc.getNamespace() + "/" + loc.getPath())) {
         if (resource == null) {
            Hats.LOGGER.warn("hat_rarity.json not found, defaulting all hats to COMMON");
            return;
         }

         Type type = (new TypeToken<Map<String, String>>() {}).getType();
         try (InputStreamReader reader = new InputStreamReader(resource, java.nio.charset.StandardCharsets.UTF_8)) {
            Map<String, String> raw = (Map<String, String>)new Gson().fromJson(reader, type);
            if (raw != null) {
               raw.forEach((key, value) -> RARITIES.put(key, HatRarity.fromString(value)));
            }
         }
         Hats.LOGGER.info("Loaded {} hat rarities", RARITIES.size());
      } catch (Exception e) {
         Hats.LOGGER.error("Failed to load hat_rarity.json", e);
      }
   }

   public static HatRarity get(String hatId) {
      return RARITIES.getOrDefault(hatId, HatRarity.COMMON);
   }

   private HatRarityLoader() {
   }
}
