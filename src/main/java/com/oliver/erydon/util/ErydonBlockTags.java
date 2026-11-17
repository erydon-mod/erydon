package com.oliver.erydon.util;

import com.oliver.erydon.Erydon;
import net.minecraft.block.Block;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.registry.tag.TagKey;
import net.minecraft.util.Identifier;

/** Functional block tags; these are not player-facing item catalogue categories. */
public final class ErydonBlockTags {
    public static final TagKey<Block> IMPERMEABLE = TagKey.of(
            RegistryKeys.BLOCK, new Identifier(Erydon.MOD_ID, "internal/impermeable"));

    private ErydonBlockTags() { }
}
