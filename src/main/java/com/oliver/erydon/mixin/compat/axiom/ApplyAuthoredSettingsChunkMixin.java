package com.oliver.erydon.mixin.compat.axiom;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.oliver.erydon.compat.axiom.AxiomAuthoredSettings;
import it.unimi.dsi.fastutil.shorts.Short2ObjectMap;
import net.minecraft.block.BlockState;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.chunk.ChunkSection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/** Axiom 6.2 applies each loaded chunk through its own server-side handler. */
@Pseudo
@Mixin(targets = "com.moulberry.axiom.packets.AxiomServerboundSetBuffer$SetBlockBufferChunkProcessHandler")
abstract class ApplyAuthoredSettingsChunkMixin {
    @WrapOperation(method = "processChunk", remap = false, at = @At(value = "INVOKE", remap = true,
            target = "Lnet/minecraft/world/chunk/ChunkSection;setBlockState(IIILnet/minecraft/block/BlockState;Z)Lnet/minecraft/block/BlockState;"))
    private BlockState erydon$applyControls(ChunkSection section, int x, int y, int z, BlockState next, boolean lock,
                                            Operation<BlockState> original, @Local(name = "world") ServerWorld world,
                                            @Local(name = "blockEntityChunkMap") Short2ObjectMap<?> editableData,
                                            @Local(name = "bx") int bx, @Local(name = "by") int by, @Local(name = "bz") int bz) {
        BlockState old = original.call(section, x, y, z, next, lock);
        AxiomAuthoredSettings.edited(world, bx, by, bz, old, next, editableData, (short)(x | y << 4 | z << 8), this);
        return old;
    }
}
