package com.oliver.erydon.mixin.compat.axiom;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.oliver.erydon.compat.axiom.AxiomAuthoredSettings;
import com.oliver.erydon.state.AuthoredBlockSettings;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongIterators;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.chunk.ChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Spliterators;
import java.util.stream.StreamSupport;

@Pseudo
@Mixin(targets = "com.moulberry.axiom.packets.AxiomServerboundRequestChunkData")
abstract class RequestAuthoredSettingsMixin {
    // The first iterator runs only after Axiom accepts the dimension and the block-entity read permission.
    @ModifyExpressionValue(method = "handle", at = @At(value = "INVOKE", ordinal = 0, remap = false,
            target = "Lit/unimi/dsi/fastutil/longs/LongSet;iterator()Lit/unimi/dsi/fastutil/longs/LongIterator;"), remap = false)
    private LongIterator erydon$requestedControls(LongIterator original, @Local ServerWorld world,
                                                  @Local(name = "blockEntityMap") Long2ObjectMap<Object> data) {
        var positions = StreamSupport.longStream(Spliterators.spliteratorUnknownSize(original, 0), false);
        BlockPos.Mutable pos = new BlockPos.Mutable();
        return LongIterators.asLongIterator(positions.filter(encoded -> {
            pos.set(encoded);
            return !AxiomAuthoredSettings.capture(world, pos, world.getBlockState(pos), data);
        }).iterator());
    }

    // Reached only for approved, loaded sections when Axiom requested their block entities.
    @Inject(method = "handle", at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/chunk/ChunkSection;hasAny(Ljava/util/function/Predicate;)Z"), remap = false)
    private void erydon$remoteSectionControls(CallbackInfo ci, @Local ServerWorld world, @Local ChunkSection section,
                                              @Local(name = "blockEntityMap") Long2ObjectMap<Object> data,
                                              @Local(name = "sx") int sx, @Local(name = "sy") int sy, @Local(name = "sz") int sz) {
        if (!section.hasAny(state -> AuthoredBlockSettings.supports(state.getBlock()))) return;
        BlockPos.Mutable pos = new BlockPos.Mutable();
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    var state = section.getBlockState(x, y, z);
                    if (AuthoredBlockSettings.supports(state.getBlock())) {
                        pos.set((sx << 4) + x, (sy << 4) + y, (sz << 4) + z);
                        AxiomAuthoredSettings.capture(world, pos, state, data);
                    }
                }
            }
        }
    }
}
