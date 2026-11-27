package com.oliver.erydon.mixin.compat.axiom;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.oliver.erydon.state.AuthoredBlockSettings;
import net.minecraft.block.Block;
import net.minecraft.registry.Registries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import java.util.HashSet;
import java.util.Set;

@Pseudo
@Mixin(targets = "com.moulberry.axiom.ServerConfig", remap = false)
abstract class AuthoredSettingsConfigMixin {
    // The first set is the server-advertised custom data registry in Axiom 5 and 6.
    // Client configs read from older servers keep precisely the capabilities those servers sent.
    @ModifyExpressionValue(method = "createDefault", at = @At(value = "INVOKE", ordinal = 0,
            target = "Ljava/util/Set;of()Ljava/util/Set;"))
    private static Set<Block> erydon$advertiseAuthoredControls(Set<Block> original) {
        var blocks = new HashSet<>(original);
        for (Block block : Registries.BLOCK) {
            if (AuthoredBlockSettings.supports(block)) blocks.add(block);
        }
        return Set.copyOf(blocks);
    }
}
