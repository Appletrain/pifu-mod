package com.pifu.common.hat;

import net.minecraft.ChatFormatting;

public enum HatRarity {
   COMMON(ChatFormatting.WHITE),
   UNCOMMON(ChatFormatting.YELLOW),
   RARE(ChatFormatting.AQUA),
   EPIC(ChatFormatting.LIGHT_PURPLE),
   /**
    * 红色品质（神话）：宿主 {@code SkinQuality} 里的 {@code RED}（衣柜/仓库的红色品质框）。
    *
    * <p>约定（2026-10-05 服主指令）：红色品质的条目**不进任何开箱奖池**（连棱彩箱也不进），
    * 由服主在 Mod Menu → 开箱管理里自己加。落点在
    * {@code com.pifu.compat.CratePoolAutoConfig#MANUAL_ONLY_HATS}。</p>
    */
   MYTHIC(ChatFormatting.RED);

   private final ChatFormatting color;

   HatRarity(ChatFormatting color) {
      this.color = color;
   }

   public ChatFormatting getColor() {
      return this.color;
   }

   public static HatRarity fromString(String value) {
      try {
         return valueOf(value.toUpperCase());
      } catch (Exception e) {
         return COMMON;
      }
   }
}
