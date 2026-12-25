package com.pifu.common.hat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HatRarityConfigTest {

    @Test
    void chickenOnHeadIsMythicRedRarity() {
        HatRarityLoader.load();
        assertEquals(HatRarity.MYTHIC, HatRarityLoader.get("chickenonhead"));
    }
}
